# Stop the local Elasticsearch container started by scripts/start-es.ps1 (keeps data volume).
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$compose = Join-Path $root "deploy/es/docker-compose.yml"
docker compose -f $compose down
if ($LASTEXITCODE -ne 0) {
    throw "docker compose down failed."
}
Write-Host "Elasticsearch stopped (data volume kept)."
