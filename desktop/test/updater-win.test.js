'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { buildWindowsUpdateCommand, buildWindowsUpdateScript, powershellExe } = require('../updater-win');

test('Windows 更新脚本通过 EncodedCommand 和参数化静默安装', () => {
  const cmd = buildWindowsUpdateCommand({
    installerPath: 'C:\\Users\\Administrator\\.callfans\\updates\\CallFans-Lite-1.0.109-win-x64.exe',
    oldPid: 12345,
    logPath: 'C:\\Users\\Administrator\\.callfans\\logs\\update-install.log',
    appExe: 'C:\\Users\\Administrator\\AppData\\Local\\Programs\\callfans-lite-desktop\\CallFans Lite.exe',
    readyPath: 'C:\\Users\\Administrator\\AppData\\Local\\Temp\\callfans-update-12345.ready',
    env: { SystemRoot: 'C:\\Windows' },
  });
  assert.equal(cmd.command, 'C:\\Windows\\System32\\WindowsPowerShell\\v1.0\\powershell.exe');
  const i = cmd.args.indexOf('-EncodedCommand');
  assert.ok(i >= 0);
  const script = Buffer.from(cmd.args[i + 1], 'base64').toString('utf16le');
  assert.match(script, /CALLFANS_UPDATE_OLD_PID/);
  assert.match(script, /CALLFANS_UPDATE_PKG/);
  assert.match(script, /CALLFANS_UPDATE_APP_EXE/);
  assert.match(script, /CALLFANS_UPDATE_READY/);
  assert.match(script, /Set-Content -LiteralPath \$ReadyPath/);
  assert.match(script, /Start-Process -FilePath \$Pkg -ArgumentList "\/S --updated --force-run" -PassThru/);
  assert.match(script, /WaitForExit\(180000\)/);
  assert.doesNotMatch(script, /-PassThru -Wait/);
  assert.match(script, /opening interactive installer/);
  assert.match(script, /start app failed/);
  // PowerShell 5.1 在中文 Windows 下对脚本编码敏感，脚本保持纯 ASCII
  assert.equal(/[^\x00-\x7F]/.test(script), false);
  assert.equal(cmd.env.CALLFANS_UPDATE_OLD_PID, '12345');
  assert.match(cmd.env.CALLFANS_UPDATE_PKG, /win-x64\.exe$/);
  assert.equal(cmd.env.CALLFANS_UPDATE_READY, 'C:\\Users\\Administrator\\AppData\\Local\\Temp\\callfans-update-12345.ready');
  assert.equal(powershellExe({ windir: 'D:\\Win' }), 'D:\\Win\\System32\\WindowsPowerShell\\v1.0\\powershell.exe');
  assert.ok(buildWindowsUpdateScript().includes('--updated'));
});
