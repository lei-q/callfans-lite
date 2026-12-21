/**
 * Platform 项目「关联配置 / 账号池 / 代理池 / 容器池」接口（与 platform 的 /asset/* 一一对应）。
 * 走 platformClient（前缀 /platform），后端为 Lite 本机实现，返回体 { code: 100000, msg, data }。
 */
import { platformClient, socialClient } from '#/api/request';

export interface PfPage<T = any> {
  current: number;
  records: T[];
  size: number;
  total: number;
}

/** platform 的分页返回体：{ code, msg, data: { records, total, current, size } } */
function toPage<T = any>(res: any, current: number, size: number): PfPage<T> {
  const d = res?.data ?? {};
  return {
    current: Number(d.current ?? current),
    records: Array.isArray(d.records) ? d.records : [],
    size: Number(d.size ?? size),
    total: Number(d.total ?? 0),
  };
}

async function postPage<T = any>(url: string, params: Record<string, any> = {}) {
  const body = { ...params, current: params.current ?? 1, size: params.size ?? 20 };
  const res = await platformClient.post<any>(url, body);
  return toPage<T>(res, body.current, body.size);
}

// ───────── 统计 / 字典 ─────────
/** 汇总：容器/账号/代理/用户 已使用、总数 */
export const getAssetSummaryApi = () => platformClient.get<any>('/asset/summary');
export const getAssetAccountNumApi = () => platformClient.get<any>('/asset/account/num');
export const getAssetProxyNumApi = () => platformClient.get<any>('/asset/proxy/num');
export const getAssetContainerNumApi = () => platformClient.get<any>('/asset/container/num');
/** 字典枚举（ACCOUNT_ORDER 等） */
export const getAssetEnumsApi = () => platformClient.get<any>('/asset/enums');
/** 代理地区树（洲-国家-城市） */
export const getAssetProxyRegionTreeApi = () => platformClient.get<any>('/asset/proxy/region-tree');
/** 分组列表（账号/代理/设备共用的分组，含 accAmount / proxyAmount / amount） */
export const getAssetGroupApi = () => platformClient.get<any>('/asset/group');
/** 应用（社媒平台）分页 */
export const getAssetAppListApi = (params: Record<string, any> = {}) =>
  postPage('/asset/app/list', { size: 100, ...params });

// ───────── 账号 ─────────
export const getAssetAccountPageApi = (params: Record<string, any>) => postPage('/asset/account/page', params);
export const getAssetAccountDetailApi = (accountId: string) =>
  platformClient.get<any>(`/asset/account/detail/${encodeURIComponent(accountId)}`);
export const addAssetAccountApi = (data: Record<string, any>) => platformClient.post<any>('/asset/add/account', data);
export const addAssetAccountRemarkApi = (data: { accountId: string; remark: string }) =>
  platformClient.post<any>('/asset/add/account-remark', data);
export const batchDelAssetAccountApi = (accountIds: string[]) =>
  platformClient.delete<any>('/asset/batch/del-account', { data: { accountIds } });
export const batchUnbindAssetAccountApi = (accountIds: string[]) =>
  platformClient.post<any>('/asset/batch/unbind-account', { accountIds });
export const batchUpdateAssetAccountApi = (data: {
  accountIds: string[];
  loginStatus?: string;
  remark?: string;
  riskLevel?: string;
}) => platformClient.post<any>('/asset/batch/update-account', data);
export const lockAssetAccountApi = (data: { accountIds: string[]; lock: boolean }) =>
  platformClient.post<any>('/asset/lock-account', data);
export const addAssetAccountGroupApi = (data: {
  accountIds: string[];
  suiteDesc?: string;
  suiteId?: string;
  suiteName?: string;
}) => platformClient.post<any>('/asset/add/account-group', data);
export const unbindAssetAccountApi = (data: { accountIds: string[]; deviceId: string }) =>
  platformClient.post<any>('/asset/account/unbind', data);
export function importAssetAccountApi(data: { appId: string; file: File | Blob }) {
  const form = new FormData();
  form.append('file', data.file);
  return platformClient.post<any>('/asset/account/import', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    params: { appId: data.appId },
  });
}
/** 下载账号导入模板（返回 axios response，data 为 Blob） */
export const downloadAssetAccountTemplateApi = () =>
  platformClient.get<any>('/asset/template/account', { responseType: 'blob' });

