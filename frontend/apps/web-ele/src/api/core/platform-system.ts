/**
 * Platform 项目「应用管理 / 分组管理 / 社媒账号 / 代理管理 / 容器资源管理」接口。
 * 路径与 platform 一致，走 platformClient（/platform/...），后端是 Lite 本机的同名实现。
 */
import { platformClient, socialClient } from '#/api/request';

// ───────────────────────── 应用管理（/application/management、/dynamic/form）─────────────────────────

export interface PlatformAppPageParams {
  applicationName?: string;
  applicationStatus?: number;
  current?: number;
  size?: number;
}

/** 应用分页 POST /application/management/page */
export function getPlatformApplicationPageApi(data: PlatformAppPageParams) {
  return platformClient.post('/application/management/page', data);
}

/** 应用详情 GET /application/management/{id} */
export function getPlatformApplicationDetailApi(id: number | string) {
  return platformClient.get(`/application/management/${id}`);
}

/** 新增应用 PUT /application/management */
export function createPlatformApplicationApi(data: Record<string, any>) {
  return platformClient.put('/application/management', data);
}

/** 修改应用 POST /application/management */
export function updatePlatformApplicationApi(data: Record<string, any>) {
  return platformClient.post('/application/management', data);
}

/** 删除应用 DELETE /application/management */
export function deletePlatformApplicationApi(checkIds: Array<number | string>) {
  return platformClient.delete('/application/management', {
    data: { checkIds },
  });
}

/** 启用/停用 POST /application/management/{id}/{status}（0 启用，1 停用） */
export function updatePlatformApplicationStatusApi(
  id: number | string,
  status: 0 | 1,
) {
  return platformClient.post(`/application/management/${id}/${status}`);
}

/** 脚本列表 GET /application/management/script */
export function getPlatformScriptListApi() {
  return platformClient.get('/application/management/script');
}

/** 动态表单扩展列配置 POST /dynamic/form/column/table */
export function getPlatformDynamicFormColumnTableApi() {
  return platformClient.post('/dynamic/form/column/table', {});
}

/** 保存动态表单（新增或更新，返回 id） PUT /dynamic/form */
export function savePlatformDynamicFormApi(data: Record<string, any>) {
  return platformClient.put('/dynamic/form', data);
}

/** 动态表单详情 GET /dynamic/form/{id} */
export function getPlatformDynamicFormApi(id: number | string) {
  return platformClient.get(`/dynamic/form/${id}`);
}

/** 上传文件（应用/脚本 logo），返回 { fileUrl, fileName } */
export function uploadPlatformLogoApi(data: FormData) {
  return socialClient.post('/oss/upload', data);
}

// ───────────────────────── 分组管理（/suite、/account-suite、/proxy-suite）─────────────────────────

export interface PlatformSuitePageParams {
  current?: number;
  size?: number;
  suiteName?: string;
}

/** 分组分页 GET /suite/page */
export function getPlatformSuitePageApi(params: PlatformSuitePageParams) {
  return platformClient.get('/suite/page', { params });
}

/** 分组详情（含设备、账号成员） GET /suite/detail/{id} */
export function getPlatformSuiteDetailApi(id: number | string) {
  return platformClient.get(`/suite/detail/${encodeURIComponent(String(id))}`);
}

/** 新增/修改分组（设备成员随 mobiles 一起提交） POST /suite/update */
export function updatePlatformSuiteApi(data: Record<string, any>) {
  return platformClient.post('/suite/update', data);
}

/** 批量删除分组 DELETE /suite/del */
export function deletePlatformSuiteApi(suiteIds: Array<number | string>) {
  return platformClient.delete('/suite/del', { data: { suiteIds } });
}

/** 更新分组下的账号成员 POST /account-suite/update */
export function updatePlatformAccountSuiteApi(data: Record<string, any>) {
  return platformClient.post('/account-suite/update', data);
}

/** 更新分组下的代理成员 POST /proxy-suite/update（platform 对应 /asset/update/proxy-group） */
export function updatePlatformProxySuiteApi(data: Record<string, any>) {
  return platformClient.post('/proxy-suite/update', data);
}

// ───────────────────────── 社媒账号分配（/accounts）─────────────────────────

export interface PlatformAccountsPageParams {
  appId?: number | string;
  current?: number;
  keyword?: string;
  size?: number;
}

/** 账号分页 POST /accounts/page */
export function getPlatformAccountsPageApi(data: PlatformAccountsPageParams) {
  return platformClient.post('/accounts/page', data);
}

/** 系统用户分页 POST /accounts/users/page */
export function getPlatformUsersPageApi(data: {
  current?: number;
  keyword?: string;
  size?: number;
}) {
  return platformClient.post('/accounts/users/page', data);
}

