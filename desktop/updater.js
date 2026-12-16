'use strict';
// 自动更新：每天检测一次 GitHub Release（也可手动检测）→ 有新版本提示用户下载 → 下载并校验 SHA256 →
// 等没有任务在执行（空闲）时再询问并安装。不依赖 electron 的部分在 updater-core.js。
// 安装包没有开发者签名，所以不用 electron-updater（macOS 的 Squirrel 要求签名），改为：校验哈希后由小脚本在应用退出后替换并重启。
const fs = require('node:fs');
const http = require('node:http');
const https = require('node:https');
const path = require('node:path');
const core = require('./updater-core');
const dl = require('./updater-download');

const DEFAULT_FEED = 'https://api.github.com/repos/lei-q/callfans-lite/releases/latest';
const IDLE_POLL_MS = 60 * 1000;
const RETRY_AFTER_DECLINE_MS = 60 * 60 * 1000;
const MAX_INSTALLER_BYTES = 1024 * 1024 * 1024;
// GitHub 加速镜像（前缀式：镜像地址 + 原始地址）。可在 ~/.callfans/config/update.json 里用
// {"downloadMirrors": ["https://xxx/"]} 覆盖。安装包最终仍以 GitHub 上的 SHA256SUMS 校验，镜像拿到的内容对不上会被丢弃。
const DEFAULT_MIRRORS = ['https://ghfast.top/', 'https://gh-proxy.com/'];

