'use strict';
// 自动更新：每天检测一次 GitHub Release（也可手动检测）→ 有新版本提示用户下载 → 下载并校验 SHA256 →
// 等没有任务在执行（空闲）时再询问并安装。不依赖 electron 的部分在 updater-core.js。
// 安装包没有开发者签名，所以不用 electron-updater（macOS 的 Squirrel 要求签名），改为：校验哈希后由小脚本在应用退出后替换并重启。
const fs = require('node:fs');
const http = require('node:http');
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

/** 从 GitHub Releases API 地址解析 owner/repo；API 被限流时回退到 releases/latest 页面。 */
function githubRepoFromApi(url) {
  const m = /^https:\/\/api\.github\.com\/repos\/([^/]+)\/([^/?]+)\/releases(?:\/latest)?\/?(?:\?.*)?$/.exec(String(url || ''));
  return m ? `${m[1]}/${m[2]}` : null;
}

/** 默认 feed 是 releases/latest：改成 releases 列表，才能跳过没有安装包的自动 Release（如仅带源码包的 tag release）。 */
function releasesListUrl(url) {
  return String(url || '').replace(/\/releases\/latest\/?(\?.*)?$/, '/releases?per_page=20');
}

/** 从 API 返回值里选最新一个「非草稿/非预发布且含当前平台安装包和 SHA256SUMS」的 Release。 */
function selectRelease(data, platform, arch, flavor) {
  if (!Array.isArray(data)) return data;
  for (const rel of data) {
    if (!rel || rel.draft || rel.prerelease) continue;
    const picked = core.pickAssets(rel.assets, platform, arch, flavor);
    if (picked && picked.sums) return rel;
  }
  return null;
}

/** GitHub API / releases 页面有 CDN 缓存：刚发布新版本后立即点「检查更新」可能读到旧结果，加时间戳绕过缓存。 */
function withCacheBust(url) {
  try {
    const u = new URL(url);
    if (u.hostname === 'api.github.com' || u.hostname === 'github.com' || u.hostname === 'www.github.com') {
      u.searchParams.set('_', String(Date.now()));
    }
    return u.toString();
  } catch { return url; }
}

/**
 * 从 releases/latest HTML 页面或 releases.atom 里提取最新 tag。
 * 页面里还会出现路由模板（如 /releases/tag/*name），必须只接受合法版本号，否则会被当成「已是最新」。
 */
