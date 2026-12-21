import type { Router, RouteRecordRaw } from 'vue-router';

import { defineComponent, h, KeepAlive } from 'vue';
import { RouterView } from 'vue-router';

import { APP_LOGIN_PATH, NO_ACCESS_PATH, ROUTER_WHITE_LIST } from '#/constants/auth';
import {
  getTabKey,
  resetAllStores,
  storeToRefs,
  useAccessStore,
  useTabbarStore,
  useUserStore,
} from '@vben/stores';

import { getMenuTreeApi } from '#/api';
import { BasicLayout as AppBasicLayout } from '#/layouts';
import { useAuthStore, useDictStore } from '#/store';
import { useMenuStore } from '#/store/menu';
import { formatProcessUrl } from '#/utils/asset-url';
import { clearAccessTokenAndCookies } from '#/utils/cloud-token';

import {
  resolveMenuRouteKeepAlive,
  setupRouteLoadedGuard,
  wrapMenuRouteComponent,
} from './tab-cache';

type BackendMenu = {
  appId?: number | string;
  children?: BackendMenu[];
  component?: null | string;
  icon?: string;
  logoPath?: string;
  menuId: number;
  menuType: 'C' | 'F' | 'M';
  meta?: Record<string, any> & { title?: string };
  orderNum?: number;
  path?: string;
  perms?: string;
  status?: string;
  visible?: string;
};

/**
 * 与旧项目一致：后端 icon 字段对应图标库的 font_class（如 device → icon-device）
 * 图标由阿里图标库 CDN 字体渲染，见 components/AppIcon
 */
function toIconfontMenuIcon(rawIcon: string) {
  const name = rawIcon.startsWith('icon-') ? rawIcon : `icon-${rawIcon}`;
  return `iconfont:${name}`;
}

function resolveMenuIcon(menu: BackendMenu) {
  const rawIcon = String(menu.icon ?? '').trim();
  if (rawIcon && rawIcon !== '#') {
    if (rawIcon.includes(':')) {
      return rawIcon;
    }
    return toIconfontMenuIcon(rawIcon);
  }

  const path = normalizePath(menu.path || '').toLowerCase();
  if (path.includes('projectionmatrix')) return toIconfontMenuIcon('matrix');
  if (path.includes('mobilemanage')) return toIconfontMenuIcon('phone');
  if (path.includes('networkconfig'))
    return toIconfontMenuIcon('wangluopeizhi-copy');
  if (path.includes('groupmanage')) return toIconfontMenuIcon('grouping');
  if (path.includes('customer')) return 'mdi:account-group';
  // 账号页统一使用菜单 logo_path；未配置 logo 时不再回退成通用「小人」图标
  if (path.includes('account')) return '';
  if (path.includes('application')) return toIconfontMenuIcon('application');
  if (path.includes('aigc')) return toIconfontMenuIcon('AIGC');
  if (path.includes('template')) return toIconfontMenuIcon('liuchengshuoming');
  if (path.includes('sourcematerial')) return toIconfontMenuIcon('duomeiti-');
  if (path.includes('textlibrary')) return toIconfontMenuIcon('text_library');
  if (path.includes('pluginlibrary'))
    return toIconfontMenuIcon('AIchajianbang');
  if (path.includes('activity')) return toIconfontMenuIcon('zhanghaoxinxi');
  if (path.includes('planned')) return toIconfontMenuIcon('down');
  if (path.includes('/task')) return toIconfontMenuIcon('task');
  if (path.includes('systemmanage')) return toIconfontMenuIcon('setUp');
  if (path.includes('device')) return toIconfontMenuIcon('device');
  if (path.includes('wcm') || path.includes('content'))
    return toIconfontMenuIcon('content');
  if (path.includes('network') || path.includes('proxy'))
    return 'mdi:lan-connect';
  if (path.includes('plan')) return 'mdi:clipboard-list';
  if (path.includes('data')) return 'mdi:database';
  if (path.includes('social')) return 'mdi:forum';
  return 'mdi:view-grid';
}

let dynamicLoaded = false;
let firstDynamicPath = '';
/** 顶层动态路由 name，用于切换语言时 removeRoute 再注入 */
let registeredDynamicRouteNames: string[] = [];
/** 动态路由注入后同地址重试次数，避免 hash 模式 matched=0 白屏或死循环 */
const dynamicRouteRetryCount = new Map<string, number>();
const MAX_DYNAMIC_ROUTE_RETRY = 2;

function collectTopLevelRouteNames(routes: RouteRecordRaw[]): string[] {
  return routes.map((r) => String(r.name ?? '')).filter(Boolean);
}

