# Stop the SRS live streaming server started by scripts/start-srs.ps1.
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$compose = Join-Path $root "deploy/srs/docker-compose.yml"
Write-Host "Stopping SRS..."
docker compose -f $compose down
