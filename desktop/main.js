'use strict';
// CallFans Lite 桌面外壳：启动内置后端（JRE + Spring Boot jar + Redis 兼容进程），在应用窗口里显示界面。
// 关闭窗口只是隐藏（后端的定时任务要继续跑）；真正退出用 菜单「退出」/ Cmd+Q / 托盘菜单，退出时先让后端优雅停止。
const { app, BrowserWindow, Menu, Tray, dialog, shell, nativeImage, session, ipcMain } = require('electron');
const { spawn } = require('node:child_process');
const fs = require('node:fs');
const http = require('node:http');
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');

const PREFERRED_PORT = 13200;
const IS_WIN = process.platform === 'win32';
const HOME = process.env.CALLFANS_HOME || path.join(os.homedir(), 'CallFans');
const LOG_DIR = path.join(HOME, 'logs');

let win = null;
let tray = null;
let backend = null;
let backendReady = false;
let quitting = false;
let port = PREFERRED_PORT;
let origin = '';
// 高性能模式：应用配置后由页面请求重启后端。restartingForConfig 期间后端退出不弹「意外退出」对话框。
let restartingForConfig = false;
const pendingNotices = new Set();            // 重启后在页面重新加载完成时发给渲染进程：'config-rolled-back' | 'port-changed'
const RUNTIME_FILE = path.join(HOME, 'config', 'runtime.json');
const RESTART_READY_TIMEOUT = 60000;

// ---------------------------------------------------------------- 单实例
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => showWindow());
}

// ---------------------------------------------------------------- 资源位置
function resPath(...p) {
  // 打包后在 <app>/Contents/Resources/backend；开发时用环境变量 CALLFANS_BACKEND_DIR
  const base = process.env.CALLFANS_BACKEND_DIR || path.join(process.resourcesPath, 'backend');
  return path.join(base, ...p);
}

function javaBin() { return resPath('runtime', 'bin', IS_WIN ? 'java.exe' : 'java'); }

// ---------------------------------------------------------------- 端口
function portFree(p) {
  return new Promise((resolve) => {
    const s = net.createServer();
    s.once('error', () => resolve(false));
    s.once('listening', () => s.close(() => resolve(true)));
    s.listen(p, '127.0.0.1');
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// 优先复用 prefer（重启时是上次的端口，保持页面 origin 不变，localStorage 登录态才不会丢）；
// 刚停掉的后端端口可能还没释放，所以最多重试 retries 次（每次 500ms）。端口被别的程序占了才换。
async function pickPort(prefer = PREFERRED_PORT, retries = 0) {
  for (let i = 0; i <= retries; i++) {
    if (await portFree(prefer)) return prefer;
    if (i < retries) await sleep(500);
  }
  if (prefer !== PREFERRED_PORT && await portFree(PREFERRED_PORT)) return PREFERRED_PORT;
  return new Promise((resolve, reject) => {
    const s = net.createServer();
    s.once('error', reject);
    s.listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => resolve(p)); });
  });
}

// ---------------------------------------------------------------- 后端
function startBackend() {
  fs.mkdirSync(LOG_DIR, { recursive: true });
  const out = fs.openSync(path.join(LOG_DIR, 'backend-console.log'), 'a');
  const args = [
    '-Dspring.profiles.active=lite',
    `-Dserver.port=${port}`,
    `-Dcallfans.home=${HOME}`,
    `-Dcallfans.cache.local.binary=${resPath(IS_WIN ? 'redis-server.exe' : 'redis-server')}`,
    '-Dcallfans.lite.open-browser=false',
    '-Dcallfans.desktop.shell=true',
    '-Djava.awt.headless=true',
    '-Dfile.encoding=UTF-8',
    '-Xmx1g',
    '-jar', resPath('callfans-lite.jar'),
  ];
  // cwd 设为数据目录：避免后端里任何相对路径写入落到只读目录（从 Finder 启动时 cwd 是 /）
  // 从 Finder 启动时 PATH 只有 /usr/bin:/bin:…，找不到 adb。旧代码里到处是直接写的 `adb ...`，
  // 所以把 Lite 自己的 runtime/bin（后端启动时会在里面放一个 adb 转发脚本）放在 PATH 最前面。
  const extra = [path.join(HOME, 'runtime', 'bin')].concat(IS_WIN ? [] : ['/opt/homebrew/bin', '/usr/local/bin']);
  const envPath = extra.concat((process.env.PATH || '').split(path.delimiter)).filter(Boolean).join(path.delimiter);
  backend = spawn(javaBin(), args, { cwd: HOME, stdio: ['ignore', out, out], env: { ...process.env, CALLFANS_HOME: HOME, PATH: envPath } });
  backend.on('error', (e) => fail(`无法启动内置后端：${e.message}`));
  backend.on('exit', (code, sig) => {
    backend = null;
    if (quitting) return;
    if (restartingForConfig) return;   // 配置重启流程自己处理（含启动失败时的自动还原）
    if (!backendReady) fail(`内置后端启动失败（退出码 ${code ?? sig}）。`);
    else {
      const r = dialog.showMessageBoxSync({ type: 'error', title: 'CallFans Lite', message: '内置后端意外退出',
        detail: `退出码 ${code ?? sig}。日志：${LOG_DIR}`, buttons: ['重新启动后端', '退出'], defaultId: 0 });
      if (r === 0) { backendReady = false; boot(); } else { quitting = true; app.quit(); }
    }
  });
}

