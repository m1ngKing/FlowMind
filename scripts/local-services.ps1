param(
    [string]$PgBin = 'E:\Projects\DevTools\FlowMindPg\bin',
    [string]$RedisBin = 'E:\Projects\DevTools\FlowMindRedis\Redis-8.12.2-Windows-x64-msys2'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$private = Join-Path $root '.flowmind\private'
$pg = Join-Path $private 'postgres'
$config = Join-Path $private 'runtime.properties'
function New-FlowSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '')
}
if (!(Test-Path -LiteralPath $private)) {
    New-Item -ItemType Directory -Path $private -Force | Out-Null
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    & icacls.exe $private '/inheritance:r' '/grant:r' ("*"+$sid+':(OI)(CI)F') '*S-1-5-18:(OI)(CI)F' | Out-Null
    if($LASTEXITCODE){throw 'Cannot restrict private directory'}
}
$admin = Join-Path $private 'pg-bootstrap.txt'
if (!(Test-Path -LiteralPath $config)) {
    if ((Test-Path $pg) -or (Test-Path $admin)) { throw 'Restore the original runtime.properties first' }
    Set-Content -LiteralPath $admin -Encoding ascii -Value (New-FlowSecret)
    @(
        'spring.datasource.url=jdbc:postgresql://127.0.0.1:15432/flowmind'
        'spring.datasource.username=flowmind'
        ('spring.datasource.password='+(New-FlowSecret))
        'spring.data.redis.host=127.0.0.1'
        'spring.data.redis.port=16379'
        ('spring.data.redis.password='+(New-FlowSecret))
        ('flowmind.jwt-key='+(New-FlowSecret))
    ) | Set-Content -LiteralPath $config -Encoding ascii
}
$settings = ConvertFrom-StringData (Get-Content -LiteralPath $config -Raw)
if (!(Test-Path (Join-Path $pg 'PG_VERSION'))) {
    & "$PgBin\initdb.exe" -D $pg -U fm_bootstrap --auth=scram-sha-256 --pwfile=$admin --locale=C -E UTF8
    if ($LASTEXITCODE) { throw 'initdb failed' }
}
& "$PgBin\pg_ctl.exe" status -D $pg | Out-Null
if ($LASTEXITCODE) {
    & "$PgBin\pg_ctl.exe" start -D $pg -l (Join-Path $private 'postgres.log') -o '-p 15432 -h 127.0.0.1' -w
    if ($LASTEXITCODE) { throw 'PostgreSQL failed to start' }
}
if (!(Test-Path (Join-Path $private 'initialized'))) {
    $original = $env:PGPASSWORD
    try {
        $env:PGPASSWORD = (Get-Content -LiteralPath $admin -Raw).Trim()
        $sql = @(
            "SELECT 'CREATE ROLE flowmind LOGIN PASSWORD ''"+$settings['spring.datasource.password']+"''' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='flowmind') \gexec"
            "SELECT 'CREATE DATABASE flowmind OWNER flowmind' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname='flowmind') \gexec"
        )
        $sql | & "$PgBin\psql.exe" -X -w -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 15432 -U fm_bootstrap -d postgres
        if ($LASTEXITCODE) { throw 'Database provisioning failed' }
        New-Item -ItemType File -Path (Join-Path $private 'initialized') | Out-Null
    } finally { $env:PGPASSWORD = $original }
}
$original = $env:PGPASSWORD
try {
    $env:PGPASSWORD = (Get-Content -LiteralPath $admin -Raw).Trim()
    & "$PgBin\psql.exe" -X -w -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 15432 -U fm_bootstrap -d flowmind -c 'CREATE EXTENSION IF NOT EXISTS vector'
    if ($LASTEXITCODE) { throw 'Install pgvector for the selected PostgreSQL runtime first' }
} finally { $env:PGPASSWORD = $original }
$redisConf = Join-Path $private 'redis.conf'
@('bind 127.0.0.1','port 16379','protected-mode yes','appendonly no','save ""',
  ('requirepass '+$settings['spring.data.redis.password'])) | Set-Content -Encoding ascii -LiteralPath $redisConf
if (!(Get-NetTCPConnection -LocalPort 16379 -State Listen -ErrorAction SilentlyContinue)) {
    $worker = Start-Process -FilePath "$RedisBin\redis-server.exe" -ArgumentList 'redis.conf' -WorkingDirectory $private -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $private 'redis.log') -RedirectStandardError (Join-Path $private 'redis.err')
    Start-Sleep -Milliseconds 1200
    if ($worker.HasExited) { throw 'Redis failed to start' }
}
Write-Output 'FlowMind database services started on localhost (15432, 16379).'
