# Start the project-dedicated Redis on 127.0.0.1:6380.
# Uses REDIS_SERVER_BIN when set; otherwise falls back to the local ZenTao Redis 6.2.16 binary.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$bin = $env:REDIS_SERVER_BIN
if (-not $bin) {
    $bin = "D:\ZenTao\bin\redis\redis-server.exe"
}
if (-not (Test-Path $bin)) {
    throw "redis-server.exe not found: $bin. Install Redis or set REDIS_SERVER_BIN."
}

New-Item -ItemType Directory -Force -Path (Join-Path $root "data\redis") | Out-Null
Write-Host "Starting Redis on 127.0.0.1:6380 (AOF always)..."
& $bin "deploy/redis/redis-6380.conf"
