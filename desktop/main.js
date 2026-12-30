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
const { createUpdater } = require('./updater');
const { resolveHome } = require('./home-dir');

const PREFERRED_PORT = 13200;
const IS_WIN = process.platform === 'win32';
// 数据目录 ~/.callfans（旧版是 ~/CallFans，首次启动时自动改名迁过来，见 home-dir.js）
const HOME_INFO = resolveHome();
const HOME = HOME_INFO.home;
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

// Windows 上：Electron 主进程本身没有控制台，spawn 一个控制台程序（java.exe 这类）时系统会给它新建一个
// 黑色命令行窗口——装完一启动就多一个黑框，关掉它还等于杀掉后端。windowsHide 让 Node 用 CREATE_NO_WINDOW
// 启动子进程：窗口不显示，但进程仍持有（隐藏的）控制台，后端再拉起的 redis-server / adb / python
// 继承这个隐藏控制台，也不会各弹一个黑框。macOS 上该选项被忽略，所以一直传。
const HIDE_CONSOLE = { windowsHide: true };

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
    `-Dcallfans.app.version=${app.getVersion()}`,
    `-Dcallfans.cache.local.binary=${resPath(IS_WIN ? 'redis-server.exe' : 'redis-server')}`,
    // 设备直播：后端按需拉起内置流媒体服务，用 Electron 自带的 Node（ELECTRON_RUN_AS_NODE）运行打包进来的单文件
    `-Dcallfans.lite.live.node=${process.execPath}`,
    `-Dcallfans.lite.live.script=${resPath('streaming-server', 'app.mjs')}`,
    '-Dcallfans.lite.open-browser=false',
    '-Dcallfans.desktop.shell=true',
    '-Djava.awt.headless=true',
    '-Dfile.encoding=UTF-8',
    '-Xmx1g',
    '-jar', resPath('callfans-lite.jar'),
  ];
  // cwd 设为数据目录：避免后端里任何相对路径写入落到只读目录（从 Finder 启动时 cwd 是 /）
  // 运行环境下载完成后由后端写入 runtime/env.json（PATH 追加目录与 ANDROID_HOME/APPIUM_HOME 等），重启应用后从这里加载
  let runtimeEnv = {};
  try { runtimeEnv = JSON.parse(fs.readFileSync(path.join(HOME, 'runtime', 'env.json'), 'utf8')) || {}; } catch { /* 尚未配置 */ }
  const runtimeDirs = Array.isArray(runtimeEnv.path) ? runtimeEnv.path.filter((p) => typeof p === 'string' && p) : [];
  const runtimeVars = runtimeEnv.vars && typeof runtimeEnv.vars === 'object' ? runtimeEnv.vars : {};
  // 从 Finder 启动时 PATH 只有 /usr/bin:/bin:…，找不到 adb。旧代码里到处是直接写的 `adb ...`，
  // 所以把 Lite 自己的 runtime/bin（后端启动时会在里面放一个 adb 转发脚本）放在 PATH 最前面。
  const extra = [
    ...runtimeDirs,
    path.join(HOME, 'runtime', 'bin'),
  ].concat(IS_WIN ? [] : ['/opt/homebrew/bin', '/usr/local/bin']);
  const envPath = [...new Set(extra.concat((process.env.PATH || '').split(path.delimiter)).filter(Boolean))].join(path.delimiter);
  backend = spawn(javaBin(), args, { ...HIDE_CONSOLE, cwd: HOME, stdio: ['ignore', out, out], env: { ...process.env, ...runtimeVars, CALLFANS_HOME: HOME, PATH: envPath } });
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
    // 只要本机 HTTP 端口能给出任何 HTTP 响应，就说明内置后端/Tomcat 已经起来了。
    // 不能要求 /auth/cloud/identity 必须 200：数据库里身份数据异常时它可能 500，但这不影响界面打开并展示错误。
    const req = http.get({ host: '127.0.0.1', port, path: '/auth/cloud/identity', timeout: 5000 }, (res) => {
      res.resume();
      resolve(typeof res.statusCode === 'number' && res.statusCode > 0);
    });
    req.on('error', () => resolve(false));
    req.on('timeout', () => { req.destroy(); resolve(false); });
  });
}

