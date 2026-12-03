interface OpenWindowOptions {
  noopener?: boolean;
  noreferrer?: boolean;
  target?: '_blank' | '_parent' | '_self' | '_top' | string;
}

/**
 * 新窗口打开URL。
 *
 * @param url - 需要打开的网址。
 * @param options - 打开窗口的选项。
 */
function openWindow(url: string, options: OpenWindowOptions = {}): void {
  const { noopener = true, noreferrer = true, target = '_blank' } = options;

  const features = [noopener && 'noopener=yes', noreferrer && 'noreferrer=yes']
    .filter(Boolean)
    .join(',');

  window.open(url, target, features);
}

const DEPLOY_PREFIXES = ['social_web_v2', 'social_web'];

function splitRoutePath(path: string): [string, string] {
  const qIndex = path.indexOf('?');
  if (qIndex === -1) {
    return [path, ''];
  }
  return [path.slice(0, qIndex), path.slice(qIndex)];
}

function normalizeDeployPathname(pathname: string): string {
  const normalized = pathname.replace(/\/index\.html$/i, '') || '/';
  if (normalized === '/') {
    return '/';
  }
  return normalized.endsWith('/') ? normalized : `${normalized}/`;
}

function isHashRouterMode(): boolean {
  return location.hash.startsWith('#/');
}

/** Hash 模式：pathname 只保留部署目录 */
function getHashDeployPathname(): string {
  const pathname = location.pathname.replace(/\/index\.html$/i, '');

  for (const prefix of DEPLOY_PREFIXES) {
    if (
      pathname === `/${prefix}` ||
      pathname === `/${prefix}/` ||
      pathname.startsWith(`/${prefix}/`)
    ) {
      return normalizeDeployPathname(`/${prefix}`);
    }
  }

  // hash 路由下 pathname 不应含业务路径；异常（history+hash 混用）时回退根路径
  if (!pathname || pathname === '/') {
    return '/';
  }
  return '/';
}

/** History 模式：pathname = 部署 base + 路由 */
function getHistoryDeployBase(): string {
  const pathname = location.pathname.replace(/\/index\.html$/i, '');

  for (const prefix of DEPLOY_PREFIXES) {
    if (pathname === `/${prefix}` || pathname.startsWith(`/${prefix}/`)) {
      return `/${prefix}`;
    }
  }

  return '/';
}

function joinDeployAndRoute(base: string, routePath: string): string {
  const route = routePath.startsWith('/') ? routePath : `/${routePath}`;
  if (!base || base === '/') {
    return route;
  }
  return `${base.replace(/\/$/, '')}${route}`;
}

/**
 * 在新窗口中打开路由（Tab 的 fullPath）。
 * Hash / History 两种路由模式分别拼 URL，避免 pathname 与 hash 重复。
 */
function openRouteInNewWindow(path: string) {
  if (/^https?:\/\//i.test(path)) {
    openWindow(path, { target: '_blank' });
    return;
  }

  if (path.includes('#')) {
    openWindow(
      path.startsWith('/')
        ? `${location.origin}${path}`
        : `${location.origin}/${path}`,
      { target: '_blank' },
    );
    return;
  }

  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  const [routeOnly, routeSearch] = splitRoutePath(normalizedPath);
  const url = new URL(location.origin);

  if (isHashRouterMode()) {
    url.pathname = getHashDeployPathname();
    url.hash = `#${routeOnly}${routeSearch}`;
    url.search = '';
  } else {
    url.pathname = joinDeployAndRoute(getHistoryDeployBase(), routeOnly);
    url.search = routeSearch.startsWith('?') ? routeSearch.slice(1) : '';
    url.hash = '';
  }

  openWindow(url.toString(), { target: '_blank' });
}

export { openRouteInNewWindow, openWindow };
