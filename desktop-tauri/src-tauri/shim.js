// Tauri 桌面壳注入脚本：给页面提供与 Electron preload 相同的 window.callfansDesktop（逐步补齐）。
// 目前只包含：平台标识（mac 无边框窗口要给红绿灯让位）、顶栏拖动区、配置重启的通知订阅。
// 应用更新 / 重启后端等命令在后续提交里按 Electron 版（desktop/preload.js）逐一对齐。
(function () {
  const t = window.__TAURI__;
  if (!t || !t.core) return;

  const ua = navigator.userAgent || '';
  const platform = /Mac/i.test(ua) ? 'darwin' : /Windows/i.test(ua) ? 'win32' : 'linux';

  function subscribe(name, cb) {
    if (typeof cb !== 'function') return () => {};
    let stop = null;
    let cancelled = false;
    t.event.listen(`notice:${name}`, () => {
      try { cb(); } catch { /* 页面回调出错不影响其他订阅者 */ }
    }).then((un) => { if (cancelled) un(); else stop = un; });
    return () => { cancelled = true; if (stop) stop(); };
  }

  window.callfansDesktop = {
    platform,
    ...(window.callfansDesktop || {}),
    restartBackend: () => t.core.invoke('restart_backend').catch(() => ({ ok: false, error: 'unsupported' })),
    onConfigRolledBack: (cb) => subscribe('config-rolled-back', cb),
    onPortChanged: (cb) => subscribe('port-changed', cb),
  };

  // 顶栏拖动：Electron 用 CSS -webkit-app-region: drag，WKWebView 不认，改为 mousedown 时主动 startDragging
  document.addEventListener('mousedown', (e) => {
    if (e.button !== 0) return;
    const target = e.target;
    if (!(target instanceof Element)) return;
    const header = target.closest('.bg-header');
    if (!header) return;
    if (target.closest("button, input, textarea, a, [role='button'], .el-input, .el-dropdown, .header-action-icons")) return;
    const win = t.window && t.window.getCurrentWindow && t.window.getCurrentWindow();
    if (win && win.startDragging) win.startDragging();
  }, true);
})();
