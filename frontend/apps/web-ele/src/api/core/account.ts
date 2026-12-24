import { socialClient } from '#/api/request';
import { parseFilenameFromContentDisposition } from '#/utils/file-download';

export interface AccountPageParams {
  appAccount?: string;
  appId?: number | string;
  /** 按账号 id 批量查（矩阵「下一步 → 日程设置」带入账号） */
  accountIds?: Array<number | string>;
  current?: number;
  deviceIp?: string;
  fansMagnitude?: string;
  id?: number | string;
  loginStatus?: string;
  size?: number;
  suiteIds?: Array<number | string>;
}

export function getAccountPageApi(data: AccountPageParams) {
  return socialClient.post('/account/list', data);
}

export interface AccountByDeviceParams {
  deviceIds: Array<number | string>;
  appId: number | string;
}

export interface AccountByDeviceItem {
  accountId: number | string;
  accountPasswd: string;
  appAccount: string;
  appId: number | string;
  appName?: string;
  deviceId: number | string;
  deviceIdx?: string;
  deviceIp?: string;
  twiceCheck?: null | string;
}

/** 按设备 ID 批量查询绑定账号（登录任务回填） */
export function getAccountByDeviceListApi(data: AccountByDeviceParams) {
  return socialClient.post('/account/device/list', data);
}

export function getAccountManageDetailApi(accountId: number | string) {
  return socialClient.get(`/account/detail/${accountId}`);
}

export function updateAccountApi(data: Record<string, any>) {
  return socialClient.post('/account/update', data);
}

export function deleteAccountApi(data: { accountIds: Array<number | string> }) {
  return socialClient.request('/account/del', {
    data,
    method: 'DELETE',
  });
}

export function bindAccountApi(data: Record<string, any>) {
  return socialClient.request('/account/bind', {
    data,
    method: 'PUT',
  });
}

export function reloginAccountApi(id: number | string) {
  return socialClient.request(`/account/login/again/${id}`, {
    method: 'PUT',
  });
}

export function reloginBatchApi(data: {
  appAccountIds: Array<number | string>;
}) {
  return socialClient.request('/account/login/batch', {
    data,
    method: 'PUT',
  });
}

export function accountDeviceOpenApi(deviceId: number | string) {
  return socialClient.get(`/device/open/${deviceId}`);
}

export function updateAccountRemarkApi(data: {
  accountId: number | string;
  remark: string;
}) {
  return socialClient.post('/account/remark', data);
}

export function getAccountSecApi(twiceCheck: number | string) {
  return socialClient.get(`/account/sec/${twiceCheck}`);
}

export function getAccountUserProfileApi(accountId: number | string) {
  return socialClient.get(`/account/user/${accountId}`);
}

export function getAccountUserInfoApi(accountId: number | string) {
  return socialClient.get(`/account/user/info/${accountId}`);
}

export function getAccountActiveApi(data: { accountId: number | string }) {
  return socialClient.post('/account/active', data);
}

export function syncAccountUserInfoApi(data: {
  accountId: number | string;
  appAccount?: string;
  appId?: number | string;
  deviceId?: number | string;
  userInfoId?: number | string;
}) {
  return socialClient.post('/account/user/info', data);
}

export function updateAccountUserInfoApi(data: Record<string, any>) {
  return socialClient.post('/account/user/info/update', data);
}

export function getAccountInfoPageApi(data: Record<string, any>) {
  return socialClient.post('/account/info/page', data);
}

export function cancelAccountInfoTaskApi(data: { id: number | string }) {
  return socialClient.post('/account/info/cancel', data);
}

export function deleteAccountInfoTaskApi(data: {
  taskIds: Array<number | string>;
}) {
  return socialClient.request('/account/info', {
    data,
    method: 'DELETE',
  });
}

export function getDeviceUnusedListApi(params: Record<string, any>) {
  return socialClient.get('/device/unused/get', { params });
}

export function getAccountPlanPageApi(params: Record<string, any>) {
  return socialClient.get('/account/plan/page', { params });
}

export function accountJoinPlanApi(data: {
  accountId: number | string;
  planIds: Array<number | string>;
}) {
  return socialClient.post('/account/join', data);
}

export function accountQuitPlanByAccountApi(data: {
  rltIds: Array<number | string>;
}) {
  return socialClient.request('/account/quit', {
    data,
    method: 'DELETE',
  });
}

export function addAccountSuiteApi(data: Record<string, any>) {
  return socialClient.post('/account-suite/add', data);
}

export function collectionSwitchApi(data: {
  accountId: number | string;
  isOpen: boolean;
}) {
  return socialClient.post('/account/collection-switch', data);
}

export async function downloadAccountTemplateApi() {
  const response: any = await socialClient.get(
    '/upload-records/download/temp',
    { responseType: 'blob' },
  );
  // 拦截器对文件下载返回完整 response（含 headers、Blob）
  const blob = response?.data instanceof Blob ? response.data : response;
  const contentDisposition =
    response?.headers?.['content-disposition'] ||
    response?.headers?.['Content-Disposition'];
  const filename =
    parseFilenameFromContentDisposition(contentDisposition) || 'download.xlsx';
  return { blob, filename };
}

export function importAccountXlsxApi(formData: FormData) {
  return socialClient.post('/account/import/xlsx', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
}

/** ====== 标签接口 开始 ====== */
/** 绑定标签 */
export async function bindAccountTagApi(data: {
  accountId: string;
  tagIds: Array<string>;
}) {
  return socialClient.post('/account/bind-tag', data);
}

/** 查询标签列表 */
export async function getAccountTagListApi(data: { tagName?: string }) {
  return socialClient.post('/account/tag-list', data);
}

/** 添加标签 */
export async function addAccountTagApi(data: any) {
  return socialClient.post('/account/add-tag', data);
}

/** 删除标签 */
export async function delAccountTagApi(data: { tagId: string }) {
  return socialClient.post('/account/del-tag', data);
}

/** ====== 标签接口 结束 ====== */
