# Stop the full-stack Docker deployment started by scripts/docker-up.ps1.
# Usage:
#   powershell -ExecutionPolicy Bypass -File scripts/docker-down.ps1
#   powershell -ExecutionPolicy Bypass -File scripts/docker-down.ps1 -Volumes   # remove data volumes too
param(
    [switch]$Volumes
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
if ($Volumes) {
    docker compose down -v
} else {
    docker compose down
}
if ($LASTEXITCODE -ne 0) { throw "docker compose down failed." }
Write-Host "Docker stack stopped."
