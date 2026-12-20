# Expose the local SRS watch page + HLS (port 8088) to the public internet via tunnelmole,
# so teachers on other networks can open a public HTTPS web page directly
# (no account, no domain, no cloud server needed).
#
# Usage (keep the window open while streaming):
#   powershell -ExecutionPolicy Bypass -File scripts/start-live-tunnel.ps1
# Requires: Node.js (npx) and SRS running (scripts/start-srs.ps1).
# The script prints a random public URL like https://xxxx.tunnelmole.net and the watch link:
#   https://xxxx.tunnelmole.net/watch/index.html?stream=trial-1
# Press Ctrl+C to stop the tunnel. The URL changes every time it restarts.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

if (-not (Get-Command npx -ErrorAction SilentlyContinue)) {
    throw "npx not found. Install Node.js 18+ first."
}

$watchShown = $false
Write-Host "Starting tunnelmole tunnel for http://localhost:8088 ... (press Ctrl+C to stop)"
& npx --yes tunnelmole 8088 2>&1 | ForEach-Object {
    $line = "$_"
    Write-Host $line
    if (-not $watchShown -and $line -match "https://[a-z0-9-]+\.tunnelmole\.net") {
        $watchShown = $true
        $base = $Matches[0]
        Write-Host ""
        Write-Host "Public watch page for teachers on any network:" -ForegroundColor Green
        Write-Host "  $base/watch/index.html?stream=trial-1"
        Write-Host "Direct HLS URL: $base/live/trial-1.m3u8"
        Write-Host "Keep this window open while streaming; the URL is random on every restart."
        Write-Host ""
    }
}