function get(url, { timeout = 15000, headers = {}, maxRedirects = 5 } = {}) {
  return new Promise((resolve, reject) => {
    if (!core.isTrustedUrl(url)) return reject(new Error('untrusted url'));
    const lib = url.startsWith('https:') ? https : http;
    const req = lib.get(url, { headers: { 'User-Agent': 'CallFans-Lite-Updater', ...headers }, timeout }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        res.resume();
        if (maxRedirects <= 0) return reject(new Error('too many redirects'));
        return resolve(get(new URL(res.headers.location, url).toString(), { timeout, headers, maxRedirects: maxRedirects - 1 }));
      }
      if (res.statusCode !== 200) { res.resume(); return reject(new Error(`HTTP ${res.statusCode}`)); }
      resolve(res);
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}

async function getText(url, opts) {
  const res = await get(url, opts);
  const chunks = [];
  let n = 0;
  for await (const c of res) { n += c.length; if (n > 1024 * 1024) throw new Error('response too large'); chunks.push(c); }
  return Buffer.concat(chunks).toString('utf8');
}

function createUpdater(o) {
  const stateFile = path.join(o.home, 'config', 'update-state.json');
  const updDir = path.join(o.home, 'updates');
  const feedFile = path.join(o.home, 'config', 'update.json');       // 可选：{"feedUrl": "..."} 覆盖更新源
  const log = o.log || (() => {});
  let persisted = { lastCheck: 0, skippedVersion: '' };
  try { persisted = { ...persisted, ...JSON.parse(fs.readFileSync(stateFile, 'utf8')) }; } catch { /* 首次 */ }

  const state = {
    status: 'idle',            // idle | checking | available | downloading | downloaded | installing | error
    current: o.currentVersion, latest: '', notes: '', releaseUrl: '',
    progress: 0, error: '', lastCheck: persisted.lastCheck, waitingForIdle: false, supported: !!core.pickAssets([{ name: `x-${o.platform === 'darwin' ? 'mac' : 'win'}-${o.arch === 'arm64' ? 'arm64' : 'x64'}.${o.platform === 'darwin' ? 'dmg' : 'exe'}` }], o.platform, o.arch),
  };
  let release = null;           // { installer, sums }
  let installerPath = '';
  let idleTimer = null;
  let idleGate = core.createIdleGate(2);
  let timers = [];

  const emit = () => { try { o.notify({ ...state }); } catch { /* ignore */ } };
  const save = () => { try { fs.mkdirSync(path.dirname(stateFile), { recursive: true }); fs.writeFileSync(stateFile, JSON.stringify(persisted)); } catch { /* ignore */ } };
  const set = (patch) => { Object.assign(state, patch); emit(); };

  function feedUrl() {
    try { const u = JSON.parse(fs.readFileSync(feedFile, 'utf8')).feedUrl; if (u && core.isTrustedUrl(u)) return u; } catch { /* 用默认 */ }
    return o.feedUrl || DEFAULT_FEED;
  }

  /** manual=true 时即使之前忽略过这个版本也提示 */
  async function check({ manual = false } = {}) {
    if (['checking', 'downloading', 'installing'].includes(state.status)) return { ...state };
    if (state.status === 'downloaded') return { ...state };
    set({ status: 'checking', error: '' });
    try {
      const rel = JSON.parse(await getText(feedUrl(), { headers: { Accept: 'application/vnd.github+json' } }));
      persisted.lastCheck = Date.now(); state.lastCheck = persisted.lastCheck; save();
      const latest = String(rel.tag_name || '').replace(/^v/, '');
      if (rel.draft || rel.prerelease || core.compareVersions(latest, o.currentVersion) <= 0) {
        release = null;
        return set({ status: 'idle', latest, notes: '', releaseUrl: '' }), { ...state };
      }
      const picked = core.pickAssets(rel.assets, o.platform, o.arch);
      if (!picked || !picked.sums) {
        release = null;
        return set({ status: 'error', latest, error: picked ? '新版本缺少 SHA256SUMS.txt，无法校验，已忽略' : '新版本没有适合当前系统的安装包' }), { ...state };
      }
      release = picked;
      const skipped = !manual && persisted.skippedVersion === latest;
      set({ status: skipped ? 'idle' : 'available', latest, notes: String(rel.body || '').slice(0, 2000), releaseUrl: String(rel.html_url || '') });
    } catch (e) {
      set({ status: manual ? 'error' : 'idle', error: manual ? `检测更新失败：${e.message}` : '' });
    }
    return { ...state };
  }

  /**
   * 下载地址：直连 + 镜像。GitHub Release 走 github.com → objects.githubusercontent.com，
   * 国内经常几 KB/s 甚至卡住不动；镜像地址是「镜像前缀 + 原地址」，可在 update.json 里覆盖。
   */
  function downloadUrls(primary) {
    const urls = [primary];
    let host = '';
    try { host = new URL(primary).host; } catch { return urls; }
    if (!/(^|\.)github\.com$|(^|\.)githubusercontent\.com$/.test(host)) return urls;
    let cfg = {};
    try { cfg = JSON.parse(fs.readFileSync(feedFile, 'utf8')) || {}; } catch { /* 没配置就用默认镜像 */ }
    const prefixes = Array.isArray(cfg.downloadMirrors) && cfg.downloadMirrors.length ? cfg.downloadMirrors : DEFAULT_MIRRORS;
    for (const p of prefixes) {
      if (typeof p !== 'string' || !p.startsWith('https://')) continue;
      const u = p.endsWith('/') ? p + primary : `${p}/${primary}`;
      if (dl.isTrustedUrl(u)) urls.push(u);
    }
    return [...new Set(urls)];
  }

  async function download() {
    if (!release || !['available', 'error'].includes(state.status) || !state.latest) return { ...state };
    fs.mkdirSync(updDir, { recursive: true });
    const name = path.basename(release.installer.name);
    const target = path.join(updDir, name);
    set({ status: 'downloading', progress: 0, error: '' });
    try {
      const sums = core.parseSums(await getText(release.sums.browser_download_url, { timeout: 30000 }));
      const want = sums.get(name);
      if (!want) throw new Error('校验和文件里没有这个安装包');
      let lastEmit = 0;
      await dl.downloadFile({
        urls: downloadUrls(release.installer.browser_download_url),
        dest: target,
        sha256: want,
        timeout: 60000,          // 60 秒没有新数据才算超时（原来 30 秒，慢网下经常误杀）
        attemptsPerUrl: 2,       // 每个地址两次；失败保留 .part，下一次自动续传
        maxBytes: MAX_INSTALLER_BYTES,
        onProgress: (got, total) => {
          if (!total || Date.now() - lastEmit < 500) return;
          lastEmit = Date.now();
          set({ progress: Math.min(99, Math.floor((got * 100) / total)) });
        },
      });
      installerPath = target;
      set({ status: 'downloaded', progress: 100 });
      watchIdle();
    } catch (e) {
      set({ status: 'error', error: `下载失败：${e.message}`, progress: 0 });
    }
    return { ...state };
  }

  /** 已下载后：每分钟问一次后端有没有任务在执行；连续两次空闲才询问用户并安装。 */
  function watchIdle() {
    clearInterval(idleTimer);
    idleGate.reset();
    set({ waitingForIdle: true });
    let asking = false;
    idleTimer = setInterval(async () => {
      if (asking || state.status !== 'downloaded') return;
      if (!idleGate.feed(await isIdle())) return;
      asking = true;
      try {
        if (await o.askInstall(state.latest)) return void (await doInstall());
        // 用户选了「稍后」：1 小时后再问
        clearInterval(idleTimer);
        idleTimer = setTimeout(watchIdle, RETRY_AFTER_DECLINE_MS);
        idleGate.reset();
        set({ waitingForIdle: false });
      } finally { asking = false; }
    }, IDLE_POLL_MS);
    if (idleTimer.unref) idleTimer.unref();
  }

  function isIdle() {
    return new Promise((resolve) => {
      const req = http.get({ host: '127.0.0.1', port: o.getPort(), path: '/lite/update/idle', timeout: 3000 }, (res) => {
        let b = '';
        res.on('data', (c) => { b += c; });
        res.on('end', () => { try { resolve(res.statusCode === 200 && JSON.parse(b).idle === true); } catch { resolve(false); } });
      });
      req.on('timeout', () => req.destroy());
      req.on('error', () => resolve(false));        // 查不到就当不空闲，宁可不装
    });
  }

  /** 用户在界面点「立即安装」：仍然要求当前没有任务（有任务就不装，继续等空闲）。 */
  async function installNow() {
    if (state.status !== 'downloaded') return { ok: false, reason: 'not-downloaded' };
    if (!(await isIdle())) return { ok: false, reason: 'busy' };
    await doInstall();
    return { ok: true };
  }

  async function doInstall() {
    clearInterval(idleTimer);
    set({ status: 'installing', waitingForIdle: false });
    try {
      await o.install(installerPath);
    } catch (e) {
      set({ status: 'error', error: `安装失败：${e.message}` });
    }
  }

  function skip() {
    if (state.latest) { persisted.skippedVersion = state.latest; save(); }
    if (state.status === 'available') set({ status: 'idle' });
    return { ...state };
  }

  function start() {
    const tick = () => { if (core.shouldAutoCheck(persisted.lastCheck, Date.now())) void check(); };
    timers.push(setTimeout(tick, 45 * 1000), setInterval(tick, 60 * 60 * 1000));   // 启动后 45 秒检测一次；之后每小时看一眼是否满一天
    timers.forEach((t) => t.unref && t.unref());
    // 清理旧的已下载安装包（只留当前正在用的）
    try { for (const f of fs.readdirSync(updDir)) if (f.endsWith('.part')) fs.rmSync(path.join(updDir, f), { force: true }); } catch { /* 目录可能不存在 */ }
  }

  function stop() { timers.forEach((t) => { clearTimeout(t); clearInterval(t); }); timers = []; clearInterval(idleTimer); clearTimeout(idleTimer); }

  return { check, download, getState: () => ({ ...state }), installNow, skip, start, stop, _isIdle: isIdle, _internals: { watchIdle } };
}

module.exports = { createUpdater, DEFAULT_FEED };
