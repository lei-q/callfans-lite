/** 设备工具接口的小封装（Lite 后端 /social/lite/device/{id}/…，带登录令牌）。 */
import { useAccessStore } from '@vben/stores';

export interface ToolsResult<T = unknown> {
  code: number;
  data?: T;
  msg: string;
}

function headers(json = true): Record<string, string> {
  const t = useAccessStore().accessToken;
  const h: Record<string, string> = t
    ? { Authorization: t.startsWith('Bearer ') ? t : `Bearer ${t}` }
    : {};
  if (json) h['Content-Type'] = 'application/json';
  return h;
}

export const deviceBase = (id: number | string) => `/social/lite/device/${id}`;

/** 安装包历史 / 常用 App 等不带设备 id 的接口，同一个前缀 */
const liteBase = '/social/lite/device';

export interface ApkLibItem {
  appIcon: string;
  appName: string;
  fileName: string;
  id: string;
  installCount: number;
  lastUsedAt: number;
  often: boolean;
  packageName: string;
  size: number;
  uploadedAt: number;
  versionName: string;
}

async function parse<T>(r: Response): Promise<ToolsResult<T>> {
  const j = await r
    .json()
    .catch(() => ({ code: r.status, msg: `请求失败（${r.status}）` }));
  return {
    code: Number(j.code ?? r.status),
    data: j.data,
    msg: String(j.msg ?? ''),
  };
}

export async function toolsGet<T>(
  id: number | string,
  path: string,
  params: Record<string, string> = {},
) {
  const qs = new URLSearchParams(params).toString();
  return parse<T>(
    await fetch(`${deviceBase(id)}${path}${qs ? `?${qs}` : ''}`, {
      headers: headers(false),
    }),
  );
}

export async function toolsPost<T>(
  id: number | string,
  path: string,
  body: unknown,
) {
  return parse<T>(
    await fetch(`${deviceBase(id)}${path}`, {
      body: JSON.stringify(body),
      headers: headers(),
      method: 'POST',
    }),
  );
}

export async function toolsUpload<T>(
  id: number | string,
  path: string,
  form: FormData,
) {
  return parse<T>(
    await fetch(`${deviceBase(id)}${path}`, {
      body: form,
      headers: headers(false),
      method: 'POST',
    }),
  );
}

export async function liteGet<T>(path: string) {
  return parse<T>(
    await fetch(`${liteBase}${path}`, { headers: headers(false) }),
  );
}

export async function litePost<T>(path: string, body: unknown) {
  return parse<T>(
    await fetch(`${liteBase}${path}`, {
      body: JSON.stringify(body),
      headers: headers(),
      method: 'POST',
    }),
  );
}

export async function liteDelete<T>(path: string) {
  return parse<T>(
    await fetch(`${liteBase}${path}`, {
      headers: headers(false),
      method: 'DELETE',
    }),
  );
}

/** 带令牌下载（浏览器直接打开链接带不上 Authorization，所以先 fetch 成 blob 再保存） */
export async function downloadBlob(url: string, fileName: string) {
  const r = await fetch(url, { headers: headers(false) });
  if (!r.ok) throw new Error(`下载失败（${r.status}）`);
  const blob = await r.blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = fileName;
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
}
