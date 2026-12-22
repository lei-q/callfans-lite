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

export interface RealLanDevice {
  address: string;
  ip: string;
  /** wireless: 无线调试连接服务；pairing: 无线调试配对服务；legacy: 网络 ADB 5555 */
  kind: 'legacy' | 'pairing' | 'wireless';
  name?: string;
  pending?: boolean;
  port: number;
  recorded?: boolean;
  state: string;
}

export interface RealLanScanResult {
  devices: RealLanDevice[];
  interfaces: string[];
  probed: number;
}

/** 扫描局域网真机：adb mDNS 无线调试服务 + 本机所在 /24 网段 5555 端口探测（只发现，不自动连接） */
export async function scanLanRealDevices(): Promise<RealLanScanResult> {
  return payload<RealLanScanResult>(
    await client.post('/real/lan/scan', undefined, { timeout: 60_000 }),
  );
}

export interface RealLanConnectResult {
  address: string;
  message?: string;
  state: string;
}

/** 连接局域网真机（adb connect ip:port），成功后设备进入待确认录入列表 */
export async function connectLanRealDevice(address: string) {
  return payload<RealLanConnectResult>(
    await client.post('/real/lan/connect', { address }, { timeout: 30_000 }),
  );
}

/** 无线调试配对（Android 11+）：adb pair ip:pairPort code */
export async function pairLanRealDevice(address: string, code: string) {
  return payload<{ address: string; message?: string }>(
    await client.post('/real/lan/pair', { address, code }, { timeout: 30_000 }),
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

/** 扫描到的盒子 */
export interface BoxScanRow {
  /** 设备数量（盒子只读接口返回） */
  devices: number;
  /** 是否已经录入过（按 address 去重） */
  exists: boolean;
  ip: string;
  /** 盒子只读接口端口 */
  port: number;
  /** 目前只识别 AIBOX_L02 */
  type: string;
}

export interface BoxScanResult {
  boxes: BoxScanRow[];
  cidr: string;
  /** 实际探测的地址数 */
  scanned: number;
}

/**
 * 扫描内网网段里的 AIBOX 盒子（只读）：TCP 探测 11223 → POST /containers {opType:info}，
 * 不会创建/启动任何容器；只允许私网、最多 512 个地址。
 */
export async function scanBoxes(params: {
  cidr: string;
  concurrency?: number;
  /** AIBOX 端口，默认 11223 */
  port?: number;
  timeoutMs?: number;
}): Promise<BoxScanResult> {
  return payload<BoxScanResult>(
    await client.post('/box/scan', params, { timeout: 180_000 }),
  );
}
