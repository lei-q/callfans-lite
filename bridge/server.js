#!/usr/bin/env node
/**
 * CallFans Lite · 本地设备桥接（原型）
 * 只依赖 Node 内置模块 + 本机 adb。浏览器通过 HTTP 调用，用来：列设备 / 截屏投屏 / 点击滑动按键 / 输入文字 / 设备信息。
 *
 *   node bridge/server.js            # 默认 127.0.0.1:5601
 *   ADB=/path/to/adb PORT=5601 node bridge/server.js
 *
 * 仅监听 127.0.0.1，并校验 Origin，避免被其他网页调用。
 */
const http = require('http');
const path = require('path');
const fs = require('fs');
const { execFile, spawn } = require('child_process');

const PORT = +process.env.PORT || 5601;
const ADB = process.env.ADB || 'adb';
const STATIC_DIR = path.join(__dirname, '..', 'design', 'prototype');
const ALLOWED_ORIGINS = new Set([`http://localhost:${process.env.WEB_PORT || 5600}`, `http://127.0.0.1:${process.env.WEB_PORT || 5600}`, `http://localhost:${PORT}`, `http://127.0.0.1:${PORT}`]);
const SERIAL_RE = /^[A-Za-z0-9._:\-]+$/;          // 序列号 / ip:port，防止注入

const run = (args, { timeout = 8000, buffer = false } = {}) => new Promise((resolve, reject) => {
  execFile(ADB, args, { timeout, maxBuffer: 32 * 1024 * 1024, encoding: buffer ? 'buffer' : 'utf8' }, (err, stdout, stderr) => {
    if (err) return reject(new Error((stderr && String(stderr).trim()) || err.message));
    resolve(stdout);
  });
});
const sh = (serial, cmd, opt) => run(['-s', serial, 'shell', cmd], opt);

// ---------- 设备列表 ----------
async function listDevices() {
  const out = await run(['devices', '-l']);
  const rows = out.split('\n').slice(1).map(l => l.trim()).filter(Boolean).map(l => {
    const [serial, state, ...rest] = l.split(/\s+/);
    const kv = Object.fromEntries(rest.map(x => x.split(':')).filter(a => a.length === 2));
    return { serial, state, model: (kv.model || '').replace(/_/g, ' '), product: kv.product || '', transport: serial.includes(':') ? 'network' : 'usb' };
  });
  return rows;
}

const sizeCache = new Map();
async function screenSize(serial) {
  const c = sizeCache.get(serial); if (c && Date.now() - c.t < 60000) return c.v;
  const out = await sh(serial, 'wm size');
  const m = [...out.matchAll(/(\d+)x(\d+)/g)].pop();
  const v = m ? { w: +m[1], h: +m[2] } : { w: 1080, h: 2400 };
  sizeCache.set(serial, { t: Date.now(), v }); return v;
}

async function deviceInfo(serial) {
  const prop = k => sh(serial, `getprop ${k}`).then(s => s.trim()).catch(() => '');
  const [brand, model, release, sdk, abi, name] = await Promise.all(['ro.product.brand', 'ro.product.model', 'ro.build.version.release', 'ro.build.version.sdk', 'ro.product.cpu.abi', 'ro.product.name'].map(prop));
  const size = await screenSize(serial).catch(() => null);
  let battery = null; try { const b = await sh(serial, 'dumpsys battery'); const m = b.match(/level:\s*(\d+)/); battery = m ? +m[1] : null; } catch {}
  return { serial, brand, model, android: release, sdk, abi, name, size, battery };
}

