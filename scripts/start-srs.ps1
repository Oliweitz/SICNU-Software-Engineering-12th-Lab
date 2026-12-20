# Start the SRS live streaming server (RTMP 1935 / HTTP API 1985 / HLS 8088) via Docker Compose.
# Usage: powershell -ExecutionPolicy Bypass -File scripts/start-srs.ps1
# If Docker Hub is unreachable, set SRS_IMAGE first, e.g.:
#   $env:SRS_IMAGE="docker.1ms.run/ossrs/srs:6"; powershell -ExecutionPolicy Bypass -File scripts/start-srs.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker not found. Install Docker Desktop, or keep LIVE_ENABLED=false (fallback to replay + text review)."
}
$compose = Join-Path $root "deploy/srs/docker-compose.yml"
New-Item -ItemType Directory -Force -Path (Join-Path $root "uploads/live-recordings") | Out-Null

Write-Host "Starting SRS (RTMP 1935, HTTP API 1985, HLS 8088)..."
docker compose -f $compose up -d
if ($LASTEXITCODE -ne 0) {
    throw "docker compose up failed. If the image cannot be pulled, retry with `$env:SRS_IMAGE='docker.1ms.run/ossrs/srs:6'."
}

Write-Host ""
Write-Host "SRS is up. Enable live in the backend process:"
Write-Host '  $env:LIVE_ENABLED = "true"'
Write-Host '  $env:LIVE_RTMP_BASE_URL = "rtmp://127.0.0.1:1935/live"'
Write-Host '  $env:LIVE_HLS_BASE_URL = "http://127.0.0.1:8088/live"'
Write-Host '  $env:LIVE_PUSH_SECRET = "ai-trial-dev-live-push-secret"   # optional, defaults to JWT_SECRET'
Write-Host ""
Write-Host "Endpoints:"
Write-Host "  HLS watch : http://127.0.0.1:8088/live/trial-<id>.m3u8"
Write-Host "  HTTP API  : http://127.0.0.1:1985/api/v1/streams/"
Write-Host "  Recordings: uploads/live-recordings/"
