'use strict';
// 自动更新的纯逻辑（不依赖 electron，便于单测）：版本比较、按平台挑安装包、解析校验和、检测节奏。

const DAY_MS = 24 * 3600 * 1000;

/** 'v1.2.3' / '1.2.3-ci.4' → [1,2,3]；无法解析返回 null。预发布后缀忽略（feed 用 releases/latest，本来就不含预发布）。 */
function parseVersion(v) {
  const m = /^v?(\d+)\.(\d+)\.(\d+)/.exec(String(v || '').trim());
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
}

/** a > b 返回 1，< 返回 -1，相等 0；任一不可解析返回 0（不提示更新）。 */
function compareVersions(a, b) {
  const x = parseVersion(a), y = parseVersion(b);
  if (!x || !y) return 0;
  for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] > y[i] ? 1 : -1;
  return 0;
}

/** 平台/架构/包类型 → 安装包文件名（命名约定见 docs/CI-CD.md）。Linux 支持 AppImage（可自动替换）与 deb（交给系统安装器）。 */
function installerFileName(version, platform, arch, flavor) {
  const os = platform === 'darwin' ? 'mac' : platform === 'win32' ? 'win' : platform === 'linux' ? 'linux' : null;
  if (!os) return null;
  const a = arch === 'arm64' ? 'arm64' : 'x64';
  let ext;
  if (os === 'mac') ext = 'dmg';
  else if (os === 'win') ext = 'exe';
  else ext = flavor === 'deb' ? 'deb' : 'AppImage';
  return `CallFans-Lite-${version}-${os}-${a}.${ext}`;
}

/** 按平台/架构/包类型挑安装包与校验和文件。Linux 默认挑 AppImage；flavor='deb' 时挑 deb。 */
function pickAssets(assets, platform, arch, flavor) {
  const os = platform === 'darwin' ? 'mac' : platform === 'win32' ? 'win' : platform === 'linux' ? 'linux' : null;
  if (!os) return null;
  const a = arch === 'arm64' ? 'arm64' : 'x64';
  const ext = os === 'mac' ? 'dmg' : os === 'win' ? 'exe' : (flavor === 'deb' ? 'deb' : 'AppImage');
  const suffix = `-${os}-${a}.${ext}`;
  const installer = (assets || []).find((x) => String(x.name || '').endsWith(suffix));
  const sums = (assets || []).find((x) => x.name === 'SHA256SUMS.txt');
  return installer ? { installer, sums: sums || null } : null;
}

/** sha256sum 格式：<64 位十六进制> [ *]<文件名> */
function parseSums(text) {
  const out = new Map();
  for (const line of String(text || '').split(/\r?\n/)) {
    const m = /^([0-9a-fA-F]{64})\s+\*?(.+?)\s*$/.exec(line);
    if (m) out.set(m[2], m[1].toLowerCase());
  }
  return out;
}

/** 只信任 https（测试/本机调试允许 http://127.0.0.1） */
function isTrustedUrl(u) {
  try {
    const x = new URL(u);
    return x.protocol === 'https:' || (x.protocol === 'http:' && (x.hostname === '127.0.0.1' || x.hostname === 'localhost'));
  } catch { return false; }
}

/** 每天自动检测一次：距上次检测满 24 小时才再检测（时钟回拨时也会检测）。 */
function shouldAutoCheck(lastCheck, now) {
  if (!lastCheck) return true;
  const d = now - lastCheck;
  return d >= DAY_MS || d < 0;
}

/** 空闲判定：连续两次轮询都空闲才算（避开任务刚结束又马上开始的间隙）。 */
function createIdleGate(required = 2) {
  let n = 0;
  return {
    feed(idle) { n = idle ? n + 1 : 0; return n >= required; },
    reset() { n = 0; },
  };
}

module.exports = { DAY_MS, compareVersions, createIdleGate, installerFileName, isTrustedUrl, parseSums, parseVersion, pickAssets, shouldAutoCheck };
