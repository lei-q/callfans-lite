import { platformClient } from '#/api/request';

/**
 * Platform「飞书管理」接口（本机后端实现，路径与 platform 一致：/platform/config/notify/**）。
 * 拦截器对成功响应返回完整 body（{code,msg,data}），业务错误会 reject 并已弹出提示；这里统一解出 data。
 * 所有接口都不会返回 Webhook / 签名密钥 / App Secret 明文，只有脱敏标记。
 */

export type NotifyEventLevel = 'P0' | 'P1' | 'P2';
export type NotifyRetryPolicy = 'BACKOFF_3' | 'NONE';
/** 0 待发送 1 成功 2 失败 3 静默丢弃 */
export type NotifyLogStatus = 0 | 1 | 2 | 3;

export interface NotifyChannel {
  id: string;
  name: string;
  type: string;
  /** 脱敏后的 Webhook，唯一能拿到的 Webhook 信息 */
  webhookMask: string;
  hasSignSecret: boolean;
  scope: 'CUSTOMER' | 'INTERNAL';
  status: 0 | 1;
  eventCodes: string[];
  throttleSeconds: number;
  quietHours: null | string;
  retryPolicy: NotifyRetryPolicy;
  todayCount: number;
  /** 0~1 */
  failRate: number;
  lastSentAt: null | string;
  createTime: string;
}

export interface NotifyChannelSaveParams {
  /** 有 id 为编辑，没有为新增 */
  id?: string;
  name: string;
  /** 新增必填；编辑时留空表示不修改（保存后旧地址不可恢复） */
  webhookUrl?: string;
  /** 留空表示不修改 */
  signSecret?: string;
  scope?: 'INTERNAL';
  status: 0 | 1;
}

export interface NotifyRuleBatchParams {
  channelId: string;
  eventCodes: string[];
  throttleSeconds: number;
  /** HH:mm-HH:mm；不传表示不静默 */
  quietHours?: null | string;
  retryPolicy: NotifyRetryPolicy;
}

export interface NotifyEventDef {
  code: string;
  name: string;
  level: NotifyEventLevel;
  description: string;
  fields: { key: string; label: string }[];
}

export interface NotifyLogQuery {
  current: number;
  size: number;
  channelId?: string;
  status?: NotifyLogStatus;
  eventCode?: string;
  /** yyyy-MM-dd HH:mm:ss */
  startTime?: string;
  endTime?: string;
}

export interface NotifyLog {
  id: string;
  eventId: string;
  eventCode: string;
  eventName: string;
  channelId: string;
  channelName?: string;
  httpStatus?: null | number;
  respCode?: null | string;
  respMsg?: null | string;
  retryCount: number;
  status: NotifyLogStatus;
  costMs?: null | number;
  originLogId?: null | string;
  createdAt: string;
}

export interface NotifyLogPage {
  records: NotifyLog[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

export interface NotifyAppConfig {
  appId: string;
  hasAppSecret: boolean;
  /** 脱敏后的 App Secret */
  appSecretMask: string;
}

interface Body<T> {
  code: number;
  data: T;
  msg: string;
}

/** 渠道列表 GET /config/notify/channels */
export async function getNotifyChannelsApi(scope?: string) {
  const r = await platformClient.get<Body<NotifyChannel[]>>(
    '/config/notify/channels',
    { params: { scope } },
  );
  return r.data ?? [];
}

/** 新增或编辑渠道，返回渠道 ID  POST /config/notify/channel */
export async function saveNotifyChannelApi(params: NotifyChannelSaveParams) {
  const r = await platformClient.post<Body<number | string>>(
    '/config/notify/channel',
    params,
  );
  return String(r.data);
}

/** 删除渠道 DELETE /config/notify/channel/{id} */
export async function deleteNotifyChannelApi(id: string) {
  await platformClient.delete(`/config/notify/channel/${encodeURIComponent(id)}`);
}

/** 发送测试消息（真实向飞书群发一条卡片，仅在用户点击时调用）POST /config/notify/channel/{id}/test */
export async function testNotifyChannelApi(id: string) {
  await platformClient.post(
    `/config/notify/channel/${encodeURIComponent(id)}/test`,
  );
}

/** 整批覆盖保存订阅规则与发送策略 POST /config/notify/rule/batch */
export async function saveNotifyRulesApi(params: NotifyRuleBatchParams) {
  await platformClient.post('/config/notify/rule/batch', params);
}

/** 事件字典 GET /config/notify/events */
export async function getNotifyEventsApi() {
  const r = await platformClient.get<Body<NotifyEventDef[]>>(
    '/config/notify/events',
  );
  return r.data ?? [];
}

/** 发送记录分页 POST /config/notify/log/page */
export async function getNotifyLogPageApi(params: NotifyLogQuery) {
  const r = await platformClient.post<Body<NotifyLogPage>>(
    '/config/notify/log/page',
    params,
  );
  return r.data;
}

/** 失败重发（真实向飞书群重新发送）POST /config/notify/log/{id}/resend */
export async function resendNotifyLogApi(id: string) {
  await platformClient.post(`/config/notify/log/${encodeURIComponent(id)}/resend`);
}

/** 应用凭证（App Secret 只返回脱敏值）GET /config/notify/app */
export async function getNotifyAppConfigApi() {
  const r = await platformClient.get<Body<NotifyAppConfig>>('/config/notify/app');
  return r.data;
}

/** 保存应用凭证；appSecret 留空表示不修改 PUT /config/notify/app */
export async function saveNotifyAppConfigApi(params: {
  appId?: string;
  appSecret?: string;
}) {
  await platformClient.put('/config/notify/app', params);
}
