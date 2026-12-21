# One-click full-stack Docker deployment:
#   MySQL 8 (initialized by docs/init.sql) + Redis 6380 + Elasticsearch 9.5.7
#   + backend-1/backend-2 (same image, Nginx least_conn LB) + Nginx frontend.
# Usage:
#   powershell -ExecutionPolicy Bypass -File scripts/docker-up.ps1
#   powershell -ExecutionPolicy Bypass -File scripts/docker-up.ps1 -Port 18080
#   powershell -ExecutionPolicy Bypass -File scripts/docker-up.ps1 -NoBuild
#   powershell -ExecutionPolicy Bypass -File scripts/docker-up.ps1 -ExportImages
param(
    [int]$Port = 0,
    [string]$DbPassword = "",
    [switch]$NoBuild,
    [switch]$ExportImages
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker not found. Install Docker Desktop and start it first."
}
if ($Port -gt 0) {
    $env:HTTP_PORT = "$Port"
} elseif (-not $env:HTTP_PORT) {
    $env:HTTP_PORT = "8080"
}
# Use a dedicated compose variable (AI_TRIAL_DOCKER_DB_PASSWORD) so the host user's DB_PASSWORD
# (real MySQL password) never leaks into / breaks the Docker demo stack.
if (-not $DbPassword) {
    if ($env:AI_TRIAL_DOCKER_DB_PASSWORD) {
        $DbPassword = $env:AI_TRIAL_DOCKER_DB_PASSWORD
    } else {
        $DbPassword = "AiTrialDocker@2026"
    }
}
$env:AI_TRIAL_DOCKER_DB_PASSWORD = $DbPassword

Write-Host "Starting full stack: MySQL + Redis + Elasticsearch + backend x2 + Nginx ..."
Write-Host "Host port: http://localhost:$($env:HTTP_PORT)"
if ($NoBuild) {
    docker compose up -d
} else {
    docker compose up -d --build
}
if ($LASTEXITCODE -ne 0) {
    throw "docker compose up failed (check Docker Desktop and network/mirror settings)."
}
# Refresh Nginx DNS resolution for backend-1/backend-2 (in case containers were recreated with new IPs)
docker compose restart nginx | Out-Null

$url = "http://127.0.0.1:$($env:HTTP_PORT)/api/v1/dicts/subject"
$ready = $false
for ($i = 0; $i -lt 120; $i++) {
    Start-Sleep -Seconds 2
    try {
        $resp = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
        if ($resp.StatusCode -eq 200) {
            $ready = $true
            break
        }
    } catch {
        # stack still starting
    }
}
if (-not $ready) {
    Write-Host "Stack did not become ready in time. Recent status:" -ForegroundColor Red
    docker compose ps
    throw "Not ready: check logs with 'docker compose logs -f nginx backend-1 backend-2'"
}

if ($ExportImages) {
    $tar = Join-Path $root "deploy/docker/ai-trial-images.tar"
    Write-Host "Exporting images to $tar ..."
    docker save -o $tar ai-trial-backend:local ai-trial-frontend:local
    if ($LASTEXITCODE -ne 0) { throw "docker save failed" }
    Write-Host "Images saved: $tar (restore on another host: docker load -i ai-trial-images.tar)"
}

Write-Host ""
Write-Host "Full stack is ready."
Write-Host "  Web (Nginx + LB): http://localhost:$($env:HTTP_PORT)"
Write-Host "  Demo accounts   : admin/admin123, teacher/teacher123, student/student123"
Write-Host "  LB verification : curl.exe -i http://localhost:$($env:HTTP_PORT)/api/v1/dicts/subject   (X-Upstream alternates backend-1/backend-2)"
Write-Host "  Search page     : http://localhost:$($env:HTTP_PORT)/search"
Write-Host "  Stop            : powershell -ExecutionPolicy Bypass -File scripts/docker-down.ps1"
