# Start Nacos 2.3.2 (standalone) for service registration + dynamic config.
# Usage: powershell -ExecutionPolicy Bypass -File scripts/start-nacos.ps1
# If Docker Hub is unreachable: $env:NACOS_IMAGE="docker.1ms.run/nacos/nacos-server:v2.3.2"
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker not found. Install Docker Desktop first."
}
$compose = Join-Path $root "deploy/nacos/docker-compose.yml"
Write-Host "Starting Nacos (8848 HTTP / 9848-9849 gRPC)..."
docker compose -f $compose up -d
if ($LASTEXITCODE -ne 0) {
    throw "docker compose up failed. If the image cannot be pulled, retry with `$env:NACOS_IMAGE='docker.1ms.run/nacos/nacos-server:v2.3.2'."
}

$ready = $false
for ($i = 0; $i -lt 45; $i++) {
    Start-Sleep -Milliseconds 800
    try {
        $resp = Invoke-WebRequest -UseBasicParsing -TimeoutSec 2 "http://127.0.0.1:8848/nacos/v1/console/health/readiness"
        if ($resp.StatusCode -eq 200 -and $resp.Content -match "OK") { $ready = $true; break }
    } catch {
        # not ready yet
    }
}
if ($ready) {
    Write-Host ""
    Write-Host "Nacos is ready:"
    Write-Host "  Console  : http://127.0.0.1:8848/nacos (auth disabled in standalone demo mode)"
    Write-Host "  Open API : http://127.0.0.1:8848/nacos/v1/ns/instance/list?serviceName=evaluation-service"
} else {
    Write-Host "Nacos container started but readiness probe did not pass yet. Check: docker logs ai-trial-nacos"
}
