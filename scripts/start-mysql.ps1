# 一键启动项目 MySQL 8（MYSQL80）：停止占用 3306 的禅道 MariaDB（mysqlzt）、
# 持久化 bind-address=127.0.0.1 到 my.ini、启动服务并复验监听地址。
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File scripts/start-mysql.ps1
#   powershell -ExecutionPolicy Bypass -File scripts/start-mysql.ps1 -VerifyOnly   # 仅检查，不改配置
#
# 背景（安全报告 3.4 / DEF-R3-02）：my.ini 里的 bind-address 曾在环境重置后丢失，
# MySQL 回到监听 0.0.0.0:3306。本脚本将加固项写入脚本化流程，且每次启动都会复验。
# Windows 下修改 my.ini 与启停服务需要管理员权限，脚本会自动请求 UAC 提权。
param(
    [string]$MyIni = "C:\ProgramData\MySQL\MySQL Server 8.0\my.ini",
    [string]$ServiceName = "MYSQL80",
    [string]$ConflictService = "mysqlzt",
    [switch]$VerifyOnly
)

$ErrorActionPreference = "Stop"

$bindAddress = "127.0.0.1"

function Test-IsAdmin {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    return ([Security.Principal.WindowsPrincipal]$identity).IsInRole(
        [Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Get-BindConfigState {
    if (-not (Test-Path $MyIni)) {
        return [pscustomobject]@{ Exists = $false; Mysqld = $false; BindOk = $false; MysqlxOk = $false }
    }
    $lines = [System.IO.File]::ReadAllLines($MyIni)
    $inMysqld = $false
    $hasMysqld = $false
    $bindOk = $false
    $mysqlxOk = $false
    foreach ($line in $lines) {
        $trim = $line.Trim()
        if ($trim -match '^\[(.+)\]$') {
            $inMysqld = ($Matches[1] -ieq "mysqld")
            if ($inMysqld) { $hasMysqld = $true }
            continue
        }
        if (-not $inMysqld) { continue }
        if ($trim -match '^bind-address\s*=\s*(\S+)') {
            $bindOk = ($Matches[1] -ieq $bindAddress)
        } elseif ($trim -match '^mysqlx-bind-address\s*=\s*(\S+)') {
            $mysqlxOk = ($Matches[1] -ieq $bindAddress)
        }
    }
    return [pscustomobject]@{
        Exists = $true; Mysqld = $hasMysqld; BindOk = $bindOk; MysqlxOk = $mysqlxOk
    }
}

function Update-MyIni {
    $state = Get-BindConfigState
    if ($state.Exists -and $state.Mysqld -and $state.BindOk -and $state.MysqlxOk) {
        Write-Host "[my.ini] bind-address / mysqlx-bind-address 已是 $bindAddress，无需修改"
        return $false
    }
    if (-not $state.Exists) {
        throw "未找到 my.ini：$MyIni（可通过 -MyIni 指定安装路径）"
    }
    $backup = "$MyIni.bak-" + (Get-Date -Format "yyyyMMdd-HHmmss")
    Copy-Item -Path $MyIni -Destination $backup -Force
    Write-Host "[my.ini] 已备份到 $backup"

    $lines = [System.Collections.Generic.List[string]]::new()
    $lines.AddRange([string[]][System.IO.File]::ReadAllLines($MyIni))
    $inMysqld = $false
    $hasMysqld = $false
    $mysqldHeaderIndex = -1
    $bindIndex = -1
    $mysqlxIndex = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $trim = $lines[$i].Trim()
        if ($trim -match '^\[(.+)\]$') {
            $inMysqld = ($Matches[1] -ieq "mysqld")
            if ($inMysqld) {
                $hasMysqld = $true
                $mysqldHeaderIndex = $i
            }
            continue
        }
        if (-not $inMysqld) { continue }
        if ($trim -match '^bind-address\s*=') { $bindIndex = $i }
        elseif ($trim -match '^mysqlx-bind-address\s*=') { $mysqlxIndex = $i }
    }
    if (-not $hasMysqld) {
        $lines.Add("[mysqld]")
        $lines.Add("bind-address=$bindAddress")
        $lines.Add("mysqlx-bind-address=$bindAddress")
    } else {
        if ($bindIndex -ge 0) {
            $lines[$bindIndex] = "bind-address=$bindAddress"
        } else {
            $insertAt = $mysqldHeaderIndex + 1
            $lines.Insert($insertAt, "bind-address=$bindAddress")
            if ($mysqlxIndex -ge $insertAt) { $mysqlxIndex++ }
        }
        if ($mysqlxIndex -ge 0) {
            $lines[$mysqlxIndex] = "mysqlx-bind-address=$bindAddress"
        } else {
            $lines.Insert($mysqldHeaderIndex + 1, "mysqlx-bind-address=$bindAddress")
        }
    }
    [System.IO.File]::WriteAllLines($MyIni, $lines)
    Write-Host "[my.ini] 已写入 bind-address=$bindAddress 与 mysqlx-bind-address=$bindAddress"
    return $true
}

function Get-ListenAddresses([int]$port) {
    try {
        return @(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction Stop |
            Select-Object -ExpandProperty LocalAddress -Unique)
    } catch {
        return @()
    }
}

function Test-MysqlReadyState {
    $problems = New-Object System.Collections.Generic.List[string]
    $svc = Get-Service -Name $ServiceName -ErrorAction SilentlyContinue
    if (-not $svc) {
        $problems.Add("服务 $ServiceName 不存在")
    } elseif ($svc.Status -ne "Running") {
        $problems.Add("服务 $ServiceName 未运行（状态：$($svc.Status)）")
    }
    $conflict = Get-Service -Name $ConflictService -ErrorAction SilentlyContinue
    if ($conflict -and $conflict.Status -eq "Running") {
        $problems.Add("冲突服务 $ConflictService（禅道 MariaDB）仍在运行，会抢占 3306")
    }
    $state = Get-BindConfigState
    if (-not $state.Exists) { $problems.Add("my.ini 不存在：$MyIni") }
    else {
        if (-not $state.BindOk) { $problems.Add("my.ini 的 [mysqld] 段缺少或未设为 bind-address=$bindAddress") }
        if (-not $state.MysqlxOk) { $problems.Add("my.ini 的 [mysqld] 段缺少或未设为 mysqlx-bind-address=$bindAddress") }
    }
    $addresses = @(Get-ListenAddresses 3306)
    if ($addresses.Count -eq 0) {
        $problems.Add("3306 端口没有监听")
    } else {
        $exposed = @($addresses | Where-Object { $_ -notin @("127.0.0.1", "::1") })
        if ($exposed.Count -gt 0) {
            $problems.Add("3306 监听在非回环地址：$($exposed -join ', ')")
        }
    }
    return $problems
}

if ($VerifyOnly) {
    $problems = Test-MysqlReadyState
    if ($problems.Count -gt 0) {
        Write-Host "MySQL 加固检查未通过：" -ForegroundColor Red
        $problems | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
        exit 1
    }
    Write-Host "MySQL 加固检查通过：$ServiceName 运行中，3306 仅监听回环地址（$(@(Get-ListenAddresses 3306) -join ', ')）"
    Write-Host "my.ini：$MyIni（bind-address=$bindAddress, mysqlx-bind-address=$bindAddress）"
    exit 0
}

if (-not (Test-IsAdmin)) {
    Write-Host "需要管理员权限修改 my.ini 与启停服务，正在请求 UAC 提权..."
    $elevatedArgs = @(
        "-NoProfile",
        "-ExecutionPolicy",
        "Bypass",
        "-File",
        "`"$PSCommandPath`"",
        "-MyIni",
        "`"$MyIni`"",
        "-ServiceName",
        $ServiceName,
        "-ConflictService",
        $ConflictService
    )
    $proc = Start-Process -FilePath "powershell" -Verb RunAs -Wait -PassThru -ArgumentList $elevatedArgs
    exit $proc.ExitCode
}

$conflictSvc = Get-Service -Name $ConflictService -ErrorAction SilentlyContinue
if ($conflictSvc -and $conflictSvc.Status -eq "Running") {
    Write-Host "停止冲突服务 $ConflictService（禅道 MariaDB，会抢占 3306）..."
    Stop-Service -Name $ConflictService -Force
}

$iniChanged = Update-MyIni

$svc = Get-Service -Name $ServiceName -ErrorAction SilentlyContinue
if (-not $svc) {
    throw "找不到 MySQL 服务 $ServiceName，请确认已安装 MySQL 8 或以 -ServiceName 指定"
}
if ($svc.Status -eq "Running" -and $iniChanged) {
    Write-Host "my.ini 有变更，重启 $ServiceName 使监听地址生效..."
    Restart-Service -Name $ServiceName -Force
} elseif ($svc.Status -ne "Running") {
    Write-Host "启动服务 $ServiceName..."
    Start-Service -Name $ServiceName
}
$deadline = (Get-Date).AddSeconds(30)
while ((Get-Service -Name $ServiceName).Status -ne "Running" -and (Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 500
}

$problems = Test-MysqlReadyState
if ($problems.Count -gt 0) {
    Write-Host "MySQL 启动后检查未通过：" -ForegroundColor Red
    $problems | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
    exit 1
}

Write-Host "MySQL 已就绪：$ServiceName 运行中，3306 仅监听 $(@(Get-ListenAddresses 3306) -join ', ')"
Write-Host "提示：DB_PASSWORD 需在启动后端的环境中设置（用户级环境变量，仅保存在本机）"
