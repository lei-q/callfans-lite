import { socialClient } from '#/api/request';

/** 飞书授权会话 */
export interface FeishuAuthSession {
  state: string;
  authUrl: string;
  expireAt: number;
  /** 短时间内授权过时为 true，可跳过扫码直接导出 */
  authorized?: boolean;
  /** 已授权时的飞书用户名 */
  userName?: string;
}

/** 飞书授权状态 */
export type FeishuAuthStatus = 'AUTHORIZED' | 'EXPIRED' | 'FAILED' | 'PENDING';

export interface FeishuAuthStatusResult {
  status: FeishuAuthStatus;
  userName?: string;
  message?: string;
}

/** 飞书导出进度 */
export interface FeishuExportProgress {
  jobId: string;
  status: 'FAILED' | 'RUNNING' | 'SUCCESS';
  percent: number;
  stage: string;
  totalTasks: number;
  recordCount: number;
  attachmentCount: number;
  skippedFiles: number;
  failedFiles: number;
  url?: string;
  message?: string;
}

const CLIENT_ID_KEY = 'feishu-oauth-client-id';

/**
 * 浏览器维度标识：后端按 用户 + 浏览器 缓存飞书授权，
 * 避免同一登录账号在其它终端直接复用他人的授权。
 */
export function getFeishuClientId(): string {
  let clientId = '';
  try {
    clientId = localStorage.getItem(CLIENT_ID_KEY) || '';
  } catch {
    // localStorage 不可用时使用临时标识
  }
  if (!clientId) {
    clientId =
      typeof crypto?.randomUUID === 'function'
        ? crypto.randomUUID()
        : `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    try {
      localStorage.setItem(CLIENT_ID_KEY, clientId);
    } catch {
      // localStorage 不可用时忽略
    }
  }
  return clientId;
}

/** 创建飞书授权会话，返回二维码内容地址 */
export async function createFeishuAuthSessionApi() {
  return socialClient.post(
    `/feishu/oauth/session?clientId=${encodeURIComponent(getFeishuClientId())}`,
  );
}

/** 解除当前浏览器的飞书授权缓存（切换账号） */
export async function clearFeishuAuthApi() {
  return socialClient.delete(
    `/feishu/oauth/token?clientId=${encodeURIComponent(getFeishuClientId())}`,
  );
}

/** 查询飞书授权状态（前端轮询） */
export async function getFeishuAuthStatusApi(state: string) {
  return socialClient.get(
    `/feishu/oauth/session/${encodeURIComponent(state)}`,
  );
}

/** 启动「导出到飞书多维表格」异步任务 */
export async function startFeishuExportApi(data: {
  locale?: string;
  sessionId: string;
  tableName?: string;
  taskIds: Array<number | string>;
}) {
  return socialClient.post('/task/feishu/export', data);
}

/** 查询飞书导出进度 */
export async function getFeishuExportProgressApi(jobId: string) {
  return socialClient.get(
    `/task/feishu/export/${encodeURIComponent(jobId)}`,
  );
}