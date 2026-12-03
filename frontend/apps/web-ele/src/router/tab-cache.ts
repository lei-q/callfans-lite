/**
 * Tab 缓存（与 callfans-platform-admin 对齐，并适配动态 menu-route）
 *
 * 1. wrapMenuRouteComponent — 每个菜单路由独立 name，布局 KeepAlive 才能命中
 * 2. setupRouteLoadedGuard — 已访问路由 meta.loaded，切换 Tab 不闪全屏 Loading
 * 3. setupAppTabSession — 关闭浏览器页签后下次进入清空投屏矩阵 Pinia 会话
 *
 * 侧栏菜单 vs Tab 栏：侧栏进入已打开过的页面会 refresh 重挂载（见 layouts/use-navigation.ts）；
 * Tab 栏切换才使用 KeepAlive 缓存。
 */
import type { Router, RouteLocationNormalized } from 'vue-router';

import { defineComponent, h, type Component } from 'vue';

import { preferences } from '@vben/preferences';
import { startProgress, stopProgress } from '@vben/utils';

import { useProjectionMatrixStore } from '#/store';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import { useScrcpyStore } from '#/store/scrcpy';

const MenuRouteView = () => import('#/views/menu-route.vue');

/** 动态菜单叶子路由默认参与 Tab 缓存（显式 meta.keepAlive=false 时排除） */
export function resolveMenuRouteKeepAlive(
  isLayout: boolean,
  menuMeta?: Record<string, unknown>,
) {
  if (isLayout) return false;
  if (menuMeta?.keepAlive === false) return false;
  return true;
}

export function wrapMenuRouteComponent(
  routeName: string,
  loader: () => Promise<{ default: Component }> = MenuRouteView,
) {
  return () =>
    loader().then((module) => {
      const Inner = module.default;
      if (!Inner) return module;
      return {
        default: defineComponent({
          name: routeName,
          setup(_props, { attrs, slots }) {
            return () => h(Inner, { ...attrs }, slots);
          },
        }),
      };
    });
}

function resolveRouteLoadKey(to: RouteLocationNormalized) {
  const metaPath = to.meta?.fullPath;
  if (typeof metaPath === 'string' && metaPath) return metaPath;
  return to.fullPath || to.path;
}

export function setupRouteLoadedGuard(router: Router) {
  const loadedPaths = new Set<string>();

  router.beforeEach((to) => {
    const loadKey = resolveRouteLoadKey(to);
    to.meta.loaded = loadedPaths.has(loadKey);
    if (!to.meta.loaded && preferences.transition.progress) {
      startProgress();
    }
    return true;
  });

  router.afterEach((to) => {
    loadedPaths.add(resolveRouteLoadKey(to));
    if (preferences.transition.progress) stopProgress();
  });
}

const RUNTIME_FLAG_SUFFIX = '__runtime_active__';
const SWITCH_CHECK_INFO_KEY = 'switchCheckInfo';

/** 新浏览器会话 / 关闭页签后再进：清空投屏矩阵业务状态 */
export function resetProjectionMatrixSession() {
  useProjectionMatrixStore().resetSession();
  useAccountPromotionScrcpyStore().scrcpyRows = [];
  useAccountPromotionScrcpyStore().focusedDeviceId = '';

  const scrcpyStore = useScrcpyStore();
  for (const socket of Object.values(scrcpyStore.deviceSockets)) {
    try {
      if (socket?.readyState === WebSocket.OPEN) {
        socket.close(1000, 'session ended');
      }
    } catch {
      /* noop */
    }
  }
  scrcpyStore.$reset();
}

export function setupAppTabSession(namespace: string) {
  const runtimeFlagKey = `${namespace}${RUNTIME_FLAG_SUFFIX}`;

  if (sessionStorage.getItem(runtimeFlagKey) !== '1') {
    resetProjectionMatrixSession();
  }
  sessionStorage.setItem(runtimeFlagKey, '1');

  window.addEventListener('pagehide', (event) => {
    if (event.persisted) return;
    sessionStorage.removeItem(runtimeFlagKey);
    sessionStorage.removeItem(SWITCH_CHECK_INFO_KEY);
  });
}
