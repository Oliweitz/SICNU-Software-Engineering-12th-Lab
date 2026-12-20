# Stop the fallback docker tunnel (cloudflared) if present, and remind how to stop tunnelmole.
docker rm -f ai-trial-tunnel 2>$null | Out-Null
Write-Host "Stopped docker tunnel container (if any)."
Write-Host "If tunnelmole is running in a terminal window (scripts/start-live-tunnel.ps1), press Ctrl+C there to stop it."
