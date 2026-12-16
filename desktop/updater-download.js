'use strict';
// 安装包下载（自动更新用）：直连/镜像多地址尝试 + 断点续传。
// 国内直连 GitHub Release 经常几 KB/s 甚至中途卡死，30 秒不活动就超时；这里改成：
// 多个地址依次试、每个地址失败后保留已下载的部分（.part）从断点续传，最后统一校验 sha256。
const crypto = require('node:crypto');
const fs = require('node:fs');
const http = require('node:http');
const https = require('node:https');

const DEFAULT_MAX_BYTES = 1024 * 1024 * 1024;

function isTrustedUrl(u) {
  try {
    const x = new URL(u);
    return x.protocol === 'https:' || (x.protocol === 'http:' && (x.hostname === '127.0.0.1' || x.hostname === 'localhost'));
  } catch { return false; }
}

/** GET，只接 200/206；其余状态码 reject。返回的是可读的响应流（不自动消费）。 */
function request(url, { timeout = 60000, headers = {}, maxRedirects = 5 } = {}) {
  return new Promise((resolve, reject) => {
    if (!isTrustedUrl(url)) return reject(new Error('untrusted url'));
    const lib = url.startsWith('https:') ? https : http;
    const req = lib.get(url, { headers: { 'User-Agent': 'CallFans-Lite-Updater', ...headers }, timeout }, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        res.resume();
        if (maxRedirects <= 0) return reject(new Error('too many redirects'));
        return resolve(request(new URL(res.headers.location, url).toString(), { timeout, headers, maxRedirects: maxRedirects - 1 }));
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
async function fetchOnce(url, part, { timeout, maxBytes, onProgress } = {}) {
  const have = sizeOf(part);
  const res = await request(url, { timeout, headers: have > 0 ? { Range: `bytes=${have}-` } : {} });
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
  for (const url of urls) {
    for (let attempt = 1; attempt <= attemptsPerUrl; attempt++) {
      try {
        const r = await fetchOnce(url, part, { timeout, maxBytes, onProgress });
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

module.exports = { downloadFile, fetchOnce, isTrustedUrl, request, sizeOf, sha256File, totalFromContentRange };
