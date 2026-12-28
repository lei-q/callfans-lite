'use strict';
// Windows 自动更新辅助脚本生成（纯逻辑，便于单测）。
// 通过 PowerShell -EncodedCommand 执行 UTF-16LE 脚本，避免中文 Windows 上 .ps1 文件
// 默认按 ANSI 解码导致的乱码/解析失败；参数通过环境变量传递，避免路径含空格时的引用问题。

function powershellExe(env = process.env) {
  const root = String(env.SystemRoot || env.windir || 'C:\\Windows').replace(/[\\/]+$/, '');
  return `${root}\\System32\\WindowsPowerShell\\v1.0\\powershell.exe`;
}

function buildWindowsUpdateScript() {
  return [
    '$ErrorActionPreference = "Continue"',
    '$OldPid = 0',
    'try { $OldPid = [int]$env:CALLFANS_UPDATE_OLD_PID } catch {}',
    '$Pkg = [string]$env:CALLFANS_UPDATE_PKG',
    '$LogPath = [string]$env:CALLFANS_UPDATE_LOG',
    '$AppExe = [string]$env:CALLFANS_UPDATE_APP_EXE',
    '$ReadyPath = [string]$env:CALLFANS_UPDATE_READY',
    'function Write-Log([string]$m) {',
    '  try { Add-Content -LiteralPath $LogPath -Value ("{0} [win] {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $m) -Encoding UTF8 } catch {}',
    '}',
    '# tell the Electron main process that this script really started; it waits for this marker before quitting',
    'if ($ReadyPath) { try { Set-Content -LiteralPath $ReadyPath -Value "ready" -Encoding ASCII } catch {} }',
    'Write-Log "script start: oldPid=$OldPid pkg=$Pkg appExe=$AppExe ps=$($PSVersionTable.PSVersion) is64=$([Environment]::Is64BitProcess)"',
    'if (-not $Pkg -or -not (Test-Path -LiteralPath $Pkg)) { Write-Log "installer not found: $Pkg"; exit 2 }',
    'try { Write-Log "installer size=$((Get-Item -LiteralPath $Pkg).Length)" } catch {}',
    '# wait for the old main process to exit so the installer can replace files',
    '$deadline = (Get-Date).AddSeconds(180)',
    'while ($OldPid -gt 0 -and (Get-Process -Id $OldPid -ErrorAction SilentlyContinue) -and ((Get-Date) -lt $deadline)) { Start-Sleep -Milliseconds 500 }',
    'if ($OldPid -gt 0 -and (Get-Process -Id $OldPid -ErrorAction SilentlyContinue)) {',
    '  Write-Log "old process still alive after 180s, killing process tree"',
    '  try { & taskkill.exe /PID $OldPid /T /F | Out-Null } catch {}',
    '}',
    'Start-Sleep -Seconds 2',
    '$appName = [System.IO.Path]::GetFileNameWithoutExtension($AppExe)',
    '$beforeVer = ""',
    '$beforeWrite = [datetime]::MinValue',
    'if (Test-Path -LiteralPath $AppExe) {',
    '  try { $beforeVer = (Get-Item -LiteralPath $AppExe).VersionInfo.FileVersion } catch {}',
    '  try { $beforeWrite = (Get-Item -LiteralPath $AppExe).LastWriteTimeUtc } catch {}',
    '}',
    'Write-Log "before install: version=$beforeVer mtime=$beforeWrite"',
    'Write-Log "run installer: /S --updated --force-run"',
    '$code = -1',
    'try {',
    '  # do not use -Wait: PowerShell -Wait can wait for the newly launched app process tree as well',
    '  $p = Start-Process -FilePath $Pkg -ArgumentList "/S --updated --force-run" -PassThru',
    '  if ($p) {',
    '    if ($p.WaitForExit(180000)) {',
    '      $code = $p.ExitCode',
    '      Write-Log "installer exit code=$code"',
    '    } else {',
    '      Write-Log "installer still running after 180s"',
    '    }',
    '  } else {',
    '    Write-Log "Start-Process returned no process"',
    '  }',
    '} catch {',
    '  Write-Log "failed to start installer: $($_.Exception.Message)"',
    '}',
    '# wait for install completion or --force-run auto-start (slow disk / elevated child may take a while)',
    '$wait = (Get-Date).AddSeconds(30)',
    '$changed = $false',
    '$afterVer = $beforeVer',
    'while ((Get-Date) -lt $wait) {',
    '  if (Test-Path -LiteralPath $AppExe) {',
    '    try {',
    '      $item = Get-Item -LiteralPath $AppExe',
    '      $afterVer = $item.VersionInfo.FileVersion',
    '      if ($item.LastWriteTimeUtc -ne $beforeWrite -or $afterVer -ne $beforeVer) { $changed = $true; break }',
    '    } catch {}',
    '  }',
    '  if ($appName -and (Get-Process -Name $appName -ErrorAction SilentlyContinue)) { $changed = $true; break }',
    '  Start-Sleep -Milliseconds 500',
    '}',
    'Write-Log "after install: version=$afterVer changed=$changed"',
    '$running = @()',
    'if ($appName) { $running = @(Get-Process -Name $appName -ErrorAction SilentlyContinue) }',
    'if ($code -ne 0 -or (-not $changed -and $running.Count -eq 0)) {',
    '  Write-Log "silent update did not complete as expected; opening interactive installer"',
    '  try { Start-Process -FilePath $Pkg | Out-Null } catch { Write-Log "open interactive installer failed: $($_.Exception.Message)" }',
    '  exit 1',
    '}',
    'if ($running.Count -eq 0 -and (Test-Path -LiteralPath $AppExe)) {',
    '  Write-Log "app not running after update, starting $AppExe"',
    '  try { Start-Process -FilePath $AppExe | Out-Null } catch { Write-Log "start app failed: $($_.Exception.Message)" }',
    '}',
    'Write-Log "script done"',
  ].join('\r\n');
}

function buildWindowsUpdateCommand({ installerPath, oldPid, logPath, appExe, readyPath, env = process.env }) {
  const script = buildWindowsUpdateScript();
  const encoded = Buffer.from(script, 'utf16le').toString('base64');
  return {
    command: powershellExe(env),
    args: [
      '-NoLogo', '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass',
      '-WindowStyle', 'Hidden', '-EncodedCommand', encoded,
    ],
    env: {
      ...env,
      CALLFANS_UPDATE_OLD_PID: String(oldPid),
      CALLFANS_UPDATE_PKG: String(installerPath),
      CALLFANS_UPDATE_LOG: String(logPath),
      CALLFANS_UPDATE_APP_EXE: String(appExe),
      CALLFANS_UPDATE_READY: String(readyPath || ''),
    },
  };
}

module.exports = { buildWindowsUpdateCommand, buildWindowsUpdateScript, powershellExe };