function clearDynamicRoutes() {
  registeredDynamicRouteNames.forEach((name) => {
    if (routerRef?.hasRoute(name)) routerRef.removeRoute(name);
  });
  registeredDynamicRouteNames = [];
  dynamicLoaded = false;
  firstDynamicPath = '';
  dynamicRouteRetryCount.clear();
  useMenuStore().clearMenus();
}

/**
 * 非顶层的「/layout」目录菜单（如 系统管理 → 用户管理 → 社媒账号 里的「用户管理」）只负责分层，
 * 不能再渲染一遍 BasicLayout：嵌套的 BasicLayout 会在内容区里再套一个侧栏/顶栏/标签栏，
 * 让下级页面向右偏移 224px、向下偏移 88px、右侧被裁掉。这里只透传子路由。
 */
const NestedMenuView = defineComponent({
  name: 'NestedMenuView',
  setup() {
    // 与 vben LayoutContent 保持一致：下级页面照样按标签页缓存
    const { getCachedTabs, getExcludeCachedTabs } = storeToRefs(useTabbarStore());
    return () =>
      h(RouterView, null, {
        default: ({ Component, route }: any) =>
          Component
            ? h(
                KeepAlive,
                { exclude: getExcludeCachedTabs.value, include: getCachedTabs.value },
                [h(Component, { key: getTabKey(route) })],
              )
            : null,
      });
  },
});

function normalizePath(path: string) {
  if (!path) return '';
  return path.startsWith('/') ? path : `/${path}`;
}

function filterMenus(menus: BackendMenu[]): BackendMenu[] {
  return menus
    .filter((item) => item.menuType !== 'F' && item.status !== '1')
    .map((item) => ({
      ...item,
      children: item.children ? filterMenus(item.children) : [],
    }))
    .sort((a, b) => (a.orderNum ?? 0) - (b.orderNum ?? 0));
}

function mapMenuToRoute(menu: BackendMenu): null | RouteRecordRaw {
  return mapMenuToRouteWithParent(menu);
}

/** 社媒账号平台子菜单只用于账号页顶部平台筛选，不进入左侧导航（与 socialweb 一致） */
function isAccountPlatformMenu(menu: BackendMenu) {
  const path = normalizePath(menu.path || '');
  return path !== '/Account' && path.startsWith('/Account/');
}

function mapMenuToAccessMenu(
  menu: BackendMenu,
  parents: string[] = [],
): any | null {
  const path = normalizePath(menu.path || '');
  if (!path) return null;
  // 平台子菜单继续保留在菜单树里供账号页筛选使用，但左侧只展示社媒中心
  if (isAccountPlatformMenu(menu)) return null;
  // visible=1 的菜单仅保留路由，不进入侧边导航
  if (menu.status === '1' || menu.visible === '1') return null;

  const children = (menu.children || [])
    .map((child) => mapMenuToAccessMenu(child, [...parents, path]))
    .filter(Boolean) as any[];

  const logoIcon = formatProcessUrl(menu.logoPath || '');
  return {
    children,
    icon: logoIcon || resolveMenuIcon(menu),
    name: menu.meta?.title || `menu-${menu.menuId}`,
    order: menu.orderNum ?? 0,
    parent: parents[parents.length - 1],
    parents,
    path,
    show: menu.status !== '1' && menu.visible !== '1',
  };
}

function mapMenuToRouteWithParent(
  menu: BackendMenu,
  parentPath = '',
  inheritedAppId?: number | string,
): null | RouteRecordRaw {
  const fullPath = normalizePath(menu.path || '');
  if (!fullPath) return null;
  // 已隐藏的菜单不注册路由，避免旧标签/旧路径残留空组件
  if (menu.status === '1' || menu.visible === '1') return null;

  const path =
    parentPath && fullPath.startsWith(`${parentPath}/`)
      ? fullPath.slice(parentPath.length + 1)
      : fullPath;

  const routePath = path || fullPath;
  const absolutePath = normalizePath(fullPath);
  if (!routePath) return null;

  const isLayout = menu.component === '/layout';
  const currentAppId = menu.appId ?? inheritedAppId;
  const menuMeta = menu.meta || {};
  const routeName = `menu-${menu.menuId}`;
  // 空 activePath 时侧栏用 ?? 不会回退到 route.path，导致社媒账号等页不高亮
  const activePath =
    (typeof menuMeta.activePath === 'string' && menuMeta.activePath) ||
    absolutePath;
  const route: RouteRecordRaw = {
    path: routePath,
    name: routeName,
    component: isLayout
      ? parentPath
        ? NestedMenuView
        : AppBasicLayout
      : wrapMenuRouteComponent(routeName),
    meta: {
      ...menuMeta,
      title: menu.meta?.title,
      perms: menu.perms || '',
      rawComponent: menu.component || '',
      fullPath: absolutePath,
      activePath,
      appId: currentAppId,
      originId: currentAppId ?? menu.meta?.originId,
      keepAlive: resolveMenuRouteKeepAlive(isLayout, menuMeta),
    },
  };

  /** 顶层叶子菜单（如「任务」「社媒账号」，component 不是 /layout）必须套一层 BasicLayout，否则页面渲染在布局之外，侧栏/顶栏全部消失 */
  if (!parentPath && !isLayout && !menu.children?.length) {
    return {
      path: routePath,
      name: `${routeName}-shell`,
      component: AppBasicLayout,
      meta: { ...route.meta, keepAlive: false },
      children: [{ ...route, path: '' }],
    };
  }

  if (menu.children?.length) {
    const children = menu.children
      .map((child) =>
        mapMenuToRouteWithParent(child, absolutePath, currentAppId),
      )
      .filter((item): item is RouteRecordRaw => !!item);
    if (children.length > 0) {
      (route as any).children = children;
      if (isLayout) {
        (route as any).redirect = normalizePath(menu.children[0]?.path || '');
      }
    }
  }

  return route;
}

