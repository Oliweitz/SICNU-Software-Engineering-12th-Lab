# Start Elasticsearch 9.5.7 (single node, 127.0.0.1:9200) for full-text search.
# Usage: powershell -ExecutionPolicy Bypass -File scripts/start-es.ps1
# If the default mirror is unreachable, set ES_IMAGE first, e.g.:
#   $env:ES_IMAGE="docker.1ms.run/library/elasticsearch:9.5.7"
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker not found. Install Docker Desktop, or keep SEARCH_ENABLED=false (DB LIKE fallback)."
}
$compose = Join-Path $root "deploy/es/docker-compose.yml"
if (-not $env:ES_IMAGE) {
    $env:ES_IMAGE = "docker.1ms.run/library/elasticsearch:9.5.7"
}

Write-Host "Starting Elasticsearch (127.0.0.1:9200)..."
docker compose -f $compose up -d
if ($LASTEXITCODE -ne 0) {
    throw "docker compose up failed. If the image cannot be pulled, set `$env:ES_IMAGE to another mirror/tag."
}

$ready = $false
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 2
    try {
        $health = Invoke-RestMethod -Uri "http://127.0.0.1:9200/_cluster/health" -TimeoutSec 3
        if ($health.status -in @("green", "yellow")) {
            $ready = $true
            Write-Host "Elasticsearch is ready: status=$($health.status), nodes=$($health.number_of_nodes)"
            break
        }
    } catch {
        # still starting
    }
}
if (-not $ready) {
    throw "Elasticsearch did not become ready within 60s. Check: docker logs ai-trial-es"
}

Write-Host ""
Write-Host "Full-text search index (ai_trial_search) is created/reconciled on backend startup."
Write-Host "Endpoint: GET http://127.0.0.1:8080/api/v1/search?keyword=..."
Write-Host "If Elasticsearch is stopped, /api/v1/search falls back to database LIKE."