function fail(msg) {
  if (quitting) return;
  let tail = '';
  try {
    const t = fs.readFileSync(path.join(LOG_DIR, 'backend-console.log'), 'utf8').split('\n').filter(Boolean).slice(-6).join('\n');
    tail = t.length > 700 ? t.slice(-700) : t;
  } catch { /* 没有日志 */ }
  dialog.showErrorBox('CallFans Lite 启动失败', `${msg}\n\n日志目录：${LOG_DIR}\n\n${tail}`);
  quitting = true;
  app.quit();
}

function probe() {
  return new Promise((resolve) => {
    const req = http.get({ host: '127.0.0.1', port, path: '/auth/cloud/identity', timeout: 2000 }, (res) => { res.resume(); resolve(res.statusCode === 200); });
    req.on('error', () => resolve(false));
    req.on('timeout', () => { req.destroy(); resolve(false); });
  });
}

async function waitReady(timeoutMs = 150000) {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    if (!backend) return false;
    if (await probe()) return true;
    await new Promise((r) => setTimeout(r, 500));
  }
  return false;
}

function stopBackend() {
  return new Promise((resolve) => {
    const b = backend;
    if (!b) return resolve();
    const kill = setTimeout(() => { try { b.kill('SIGKILL'); } catch { /* 已退出 */ } }, 20000);
    b.once('exit', () => { clearTimeout(kill); resolve(); });
    try { IS_WIN ? spawn('taskkill', ['/pid', String(b.pid), '/T']) : b.kill('SIGTERM'); } catch { resolve(); }
  });
}

// ---------------------------------------------------------------- 窗口
const SPLASH = 'data:text/html;charset=utf-8,' + encodeURIComponent(`<!doctype html><meta charset="utf-8"><title>CallFans Lite</title>
<style>html,body{height:100%;margin:0}body{display:grid;place-items:center;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;background:linear-gradient(135deg,#dfe9ff,#f3e8ff 55%,#e0f7f1);color:#223}
@media(prefers-color-scheme:dark){body{background:linear-gradient(135deg,#141a2e,#20163a 55%,#10261f);color:#dde}}
.b{text-align:center}.s{width:34px;height:34px;margin:0 auto 18px;border:3px solid rgba(59,108,246,.25);border-top-color:#3b6cf6;border-radius:50%;animation:r 1s linear infinite}
@keyframes r{to{transform:rotate(360deg)}}p{margin:4px;opacity:.7;font-size:13px}</style>
<div class="b"><div class="s"></div><h2 style="margin:0">CallFans Lite</h2><p>正在启动本机服务…</p></div>`);