function getFullPathFromRoute(route: RouteRecordRaw): string {
  const metaPath = (route.meta as Record<string, any> | undefined)?.fullPath;
  if (typeof metaPath === 'string' && metaPath) return metaPath;
  return normalizePath(String(route.path || ''));
}

function pickFirstPath(routes: RouteRecordRaw[]): string {
  for (const route of routes) {
    const fullPath = getFullPathFromRoute(route);
    if (fullPath && fullPath !== APP_LOGIN_PATH) {
      return fullPath;
    }
    if (route.children?.length) {
      const childPath = pickFirstPath(route.children);
      if (childPath) return childPath;
    }
  }
  return '';
}

let routerRef: null | Router = null;

const PLATFORM_APP_ID = 15;
const PLATFORM_PREFIX = '/platform';
let socialAccessMenus: any[] = [];
let platformAccessMenus: any[] = [];
let platformHome = '';
let activeMode: 'platform' | 'social' = 'social';

/** platform 菜单的 path 统一挂到 /platform 下，并保证子路径落在父路径之下（避免与社媒菜单、父级同名冲突） */
function prefixPlatformPaths(menus: BackendMenu[], parent = PLATFORM_PREFIX): BackendMenu[] {
  return menus.map((m) => {
    const raw = normalizePath(m.path || '');
    const last = raw.split('/').filter(Boolean).pop() || `m${m.menuId}`;
    let path = `${parent}/${last}`;
    if (path === parent) path = `${parent}/index`;
    return { ...m, appId: PLATFORM_APP_ID, children: m.children ? prefixPlatformPaths(m.children, path) : [], path };
  });
}

export function getPlatformHome() { return platformHome; }
export function getSocialHome() { return firstDynamicPath; }

/** 侧栏随当前所在项目切换：在 platform 路由里显示 platform 菜单，否则显示社媒菜单 */
export function syncSidebarMode(mode: 'platform' | 'social') {
  if (mode === activeMode) return;
  activeMode = mode;
  useAccessStore().setAccessMenus(
    mode === 'platform' ? platformAccessMenus : socialAccessMenus,
  );
}

async function ensureDynamicRoutes() {
  if (!routerRef || dynamicLoaded) return;
  const accessStore = useAccessStore();
  let menuTree: BackendMenu[] = [];
  try {
    menuTree = (await getMenuTreeApi(4)) as BackendMenu[];
  } catch {
    // 401 等已在 request 拦截器清 token；菜单拉取失败时重置动态路由状态
    clearDynamicRoutes();
    return;
  }
  useMenuStore().setMenus(menuTree);
  const filteredMenus = filterMenus(menuTree);
  const dynamicRoutes = filteredMenus
    .map(mapMenuToRoute)
    .filter((item): item is RouteRecordRaw => !!item);
  const accessMenus = filteredMenus
    .map((menu) => mapMenuToAccessMenu(menu))
    .filter(Boolean) as any[];

  // platform 项目的菜单：OneCloud 没授权时服务端返回空
  let platformTree: BackendMenu[] = [];
  try {
    platformTree = ((await getMenuTreeApi(PLATFORM_APP_ID)) as BackendMenu[]) || [];
  } catch {
    platformTree = [];
  }
  const platformMenus = filterMenus(prefixPlatformPaths(filterMenus(platformTree)));
  const platformRoutes = platformMenus
    .map(mapMenuToRoute)
    .filter((item): item is RouteRecordRaw => !!item);
  platformAccessMenus = platformMenus.map((menu) => mapMenuToAccessMenu(menu)).filter(Boolean) as any[];
  platformHome = pickFirstPath(platformRoutes);
  socialAccessMenus = accessMenus;
  activeMode = 'social';

  const allRoutes = [...dynamicRoutes, ...platformRoutes];
  allRoutes.forEach((route) => routerRef!.addRoute(route));
  registeredDynamicRouteNames = collectTopLevelRouteNames(allRoutes);
  accessStore.setAccessRoutes(allRoutes);
  accessStore.setAccessMenus(accessMenus);
  accessStore.setIsAccessChecked(true);
  firstDynamicPath = pickFirstPath(dynamicRoutes);
  dynamicLoaded = true;
}

