const LEGACY_CLOUD_TOKEN_KEY = 'cloud-token';

/** 同 host 跨端口会共享 cookie，启动/登出时一并清理已知 key */
const KNOWN_CLOUD_TOKEN_KEYS = [
  LEGACY_CLOUD_TOKEN_KEY,
  `${LEGACY_CLOUD_TOKEN_KEY}-18443`,
];

function readCookie(key: string): null | string {
  const prefix = `${key}=`;
  for (const item of document.cookie.split('; ')) {
    if (item.startsWith(prefix)) {
      return decodeURIComponent(item.slice(prefix.length));
    }
  }
  return null;
}

function writeCookie(key: string, value: string, expires: Date) {
  document.cookie = `${key}=${value};expires=${expires.toUTCString()};path=/`;
}

function clearCookieKey(key: string) {
  writeCookie(key, '', new Date(0));
}

/** 读取 cloud-token（优先标准 key，兼容带端口后缀 key） */
export function getCloudTokenFromCookie(): null | string {
  for (const key of KNOWN_CLOUD_TOKEN_KEYS) {
    const token = readCookie(key);
    if (token) return token;
  }
  const port = location.port;
  if (port && port !== '443' && port !== '80') {
    const token = readCookie(`${LEGACY_CLOUD_TOKEN_KEY}-${port}`);
    if (token) return token;
  }
  return null;
}

/**
 * pinia 无 token 时从 cloud-token 恢复登录态（云手机 → 社媒跳转、刷新）。
 * 与旧项目 permission.js 一致。
 */
export function restoreAccessTokenFromCloudCookie(accessStore: {
  accessToken: null | string;
  setAccessToken: (token: null | string) => void;
}) {
  if (accessStore.accessToken) return;
  const token = getCloudTokenFromCookie();
  if (token) {
    accessStore.setAccessToken(token);
  }
}

/**
 * cloud-token 与社媒 accessToken 为同一 token，供 /mobile_web 与社媒共享登录态。
 * 启动时恢复到 pinia；API Authorization 仍只读 accessStore，不直接读 cookie。
 */
export function clearAllCloudTokenCookies() {
  const keys = new Set<string>(KNOWN_CLOUD_TOKEN_KEYS);
  const port = location.port;
  if (port && port !== '443' && port !== '80') {
    keys.add(`${LEGACY_CLOUD_TOKEN_KEY}-${port}`);
  }
  keys.forEach(clearCookieKey);
}

/** 供 /mobile_web 云手机读取（key=cloud-token，path=/） */
export function setLegacyCloudTokenCookie(token: string) {
  if (!token) return;
  const expires = new Date();
  expires.setDate(expires.getDate() + 7);
  writeCookie(LEGACY_CLOUD_TOKEN_KEY, encodeURIComponent(token), expires);
}

/** 与 web-ele 一致：path=/、key=cloud-token，供 /mobile_web 读取 */
export function setCloudTokenCookie(token: string) {
  setLegacyCloudTokenCookie(token);
}

/** 打开云手机前写入 cookie（与 web-ele CloudPhoneLink 一致） */
export function syncCloudTokenForMobileWeb(token: string) {
  setCloudTokenCookie(token);
}

/** 已登录时把 pinia token 写入 cloud-token 供云手机；未登录时不写入。 */
export function syncCloudTokenFromAccessStore(token: null | string | undefined) {
  if (token) {
    setCloudTokenCookie(token);
  }
}

/** @deprecated 请用 clearAllCloudTokenCookies */
export function clearCloudTokenCookie() {
  clearAllCloudTokenCookies();
}

/**
 * 退出 / 401 等清除登录态：pinia token 与 cloud-token cookie 必须同时清。
 */
export function clearAccessTokenAndCookies(accessStore: {
  setAccessToken: (token: null | string) => void;
}) {
  clearAllCloudTokenCookies();
  accessStore.setAccessToken(null);
}
