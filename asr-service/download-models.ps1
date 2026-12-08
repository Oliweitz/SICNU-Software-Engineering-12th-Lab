# Download the SenseVoice int8 model + tokens + Silero VAD from HF-Mirror (fallback: huggingface.co).
# Files are SHA-256 verified; re-running skips files that already match.
$ErrorActionPreference = "Stop"
$modelDir = Join-Path $PSScriptRoot "models"
New-Item -ItemType Directory -Force -Path $modelDir | Out-Null

$senseVoice = "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07"
$files = @(
    @{ Name = "model.int8.onnx"; Url = "$senseVoice/model.int8.onnx"; Sha256 = "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51" },
    @{ Name = "tokens.txt"; Url = "$senseVoice/tokens.txt"; Sha256 = "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc" },
    @{ Name = "silero_vad.onnx"; Url = "https://hf-mirror.com/csukuangfj/vad/resolve/fba88cd2e921609e7675c3aaf51e0b9b295da4bc/silero_vad.onnx"; Sha256 = "a35ebf52fd3ce5f1469b2a36158dba761bc47b973ea3382b3186ca15b1f5af28" }
)

foreach ($file in $files) {
    $target = Join-Path $modelDir $file.Name
    if (Test-Path $target) {
        $existing = (Get-FileHash $target -Algorithm SHA256).Hash.ToLower()
        if ($existing -eq $file.Sha256) {
            Write-Host "[skip] $($file.Name) already verified"
            continue
        }
    }
    Write-Host "[download] $($file.Name)"
    & curl.exe -L --fail --retry 3 --connect-timeout 15 --output $target $file.Url
    if ($LASTEXITCODE -ne 0) {
        if (Test-Path $target) { Remove-Item $target -Force }
        throw "download failed: $($file.Name)"
    }
    $actual = (Get-FileHash $target -Algorithm SHA256).Hash.ToLower()
    if ($actual -ne $file.Sha256) {
        Remove-Item $target -Force
        throw "sha256 mismatch for $($file.Name): expected $($file.Sha256), got $actual"
    }
    Write-Host "[ok] $($file.Name)"
}
Write-Host "Models ready: $modelDir"
