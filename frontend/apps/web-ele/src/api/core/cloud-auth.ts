/**
 * 平台账号登录 / 注册 / 找回密码（本机后端 /auth/cloud/** 转发到平台，见 LiteCloudAuthController）。
 * 用 fetch 而不是 requestClient：平台的错误是 {code,message}，要按 code 分支，不能被拦截器当成「登录过期」。
 */
export interface CloudResult<T = any> {
  ok: boolean;
  status: number;
  data: T;
  /** 平台错误体里的稳定机读码（如 registration_closed / consent_required / conflict） */
  code: string;
  message: string;
}

const BASE = '/auth/cloud';

async function call<T = any>(method: 'GET' | 'POST', path: string, body?: unknown): Promise<CloudResult<T>> {
  try {
    const r = await fetch(BASE + path, {
      method,
      headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const text = await r.text();
    let data: any = null;
    try {
      data = text ? JSON.parse(text) : null;
    } catch {
      data = null;
    }
    const ok = r.ok && !(data && typeof data.code === 'number' && data.code >= 400);
    return {
      ok,
      status: r.status,
      data: data as T,
      code: String(data?.code ?? (ok ? '' : r.status)),
      message: String(data?.message ?? data?.msg ?? ''),
    };
  } catch {
    return { ok: false, status: 0, data: null as any, code: 'network', message: '无法连接本机服务' };
  }
}

export type CloudRealm = 'business' | 'consumer';
/**
 * 生成平台授权地址。mode='browser' 表示要在系统浏览器里登录：回调落在浏览器里，
 * 应用要靠 cloudPendingApi 轮询领取结果（桌面外壳会把非本机地址的跳转交给默认浏览器）。
 */
export const cloudStartApi = (realm: CloudRealm, hint?: string, mode: 'app' | 'browser' = 'app') =>
  call<{ url: string }>('GET', `/start?realm=${realm}&mode=${mode}${hint ? `&hint=${encodeURIComponent(hint)}` : ''}`);
/** 浏览器登录的结果：后台登录完成后在这里领取一次（ticket 换本机会话，error 显示原因） */
export const cloudPendingApi = () => call<{ error?: string; ticket?: string }>('GET', '/pending');
export interface CloudLoginBody { realm: CloudRealm; username?: string; password?: string; consent?: boolean; session?: string; otp?: string }
/** code=202 且 step='otp' 表示账号开了二次验证：带着返回的 session 和验证码再调一次 */
export const cloudLoginApi = (body: CloudLoginBody) => call<{ code?: number; msg?: string; session?: string; step?: string; token?: string }>('POST', '/login', body);
export const cloudExchangeApi = (ticket: string) => call<{ token: string }>('POST', '/exchange', { ticket });
export const cloudIdentityApi = () => call<{ account?: string; bound: boolean; realm?: CloudRealm }>('GET', '/identity');
export const cloudDocumentsApi = () => call<{ termsVersion: string; privacyVersion: string }>('GET', '/register/documents');
export const cloudRegisterStartApi = (body: Record<string, unknown>) => call('POST', '/register/start', body);
export const cloudRegisterCompleteApi = (body: Record<string, unknown>) => call('POST', '/register/complete', body);
export const cloudForgotApi = (identifier: string) => call('POST', '/password/forgot', { identifier });
export const cloudForgotSelfApi = () => call('POST', '/password/forgot-self');
export const cloudResetSelfApi = (body: Record<string, unknown>) => call('POST', '/password/reset-self', body);
export const cloudResetApi = (body: Record<string, unknown>) => call('POST', '/password/reset', body);

/** 密码规则：10–128 位，含大小写字母、数字和符号（与平台一致，先在前端拦一道） */
export function passwordProblem(p: string): string {
  if (p.length < 10) return '密码至少 10 位';
  if (p.length > 128) return '密码最多 128 位';
  if (!/[a-z]/.test(p) || !/[A-Z]/.test(p)) return '密码需同时包含大写和小写字母';
  if (!/\d/.test(p)) return '密码需包含数字';
  if (!/[^A-Za-z0-9]/.test(p)) return '密码需包含符号';
  return '';
}

/** 把平台错误码翻成人话；拿不到就用平台自己的 message */
export function cloudErrorText(r: CloudResult): string {
  switch (r.code) {
    case 'registration_closed': return '平台暂未开放注册';
    case 'consent_required': return '请先勾选并同意服务条款和隐私政策';
    case 'platform_unreachable':
    case 'network': return '无法连接平台，请检查网络后重试';
    default: break;
  }
  if (r.status === 429) return r.message || '操作太频繁，请稍后再试';
  return r.message || `请求失败（${r.status || '网络错误'}）`;
}
