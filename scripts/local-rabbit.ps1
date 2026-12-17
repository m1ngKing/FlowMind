param([string]$Tools = 'E:\Projects\DevTools\FlowMindMQ')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$private = Join-Path $root '.flowmind\private'
if (!(Test-Path (Join-Path $private 'initialized'))) { throw 'Run scripts/local-services.ps1 first.' }
$base = Join-Path $private 'rabbit'
$properties = Join-Path $private 'rabbit.properties'
$server = Join-Path $Tools 'rabbitmq_server-4.4.2\sbin\rabbitmq-server.bat'
$erl = Join-Path $Tools 'otp'
if (!(Test-Path $server) -or !(Test-Path "$erl\bin\erl.exe")) { throw 'Missing RabbitMQ or Erlang in the tools directory.' }
if (Get-NetTCPConnection -State Listen -LocalPort 15672 -ErrorAction SilentlyContinue) {
    if (!(Test-Path $properties)) { throw 'Port 15672 in use.' }
    Write-Output 'Port 15672 already in use. Check delivery through the smoke test.'
    return
}
function New-FlowRabbitSecret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '')
}
if (!(Test-Path $properties)) {
    if (Test-Path $base) { throw 'Restore the existing private rabbit.properties before proceeding.' }
    @('flowmind.rabbit.enabled=true','spring.rabbitmq.host=127.0.0.1','spring.rabbitmq.port=15672',
      'spring.rabbitmq.username=flowmind',('spring.rabbitmq.password='+(New-FlowRabbitSecret)),
      ('flowmind.metrics-key='+(New-FlowRabbitSecret))) | Set-Content -LiteralPath $properties -Encoding ascii
}
New-Item -ItemType Directory -Force -Path $base | Out-Null
$settings = ConvertFrom-StringData (Get-Content $properties -Raw)
@('listeners.tcp.1 = 127.0.0.1:15672','distribution.listener.interface = 127.0.0.1',
  'default_user = flowmind',('default_pass = '+$settings['spring.rabbitmq.password'])) |
    Set-Content -LiteralPath "$base\rabbitmq.conf" -Encoding ascii
$env:ERLANG_HOME = $erl
$env:RABBITMQ_BASE = $base
$env:RABBITMQ_NODENAME = 'flowmind@localhost'
$env:RABBITMQ_CONFIG_FILE = "$base\rabbitmq.conf"
$env:RABBITMQ_DIST_PORT = '35672'
$env:ERL_EPMD_ADDRESS = '127.0.0.1'
$env:ERL_EPMD_PORT = '14369'
$env:RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS = '+S 2:2'
$p = Start-Process -FilePath $server -WorkingDirectory $base -WindowStyle Hidden -PassThru -RedirectStandardOutput "$base\stdout.log" -RedirectStandardError "$base\stderr.log"
for ($i=0; $i -lt 50; $i++) {
    if ($p.HasExited) { throw 'Broker exited. Check private rabbit logs.' }
    $socket = New-Object Net.Sockets.TcpClient
    try { $socket.Connect('127.0.0.1',15672) } catch {} finally { $ready=$socket.Connected; $socket.Dispose() }
    if ($ready) { Write-Output 'FlowMind RabbitMQ listening on 127.0.0.1:15672 (AMQP).'; return }
    Start-Sleep -Seconds 1
}
throw 'RabbitMQ startup timeout. Check private rabbit logs.'