async function waitReady(timeoutMs = 300000) {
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
    let forceTimer = null;
    const done = () => { clearTimeout(kill); clearTimeout(forceTimer); resolve(); };
    const kill = setTimeout(() => {
      try { b.kill('SIGKILL'); } catch { /* 已退出 */ }
      if (IS_WIN) { try { spawn('taskkill', ['/pid', String(b.pid), '/T', '/F'], HIDE_CONSOLE); } catch { /* 已退出 */ } }
    }, 20000);
    b.once('exit', done);
    if (IS_WIN) {
      // 先尝试普通结束；Windows 控制台子进程可能不响应，3 秒后强制结束整棵进程树（含 redis-server / 流媒体 node），
      // 否则自动更新时安装目录里的 redis-server.exe 被占用会导致静默安装失败。
      try { spawn('taskkill', ['/pid', String(b.pid), '/T'], HIDE_CONSOLE); } catch { /* 忽略 */ }
      forceTimer = setTimeout(() => {
        try { spawn('taskkill', ['/pid', String(b.pid), '/T', '/F'], HIDE_CONSOLE); } catch { /* 已退出 */ }
      }, 3000);
    } else {
      try { b.kill('SIGTERM'); } catch { done(); }
    }
  });
}

// ---------------------------------------------------------------- 窗口
// 启动页图标：直接读随包的 build/icon.png（与应用图标同一份品牌图），避免 data: 页面加载 file:// 被拦截
const SPLASH_ICON = (() => {
  try {
    return 'data:image/png;base64,' + fs.readFileSync(path.join(__dirname, 'build', 'icon.png')).toString('base64');
  } catch {
    return '';
  }
})();
const SPLASH = 'data:text/html;charset=utf-8,' + encodeURIComponent(`<!doctype html><meta charset="utf-8"><title>CallFans Lite</title>
<style>html,body{height:100%;margin:0}body{display:grid;place-items:center;font-family:-apple-system,"PingFang SC","Microsoft YaHei",sans-serif;background:linear-gradient(135deg,#dfe9ff,#f3e8ff 55%,#e0f7f1);color:#223}
@media(prefers-color-scheme:dark){body{background:linear-gradient(135deg,#141a2e,#20163a 55%,#10261f);color:#dde}}
.b{text-align:center}.i{width:88px;height:88px;margin:0 auto 18px;display:block}.s{width:30px;height:30px;margin:14px auto 0;border:3px solid rgba(59,108,246,.25);border-top-color:#3b6cf6;border-radius:50%;animation:r 1s linear infinite}
@keyframes r{to{transform:rotate(360deg)}}p{margin:4px;opacity:.7;font-size:13px}</style>
<div class="b">${SPLASH_ICON ? `<img class="i" src="${SPLASH_ICON}" alt="CallFans Lite">` : ''}<h2 style="margin:0">CallFans Lite</h2><p>正在启动本机服务…</p><div class="s"></div></div>`);

/**
 * 页面地址：带上应用版本号。
 * index.html 的内容随版本变，但地址不变；不带版本号时 Chromium 会按启发式缓存直接复用，
 * 升级后渲染进程曾拿到旧版 index.html（引用已不存在的旧 chunk），界面还是上一个版本。
 */
function appUrl() {
  return `${origin}/?v=${encodeURIComponent(app.getVersion())}`;
}

/** 精确比较 origin，禁止用 startsWith（避免 127.0.0.1:13200.evil.com / :132001 前缀绕过）。 */
function isAppOrigin(url) {
  if (!origin || !url) return false;
  try { return new URL(url).origin === origin; } catch { return false; }
}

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
    if (!pendingNotices.size || !isAppOrigin(win.webContents.getURL())) return;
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
    if (!isAppOrigin(url)) {
      try {
        const u = new URL(url);
        if (u.protocol === 'http:' || u.protocol === 'https:') shell.openExternal(url);
      } catch { /* 非法地址不打开 */ }
      return { action: 'deny' };
    }
    return { action: 'allow' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (url.startsWith('data:') || isAppOrigin(url)) return;
    e.preventDefault();
    try {
      const u = new URL(url);
      if (u.protocol === 'http:' || u.protocol === 'https:') shell.openExternal(url);
    } catch { /* 非法地址不打开 */ }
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
      if (port !== prevPort) await win.loadURL(appUrl());    // origin 变了，只能整页换地址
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
  if (!isAppOrigin(url)) return { ok: false, error: 'forbidden' };
  if (restartingForConfig) return { ok: true, started: false, busy: true };
  restartBackendForConfig();     // 不等待：页面轮询后端就绪，主进程就绪后会重新加载页面
  return { ok: true, started: true };
});