// ───────── 代理 ─────────
export const getAssetProxyPageApi = (params: Record<string, any>) => postPage('/asset/proxy/page', params);
export const addAssetProxyApi = (data: Record<string, any>) => platformClient.post<any>('/asset/add/proxy', data);
export const addAssetProxyRemarkApi = (data: { proxyId: string; remark: string }) =>
  platformClient.post<any>('/asset/add/proxy-remark', data);
export const batchDelAssetProxyApi = (proxyIds: string[]) =>
  platformClient.delete<any>('/asset/batch/del-proxy', { data: { proxyIds } });
export const batchUnbindAssetProxyApi = (proxyIds: string[]) =>
  platformClient.post<any>('/asset/batch/unbind-proxy', { proxyIds });
export const batchUpdateAssetProxyApi = (data: {
  agreement?: string;
  area?: string;
  expirationTime?: string;
  proxyIds: string[];
}) => platformClient.post<any>('/asset/proxy/batch/update', data);
export const unbindAssetProxyApi = (data: { assId: string; proxyId: string }) =>
  platformClient.post<any>('/asset/proxy/unbind', data);
export const addAssetProxyGroupApi = (data: {
  proxyIds: string[];
  suiteDesc?: string;
  suiteId?: string;
  suiteName?: string;
}) => platformClient.post<any>('/asset/add/proxy-group', data);
export const updateAssetProxyGroupApi = (data: {
  proxyIds: string[];
  suiteDesc?: string;
  suiteId?: string;
  suiteName?: string;
}) => platformClient.post<any>('/asset/update/proxy-group', data);
/** 代理连通性测试 */
export const testAssetNetworkApi = (ids: string[]) => platformClient.post<any>('/asset/network/test', { ids });
/** 代理链接智能识别：{ networkLink } -> { proxyLinkIp, proxyLinkPort, username, password } */
export const recognizeAssetProxyApi = (networkLink: string) =>
  platformClient.post<any>('/asset/intelligent/recognition', { networkLink });