function extractTag(text) {
  const re = /\/releases\/tag\/([^"'?#<>\s&;]+)/g;
  for (const m of String(text || '').matchAll(re)) {
    let tag = m[1];
    try { tag = decodeURIComponent(tag); } catch { /* 保持原样 */ }
    if (core.parseVersion(tag)) return tag;
  }
  return null;
}

/** API 限流时按 releases/latest 的 tag 与 CI 固定命名拼出安装包 / SHA256SUMS.txt 地址。 */
function fallbackRelease(repo, tag, platform, arch, flavor) {
  const os = platform === 'darwin' ? 'mac' : platform === 'win32' ? 'win' : platform === 'linux' ? 'linux' : null;
  if (!os || !repo || !tag) return null;
  const latest = String(tag).trim().replace(/^v/, '');
  if (!core.parseVersion(latest)) return null;
  const name = core.installerFileName(latest, platform, arch, flavor);
  if (!name) return null;
  const base = `https://github.com/${repo}/releases/download/${tag}`;
  return {
    tag_name: tag,
    draft: false,
    prerelease: latest.includes('-'),
    body: '',
    html_url: `https://github.com/${repo}/releases/tag/${tag}`,
    assets: [
      { name, browser_download_url: `${base}/${name}` },
      { name: 'SHA256SUMS.txt', browser_download_url: `${base}/SHA256SUMS.txt` },
    ],
  };
}

function createUpdater(o) {
  const stateFile = path.join(o.home, 'config', 'update-state.json');
  const updDir = path.join(o.home, 'updates');
  const feedFile = path.join(o.home, 'config', 'update.json');       // 可选：{"feedUrl": "..."} 覆盖更新源
  const log = o.log || (() => {});
  log(`自动更新网络：${dl.transport}，下载地址 ${DEFAULT_MIRRORS.length} 个镜像可兜底`);
  let persisted = { lastCheck: 0, skippedVersion: '' };
  try { persisted = { ...persisted, ...JSON.parse(fs.readFileSync(stateFile, 'utf8')) }; } catch { /* 首次 */ }

  const state = {
    status: 'idle',            // idle | checking | available | downloading | downloaded | installing | error
    current: o.currentVersion, latest: '', notes: '', releaseUrl: '',
    progress: 0, error: '', lastCheck: persisted.lastCheck, waitingForIdle: false,
    supported: !!core.pickAssets([{ name: core.installerFileName('0.0.0', o.platform, o.arch, o.linuxFlavor) }], o.platform, o.arch, o.linuxFlavor),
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
      const url = feedUrl();
      const noCache = { 'Cache-Control': 'no-cache', Pragma: 'no-cache' };
      let rel;
      try {
        const data = JSON.parse(await dl.getText(withCacheBust(releasesListUrl(url)), { headers: { Accept: 'application/vnd.github+json', ...noCache } }));
        rel = selectRelease(data, o.platform, o.arch, o.linuxFlavor);
        if (!rel) throw new Error('API 返回里没有包含安装包的 Release');
      } catch (apiErr) {
        const repo = githubRepoFromApi(url) || githubRepoFromApi(releasesListUrl(url));
        if (!repo) throw apiErr;
        // 未登录 GitHub API 容易 403 限流：回退到 releases/latest 页面解析最新 tag
        let html = null;
        try {
          html = await dl.getText(withCacheBust(`https://github.com/${repo}/releases/latest`), {
            headers: { Accept: 'text/html', ...noCache }, maxBytes: 2 * 1024 * 1024, prefer: 'proxy',
          });
        } catch { /* 再试 atom */ }
        let tag = extractTag(html);
        if (!tag) {
          try {
            const atom = await dl.getText(withCacheBust(`https://github.com/${repo}/releases.atom`), {
              headers: { Accept: 'application/atom+xml', ...noCache }, maxBytes: 2 * 1024 * 1024, prefer: 'proxy',
            });
            tag = extractTag(atom);
          } catch { /* ignore */ }
        }
        rel = tag ? fallbackRelease(repo, tag, o.platform, o.arch, o.linuxFlavor) : null;
        if (!rel) throw apiErr;
      }
      const latest = String(rel.tag_name || '').trim().replace(/^v/, '');
      if (!core.parseVersion(latest)) throw new Error(`无法解析最新版本号：${rel.tag_name || '空'}`);
      persisted.lastCheck = Date.now(); state.lastCheck = persisted.lastCheck; save();
      if (rel.draft || rel.prerelease || core.compareVersions(latest, o.currentVersion) <= 0) {
        release = null;
        return set({ status: 'idle', latest, notes: '', releaseUrl: '' }), { ...state };
      }
      const picked = core.pickAssets(rel.assets, o.platform, o.arch, o.linuxFlavor);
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
    // 最后一招：直连再试一次（代理配置坏了/代理本身不通时不至于完全没路）
    const out = [...new Set(urls)];
    if (dl.transport.startsWith('electron-net')) out.push({ url: primary, mode: 'direct' });
    return out;
  }

  async function download() {
    if (!release || !['available', 'error'].includes(state.status) || !state.latest) return { ...state };
    fs.mkdirSync(updDir, { recursive: true });
    const name = path.basename(release.installer.name);
    const target = path.join(updDir, name);
    set({ status: 'downloading', progress: 0, error: '' });
    try {
      let sumsText = '';
      let sumsErr = null;
      for (const u of downloadUrls(release.sums.browser_download_url)) {
        try { sumsText = await dl.getText(typeof u === 'string' ? u : u.url, { timeout: 30000 }); sumsErr = null; break; }
        catch (e) { sumsErr = e; }
      }
      if (sumsErr || !sumsText) throw sumsErr || new Error('无法下载校验和文件');
      const sums = core.parseSums(sumsText);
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
    const ok = await doInstall();
    return ok ? { ok: true } : { ok: false, reason: 'install-failed' };
  }

  async function doInstall() {
    clearInterval(idleTimer);
    set({ status: 'installing', waitingForIdle: false });
    try {
      const r = await o.install(installerPath);
      // Linux deb：只打开系统安装器，不退出当前应用；恢复为可再次检测的状态
      if (r && r.external) {
        set({ status: 'idle', latest: '', notes: '', releaseUrl: '', error: '' });
      }
      return true;
    } catch (e) {
      set({ status: 'error', error: `安装失败：${e.message}` });
      return false;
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

module.exports = { createUpdater, DEFAULT_FEED, extractTag, githubRepoFromApi, fallbackRelease, withCacheBust, releasesListUrl, selectRelease };