// ---------------------------------------------------------------- 自动更新
// 每天检测一次新版本（GitHub Release）；有新版本在界面提示，用户点下载后校验哈希，等没有任务执行时再询问并安装。
const UPDATE_LOG = path.join(LOG_DIR, 'update-install.log');
function updateLog(line) {
  try {
    fs.mkdirSync(LOG_DIR, { recursive: true });
    fs.appendFileSync(UPDATE_LOG, `${new Date().toISOString()} [${process.platform}] ${line}\n`);
  } catch { /* 日志失败不影响主流程 */ }
}
function validInstaller(p) {
  try {
    const st = fs.statSync(p);
    return st.isFile() && st.size > 0;
  } catch { return false; }
}

function scriptHeader(logPath, title) {
  return [
    '#!/bin/bash',
    'PID="$1"; PKG="$2"; CUR="$3"; LOG="$4"',
    `log(){ echo "$(date '+%Y-%m-%d %H:%M:%S') ${title} $*" >> "$LOG" 2>/dev/null || true; }`,
    'log "等待旧进程退出 PID=$PID"',
    'i=0; while kill -0 "$PID" 2>/dev/null && [ "$i" -lt 180 ]; do sleep 1; i=$((i+1)); done',
    'sleep 1',
  ];
}

function installUpdate(installerPath) {
  return new Promise((resolve, reject) => {
    if (!validInstaller(installerPath)) {
      return reject(new Error('安装包不存在或不完整，请重新下载'));
    }
    const launch = (cmd, args, opts, label, external = false, beforeQuit = null) => {
      let settled = false;
      let child;
      try {
        child = spawn(cmd, args, { detached: true, stdio: 'ignore', ...opts });
      } catch (e) {
        updateLog(`${label}启动异常：${e.message}`);
        return reject(new Error(`${label}启动失败：${e.message}`));
      }
      child.once('error', (e) => {
        if (settled) return;
        settled = true;
        updateLog(`${label}启动失败：${e.message}`);
        reject(new Error(`${label}启动失败：${e.message}`));
      });
      child.once('spawn', () => {
        if (settled) return;
        (async () => {
          if (beforeQuit) await beforeQuit(child);
          if (settled) return;
          settled = true;
          child.unref();
          updateLog(`${label}已启动，安装包=${installerPath}`);
          if (external) return resolve({ external: true });
          resolve();
          quitApp();
        })().catch((e) => {
          if (settled) return;
          settled = true;
          try { child.kill(); } catch { /* 已退出 */ }
          updateLog(`${label}启动后校验失败：${e.message}`);
          reject(new Error(e.message));
        });
      });
    };

    if (process.platform === 'darwin') {
      const appBundle = path.resolve(process.execPath, '..', '..', '..');
      if (!appBundle.endsWith('.app')) return reject(new Error('当前不是安装版，无法自动安装'));
      if (appBundle.startsWith('/Volumes/')) {
        return reject(new Error('正在从安装镜像运行，请先把 CallFans Lite 拖到“应用程序”后再更新'));
      }
      try { fs.accessSync(path.dirname(appBundle), fs.constants.W_OK); }
      catch { return reject(new Error('当前用户没有权限替换应用程序目录，请将应用放入“应用程序”后重试')); }
      const script = path.join(os.tmpdir(), `callfans-update-${process.pid}.sh`);
      const lines = scriptHeader(UPDATE_LOG, '[mac]').concat([
        'MNT="$(mktemp -d /tmp/callfans-upd.XXXXXX)"',
        'cleanup(){ hdiutil detach "$MNT" -quiet -force >/dev/null 2>&1 || true; rm -rf "$MNT"; }',
        'trap cleanup EXIT',
        'if ! hdiutil attach -nobrowse -readonly -mountpoint "$MNT" "$PKG" >/dev/null; then log "挂载 dmg 失败"; open "$CUR"; exit 1; fi',
        'SRC="$(ls -d "$MNT"/*.app 2>/dev/null | head -1)"',
        'if [ -z "$SRC" ] || [ ! -d "$SRC" ]; then log "dmg 中未找到 .app"; open "$CUR"; exit 1; fi',
        'BAK="$CUR.update-backup"',
        'rm -rf "$BAK"',
        'if ! mv "$CUR" "$BAK"; then log "备份旧应用失败：$CUR"; open "$CUR"; exit 1; fi',
        'ok=0',
        'if ditto "$SRC" "$CUR"; then',
        '  xattr -dr com.apple.quarantine "$CUR" >/dev/null 2>&1 || true',
        '  if codesign --verify --deep --strict "$CUR" >/dev/null 2>&1; then ok=1; fi',
        'fi',
        'if [ "$ok" = "1" ]; then log "替换成功"; rm -rf "$BAK"; else log "替换或签名校验失败，回滚旧版本"; rm -rf "$CUR"; mv "$BAK" "$CUR"; fi',
        'cleanup',
        'trap - EXIT',
        'rm -f "$0"',
        'open "$CUR"',
      ]);
      try { fs.writeFileSync(script, lines.join('\n'), { mode: 0o700 }); }
      catch (e) { return reject(new Error(`写入更新脚本失败：${e.message}`)); }
      updateLog(`准备替换 app=${appBundle}`);
      return launch('/bin/bash', [script, String(process.pid), installerPath, appBundle, UPDATE_LOG], {}, '更新脚本');
    }

    if (IS_WIN) {
      // 仅 Windows 用到 PowerShell 更新脚本；延迟加载，避免 macOS/Linux 包漏带该模块时整个桌面端起不来。
      const { buildWindowsUpdateCommand } = require('./updater-win');
      // 应用退出后由 PowerShell 等待旧进程结束，再静默运行 NSIS 安装程序。
      // 使用 -EncodedCommand（UTF-16LE）+ 环境变量传参：避免中文 Windows 按 ANSI 读取
      // .ps1 导致乱码/解析失败，也避免安装包路径含空格时命令行引用出错。
      // assisted installer（oneClick=false）静默升级必须带 --updated --force-run。
      try {
        const readyPath = path.join(os.tmpdir(), `callfans-update-${process.pid}.ready`);
        try { fs.rmSync(readyPath, { force: true }); } catch { /* 不存在 */ }
        const cmd = buildWindowsUpdateCommand({
          installerPath,
          oldPid: process.pid,
          logPath: UPDATE_LOG,
          appExe: process.execPath,
          readyPath,
        });
        updateLog(`[win] 准备启动更新脚本，ready=${readyPath}`);
        const waitReady = async () => {
          // 先确认 PowerShell 脚本真正执行起来了，再退出应用；否则应用退出后什么都没发生
          const deadline = Date.now() + 10000;
          while (Date.now() < deadline) {
            if (fs.existsSync(readyPath)) {
              try { fs.rmSync(readyPath, { force: true }); } catch { /* ignore */ }
              return;
            }
            await new Promise((r) => setTimeout(r, 100));
          }
          updateLog('[win] 更新脚本 10 秒内未就绪，改为打开安装包');
          let openErr = '';
          try { openErr = await shell.openPath(installerPath); } catch (e) { openErr = e.message; }
          if (openErr) throw new Error(`自动更新脚本未能启动，打开安装包也失败：${openErr}`);
          throw new Error('自动更新脚本未能启动，已打开安装包，请按安装向导完成更新');
        };
        return launch(cmd.command, cmd.args, { windowsHide: true, env: cmd.env }, '更新脚本', false, waitReady);
      } catch (e) {
        return reject(new Error(`准备更新脚本失败：${e.message}`));
      }
    }

    if (process.platform === 'linux') {
      if (/\.deb$/i.test(installerPath)) {
        // deb 包交给系统安装器（会弹权限认证），不替用户提权，也不退出当前应用
        updateLog(`[linux] 打开 deb 安装包：${installerPath}`);
        return launch('xdg-open', [installerPath], {}, '系统安装器', true);
      }
      const current = process.env.APPIMAGE;
      if (!current) {
        return reject(new Error('当前不是 AppImage 安装版，无法自动安装；请下载新安装包手动安装'));
      }
      try { fs.accessSync(path.dirname(current), fs.constants.W_OK); }
      catch { return reject(new Error('当前 AppImage 所在目录不可写，请移到用户目录后重试')); }
      const script = path.join(os.tmpdir(), `callfans-update-${process.pid}.sh`);
      const lines = scriptHeader(UPDATE_LOG, '[linux]').concat([
        'if ! chmod +x "$PKG"; then log "chmod 更新包失败"; exit 1; fi',
        'DIR="$(dirname "$CUR")"',
        'TMP="$DIR/.callfans-update-$$.AppImage"',
        'if ! cp -f "$PKG" "$TMP" || ! chmod +x "$TMP"; then log "复制新包失败：$TMP"; rm -f "$TMP"; exit 1; fi',
        'if mv -f "$TMP" "$CUR"; then log "替换成功：$CUR"; else log "替换失败：$CUR"; rm -f "$TMP"; fi',
        'rm -f "$0"',
        'nohup "$CUR" >/dev/null 2>&1 &',
        'log "已重新启动：$CUR"',
      ]);
      try { fs.writeFileSync(script, lines.join('\n'), { mode: 0o700 }); }
      catch (e) { return reject(new Error(`写入更新脚本失败：${e.message}`)); }
      updateLog(`[linux] 准备替换 AppImage=${current}`);
      return launch('/bin/bash', [script, String(process.pid), installerPath, current, UPDATE_LOG], {}, '更新脚本');
    }

    return reject(new Error('当前系统不支持自动安装'));
  });
}

