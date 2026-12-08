# Start the local SenseVoice ASR sidecar on 127.0.0.1:8765.
# Keep ASR_TOKEN in sync with the Spring Boot app (app.asr.token).
$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
Set-Location $root

if (-not $env:ASR_TOKEN) { $env:ASR_TOKEN = "ai-trial-dev-asr-token" }
if (-not $env:ASR_MODEL_DIR) { $env:ASR_MODEL_DIR = Join-Path $root "models" }
if (-not $env:ASR_PORT) { $env:ASR_PORT = "8765" }

if (-not (Test-Path (Join-Path $env:ASR_MODEL_DIR "model.int8.onnx"))) {
    throw "model not found. Run download-models.ps1 first."
}

Write-Host "Starting ASR sidecar on 127.0.0.1:$env:ASR_PORT ..."
node "$root/server.js"
