/**
 * 标准化处理URL地址
 * @param {string} url - 需要处理的原始URL
 * @param {object} [options] - 配置选项
 * @param {string} [options.overrideOrigin] - 强制替换的origin
 * @param {boolean} [options.ssrMode=false] - 是否开启服务端渲染模式
 * @returns {string} 处理后的完整URL
 */
export const formatProcessUrl = (
  url?: string,
  options: { overrideOrigin?: string; ssrMode?: boolean } = {},
) => {
  // 空值处理
  if (!url?.length) return url;

  // 1. Base64数据和Blob URL直接返回
  if (url.startsWith('data:') || url.startsWith('blob:')) return url;

  // 2. 获取当前 origin（兼容 SSR 环境）
  let currentOrigin = '';
  if (!options.ssrMode && typeof window !== 'undefined') {
    currentOrigin = window.location.origin;
  }

  // 开发环境走 Vite 代理相对路径，避免直链测试域名触发证书错误
  if (import.meta.env.DEV && !options.overrideOrigin) {
    if (url.startsWith('http://') || url.startsWith('https://')) {
      return toProxyUrl(url);
    }
    return url.startsWith('/') ? url : `/${url}`;
  }

  // 3. 使用自定义origin优先级最高
  if (options.overrideOrigin) {
    currentOrigin = options.overrideOrigin.endsWith('/')
      ? options.overrideOrigin.slice(0, -1)
      : options.overrideOrigin;
  }

  // 4. 处理合法URL
  try {
    const urlObj = new URL(url);
    return currentOrigin
      ? `${currentOrigin}${urlObj.pathname}${urlObj.search}${urlObj.hash}`
      : url;
  } catch {
    // 非标准URL继续处理
  }

  // 5. 路径标准化处理
  const normalizedPath = url.startsWith('/') ? url : `/${url}`;

  return currentOrigin ? `${currentOrigin}${normalizedPath}` : normalizedPath;
};

/** 图片地址处理（按上面的统一逻辑） */
export const formatAssetImageUrl = (url?: string) => formatProcessUrl(url);

/**
 * 将完整 CDN URL 转为 Vite 代理相对路径，规避 CORS
 * 例：https://test.callfansai.cn/social/oss/xxx.jpg → /social/oss/xxx.jpg
 */
const PROXY_PREFIXES = [
  '/social/', '/platform/', '/auth/', '/cloud/', '/api/', '/mcc/',
];

export const toProxyUrl = (url: string): string => {
  if (!url) return url;
  if (url.startsWith('/') || url.startsWith('blob:') || url.startsWith('data:')) {
    return url;
  }

  // 相对路径 social/oss/... → /social/oss/...
  if (!url.includes('://')) {
    return url.startsWith('/') ? url : `/${url}`;
  }

  // 用 URL 解析提取 pathname（比 indexOf 更可靠）
  try {
    const u = new URL(url);
    for (const prefix of PROXY_PREFIXES) {
      if (u.pathname.startsWith(prefix)) {
        return u.pathname + u.search + u.hash;
      }
    }
  } catch {
    // 解析失败 → 降级为 indexOf
  }

  // 降级：indexOf 子串匹配
  for (const prefix of ['/social/', '/platform/', '/auth/', '/cloud/']) {
    const idx = url.indexOf(prefix);
    if (idx !== -1) return url.slice(idx);
  }

  return url;
};