// ---------- 输入 ----------
const KEYS = { back: 4, home: 3, recents: 187, power: 26, volup: 24, voldown: 25, menu: 82, enter: 66, del: 67 };
async function input(serial, body) {
  const t = body.type;
  if (t === 'tap') return sh(serial, `input tap ${int(body.x)} ${int(body.y)}`);
  if (t === 'swipe') return sh(serial, `input swipe ${int(body.x1)} ${int(body.y1)} ${int(body.x2)} ${int(body.y2)} ${int(body.ms || 250)}`);
  if (t === 'key') { const k = KEYS[body.key]; if (!k) throw new Error('unknown key'); return sh(serial, `input keyevent ${k}`); }
  if (t === 'text') {
    // 非 ASCII 无法用 input text 直接输入：回退为提示
    const s = String(body.text || '');
    if (/[^\x20-\x7e]/.test(s)) throw new Error('原型版仅支持 ASCII 文字输入（中文需 ADBKeyboard，正式版接入）');
    return sh(serial, `input text '${s.replace(/ /g, '%s').replace(/['"\\&|;<>()$`]/g, '')}'`);
  }
  throw new Error('unknown input type');
}
const int = v => { const n = Math.round(+v); if (!Number.isFinite(n)) throw new Error('bad number'); return n; };

// ---------- HTTP ----------
const json = (res, code, obj) => { res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(obj)); };
const body = req => new Promise((ok, no) => { let s = ''; req.on('data', c => { s += c; if (s.length > 1e6) req.destroy(); }); req.on('end', () => { try { ok(s ? JSON.parse(s) : {}); } catch (e) { no(e); } }); });
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png' };

const server = http.createServer(async (req, res) => {
  const origin = req.headers.origin;
  if (origin) {
    if (!ALLOWED_ORIGINS.has(origin)) return json(res, 403, { error: 'origin not allowed' });
    res.setHeader('Access-Control-Allow-Origin', origin); res.setHeader('Vary', 'Origin');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type'); res.setHeader('Access-Control-Allow-Methods', 'GET,POST,OPTIONS');
  }
  if (req.method === 'OPTIONS') { res.writeHead(204); return res.end(); }
  const url = new URL(req.url, 'http://x');
  try {
    if (url.pathname === '/api/health') { const v = await run(['version']).catch(() => ''); return json(res, 200, { ok: true, adb: v.split('\n')[0] || null }); }
    if (url.pathname === '/api/devices') return json(res, 200, { devices: await listDevices() });
    if (url.pathname === '/api/connect' && req.method === 'POST') {
      const b = await body(req); if (!SERIAL_RE.test(b.addr || '')) return json(res, 400, { error: 'bad address' });
      return json(res, 200, { out: (await run(['connect', b.addr], { timeout: 12000 })).trim() });
    }
    const m = url.pathname.match(/^\/api\/devices\/([^/]+)\/(screen|info|input|size)$/);
    if (m) {
      const serial = decodeURIComponent(m[1]); if (!SERIAL_RE.test(serial)) return json(res, 400, { error: 'bad serial' });
      if (m[2] === 'screen') {
        const png = await run(['-s', serial, 'exec-out', 'screencap', '-p'], { timeout: 10000, buffer: true });
        res.writeHead(200, { 'Content-Type': 'image/png', 'Cache-Control': 'no-store' }); return res.end(png);
      }
      if (m[2] === 'size') return json(res, 200, await screenSize(serial));
      if (m[2] === 'info') return json(res, 200, await deviceInfo(serial));
      if (m[2] === 'input' && req.method === 'POST') { await input(serial, await body(req)); return json(res, 200, { ok: true }); }
    }
    // 静态文件：直接用桥接服务打开原型也可以（同源，无需 CORS）
    let p = url.pathname === '/' ? '/index.html' : url.pathname; const file = path.normalize(path.join(STATIC_DIR, p));
    if (file.startsWith(STATIC_DIR) && fs.existsSync(file) && fs.statSync(file).isFile()) { res.writeHead(200, { 'Content-Type': MIME[path.extname(file)] || 'application/octet-stream', 'Cache-Control': 'no-store' }); return fs.createReadStream(file).pipe(res); }
    json(res, 404, { error: 'not found' });
  } catch (e) { json(res, 500, { error: e.message }); }
});

server.listen(PORT, '127.0.0.1', () => console.log(`CallFans bridge  http://127.0.0.1:${PORT}   adb=${ADB}\n原型页面：http://127.0.0.1:${PORT}/devices.html`));
