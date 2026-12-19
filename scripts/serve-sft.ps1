# Start one local GPU worker in the foreground. Stop with Ctrl+C.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$previous = $env:PYTHONPATH
$offline = $env:HF_HUB_OFFLINE
Push-Location $root
try {
    $python = '.local/sft-env/Scripts/python.exe'
    $layers = @('.local/cu13', '.local/sft14', '.local/api15v')
    if ((Test-Path '.local/train-env/Scripts/python.exe') -and
        !($layers | Where-Object { !(Test-Path $_) })) {
        $env:PYTHONPATH = ($layers | ForEach-Object { (Resolve-Path $_).Path }) -join ';'
        $python = '.local/train-env/Scripts/python.exe'
    }
    if (!(Test-Path $python)) { throw 'Install training/sft/requirements-serve.txt in .local/sft-env first.' }
    $env:HF_HUB_OFFLINE = '1'
    & $python -X utf8 -u training/sft/serve.py
    if ($LASTEXITCODE) { throw "Model service exited with code $LASTEXITCODE" }
} finally {
    $env:PYTHONPATH = $previous
    $env:HF_HUB_OFFLINE = $offline
    Pop-Location
}