function createWindow() {
  win = new BrowserWindow({
    width: 1440, height: 900, minWidth: 1100, minHeight: 700, show: false, title: 'CallFans Lite',
    backgroundColor: '#0F1521',
    // macOS：无边框窗口（标题栏与顶栏合一），红绿灯嵌在左上角；其它系统保持系统标题栏
    ...(process.platform === 'darwin' ? { titleBarStyle: 'hiddenInset', trafficLightPosition: { x: 16, y: 14 } } : {}),
    webPreferences: { contextIsolation: true, nodeIntegration: false, sandbox: true, spellcheck: false, preload: path.join(__dirname, 'preload.js') },
  });
  // 重启后页面重新加载完成时，把待通知的事件发给页面（preload 里会缓冲到页面订阅为止）
  win.webContents.on('did-finish-load', () => {
    if (!pendingNotices.size || !origin || !win.webContents.getURL().startsWith(origin)) return;
    for (const n of pendingNotices) win.webContents.send('callfans:notice', n);
    pendingNotices.clear();
  });
  win.once('ready-to-show', () => win.show());
  win.loadURL(SPLASH);
  win.on('close', (e) => {
    if (quitting) return;
    e.preventDefault();               // 关闭窗口 = 隐藏，后台任务继续
    win.hide();
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (!origin || !url.startsWith(origin)) { shell.openExternal(url); return { action: 'deny' }; }
    return { action: 'allow' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (url.startsWith('data:') || (origin && url.startsWith(origin))) return;
    e.preventDefault();
    shell.openExternal(url);
  });
}

function showWindow() {
  if (!win) return;
  if (win.isMinimized()) win.restore();
  win.show();
  win.focus();
}

function buildMenu() {
  const isMac = process.platform === 'darwin';
  const tpl = [
    ...(isMac ? [{ label: app.name, submenu: [{ role: 'about' }, { type: 'separator' }, { role: 'hide' }, { role: 'hideOthers' }, { role: 'unhide' }, { type: 'separator' },
      { label: '退出 CallFans Lite', accelerator: 'Cmd+Q', click: () => quitApp() }] }] : []),
    { label: '文件', submenu: [{ label: '打开数据目录', click: () => shell.openPath(HOME) }, { label: '打开日志目录', click: () => shell.openPath(LOG_DIR) },
      ...(isMac ? [] : [{ type: 'separator' }, { label: '退出', accelerator: 'Alt+F4', click: () => quitApp() }])] },
    { label: '编辑', submenu: [{ role: 'undo' }, { role: 'redo' }, { type: 'separator' }, { role: 'cut' }, { role: 'copy' }, { role: 'paste' }, { role: 'selectAll' }] },
    { label: '视图', submenu: [{ role: 'reload' }, { role: 'forceReload' }, { type: 'separator' }, { role: 'resetZoom' }, { role: 'zoomIn' }, { role: 'zoomOut' }, { type: 'separator' }, { role: 'togglefullscreen' }, { role: 'toggleDevTools' }] },
    { label: '窗口', submenu: [{ role: 'minimize' }, { role: 'close' }] },
  ];
  Menu.setApplicationMenu(Menu.buildFromTemplate(tpl));
}

function buildTray() {
  const iconFile = path.join(__dirname, 'build', IS_WIN ? 'icon.png' : 'tray.png');
  if (!fs.existsSync(iconFile)) return;
  let img = nativeImage.createFromPath(iconFile);
  if (!IS_WIN) img = img.resize({ width: 18, height: 18 });
  tray = new Tray(img);
  tray.setToolTip('CallFans Lite');
  tray.setContextMenu(Menu.buildFromTemplate([
    { label: '打开 CallFans Lite', click: () => showWindow() },
    { type: 'separator' },
    { label: '退出', click: () => quitApp() },
  ]));
  tray.on('click', () => showWindow());
}

async function quitApp() {
  if (quitting) return;
  quitting = true;
  if (win) win.webContents.loadURL(SPLASH).catch(() => {});
  await stopBackend();
  app.exit(0);
}

// ---------------------------------------------------------------- 高性能模式：配置重启
// 启动保护：新配置起不来时，把 runtime.json 还原为 previous（没有 previous 就把缓存/定时切回标准），再启动一次。
// 只改文件，不读取、不记录任何凭据；权限过宽（组/其他人可访问）的文件不碰（后端本来也会拒绝它）。
function restoreRuntimeConfig() {
  try {
    if (!IS_WIN && (fs.statSync(RUNTIME_FILE).mode & 0o077) !== 0) return false;
    const cfg = JSON.parse(fs.readFileSync(RUNTIME_FILE, 'utf8'));
    let target;
    if (cfg.previous && typeof cfg.previous === 'object') {
      target = { ...cfg.previous };
    } else {
      target = { ...cfg, cache: { ...(cfg.cache || {}), mode: 'local' }, job: { ...(cfg.job || {}), mode: 'local', warning: undefined } };
    }
    delete target.previous;
    delete target.lastApplied;
    delete target.switchedAt;
    target.schemaVersion = 1;
    target.lastApplied = JSON.parse(JSON.stringify(target));
    target.switchedAt = new Date().toISOString();
    const tmp = path.join(path.dirname(RUNTIME_FILE), `runtime.${process.pid}.tmp`);
    fs.writeFileSync(tmp, JSON.stringify(target, null, 2), { mode: 0o600 });
    try { fs.chmodSync(tmp, 0o600); } catch { /* Windows */ }
    fs.renameSync(tmp, RUNTIME_FILE);
    return true;
  } catch {
    return false;
  }
}

async function launchBackend(prefer, timeoutMs, retries) {
  port = await pickPort(prefer, retries);
  origin = `http://127.0.0.1:${port}`;
  backendReady = false;
  startBackend();
  return waitReady(timeoutMs);
}

// 页面（设置页「应用并重启」）请求：停掉后端 → 用同一端口重启 → 就绪后重新加载页面。
// 超时未就绪 → 还原配置再启动一次；仍失败才弹对话框退出。
async function restartBackendForConfig() {
  if (restartingForConfig || quitting) return;
  restartingForConfig = true;
  const prevPort = port;
  let rolledBack = false;
  try {
    await stopBackend();
    let ok = await launchBackend(prevPort, RESTART_READY_TIMEOUT, 10);
    if (!ok && !quitting) {
      await stopBackend();
      if (restoreRuntimeConfig()) {
        rolledBack = true;
        ok = await launchBackend(prevPort, RESTART_READY_TIMEOUT, 10);
      }
    }
    if (!ok) { restartingForConfig = false; fail(rolledBack ? '新配置无法启动，自动还原后仍然启动失败。' : '新配置无法启动，且没有可还原的配置。'); return; }
    backendReady = true;
    if (rolledBack) pendingNotices.add('config-rolled-back');
    if (port !== prevPort) pendingNotices.add('port-changed');
    if (win && !win.isDestroyed()) {
      if (port !== prevPort) await win.loadURL(origin + '/');    // origin 变了，只能整页换地址
      else win.webContents.reload();
    }
  } catch (e) {
    restartingForConfig = false;
    fail(`重启后端失败：${e.message}`);
  } finally {
    restartingForConfig = false;
  }
}

// 只放行本机后端页面发来的请求；只提供这一个方法
ipcMain.handle('callfans:restart-backend', (e) => {
  const url = e.senderFrame && e.senderFrame.url;
  if (!origin || !url || !url.startsWith(origin)) return { ok: false, error: 'forbidden' };
  if (restartingForConfig) return { ok: true, started: false, busy: true };
  restartBackendForConfig();     // 不等待：页面轮询后端就绪，主进程就绪后会重新加载页面
  return { ok: true, started: true };
});

// ---------------------------------------------------------------- 启动流程
async function boot() {
  try {
    port = await pickPort(port);
  } catch (e) { return fail(`找不到可用端口：${e.message}`); }
  origin = `http://127.0.0.1:${port}`;
  startBackend();
  const ok = await waitReady();
  if (!ok) { if (!quitting && backend) fail('内置后端在 150 秒内没有就绪。'); return; }
  backendReady = true;
  if (win) await win.loadURL(origin + '/');
}

if (app.isReady() || !app.hasSingleInstanceLock()) { /* 第二实例会在上面退出 */ }

app.whenReady().then(async () => {
  if (!app.hasSingleInstanceLock()) return;
  // 只允许加载本机后端，不允许页面请求任何外部地址以外的权限（摄像头等）
  // 麦克风（AI 机器人语音输入）：只允许纯音频、且只给本机页面；摄像头等一律拒绝
  const isLocalPage = (u) => { try { const h = new URL(u).hostname; return h === '127.0.0.1' || h === 'localhost'; } catch { return false; } };
  session.defaultSession.setPermissionRequestHandler((wc, permission, cb, details) => {
    if (permission === 'media') {
      const types = (details && details.mediaTypes) || [];
      return cb(isLocalPage(details && details.requestingUrl) && types.length > 0 && types.every((t) => t === 'audio'));
    }
    cb(['clipboard-read', 'clipboard-sanitized-write', 'fullscreen'].includes(permission));
  });
  session.defaultSession.setPermissionCheckHandler((wc, permission, origin, details) =>
    permission === 'media' ? isLocalPage(origin) && (!details || details.mediaType === 'audio') : false);
  buildMenu();
  createWindow();
  buildTray();
  boot();
  app.on('activate', () => showWindow());
});

app.on('before-quit', (e) => {
  if (quitting) return;
  e.preventDefault();
  quitApp();
});
app.on('window-all-closed', (e) => { if (!quitting) e.preventDefault(); });