export async function preloadDynamicRoutes() {
  const accessStore = useAccessStore();
  if (!accessStore.accessToken) return;
  await ensureDynamicRoutes();
}

/** 登录成功后解析跳转地址：注入动态路由后返回首页菜单路径 */
export async function resolvePostLoginPath(): Promise<string> {
  await ensureDynamicRoutes();

  if (firstDynamicPath && firstDynamicPath !== APP_LOGIN_PATH) {
    return firstDynamicPath;
  }

  // 菜单拉取成功但一个都没有：账号没被分配菜单，去「无权限」页，而不是停在登录页没反应
  return dynamicLoaded ? NO_ACCESS_PATH : APP_LOGIN_PATH;
}

function createRouterGuard(router: Router) {
  routerRef = router;
  setupRouteLoadedGuard(router);

  router.beforeEach(async (to) => {
    const accessStore = useAccessStore();
    const userStore = useUserStore();
    const authStore = useAuthStore();
    const hasToken = !!accessStore.accessToken;

    // 白名单页面（如项目遥控器）：无需登录/token 校验，直接放行
    if (ROUTER_WHITE_LIST.includes(to.path)) {
      return true;
    }

    if (!hasToken) {
      clearDynamicRoutes();
      if (to.path !== APP_LOGIN_PATH) {
        return { path: APP_LOGIN_PATH };
      }
      return true;
    }

    if (hasToken && to.path === APP_LOGIN_PATH) {
      const target = await resolvePostLoginPath();
      if (target !== APP_LOGIN_PATH) {
        return { path: target, replace: true };
      }
      return true;
    }

    if (hasToken) {
      // 导航前确保字典数据就绪（token 有效时仅请求一次，有缓存时同步短路零延迟），
      // 与动态路由注入并行进行，避免页面 onMounted 一次性读取字典时拿到空数据。
      await Promise.all([
        useDictStore().fetchDictInfo().catch(() => undefined),
        ensureDynamicRoutes(),
      ]);

      // 刷新后直接进入动态路由地址时，首次匹配可能为空，注入后重试当前地址
      if (to.matched.length === 0 && to.path !== APP_LOGIN_PATH) {
        const resolved = router.resolve(to.fullPath);
        if (resolved.matched.length > 0) {
          const retryKey = to.fullPath || to.path;
          const tried = dynamicRouteRetryCount.get(retryKey) ?? 0;
          if (tried < MAX_DYNAMIC_ROUTE_RETRY) {
            dynamicRouteRetryCount.set(retryKey, tried + 1);
            return {
              path: to.path,
              query: to.query,
              hash: to.hash,
              replace: true,
            };
          }
          dynamicRouteRetryCount.delete(retryKey);
          return {
            path: resolved.path,
            query: resolved.query,
            hash: resolved.hash,
            replace: true,
          };
        }
        if (firstDynamicPath && firstDynamicPath !== APP_LOGIN_PATH) {
          return { path: firstDynamicPath, replace: true };
        }
        // 菜单是空的（没被分配）：去「无权限」页
        if (dynamicLoaded) return { path: NO_ACCESS_PATH, replace: true };
        // 有 token 但动态路由未注入，清登录态避免反复重定向
        clearAccessTokenAndCookies(accessStore);
        clearDynamicRoutes();
        resetAllStores();
        return { path: APP_LOGIN_PATH, replace: true };
      }

      if (to.path === '/') {
        if (firstDynamicPath && firstDynamicPath !== APP_LOGIN_PATH) {
          return { path: firstDynamicPath, replace: true };
        }
        return { path: dynamicLoaded ? NO_ACCESS_PATH : APP_LOGIN_PATH, replace: true };
      }
      syncSidebarMode(
        to.matched.some((r) => Number(r.meta?.appId) === PLATFORM_APP_ID) ? 'platform' : 'social',
      );
      let userInfo = userStore.userInfo;
      if (!userInfo) {
        userInfo = await authStore.fetchUserInfo().catch(async () => {
          clearAccessTokenAndCookies(accessStore);
          clearDynamicRoutes();
          resetAllStores();
          return null;
        });
        if (!userInfo && to.path !== APP_LOGIN_PATH) {
          return { path: APP_LOGIN_PATH, replace: true };
        }
      }
    }

    return true;
  });
}

export { clearDynamicRoutes, createRouterGuard };
