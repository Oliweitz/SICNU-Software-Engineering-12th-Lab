# Stop the project-dedicated Redis on port 6380.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$bin = $env:REDIS_CLI_BIN
if (-not $bin) {
    $bin = "D:\ZenTao\bin\redis\redis-cli.exe"
}
if (-not (Test-Path $bin)) {
    throw "redis-cli.exe not found: $bin. Install Redis or set REDIS_CLI_BIN."
}

& $bin -p 6380 shutdown
Write-Host "Redis 6380 stopped."
