# MySQL binlog recovery helper (ROW + FULL row image required).
# Modes:
#   Analyze : mysqlbinlog --base64-output=DECODE-ROWS -v (human-readable before/after images)
#             Optional -Table / -Id filter extracts matching row-event blocks.
#   Replay  : mysqlbinlog --skip-gtids --database=<db> [--start-datetime --stop-datetime]
#             Dry-run by default; add -Apply to pipe into mysql (needs DB_PASSWORD env var).
# Usage:
#   powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 -Mode Analyze -Table question_bank -Id 6
#   powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 -Mode Replay -StartTime "2026-12-21 19:00:00" -StopTime "2026-12-21 19:05:00"
#   powershell -ExecutionPolicy Bypass -File scripts/binlog-recover.ps1 -Mode Replay -StartTime ... -StopTime ... -Apply
param(
    [ValidateSet("Analyze", "Replay")]
    [string]$Mode = "Analyze",
    [string[]]$Binlog = @(),
    [string]$StartTime = "",
    [string]$StopTime = "",
    [string]$Database = "ai_trial_platform",
    [string]$Table = "",
    [string]$Id = "",
    [string]$OutDir = "",
    [string]$MyIni = "C:\ProgramData\MySQL\MySQL Server 8.0\my.ini",
    [string]$MySqlBinDir = "C:\Program Files\MySQL\MySQL Server 8.0\bin",
    [switch]$Apply
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $root "reports" }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$mysqlbinlog = Join-Path $MySqlBinDir "mysqlbinlog.exe"
$mysql = Join-Path $MySqlBinDir "mysql.exe"
if (-not (Test-Path $mysqlbinlog)) { throw "mysqlbinlog.exe not found: $mysqlbinlog" }
if (-not (Test-Path $mysql)) { throw "mysql.exe not found: $mysql" }

function Get-MySqlDataDir {
    if (Test-Path $MyIni) {
        foreach ($line in [System.IO.File]::ReadAllLines($MyIni)) {
            if ($line -match '^\s*datadir\s*=\s*(.+?)\s*$') {
                return ($Matches[1] -replace '/', '\')
            }
        }
    }
    return "C:\ProgramData\MySQL\MySQL Server 8.0\Data"
}

function Get-BinLogFiles {
    if ($Binlog -and $Binlog.Count -gt 0) {
        return @($Binlog | ForEach-Object { if (Test-Path $_) { $_ } else { Join-Path (Get-MySqlDataDir) $_ } })
    }
    $dataDir = Get-MySqlDataDir
    $index = Get-ChildItem -Path $dataDir -Filter "*-bin.index" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $index) {
        throw "binlog index not found under $dataDir; check log_bin=ON or pass -Binlog explicitly"
    }
    $files = [System.IO.File]::ReadAllLines($index.FullName) | Where-Object { $_.Trim() } | ForEach-Object {
        if ([System.IO.Path]::IsPathRooted($_)) { $_.Trim() } else { Join-Path $dataDir $_.Trim() }
    }
    if (-not $files) { throw "no binlog files listed in $($index.FullName)" }
    return @($files)
}

function Quote-Arg([string]$value) {
    if ($value -match '[\s"]') {
        return '"' + ($value -replace '"', '\"') + '"'
    }
    return $value
}

function Join-Args([System.Collections.Generic.List[string]]$items) {
    return (($items | ForEach-Object { Quote-Arg $_ }) -join ' ')
}

function Add-TimeArgs([System.Collections.Generic.List[string]]$items) {
    if ($StartTime) { $items.Add("--start-datetime=$StartTime") }
    if ($StopTime) { $items.Add("--stop-datetime=$StopTime") }
}

$binlogs = @(Get-BinLogFiles)
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$utf8 = New-Object System.Text.UTF8Encoding($false)

