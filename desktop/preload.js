'use strict';
// 最小 preload（contextIsolation + sandbox）：只暴露
//   window.callfansDesktop.restartBackend()            页面请求桌面壳重启内置后端（应用高性能模式配置后）
//   window.callfansDesktop.onConfigRolledBack(cb)      新配置无法启动、已自动还原
//   window.callfansDesktop.onPortChanged(cb)           重启时原端口被占用，换了端口（登录态可能丢失）
// 事件在页面订阅前到达时会缓冲，订阅时补发。
const { contextBridge, ipcRenderer } = require('electron');

const NAMES = new Set(['config-rolled-back', 'port-changed']);
const listeners = new Map();
const buffered = [];

ipcRenderer.on('callfans:notice', (_e, name) => {
  if (!NAMES.has(name)) return;
  const set = listeners.get(name);
  if (set && set.size) set.forEach((cb) => { try { cb(); } catch { /* 页面回调出错不影响其他订阅者 */ } });
  else if (!buffered.includes(name)) buffered.push(name);
});

function subscribe(name, cb) {
  if (typeof cb !== 'function') return () => {};
  if (!listeners.has(name)) listeners.set(name, new Set());
  listeners.get(name).add(cb);
  const i = buffered.indexOf(name);
  if (i >= 0) { buffered.splice(i, 1); try { cb(); } catch { /* ignore */ } }
  return () => listeners.get(name).delete(cb);
}

// 应用更新：状态由主进程推送（'callfans:update'），页面也可主动读取
const updateListeners = new Set();
ipcRenderer.on('callfans:update', (_e, st) => updateListeners.forEach((cb) => { try { cb(st); } catch { /* ignore */ } }));

contextBridge.exposeInMainWorld('callfansDesktop', {
  getUpdateState: () => ipcRenderer.invoke('callfans:update-state'),
  checkUpdate: () => ipcRenderer.invoke('callfans:update-check'),
  downloadUpdate: () => ipcRenderer.invoke('callfans:update-download'),
  installUpdateNow: () => ipcRenderer.invoke('callfans:update-install-now'),
  skipUpdate: () => ipcRenderer.invoke('callfans:update-skip'),
  onUpdateState: (cb) => { if (typeof cb !== 'function') return () => {}; updateListeners.add(cb); return () => updateListeners.delete(cb); },
  platform: process.platform,   // 页面据此给无边框窗口的红绿灯让位
  restartBackend: () => ipcRenderer.invoke('callfans:restart-backend'),
  onConfigRolledBack: (cb) => subscribe('config-rolled-back', cb),
  onPortChanged: (cb) => subscribe('port-changed', cb),
});