const linuxFlavor = process.platform === 'linux'
  ? (process.env.APPIMAGE ? 'appimage' : (app.isPackaged ? 'deb' : 'appimage'))
  : undefined;
const updater = createUpdater({
  currentVersion: app.getVersion(),
  platform: process.platform,
  arch: process.arch,
  linuxFlavor,
  home: HOME,
  getPort: () => port,
  notify: (st) => { if (win && !win.isDestroyed()) win.webContents.send('callfans:update', st); },
  askInstall: async (version) => {
    if (win) showWindow();
    const r = await dialog.showMessageBox(win || undefined, {
      type: 'question', buttons: ['现在安装并重启', '稍后'], defaultId: 0, cancelId: 1,
      message: `当前没有任务在执行，可以安装新版本 ${version} 了。`,
      detail: '安装会关闭并重启应用（约 1 分钟）。选「稍后」会在 1 小时后再提醒。',
    });
    return r.response === 0;
  },
  install: installUpdate,
  log: (m) => console.log('[updater]', m),
});

// 只放行本机后端页面发来的请求
function fromApp(e) {
  const url = e.senderFrame && e.senderFrame.url;
  return isAppOrigin(url);
}
ipcMain.handle('callfans:update-state', (e) => (fromApp(e) ? updater.getState() : null));
ipcMain.handle('callfans:update-check', (e) => (fromApp(e) ? updater.check({ manual: true }) : null));
ipcMain.handle('callfans:update-download', (e) => (fromApp(e) ? updater.download() : null));
ipcMain.handle('callfans:update-install-now', (e) => (fromApp(e) ? updater.installNow() : { ok: false, reason: 'forbidden' }));
ipcMain.handle('callfans:update-skip', (e) => (fromApp(e) ? updater.skip() : null));

// ---------------------------------------------------------------- 启动流程
async function boot() {
  try {
    port = await pickPort(port);
  } catch (e) { return fail(`找不到可用端口：${e.message}`); }
  origin = `http://127.0.0.1:${port}`;
  startBackend();
  const ok = await waitReady();
  if (!ok) { if (!quitting && backend) fail('内置后端在 300 秒内没有就绪。'); return; }
  backendReady = true;
  if (win) await win.loadURL(appUrl());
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
  session.defaultSession.setPermissionCheckHandler((wc, permission, origin, details) => {
    if (permission === 'media') {
      return isLocalPage(origin) && (!details || !details.mediaType || details.mediaType === 'audio');
    }
    return ['clipboard-read', 'clipboard-sanitized-write', 'fullscreen'].includes(permission) && isLocalPage(origin);
  });
  buildMenu();
  createWindow();
  updater.start();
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
