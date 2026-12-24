import type { RequestClientOptions } from '@vben/request';

import { preferences } from '@vben/preferences';
import { authenticateResponseInterceptor, RequestClient } from '@vben/request';
import { resetAllStores, useAccessStore } from '@vben/stores';

import { ElMessage } from 'element-plus';

import {
  emitErrorSolve,
  hasErrorSolveHandler,
  type ErrorSolveContext,
} from '#/components/AiSolve/error-solve-bus';
import {
  recentClientLogs,
  recordClientLog,
} from '#/components/AiSolve/error-log-buffer';

const SENSITIVE_KEY =
  /(password|passwd|pwd|cookie|token|secret|api[-_]?key|authorization|credential|private[-_]?key|access[-_]?key|username)/i;

function cleanContextString(v: string): string {
  let s = v
    .replace(/(:\/\/[^:/@\s]+):[^@/\s]+@/gi, '$1:***@')
    .replace(
      /((?:password|passwd|pwd|token|secret|api[_-]?key|access[_-]?key)=)[^&\s"']+/gi,
      '$1***',
    );
  if (s.length > 500) s = `${s.slice(0, 500)}…`;
  return s;
}

function sanitizeForContext(value: any, depth = 0): any {
  if (value === null || value === undefined) return value;
  if (typeof value === 'string') return cleanContextString(value);
  if (typeof value === 'number' || typeof value === 'boolean') return value;
  if (depth >= 3) return '…';
  if (typeof FormData !== 'undefined' && value instanceof FormData)
    return '[FormData]';
  if (typeof Blob !== 'undefined' && value instanceof Blob) return '[文件]';
  if (Array.isArray(value))
    return value.slice(0, 20).map((item) => sanitizeForContext(item, depth + 1));
  if (typeof value === 'object') {
    const out: Record<string, any> = {};
    let count = 0;
    for (const [k, v] of Object.entries(value)) {
      if (count++ >= 40) break;
      out[k] = SENSITIVE_KEY.test(k) ? '***' : sanitizeForContext(v, depth + 1);
    }
    return out;
  }
  return String(value);
}

function getHeader(headers: any, name: string): string | undefined {
  if (!headers) return undefined;
  if (typeof headers.get === 'function') {
    const v = headers.get(name);
    if (v) return String(v);
  }
  const key = Object.keys(headers).find(
    (k) => k.toLowerCase() === name.toLowerCase(),
  );
  const v = key ? headers[key] : undefined;
  if (Array.isArray(v)) return v[0] ? String(v[0]) : undefined;
  return v === undefined || v === null ? undefined : String(v);
}

function joinApiPath(config: any): string {
  const base = String(config?.baseURL ?? '');
  const url = String(config?.url ?? '');
  if (!base) return url;
  if (base.startsWith('http://') || base.startsWith('https://')) {
    try {
      const b = base.replace(/\/+$/, '');
      if (/^https?:\/\//i.test(url)) return url;
      return `${b}/${url.replace(/^\/+/, '')}`;
    } catch {
      return `${base}${url}`;
    }
  }
  return `${base.replace(/\/+$/, '')}/${url.replace(/^\/+/, '')}`;
}

function currentPagePath(): string {
  try {
    const hash = window.location.hash || '';
    if (hash) {
      const path = hash.replace(/^#/, '').split('?')[0];
      return path || '/';
    }
    return window.location.pathname || '/';
  } catch {
    return '';
  }
}

function buildErrorContext(
  message: string,
  config: any,
  response: any,
  responseData?: any,
): ErrorSolveContext | undefined {
  try {
    const apiPath = joinApiPath(config || response?.config || {});
    const requestId =
      getHeader(response?.headers, 'x-request-id') ||
      getHeader(response?.config?.headers, 'x-request-id');
    const httpStatus = response?.status;
    const bizCodeRaw =
      responseData && typeof responseData === 'object'
        ? responseData.code
        : undefined;
    const method = String(
      config?.method || response?.config?.method || 'GET',
    ).toUpperCase();
    const rawParams = {
      data: config?.data ?? response?.config?.data,
      query: config?.params ?? response?.config?.params,
    };
    const params = sanitizeForContext(rawParams);
    let paramsStr = JSON.stringify(params);
    if (paramsStr && paramsStr.length > 2200)
      paramsStr = JSON.stringify({ truncated: paramsStr.slice(0, 2200) });
    return {
      apiPath,
      bizCode:
        bizCodeRaw === undefined || bizCodeRaw === null
          ? undefined
          : String(bizCodeRaw),
      httpStatus: typeof httpStatus === 'number' ? httpStatus : undefined,
      message,
      method,
      pagePath: currentPagePath(),
      pageTitle: typeof document === 'undefined' ? '' : document.title,
      params: JSON.parse(paramsStr || '{}'),
      requestId,
      time: new Date().toISOString(),
      clientLogs: recentClientLogs(),
    };
  } catch {
    return undefined;
  }
}

function shouldOfferAiSolve(ctx: ErrorSolveContext): boolean {
  if (!ctx?.message) return false;
  const status = ctx.httpStatus;
  if (status === 401 || status === 403) return false;
  const code = String(ctx.bizCode ?? '');
  if (code === '401' || code === '403') return false;
  if (/^unauthorized$/i.test(ctx.message.trim())) return false;
  if (ctx.apiPath?.includes('/lite/ai/')) return false;
  if (ctx.apiPath?.includes('/auth/')) return false;
  return true;
}

/** 相同错误短时间只弹一次（例如主机不可达/证书校验失败时页面并发多个请求，避免刷屏）。 */
const lastErrorToast = new Map<string, number>();
function showErrorToast(msg: string, ctx?: ErrorSolveContext) {
  const now = Date.now();
  const last = lastErrorToast.get(msg) || 0;
  if (now - last < 1500) return;
  lastErrorToast.set(msg, now);
  if (lastErrorToast.size > 50) {
    for (const [key, at] of lastErrorToast) {
      if (now - at > 10_000) lastErrorToast.delete(key);
    }
  }
  if (ctx) {
    recordClientLog(
      'api',
      `${ctx.method || ''} ${ctx.apiPath || ''} ${ctx.httpStatus || ''} ${ctx.bizCode || ''} ${ctx.message}`,
    );
    ctx.clientLogs = recentClientLogs();
  }
  if (
    ctx &&
    shouldOfferAiSolve(ctx) &&
    hasErrorSolveHandler()
  ) {
    emitErrorSolve(ctx);
    return;
  }
  ElMessage.error(msg);
}

import { APP_LOGIN_PATH } from '#/constants/auth';
import { clearDynamicRoutes } from '#/router/guard';
import { getAppRouter } from '#/utils/app-router';
import { clearAccessTokenAndCookies } from '#/utils/cloud-token';

const authBaseURL = import.meta.env.VITE_GLOB_AUTH_API_URL || '/auth';
const socialBaseURL = import.meta.env.VITE_GLOB_SOCIAL_API_URL || '/social';
const platformBaseURL = import.meta.env.VITE_GLOB_OTHER_API_URL || '/platform';
const mccApiBaseURL = import.meta.env.VITE_GLOB_MCC_API_URL || '/cloud/mcc/api';
/** app/page、record、install、unload、del 等（无 /cloud 前缀） */
const mccAppApiBaseURL =
  import.meta.env.VITE_GLOB_MCC_APP_API_URL || '/mcc/api';
const rpaApiBaseURL = import.meta.env.VITE_GLOB_RPA_API_URL || '/cloud/rpa/v1';
const customAuthorization = import.meta.env.VITE_GLOB_AUTHORIZATION;

/** 业务 body.code 成功值（social=200；platform 资产等=100000） */
export const BACKEND_SUCCESS_CODES = new Set<number>([200, 100000]);

/** 与旧项目 axios 一致：文件流响应按 content-type 识别 */
const FILE_DOWNLOAD_CONTENT_TYPES = [
  'application/octet-stream',
  'application/vnd.ms-excel',
  'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  'application/zip',
  'text/csv',
];

function isFileDownloadResponse(response: {
  config?: { responseType?: string };
  headers?: Record<string, unknown>;
}) {
  const responseType = response.config?.responseType;
  if (responseType === 'blob' || responseType === 'arraybuffer') {
    return true;
  }
  const headers = response.headers || {};
  const contentType = String(
    headers['content-type'] || headers['Content-Type'] || '',
  );
  return FILE_DOWNLOAD_CONTENT_TYPES.some((type) => contentType.includes(type));
}

async function rejectBlobJsonBusinessError(blob: Blob, response: any) {
  const type = blob.type || '';
  if (!type.includes('application/json') && !type.includes('text/plain')) {
    return false;
  }
  try {
    const text = await blob.text();
    const json = JSON.parse(text);
    if (json && typeof json === 'object' && 'code' in json) {
      const { code, msg } = json;
      if (BACKEND_SUCCESS_CODES.has(code)) {
        return false;
      }
      if (code === 401 || isUnauthorizedByMessage(msg)) {
        const tip = typeof msg === 'string' && msg ? msg : undefined;
        await handleBackendUnauthorized(tip);
        return Promise.reject(
          Object.assign(new Error(tip || 'Unauthorized'), {
            response,
            isBusiness401: true,
          }),
        );
      }
      if (msg) {
        showErrorToast(msg, buildErrorContext(msg, response?.config, response, json));
      }
      return Promise.reject(
        Object.assign(
          new Error(typeof msg === 'string' ? msg : 'Download failed'),
          {
            response,
          },
        ),
      );
    }
  } catch {
    console.error('[request] Failed to parse blob as JSON error response');
  }
  return false;
}

function isUnauthorizedByMessage(msg: unknown) {
  return typeof msg === 'string' && msg.toUpperCase() === 'UNAUTHORIZED';
}

/**
 * platform/social/auth 等后端约定：HTTP 200 且 body.code === 401，或 HTTP 401，表示登录失效。
 * 与 createRequestClient 中 doReAuthenticate 行为一致（清 token、提示、跳转登录或弹窗）。
 */
async function stopNotifyWebSocket() {
  try {
    const { useNotifyStore } = await import('#/store/notify');
    useNotifyStore().stop();
  } catch {
    // ignore
  }
}

async function redirectToLoginPage() {
  await stopNotifyWebSocket();
  const accessStore = useAccessStore();
  clearAccessTokenAndCookies(accessStore);
  clearDynamicRoutes();
  resetAllStores();
  useAccessStore().setLoginExpired(false);
  try {
    const router = await getAppRouter();
    if (router.currentRoute.value.path !== APP_LOGIN_PATH) {
      await router.replace({ path: APP_LOGIN_PATH });
    }
  } catch {
    console.error(
      '[request] Router navigation to login page failed, falling back to hash',
    );
    if (!location.hash.includes('#/login')) {
      location.hash = '#/login';
    }
  }
}

async function handleBackendUnauthorized(message?: string) {
  const accessStore = useAccessStore();
  const text = message || '登录已过期，请重新登录';
  ElMessage.error(text);
  // 401 / token 过期：先断通知 WS，再清登录态
  await stopNotifyWebSocket();
  if (
    preferences.app.loginExpiredMode === 'modal' &&
    accessStore.isAccessChecked
  ) {
    clearAccessTokenAndCookies(accessStore);
    accessStore.setLoginExpired(true);
    return;
  }
  try {
    await redirectToLoginPage();
  } catch {
    console.error('[request] redirectToLoginPage failed, clearing token');
    clearAccessTokenAndCookies(accessStore);
  }
}

function formatBearerToken(token: null | string) {
  return token ? `Bearer ${token}` : '';
}

// ─── 拦截器函数（模块级定义，所有 client 共享同一份引用） ───

function requestInterceptorFulfilled(config: any) {
  const accessStore = useAccessStore();
  config.headers = config.headers || {};
  // 允许按请求关闭失败时的全局 toast：由调用方自行处理错误提示与重试节奏。
  const configRecord = config as Record<string, unknown>;
  const headerRecord = config.headers as Record<string, unknown>;
  const isSilentError = Boolean(
    configRecord.silentError ?? headerRecord.silentError ?? false,
  );
  if ('silentError' in headerRecord) {
    delete headerRecord.silentError;
  }
  configRecord.silentError = isSilentError;
  config.headers['Accept-Language'] = preferences.app.locale;
  const isFilterEmptyParams = config.headers.isFilterEmptyParams ?? true;
  if (customAuthorization) {
    config.headers.Authorization = customAuthorization;
  } else {
    const token = accessStore.accessToken;
    if (token) {
      config.headers.Authorization = formatBearerToken(token);
    } else {
      delete config.headers.Authorization;
    }
  }

  // FormData 由浏览器自动带 boundary
  if (config.data instanceof FormData) {
    delete config.headers['Content-Type'];
  }

  if (isFilterEmptyParams) {
    // 过滤空值参数
    if (
      config.data &&
      typeof config.data === 'object' &&
      !(config.data instanceof FormData)
    ) {
      const filteredData: Record<string, any> = {};
      Object.keys(config.data).forEach((key) => {
        const value = config.data[key];
        if (value !== null && value !== undefined && value !== '') {
          filteredData[key] = value;
        }
      });
      config.data = filteredData;
    }

    if (config.params && typeof config.params === 'object') {
      const filteredParams: Record<string, any> = {};
      Object.keys(config.params).forEach((key) => {
        const value = config.params[key];
        if (value !== null && value !== undefined && value !== '') {
          filteredParams[key] = value;
        }
      });
      config.params = filteredParams;
    }
  }
  return config;
}

async function responseInterceptorFulfilled(response: any) {
  const { data: responseData, status } = response;

  if (status >= 200 && status < 400) {
    // 文件下载：返回完整 response（含 headers、Blob）
    if (isFileDownloadResponse(response)) {
      if (responseData instanceof Blob) {
        const maybeRejection = await rejectBlobJsonBusinessError(
          responseData,
          response,
        );
        if (maybeRejection !== false) {
          return maybeRejection;
        }
      }
      return response;
    }

    // 检查业务 code
    if (
      responseData &&
      typeof responseData === 'object' &&
      'code' in responseData
    ) {
      const { code, msg } = responseData;

      if (BACKEND_SUCCESS_CODES.has(code)) {
        return responseData;
      }

      // 业务 401：登录失效
      if (code === 401 || isUnauthorizedByMessage(msg)) {
        const tip = typeof msg === 'string' && msg ? msg : undefined;
        await handleBackendUnauthorized(tip);
        return Promise.reject(
          Object.assign(new Error(tip || 'Unauthorized'), {
            response,
            isBusiness401: true,
          }),
        );
      }

      // 业务 601（WARN）：默认按失败处理；调用方显式 acceptWarn 时自行处理 601。
      // 典型场景：AIBOX 批量开机同时有既有路径设备失败，data 仍带 batchId 需继续轮询。
      if (code === 601 && response.config?.acceptWarn === true) {
        return responseData;
      }

      // 非 200 业务错误：统一 reject
      const errMsg =
        typeof msg === 'string' && msg ? msg : `请求失败 (code: ${code})`;
      if (!response?.config?.silentError) {
        showErrorToast(
          errMsg,
          buildErrorContext(errMsg, response?.config, response, responseData),
        );
      }
      return Promise.reject(
        Object.assign(new Error(errMsg), {
          response,
          isBusinessError: true,
        }),
      );
    }

    return responseData;
  }

  return response;
}

function responseInterceptorRejected(error: any) {
  // HTTP 401：已由 authenticateResponseInterceptor 处理
  if (error?.response?.status === 401) {
    return Promise.reject(error);
  }
  // 业务 401 / 业务错误：已在 fulfilled 中 toast 并处理
  if (error?.isBusiness401 || error?.isBusinessError) {
    return Promise.reject(error);
  }

  const data = error?.response?.data;
  const errorMessage =
    data?.msg || data?.message || error?.message || '网络请求失败';
  if (!(error?.config || error?.response?.config)?.silentError) {
    showErrorToast(
      errorMessage,
      buildErrorContext(
        errorMessage,
        error?.config || error?.response?.config,
        error?.response,
        data,
      ),
    );
  }
  return Promise.reject(error);
}

// ─── Client 工厂 ───

export function createBackendClient(
  baseURL: string,
  overrides?: Partial<RequestClientOptions>,
) {
  const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const client = new RequestClient({
    baseURL,
    headers: {
      'Content-Type': 'application/json;charset=utf-8',
      Timezone: tz,
      ...overrides?.headers,
    },
    timeout: overrides?.timeout ?? 100_000,
  });

  // 请求拦截器
  client.addRequestInterceptor({ fulfilled: requestInterceptorFulfilled });

  // 响应拦截器
  // 注意：axios rejected 链按注册顺序反向执行
  // 注册顺序：custom → authenticateResponse
  // rejected 链：authenticateResponse.rejected → custom.rejected
  client.addResponseInterceptor({
    fulfilled: responseInterceptorFulfilled,
    rejected: responseInterceptorRejected,
  });

  // 框架内置 HTTP 401 + token 刷新队列
  client.addResponseInterceptor(
    authenticateResponseInterceptor({
      client,
      doReAuthenticate: () => handleBackendUnauthorized(),
      doRefreshToken: async () => '',
      enableRefreshToken: false,
      formatToken: formatBearerToken,
    }),
  );

  return client;
}

// Social 客户端 - 用于 /social 前缀的请求
export const socialClient = createBackendClient(socialBaseURL);
/** Platform 客户端 - 用于 /platform 前缀（资产/容器池一键新机等） */
export const platformClient = createBackendClient(platformBaseURL);
/** MCC：路径形如 app/set/often（走 /cloud/mcc/api，勿加前导 /） */
export const mccClient = createBackendClient(mccApiBaseURL);
/** MCC App：/mcc/api/app/*（勿加前导 /） */
export const mccAppClient = createBackendClient(mccAppApiBaseURL);
/** RPA：任务运行日志等 */
export const rpaClient = createBackendClient(rpaApiBaseURL);
// Auth 客户端 - 用于 /auth 前缀的请求（登录、用户、菜单）
export const authClient = createBackendClient(authBaseURL);