export function importAssetProxyApi(data: { file: File | Blob }) {
  const form = new FormData();
  form.append('file', data.file);
  return platformClient.post<any>('/asset/proxy/import', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
}
export const downloadAssetProxyTemplateApi = () =>
  platformClient.get<any>('/asset/template/proxy', { responseType: 'blob' });
/** 专线 */
export const setAssetDedicatedLineApi = (data: Record<string, any>) =>
  platformClient.post<any>('/asset/dedicated-line', data);
export const cancelAssetDedicatedLineApi = (data: Record<string, any>) =>
  platformClient.delete<any>('/asset/dedicated-line', { data });

// ───────── 容器（设备） ─────────
export const getAssetContainerPageApi = (params: Record<string, any>) => postPage('/asset/container/page', params);
/** 设备选择列表（代理绑定设备时用）：{ deviceIp, current, size } */
export const getAssetDeviceListApi = (params: Record<string, any> = {}) => postPage('/asset/device/list', params);
export const addAssetDeviceRemarkApi = (data: { deviceId: string; remark: string }) =>
  platformClient.post<any>('/asset/device/remark', data);
export const lockAssetDeviceApi = (data: { deviceIds: string[]; isLock: boolean }) =>
  platformClient.post<any>('/asset/lock-device', data);
export const addAssetDeviceGroupApi = (data: Record<string, any>) =>
  platformClient.post<any>('/asset/add/device-group', data);
export const topAssetDeviceApi = (deviceIds: string[]) => platformClient.post<any>('/asset/top', { deviceIds });
export const removeTopAssetDeviceApi = (deviceIds: string[]) =>
  platformClient.post<any>('/asset/remove-top', { deviceIds });
export const resetAssetContainerApi = (deviceIds: string[]) =>
  platformClient.post<any>('/asset/container/reset', { deviceIds });
/** 设备所属服务器（本机无多服务器，返回空列表） */
export const getAssetServerListApi = (armIp = '') =>
  platformClient.get<any>('/asset/server/list', { params: { armIp } });
/** 运营商列表（容器池筛选用） */
export const getAssetOperatorApi = () => platformClient.get<any>('/asset/operator');

// ───────── 关联 ─────────
export interface DeviceEnableItem {
  accountIds?: string[];
  deviceId: string;
  deviceIp?: string;
  proxyId?: string;
}
/** 正式启用（按设备落库绑定账号与代理） */
export const enableAssetApi = (deviceEnables: DeviceEnableItem[]) =>
  platformClient.post<any>('/asset/enable', { deviceEnables });
/** 绑定前校验；有风险时后端返回 code=500511 且 msg 为提示文案（请求会被拦截器 reject，读 error.response.data） */
export const checkAssetAccountDeviceApi = (deviceEnables: DeviceEnableItem[]) =>
  platformClient.post<any>('/asset/check/account-device', { deviceEnables });
export const reverseQueryAssetApi = (data: { accountIds?: string[]; deviceIds?: string[]; proxyIds?: string[] }) =>
  platformClient.post<any>('/asset/reverse/query', data);
/** 批量解绑：type = ACCOUNT | PROXY | ALL */
export const batchUnbindAssetApi = (data: { deviceIds: string[]; isDel?: boolean; type: string }) =>
  platformClient.post<any>('/asset/batch/unbind', data);
/** 用户分配 */
export const allocateAssetUserApi = (data: {
  accountIds?: string[];
  deviceIds?: string[];
  networkIds?: string[];
  userIds: string[];
}) => platformClient.post<any>('/asset/user/allocation', data);
/** 用户分页（分配弹窗）：{ current, size, keyword } */
export const getAssetUserPageApi = (data: Record<string, any>) =>
  socialClient.post<any>('/accounts/users/page', data);

export { postPage as postAssetPage };

// ───────── 自动关联 / 正式启用 执行记录 ─────────
export interface AutoAssociateBindDetailItem {
  accountIds?: string[];
  accountNames?: string[];
  deviceId?: string;
  deviceIp?: string;
  proxyId?: string;
  proxyText?: string;
  status?: 'FAILED' | 'SUCCESS' | string;
  failReason?: string;
}

export interface AutoAssociateLogLineItem {
  level?: string;
  text?: string;
  time?: string;
}

export type AutoAssociateLogAction = 'AUTO_ASSOCIATE' | 'OFFICIAL_ENABLE';

export interface AutoAssociateLogSaveParams {
  accountCount?: number;
  action?: AutoAssociateLogAction;
  batchId: string;
  bindCount?: number;
  costMs?: number;
  details?: AutoAssociateBindDetailItem[];
  deviceCount?: number;
  failReason?: string;
  failStage?: string;
  logs?: AutoAssociateLogLineItem[];
  proxyCount?: number;
  status?: string;
}

export interface AutoAssociateLogRecordItem {
  accountCount?: number;
  action?: AutoAssociateLogAction;
  batchId?: string;
  bindCount?: number;
  costMs?: number;
  createTime?: string;
  deviceCount?: number;
  deviceIps?: string;
  failReason?: string;
  failStage?: string;
  id?: string;
  operatorName?: string;
  proxyCount?: number;
  status?: 'FAILED' | 'PARTIAL' | 'SUCCESS';
}

export interface AutoAssociateLogDetailItem extends AutoAssociateLogRecordItem {
  details?: AutoAssociateBindDetailItem[];
  logs?: AutoAssociateLogLineItem[];
}

export interface AutoAssociateLogQuery {
  action?: string;
  current?: number;
  endTime?: string;
  keyword?: string;
  size?: number;
  startTime?: string;
  status?: string;
}

/** 保存一次自动关联/正式启用的执行记录 POST /asset/auto-associate/log */
export const saveAutoAssociateLogApi = (params: AutoAssociateLogSaveParams) =>
  platformClient.post<any>('/asset/auto-associate/log', params);

/** 执行记录分页 POST /asset/auto-associate/log/page */
export const getAutoAssociateLogPageApi = (params: AutoAssociateLogQuery) =>
  postPage<AutoAssociateLogRecordItem>('/asset/auto-associate/log/page', params);

/** 执行记录详情 GET /asset/auto-associate/log/{id} */
export const getAutoAssociateLogDetailApi = (id: string) =>
  platformClient.get<any>(`/asset/auto-associate/log/${encodeURIComponent(id)}`);
