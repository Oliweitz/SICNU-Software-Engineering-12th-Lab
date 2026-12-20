# Stop Nacos started by scripts/start-nacos.ps1.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
docker compose -f (Join-Path $root "deploy/nacos/docker-compose.yml") down
