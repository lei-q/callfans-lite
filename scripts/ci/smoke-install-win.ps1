# Windows 安装包冒烟测试：静默安装到无空格临时目录，检查关键文件布局并运行内置 java -version。
# 用法：pwsh scripts/ci/smoke-install-win.ps1 -Version 1.2.3 -Arch x64
# 只检查预期安装目录（不做全盘递归搜索）；Defender/事件日志等排查信息只在失败时采集。
param(
  [Parameter(Mandatory=$true)][string]$Version,
  [Parameter(Mandatory=$true)][ValidateSet("x64","arm64")][string]$Arch
)
$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$installer = Join-Path $Root "dist\CallFans-Lite-$Version-win-$Arch.exe"
if (-not (Test-Path -LiteralPath $installer)) { throw "找不到安装程序：$installer" }
$sizeMB = [math]::Round((Get-Item -LiteralPath $installer).Length / 1MB, 1)
Write-Host "安装包：$installer ($sizeMB MB)"
if ($sizeMB -lt 50) { throw "安装包大小异常（$sizeMB MB）" }

$defaultDir = Join-Path $env:LOCALAPPDATA "Programs\CallFans Lite"
$fallbackDir = Join-Path $env:LOCALAPPDATA "Programs\CallFans"

$installerProcess = $null
try {
  # 不带 /D：按安装器默认目录安装到 LOCALAPPDATA\Programs（系统盘 C:，路径含空格由 NSIS 自己处理），
  # 避免 /D= 传参在静默安装下解析异常导致安装器崩溃
  Write-Host "静默安装到默认目录（120 秒超时）"
  $installerProcess = Start-Process -FilePath $installer -ArgumentList '/S' -PassThru
  if (-not $installerProcess.WaitForExit(120000)) {
    try { $installerProcess.Kill() } catch {}
    throw "安装程序 120 秒内未退出"
  }
  $exitCode = $installerProcess.ExitCode
  Write-Host ("安装程序退出码：{0} (0x{1:X8})" -f $exitCode, $exitCode)
  if ($exitCode -ne 0) { throw "安装程序退出码 $exitCode" }

  # 只检查两个已知候选目录（不递归全盘）
  $appExe = Join-Path $defaultDir "CallFans Lite.exe"
  $deadline = (Get-Date).AddSeconds(90)
  while (-not (Test-Path -LiteralPath $appExe) -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 1 }
  if (-not (Test-Path -LiteralPath $appExe)) {
    $candidate = Join-Path $fallbackDir "CallFans Lite.exe"
    if (Test-Path -LiteralPath $candidate) { $appExe = $candidate }
  }
  if (-not (Test-Path -LiteralPath $appExe)) { throw "安装后未找到 CallFans Lite.exe（已检查 $defaultDir 与 $fallbackDir）" }
  $appDir = Split-Path -Parent $appExe
  Write-Host "安装目录：$appDir"

  $required = @(
    "CallFans Lite.exe",
    "resources\app.asar",
    "resources\backend\runtime\bin\java.exe",
    "resources\backend\callfans-lite.jar",
    "resources\backend\redis-server.exe"
  )
  foreach ($rel in $required) {
    $f = Join-Path $appDir $rel
    if (-not (Test-Path -LiteralPath $f)) { throw "安装目录缺少 $rel" }
  }
  $jarMB = [math]::Round((Get-Item -LiteralPath (Join-Path $appDir "resources\backend\callfans-lite.jar")).Length / 1MB, 1)
  Write-Host "callfans-lite.jar：$jarMB MB"
  if ($jarMB -lt 50) { throw "内置 jar 大小异常：$jarMB MB" }

  $java = Join-Path $appDir "resources\backend\runtime\bin\java.exe"
  & $java -version 2>&1 | ForEach-Object { Write-Host $_ }
  if ($LASTEXITCODE -ne 0) { throw "内置 java 无法运行（退出码 $LASTEXITCODE）" }
  Write-Host "冒烟测试通过：文件布局与内置 java 正常"
} catch {
  $failure = $_
  Write-Host "冒烟测试失败：$($_.Exception.Message)"
  Write-Host "---- 安装目录顶层"
  foreach ($dir in @($defaultDir, $fallbackDir)) {
    if (Test-Path -LiteralPath $dir) {
      Write-Host "[$dir]"
      Get-ChildItem -LiteralPath $dir -Force | Select-Object Name, Length | Format-Table -AutoSize | Out-String | Write-Host
    }
  }
  if ($env:LOCALAPPDATA -and (Test-Path -LiteralPath (Join-Path $env:LOCALAPPDATA "Programs"))) {
    Write-Host "---- LOCALAPPDATA\Programs 下相关目录"
    Get-ChildItem -LiteralPath (Join-Path $env:LOCALAPPDATA "Programs") -Force -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -like 'CallFans*' } |
      Select-Object Name, FullName | Format-Table -AutoSize | Out-String | Write-Host
  }
  Write-Host "---- 安装相关进程"
  try {
    Get-Process -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -match 'CallFans|Setup|nsis|7z' } |
      Select-Object Name, Id | Format-Table -AutoSize | Out-String | Write-Host
  } catch { Write-Host "无法读取进程：$($_.Exception.Message)" }
  Write-Host "---- Defender 威胁记录"
  try { Get-MpThreatDetection -ErrorAction Stop | Select-Object -First 10 | Format-List ThreatID, Resources, ActionSuccess | Out-String | Write-Host }
  catch { Write-Host "无法读取：$($_.Exception.Message)" }
  Write-Host "---- 近期应用崩溃事件"
  try { Get-WinEvent -FilterHashtable @{LogName='Application'; Id=1000,1001} -MaxEvents 5 -ErrorAction Stop | Format-List TimeCreated, Message | Out-String | Write-Host }
  catch { Write-Host "无记录或无法读取：$($_.Exception.Message)" }
  throw $failure
} finally {
  if ($installerProcess -and -not $installerProcess.HasExited) {
    try { $installerProcess.Kill() } catch {}
  }
  # 静默安装若顺带启动了应用，结束时清掉，避免占住 runner 或安装目录
  try {
    Get-Process -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -like 'CallFans Lite*' } |
      ForEach-Object { try { $_.Kill() } catch {} }
  } catch {}
}
