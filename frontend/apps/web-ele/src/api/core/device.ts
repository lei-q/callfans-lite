import type { AxiosRequestConfig } from 'axios';

import { socialClient } from '#/api/request';

export interface DevicePageParams {
  current?: number;
  deviceCategories?: string;
  deviceIdx?: string;
  deviceStatuses?: string;
  phoneUser?: string;
  sharedSourceNode?: string;
  size?: number;
  suiteId?: number;
}

export interface DeviceUpdateParams {
  deviceIds: Array<number | string>;
  operation: string;
}

/** AIBOX 批量开机：单台设备进度状态 */
export type AiboxPowerBatchState =
  | 'failed'
  | 'online'
  | 'pending'
  | 'queued'
  | 'started'
  | 'starting'
  | 'unknown'
  | 'waitingIp';

/** AIBOX 批量开机：单台设备进度 */
export interface AiboxPowerBatchDevice {
  deviceId: string;
  state: AiboxPowerBatchState | string;
  reason?: null | string;
  /** 盒子回包原文（已去控制字符、截断 500 字） */
  boxMsg?: null | string;
  vmSN?: null | string;
  deviceIp?: null | string;
  updatedAt?: null | number;
}

/** AIBOX 批量开机：批次进度视图 */
export interface AiboxPowerBatchView {
  batchId: string;
  total: number;
  success: number;
  failed: number;
  running: number;
  pending: number;
  status: 'finished' | 'running' | 'unknown' | string;
  devices: AiboxPowerBatchDevice[];
}

/** PATCH /device/update 异步批次返回体 */
export interface AiboxPowerBatchCreateResult {
  batchId: string;
  total: number;
  deviceIds: string[];
}

export interface DeviceUpdateRequestConfig {
  /** 业务 601（WARN）不按错误 reject，交由调用方分流（仅用于 POWER_ON 等需要按 data 判断的场景） */
  acceptWarn?: boolean;
}

export interface SuitePageParams {
  current?: number;
  size?: number;
}

export interface SuiteDeviceAddParams {
  mobiles: Array<Record<string, unknown>>;
  suiteDesc?: string;
  suiteId?: number;
  suiteName: string;
}

export interface NetworkConfigPageParams {
  agreement?: string;
  area?: string;
  current?: number;
  ip?: string;
  isNearExpire?: boolean;
  networkStatus?: string;
  phoneIp?: string;
  proxyIds?: string[];
  deviceIds?: string[];
  size?: number;
}

export interface NetworkConfigSaveParams {
  agreement: string;
  area: string;
  expirationTime: string;
  id?: number;
  ip: string;
  networkLink: string;
  password?: string;
  phones?: Array<{ phoneId: number | string; phoneIp: string }>;
  proxyLinkIp?: string;
  proxyLinkPort?: string;
  username?: string;
}

export async function getDevicePageApi(params: DevicePageParams) {
  return socialClient.get('/device/page', { params });
}

export async function getDeviceDetailApi(deviceId: number | string) {
  return socialClient.get(`/device/detail/${deviceId}`);
}

const deviceAppListInflight = new Map<string, Promise<unknown>>();

/** 同 IP 进行中请求合并，避免安装后多处同时触发重复拉取 */
export async function getDeviceAppListApi(deviceIp: string) {
  const key = deviceIp.trim();
  const pending = deviceAppListInflight.get(key);
  if (pending) return pending;

  const task = socialClient
    .get(`/device/appList/${encodeURIComponent(key)}`)
    .finally(() => {
      if (deviceAppListInflight.get(key) === task) {
        deviceAppListInflight.delete(key);
      }
    });
  deviceAppListInflight.set(key, task);
  return task;
}

export async function modifyDeviceAliasApi(data: {
  deviceAliases: string;
  deviceId: number | string;
}) {
  return socialClient.put('/device/modify', data);
}

export async function updateDeviceApi(
  data: DeviceUpdateParams & Record<string, unknown>,
  config?: DeviceUpdateRequestConfig,
) {
  return socialClient.request('/device/update', {
    method: 'PATCH',
    data,
    ...config,
  });
}

/**
 * 查询 AIBOX 批量开机进度（只读，可放心轮询）。
 *
 * 后端接口：GET /social/device/power-batch/{batchId}
 */
export async function getDevicePowerBatchApi(batchId: string) {
  return socialClient.get<{
    code: number;
    data?: AiboxPowerBatchView;
    msg?: string;
  }>(`/device/power-batch/${encodeURIComponent(batchId)}`, {
    // 单次轮询最多等 5s，避免卡住 1s 节拍
    timeout: 5000,
  });
}

/** 上传 APK（multipart），用于日程侧「上传安装包」 */
export async function deviceUploadApi(
  formData: FormData,
  config?: AxiosRequestConfig,
) {
  return socialClient.post('/device/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    ...config,
  });
}

export async function getSuitePageApi(params: SuitePageParams) {
  return socialClient.get('/suite/page', { params });
}

export async function addSuiteDeviceApi(data: SuiteDeviceAddParams) {
  return socialClient.post('/suite/device/add', data);
}

export async function getNetworkConfigAgreementsListApi() {
  return socialClient.get('/mobile-network/agreements/list');
}

export async function getNetworkConfigPageApi(data: NetworkConfigPageParams) {
  return socialClient.post('/mobile-network/page', data);
}

