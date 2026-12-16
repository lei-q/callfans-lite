'use strict';
// 安装包下载（自动更新用）：直连/镜像多地址尝试 + 断点续传。
// 国内直连 GitHub Release 经常几 KB/s 甚至中途卡死，30 秒不活动就超时；这里改成：
// 多个地址依次试、每个地址失败后保留已下载的部分（.part）从断点续传，最后统一校验 sha256。
const crypto = require('node:crypto');
const fs = require('node:fs');
const http = require('node:http');
const https = require('node:https');

const DEFAULT_MAX_BYTES = 1024 * 1024 * 1024;

/**
 * 跑在 Electron 主进程里时用 Electron 的 net（Chromium 网络栈，**走系统代理**）；
 * 纯 node（单测）时退回 http/https（node 不认 macOS 的系统代理，直连 GitHub 只有几 KB/s）。
 */
function electronNet() {
  try {
    if (!process.versions.electron) return null;
    const e = require('electron');
    return e && typeof e === 'object' && e.net && typeof e.net.request === 'function' ? e.net : null;
  } catch { return null; }
}
const NET = electronNet();

function isTrustedUrl(u) {
  try {
    const x = new URL(u);
    return x.protocol === 'https:' || (x.protocol === 'http:' && (x.hostname === '127.0.0.1' || x.hostname === 'localhost'));
  } catch { return false; }
}

/** 走系统代理的 GET（Electron net）：只接 200/206，自动跟随重定向，timeout 是「无数据」超时。 */
function requestWithNet(url, { timeout = 60000, headers = {} } = {}) {
  return new Promise((resolve, reject) => {
    if (!isTrustedUrl(url)) return reject(new Error('untrusted url'));
    const req = NET.request({ method: 'GET', url, redirect: 'follow' });
    const h = { 'User-Agent': 'CallFans-Lite-Updater', ...headers };
    for (const [k, v] of Object.entries(h)) req.setHeader(k, v);
    let settled = false;
    const connectTimer = setTimeout(() => {
      if (settled) return;
      settled = true;
      try { req.abort(); } catch { /* 已结束 */ }
      reject(new Error('timeout'));
    }, timeout);
    req.on('response', (res) => {
      clearTimeout(connectTimer);
      if (res.statusCode !== 200 && res.statusCode !== 206) {
        res.resume();
        settled = true;
        return reject(new Error(`HTTP ${res.statusCode}`));
      }
      settled = true;
      let idle = setTimeout(() => { res.emit('error', new Error('timeout')); res.destroy(); }, timeout);
      res.on('data', () => { clearTimeout(idle); idle = setTimeout(() => { res.emit('error', new Error('timeout')); res.destroy(); }, timeout); });
      res.on('end', () => clearTimeout(idle));
      res.on('close', () => clearTimeout(idle));
      resolve(res);
    });
    req.on('error', (e) => { clearTimeout(connectTimer); if (!settled) { settled = true; reject(e); } });
    req.end();
  });
}

