import { useDictStore } from '#/store';

/**
 * 切换语言后强制整页刷新。
 *
 * 背景：局部重挂载（tabbarStore.refresh 的 renderRouteView 切换）会破坏
 * Teleport（target 未就绪）、WebAdb 投屏（patch null）等组件的挂载时序，
 * 产生运行时错误；整页刷新则完全重建 DOM，所有组件按正常顺序挂载，无此类问题。
 *
 * 刷新前清空字典缓存（sessionStorage），reload 后路由守卫会按新语言重新拉取字典，
 * 避免命中旧语言的缓存字典。（新 locale 的落盘由 preferences 内部对 locale 立即保存。）
 */
export async function onAppLocaleChange() {
  useDictStore().$reset();
  window.location.reload();
}
