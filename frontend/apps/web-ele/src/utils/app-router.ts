import type { Router } from 'vue-router';

let routerInstance: Router | null = null;

/** bootstrap 完成后绑定，避免 auth/request 与 router/index 循环依赖导致 router 为 undefined */
export function bindAppRouter(router: Router) {
  routerInstance = router;
}

export async function getAppRouter(): Promise<Router> {
  if (routerInstance) return routerInstance;
  const mod = await import('#/router');
  routerInstance = mod.router;
  if (!routerInstance) {
    throw new Error('Router is not initialized');
  }
  return routerInstance;
}