/** 按账号查用户（取各账号共有的用户） POST /accounts/users */
export function getPlatformUsersByAccountsApi(data: {
  accountIds: Array<number | string>;
}) {
  return platformClient.post('/accounts/users', data);
}

/** 按用户查账号 POST /accounts */
export function getPlatformAccountsByUsersApi(data: {
  appId?: number | string;
  userIds: Array<number | string>;
}) {
  return platformClient.post('/accounts', data);
}

export interface PlatformAccountBandParams {
  accountIds: Array<number | string>;
  appId?: number | string;
  /** 0：为账号分配用户；1：为用户分配账号 */
  bindDirection: 0 | 1;
  delIds: Array<number | string>;
  userIds: Array<number | string>;
}

/** 绑定 POST /accounts/band */
export function bandPlatformAccountsApi(data: PlatformAccountBandParams) {
  return platformClient.post('/accounts/band', data);
}

// ───────────────────────── 代理分配（/allocation/network）─────────────────────────

export interface PlatformAllocationPageParams {
  condition?: string;
  current?: number;
  size?: number;
}

/** 代理分页 POST /allocation/network/page */
export function getPlatformNetworkPageApi(data: PlatformAllocationPageParams) {
  return platformClient.post('/allocation/network/page', data);
}

/** 按用户查代理 POST /allocation/network/user/list */
export function getPlatformNetworksByUsersApi(data: {
  userIds: Array<number | string>;
}) {
  return platformClient.post('/allocation/network/user/list', data);
}

/** 按代理查用户 POST /allocation/network/list */
export function getPlatformUsersByNetworksApi(data: {
  networkIds: Array<number | string>;
}) {
  return platformClient.post('/allocation/network/list', data);
}

export interface PlatformNetworkAllocateParams {
  /** true：代理分配用户；false：用户分配代理 */
  bindDirection: boolean;
  delIds: Array<number | string>;
  networkIds: Array<number | string>;
  userIds: Array<number | string>;
}

/** 分配代理 POST /allocation/network/allocate */
export function allocatePlatformNetworkApi(
  data: PlatformNetworkAllocateParams,
) {
  return platformClient.post('/allocation/network/allocate', data);
}

// ───────────────────────── 容器分配（/allocation/container）─────────────────────────

/** 容器分页 POST /allocation/container/page */
export function getPlatformContainerPageApi(
  data: PlatformAllocationPageParams,
) {
  return platformClient.post('/allocation/container/page', data);
}

/** 按用户查容器 POST /allocation/container/user/list */
export function getPlatformContainersByUsersApi(data: {
  userIds: Array<number | string>;
}) {
  return platformClient.post('/allocation/container/user/list', data);
}

/** 按容器查用户 POST /allocation/container/list */
export function getPlatformUsersByContainersApi(data: {
  deviceIds: Array<number | string>;
}) {
  return platformClient.post('/allocation/container/list', data);
}

export interface PlatformContainerAllocateParams {
  /** true：容器分配用户；false：用户分配容器 */
  bindDirection: boolean;
  delIds: Array<number | string>;
  deviceIds: Array<number | string>;
  userIds: Array<number | string>;
}

/** 分配容器 POST /allocation/container/allocate */
export function allocatePlatformContainerApi(
  data: PlatformContainerAllocateParams,
) {
  return platformClient.post('/allocation/container/allocate', data);
}

// ───────────────────────── 分组详情抽屉用到的资源列表（本机社媒接口）─────────────────────────

/** 设备分页（分组设备详情）GET /social/device/page */
export function getPlatformGroupDevicePageApi(params: Record<string, any>) {
  return socialClient.get('/device/page', { params });
}

/** 账号分页（分组账号详情）POST /social/account/list */
export function getPlatformGroupAccountPageApi(data: Record<string, any>) {
  return socialClient.post('/account/list', data);
}

/** 代理分页（分组代理详情）POST /social/mobile-network/page */
export function getPlatformGroupProxyPageApi(data: Record<string, any>) {
  return socialClient.post('/mobile-network/page', data);
}

/** 需要 OneCloud 授权的应用（Platform 新增的）：{应用ID: {code, menuId, enabled}} */
export function getPlatformApplicationOneCloudApi() {
  return platformClient.get('/application/management/onecloud');
}

/** 个人账号用的「已在 OneCloud 启用」开关 */
export function setPlatformApplicationOneCloudApi(id: number | string, enabled: 0 | 1) {
  return platformClient.post(`/application/management/${id}/onecloud/${enabled}`);
}