/** 纯 node 的 GET（单测/无 electron 时）：只接 200/206，手动跟随重定向。 */
function requestWithNode(url, { timeout = 60000, headers = {}, maxRedirects = 5 } = {}) {
  return new Promise((resolve, reject) => {
    if (!isTrustedUrl(url)) return reject(new Error('untrusted url'));
    const lib = url.startsWith('https:') ? https : http;
    const req = lib.get(url, { headers: { 'User-Agent': 'CallFans-Lite-Updater', ...headers }, timeout }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        res.resume();
        if (maxRedirects <= 0) return reject(new Error('too many redirects'));
        return resolve(requestWithNode(new URL(res.headers.location, url).toString(), { timeout, headers, maxRedirects: maxRedirects - 1 }));
      }
      if (res.statusCode !== 200 && res.statusCode !== 206) {
        res.resume();
        return reject(new Error(`HTTP ${res.statusCode}`));
      }
      resolve(res);
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}

/** GET，只接 200/206；其余状态码 reject。返回的是可读的响应流（不自动消费）。
 *  mode='proxy'：走系统代理（下载安装包用，快）；mode='direct'：直连（GitHub API/校验和用，
 *  避免共用代理出口 IP 触发 403 限流）；默认有 electron 就走代理。 */
function request(url, opts = {}) {
  const mode = opts.mode || (NET ? 'proxy' : 'direct');
  return mode === 'proxy' && NET ? requestWithNet(url, opts) : requestWithNode(url, opts);
}

/** 取一段文本（更新源 JSON、SHA256SUMS 这类小文件）：默认直连优先，直连不通/被限流再走代理。 */
async function getText(url, { timeout = 15000, headers = {}, maxBytes = 1024 * 1024, prefer = 'direct' } = {}) {
  const modes = NET ? (prefer === 'proxy' ? ['proxy', 'direct'] : ['direct', 'proxy']) : ['direct'];
  let lastError;
  for (const mode of modes) {
    try { return await readText(url, { timeout, headers, maxBytes, mode }); }
    catch (e) { lastError = e; }
  }
  throw lastError;
}

async function readText(url, { timeout, headers, maxBytes, mode }) {
  const res = await request(url, { timeout, headers, mode });
  const chunks = [];
  let n = 0;
  try {
    for await (const c of res) {
      n += c.length;
      if (n > maxBytes) throw new Error('response too large');
      chunks.push(c);
    }
  } finally {
    if (typeof res.destroy === 'function') res.destroy();
  }
  return Buffer.concat(chunks).toString('utf8');
}

/** 从 Content-Range: bytes 100-999/1000 里取总大小 */
function totalFromContentRange(v) {
  const m = /\/(\d+)\s*$/.exec(String(v || ''));
  return m ? Number(m[1]) : 0;
}

function sizeOf(file) {
  try { return fs.statSync(file).size; } catch { return 0; }
}

/**
 * 下载一次（可能是续传）。返回 { complete, total }：complete=true 表示已拿到完整文件。
 * 失败时抛错，.part 文件保留，下一次调用会自动带 Range 续传。
 */
async function fetchOnce(url, part, { timeout, maxBytes, onProgress, mode } = {}) {
  const have = sizeOf(part);
  const res = await request(url, { timeout, mode, headers: have > 0 ? { Range: `bytes=${have}-` } : {} });
  const partial = res.statusCode === 206;
  const start = partial ? have : 0;
  const total = partial
    ? totalFromContentRange(res.headers['content-range'])
    : Number(res.headers['content-length']) || 0;
  if (total > (maxBytes || DEFAULT_MAX_BYTES)) {
    res.destroy();
    throw new Error('安装包异常大');
  }
  let got = start;
  await new Promise((resolve, reject) => {
    const out = fs.createWriteStream(part, { flags: partial ? 'a' : 'w', mode: 0o600 });
    res.on('data', (c) => {
      got += c.length;
      if (got > (maxBytes || DEFAULT_MAX_BYTES)) { res.destroy(new Error('安装包异常大')); return; }
      if (onProgress) onProgress(got, total);
    });
    res.on('error', reject);
    out.on('error', reject);
    out.on('finish', resolve);
    res.pipe(out);
  });
  return { complete: !total || got >= total, total };
}

function sha256File(file) {
  return new Promise((resolve, reject) => {
    const h = crypto.createHash('sha256');
    fs.createReadStream(file).on('data', (c) => h.update(c)).on('error', reject).on('end', () => resolve(h.digest('hex')));
  });
}

/**
 * 依序尝试多个地址下载到 dest（先写 dest.part），成功后校验 sha256 再改名。
 * 每个地址内最多试 attemptsPerUrl 次，续传靠 .part 文件。
 */
async function downloadFile({ urls, dest, sha256, timeout = 60000, attemptsPerUrl = 2, maxBytes = DEFAULT_MAX_BYTES, onProgress } = {}) {
  if (!Array.isArray(urls) || urls.length === 0) throw new Error('没有可用的下载地址');
  if (!dest) throw new Error('缺少目标路径');
  const part = `${dest}.part`;
  const errors = [];
  // 地址可以写成字符串（默认传输）或 {url, mode}（mode='direct' 强制直连，作为最后一招）
  for (const entry of urls) {
    const item = typeof entry === 'string' ? { url: entry } : entry;
    const url = item.url;
    for (let attempt = 1; attempt <= attemptsPerUrl; attempt++) {
      try {
        const r = await fetchOnce(url, part, { timeout, maxBytes, onProgress, mode: item.mode });
        if (!r.complete) { errors.push(`${new URL(url).host} 连接中断`); continue; }
        if (sha256) {
          const got = await sha256File(part);
          if (got !== String(sha256).toLowerCase()) {
            fs.rmSync(part, { force: true });
            throw new Error('安装包校验失败（哈希不一致），已丢弃');
          }
        }
        fs.renameSync(part, dest);
        return { url, bytes: sizeOf(dest) };
      } catch (e) {
        // 哈希不一致是定论，换地址也没意义
        if (/校验失败/.test(e.message)) throw e;
        errors.push(`${new URL(url).host}: ${e.message}`);
      }
    }
  }
  throw new Error(`所有下载地址都失败了（${errors.slice(0, 4).join('；')}）`);
}

module.exports = {
  downloadFile, fetchOnce, getText, isTrustedUrl, request, sizeOf, sha256File, totalFromContentRange,
  transport: NET ? 'electron-net(系统代理)' : 'node-http(直连)',
};