if ($Mode -eq "Analyze") {
    $raw = Join-Path $OutDir "binlog-analyze-$stamp.raw.sql"
    $out = Join-Path $OutDir "binlog-analyze-$stamp.sql"
    foreach ($file in $binlogs) {
        $argList = New-Object System.Collections.Generic.List[string]
        $argList.Add("--base64-output=DECODE-ROWS")
        $argList.Add("-v")
        $argList.Add("--database=$Database")
        Add-TimeArgs $argList
        $argList.Add($file)
        Write-Host "Analyzing $file ..."
        # Use cmd redirection so UTF-8 bytes from mysqlbinlog are not re-encoded by PowerShell 5.1 pipeline
        $line = "`"$mysqlbinlog`" $(Join-Args $argList) >> `"$raw`""
        & cmd.exe /c $line
        if ($LASTEXITCODE -ne 0) { throw "mysqlbinlog failed for $file (exit=$LASTEXITCODE)" }
    }
    $allLines = [System.IO.File]::ReadAllLines($raw, [System.Text.Encoding]::UTF8)

    if ($Table) {
        $blocks = New-Object System.Collections.Generic.List[string]
        $current = New-Object System.Collections.Generic.List[string]
        $inBlock = $false
        $matchedCount = 0
        $idPattern = if ($Id) { "(?m)^###\s+@1=.*$([regex]::Escape($Id))\b" } else { $null }
        foreach ($contentLine in $allLines) {
            $text = [string]$contentLine
            if ($text -match '^### (INSERT INTO|UPDATE|DELETE FROM) `([^`]+)`\.`([^`]+)`') {
                if ($inBlock) {
                    $blockText = ($current -join "`n")
                    if (-not $idPattern -or $blockText -match $idPattern) {
                        $blocks.Add($blockText)
                        $blocks.Add("")
                        $matchedCount++
                    }
                }
                $current = New-Object System.Collections.Generic.List[string]
                $inBlock = ($Matches[2] -eq $Database -and $Matches[3] -eq $Table)
                if ($inBlock) { $current.Add($text) }
                continue
            }
            if ($inBlock) {
                if ($text -match '^###') {
                    $current.Add($text)
                } else {
                    $blockText = ($current -join "`n")
                    if (-not $idPattern -or $blockText -match $idPattern) {
                        $blocks.Add($blockText)
                        $blocks.Add("")
                        $matchedCount++
                    }
                    $inBlock = $false
                    $current = New-Object System.Collections.Generic.List[string]
                }
            }
        }
        if ($inBlock) {
            $blockText = ($current -join "`n")
            if (-not $idPattern -or $blockText -match $idPattern) {
                $blocks.Add($blockText)
                $matchedCount++
            }
        }
        $summary = @("# table=$Database.$Table id=$Id matched_blocks=$matchedCount generated=$stamp")
        [System.IO.File]::WriteAllLines($out, [string[]]($summary + $blocks), $utf8)
        Write-Host "Matched $matchedCount row-event block(s)."
    } else {
        [System.IO.File]::WriteAllLines($out, $allLines, $utf8)
    }
    Write-Host "Output: $out"
    Write-Host "Next: use before-image (### WHERE) to build compensating SQL; see docs/binlog数据恢复手册.md"
    exit 0
}

# Replay mode
$argList = New-Object System.Collections.Generic.List[string]
$argList.Add("--skip-gtids")
$argList.Add("--database=$Database")
Add-TimeArgs $argList
foreach ($file in $binlogs) { $argList.Add($file) }
$preview = "mysqlbinlog " + ($argList -join " ")
if (-not $Apply) {
    Write-Host "DRY-RUN (add -Apply to execute):"
    Write-Host "  $preview > reports/binlog-replay-$stamp.sql"
    Write-Host "  mysql --default-character-set=utf8mb4 -u root $Database < reports/binlog-replay-$stamp.sql"
    exit 0
}
if (-not $env:DB_PASSWORD) {
    throw "DB_PASSWORD environment variable is required for -Apply (do not hardcode passwords in scripts)"
}
$env:MYSQL_PWD = $env:DB_PASSWORD
$replayFile = Join-Path $OutDir "binlog-replay-$stamp.sql"
& cmd.exe /c "`"$mysqlbinlog`" $(Join-Args $argList) > `"$replayFile`""
if ($LASTEXITCODE -ne 0) { throw "mysqlbinlog export failed (exit=$LASTEXITCODE)" }
& cmd.exe /c "`"$mysql`" --default-character-set=utf8mb4 --protocol=TCP -h 127.0.0.1 -u root $Database < `"$replayFile`""
if ($LASTEXITCODE -ne 0) { throw "binlog replay failed (exit=$LASTEXITCODE)" }
Write-Host "Replay applied to $Database from $($binlogs -join ', ')"
Write-Host "Replay SQL saved at $replayFile (contains sensitive data; remove after verification)"
Write-Host "Verify row counts / target records immediately."