export async function getNetworkConfigDetailApi(id: number | string) {
  return socialClient.get(`/mobile-network/${id}`);
}

export async function saveNetworkConfigApi(data: NetworkConfigSaveParams) {
  return socialClient.post('/mobile-network/save', data);
}

export async function updateNetworkConfigApi(
  data: NetworkConfigSaveParams & { id: number | string },
) {
  return socialClient.put('/mobile-network/update', data);
}

export async function deleteNetworkConfigApi(data: { ids: Array<number | string> }) {
  return socialClient.delete('/mobile-network/delete', { data });
}

export async function renewNetworkConfigApi(data: { id: number | string }) {
  return socialClient.put('/mobile-network/renew', data);
}

export async function bindNetworkConfigApi(data: {
  id: number | string;
  phones: Array<{ phoneId: number | string; phoneIp: string }>;
}) {
  return socialClient.put('/mobile-network/bind', data);
}

export async function unbindNetworkConfigApi(data: {
  assIds: Array<number | string>;
  id: number | string;
}) {
  return socialClient.put('/mobile-network/unbind', data);
}

export async function getNetworkConfigNodesApi(params: {
  networkId?: number | string;
  pageNum?: number;
  pageSize?: number;
  phoneIp?: string;
}) {
  return socialClient.get('/mobile-network/nodes', { params });
}

export async function downloadNetworkConfigApi(data: { ids: Array<number | string> }) {
  return socialClient.post('/mobile-network/download', data, {
    responseType: 'blob',
  });
}

export async function downloadNetworkConfigTemplateApi() {
  return socialClient.get('/mobile-network/download/temp', {
    responseType: 'blob',
  });
}

export async function importNetworkConfigCsvApi(formData: FormData) {
  return socialClient.post('/mobile-network/import/csv', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
}

export async function updateNetworkConfigProxyApi(data: {
  networkId: number | string;
  operationStatus: boolean;
}) {
  return socialClient.post('/mobile-network/proxy/update', data);
}

export async function disableNetworkConfigProxyApi(data: {
  networkId: number | string;
  operationStatus: boolean;
}) {
  return socialClient.post('/mobile-network/proxy/disable', data);
}

/** 切割代理链接，解析出代理 IP / 端口等 */
export async function splitNetworkLinkApi(data: { networkLink: string }) {
  return socialClient.post('/mobile-network/proxy/split-link', data);
}

export async function addNetworkConfigRemarkApi(data: {
  networkId: number | string;
  remark: string;
}) {
  return socialClient.post('/mobile-network/add-remark', data);
}

export async function addNetworkConfigProxySuiteApi(data: {
  proxyIds: string[];
  suiteDesc?: string;
  suiteId?: number | string;
  suiteName: string;
}) {
  return socialClient.post('/proxy-suite/add', data);
}

export async function getImportTaskPageApi(data: {
  businessType?: string;
  current?: number;
  size?: number;
  taskId?: number | string;
}) {
  return socialClient.post('/import-task/page', data);
}

export async function importTaskDownloadApi(taskId: number | string) {
  return socialClient.get(`/import-task/download/${taskId}`, {
    responseType: 'blob',
  });
}

// ──────────────────────────────────────────────────────────────────────────────
// 设备电源状态（供自动重连前置检查）
// ──────────────────────────────────────────────────────────────────────────────

export interface DevicePowerStatusItem {
  /** 设备唯一标识 */
  deviceId?: number | string;
  /** 设备运行状态：STARTING / STOPPING / ONLINE / OFFLINE */
  powerState?: 'OFFLINE' | 'ONLINE' | 'STARTING' | 'STOPPING' | string;
  /** 是否存在正在进行的开关机操作；false 时 powerState 直接使用数据库存储值 */
  inProgress?: boolean;
  /** 进行中操作已消耗秒数（仅 inProgress=true 时返回） */
  elapsedSeconds?: number;
  /** 进行中操作是否超过 180 秒仍未结束，前端需提示「启动较慢，请稍候」 */
  overtime?: boolean;
  /** 数据库原始状态值，用于兼容现有前端 deviceStatus 透传逻辑 */
  deviceStatus?: string;
}

/** power-status 批量查询响应（socialClient 拦截成功码后返回 responseData） */
export interface DevicePowerStatusResponse {
  code: number;
  msg: string;
  /** 每台设备一条电源状态 */
  data?: DevicePowerStatusItem[];
}

/**
 * 批量查询设备电源状态，供自动重连前置检查使用。
 *
 * 后端接口：GET /social/device/power-status?deviceIds=1,2,3
 *
 * @param deviceIds 目标设备 ID 数组（逗号拼接成 query string）
 */
export async function getDevicePowerStatusApi(
  deviceIds: Array<number | string>,
): Promise<DevicePowerStatusResponse> {
  const ids = deviceIds.map((id) => String(id).trim()).filter(Boolean);
  return socialClient.get<DevicePowerStatusResponse>('/device/power-status', {
    params: { deviceIds: ids.join(',') },
    // 前置检查挡在重连关键路径上：超时即降级放行，不能沿用 100s 默认值
    timeout: 5000,
  });
}

/** 设备管理·来源节点筛选项：当前集群共享设备按来源节点聚合 */
export async function getSharedDeviceSourcesApi() {
  return socialClient.get('/cluster/shared-sources');
}
