import {
  createRouter,
  createWebHashHistory,
  createWebHistory,
  isNavigationFailure,
  type Router,
} from 'vue-router';

import { resetStaticRoutes } from '@vben/utils';

import {
  clearDynamicRoutes,
  createRouterGuard,
  preloadDynamicRoutes,
} from './guard';
import { routes } from './routes';

/**
 * @zh_CN 创建 vue-router 实例（与 callfans-platform-admin 入口结构一致）
 */
const router = createRouter({
  history:
    import.meta.env.VITE_ROUTER_HISTORY === 'hash'
      ? createWebHashHistory(import.meta.env.VITE_BASE)
      : createWebHistory(import.meta.env.VITE_BASE),
  routes,
  scrollBehavior: (to, _from, savedPosition) => {
    if (savedPosition) {
      return savedPosition;
    }
    return to.hash ? { behavior: 'smooth', el: to.hash } : { left: 0, top: 0 };
  },
});

const resetRoutes = () => resetStaticRoutes(router, routes);

createRouterGuard(router);

// 忽略导航被取消/重复/中断产生的 NavigationFailure，避免未捕获的 unhandledrejection
// （连续切换导航、刷新时，前一个导航的 Promise 会以 NavigationFailure 结束）
function swallowNavigationFailure(error: unknown) {
  if (isNavigationFailure(error)) return;
  throw error;
}

const rawPush = router.push.bind(router);
const rawReplace = router.replace.bind(router);
router.push = ((to: Parameters<Router['push']>[0]) =>
  rawPush(to).catch(swallowNavigationFailure)) as Router['push'];
router.replace = ((to: Parameters<Router['replace']>[0]) =>
  rawReplace(to).catch(swallowNavigationFailure)) as Router['replace'];

export {
  clearDynamicRoutes,
  preloadDynamicRoutes,
  resetRoutes,
  router,
};
