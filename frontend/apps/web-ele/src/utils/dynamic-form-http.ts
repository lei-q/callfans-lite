/** 解析动态表单配置的 httpUrl（path + query） */
export function splitHttpUrl(rawUrl?: string) {
  if (!rawUrl) return { params: {} as Record<string, string>, path: '' };
  const [path, query] = rawUrl.split('?');
  const params: Record<string, string> = {};
  if (query) {
    query.split('&').forEach((pair) => {
      const [key, value] = pair.split('=');
      if (!key) return;
      params[key] = value ? decodeURIComponent(value) : '';
    });
  }
  return { params, path: path || '' };
}

export function resolveRequestPath(path: string, fallback = '/oss/upload') {
  if (!path) return fallback;
  return path.startsWith('/') ? path : `/${path}`;
}
