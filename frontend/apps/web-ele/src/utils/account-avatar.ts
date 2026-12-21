import { formatProcessUrl } from './asset-url';

const IMAGE_FILE = /\.(?:avif|bmp|gif|ico|jpe?g|png|svg|webp)$/i;

/** 历史头像可能是用户名，也可能已被拼成 /用户名 或带域名的地址。 */
export function resolveAccountAvatarSrc(
  value?: null | string,
  account?: string,
): string {
  const raw = typeof value === 'string' ? value.trim() : '';
  if (!raw) return '';
  if (/^(?:data:image\/|blob:)/i.test(raw)) return raw;

  try {
    const url = new URL(raw, 'https://avatar.local');
    if (!['http:', 'https:'].includes(url.protocol)) return '';

    const path = decodeURIComponent(url.pathname).replaceAll(/^\/+|\/+$/g, '');
    if (!path) return '';
    // 只检查根路径下的名字，避免误拦以账号命名的 OSS 多级路径。
    if (!path.includes('/')) {
      const name = path.replace(/^@/, '').toLowerCase();
      const username = account?.trim().replace(/^@/, '').toLowerCase();
      if (name === username) return '';
      // 裸用户名不能当文件名。已知账号时允许不同名的无扩展名资源地址。
      if (!IMAGE_FILE.test(path) && (!raw.includes('/') || !username)) {
        return '';
      }
    }
    return formatProcessUrl(raw) || '';
  } catch {
    return '';
  }
}
