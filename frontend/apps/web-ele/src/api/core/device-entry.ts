/**
 * 设备录入（Lite 本机后端 /lite/devices/*）：真机 USB/局域网接入、云机按 AK/SK 同步、盒子列表。
 * 成功体 {code:200,data}，业务错误 HTTP 400 {code:400,msg}。
 */
import { createBackendClient } from '#/api/request';

const client = createBackendClient('/lite/devices');

function payload<T>(r: any): T {
  return (r?.data ?? r) as T;
}

// ------------------------------------------------------------------ 真机

export interface RealDevicePending {
  android?: string;
  battery?: string;
  brand?: string;
  category?: string;
  lan: boolean;
  name?: string;
  resolution?: string;
  serial: string;
}

export interface RealDeviceRow {
  assetSource?: string;
  battery?: string;
  createTime?: string;
  deviceCategory?: string;
  deviceCode: string;
  deviceIp?: string;
  deviceName?: string;
  deviceStatus?: string;
  id: number;
  systemVersion?: string;
}

export interface RealDevices {
  adbAvailable: boolean;
  devices: RealDeviceRow[];
  pending: RealDevicePending[];
}

export async function fetchRealDevices(): Promise<RealDevices> {
  return payload<RealDevices>(await client.get('/real'));
}

/** 用户确认录入：把待确认真机写进平台 */
export async function acceptRealDevices(serials: string[]) {
  return payload<{ recorded: number }>(
    await client.post('/real/accept', { serials }),
  );
}

/** 拒绝录入：拔出重插前不再提示 */
export async function ignoreRealDevices(serials: string[]) {
  return payload<{ ok: boolean }>(
    await client.post('/real/ignore', { serials }),
  );
}

/** 从平台移除已录入的真机（软删除） */
export async function removeRealDevices(ids: Array<number | string>) {
  return payload<{ removed: number }>(
    await client.post('/real/remove', { ids }),
  );
}

// ------------------------------------------------------------------ 云机

export interface CloudServerRow {
  address?: string;
  armId: number;
  armName: string;
  armState?: string;
  deviceCount: number;
  nodeCount: number;
}

export interface CloudDevices {
  baseUrl: string;
  fileState: string;
  pendingRestart: boolean;
  runningConfigured: boolean;
  secretConfigured: boolean;
  servers: CloudServerRow[];
}

export async function fetchCloudDevices(): Promise<CloudDevices> {
  return payload<CloudDevices>(await client.get('/cloud'));
}

/** 用已生效的 AK/SK 同步云机：建节点 + 录入设备（可能较慢） */
export async function syncCloudDevices() {
  return payload<{
    armId: number;
    devices: number;
    nodes: number;
    servers: CloudServerRow[];
  }>(await client.post('/cloud/sync', undefined, { timeout: 180_000 }));
}

// ------------------------------------------------------------------ 盒子

export interface BoxRow {
  address?: string;
  armId: number;
  armName: string;
  armState?: string;
  chipCode?: string;
  configInfo?: string;
  description?: string;
  deviceNum?: number;
  machineRoom?: string;
  manager?: string;
}

export interface BoxPage {
  pageNum: number;
  pageSize: number;
  records: BoxRow[];
  total: number;
}

export async function fetchBoxPage(
  params: Record<string, unknown>,
): Promise<BoxPage> {
  return payload<BoxPage>(await client.get('/box', { params }));
}
