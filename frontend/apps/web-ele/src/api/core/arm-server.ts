/**
 * 云手机 · 服务器管理（ARM 服务器与节点）。后端 /mcc/api/arm/**、/mcc/api/node/**（Lite 后端自带，数据在本机 SQLite）。
 * 来源：cloud_phone_web 的 api/arm_server.js。
 */
import { useAccessStore } from '@vben/stores';

import { mccAppClient } from '#/api/request';
import { downloadBlob } from '#/components/LiteScreen/tools-api';

export interface ArmServerRow {
  address: string;
  armId: string;
  armName: string;
  configInfo?: string;
  description?: string;
  deviceNum?: number;
  machineRoom?: string;
  manager?: string;
  [k: string]: any;
}

export interface ArmServerForm {
  address: string;
  armArea?: string;
  armId?: null | string;
  armName: string;
  chipCode: string;
  configInfo?: string;
  containerIpSegment?: string;
  description?: string;
  machineRoom?: string;
  manager?: string;
  manufacturer?: string;
  nodeIpSegment?: string;
  nodePasswd: string;
  nodeUser: string;
}

export interface NodeRow {
  chipCode?: string;
  deviceNum?: number;
  nodeCode: string;
  nodeId: string;
  nodeIp: string;
  nodeMac?: string;
  nodeState?: string;
  ram?: number | string;
  [k: string]: any;
}

export interface PageData<T> {
  records: T[];
  total: number;
}

export const armPageApi = (params: Record<string, unknown>) =>
  mccAppClient.get<{ data: PageData<ArmServerRow> }>('arm/page/', { params });
export const armGetApi = (id: string) => mccAppClient.get<{ data: ArmServerForm }>(`arm/get/${id}/`);
export const armSaveApi = (data: Record<string, unknown>) => mccAppClient.post('arm/update/', data);
export const armDeleteApi = (id: string) => mccAppClient.delete(`arm/del/${id}/`);
export const armConfigApi = (ip: string) => mccAppClient.get<{ data: string }>(`arm/config/${encodeURIComponent(ip)}/`);

export const nodePageApi = (params: Record<string, unknown>) =>
  mccAppClient.get<{ data: PageData<NodeRow> }>('node/page/', { params });
export const nodeReloadApi = (armId: string, nodeIds: string[]) => mccAppClient.post('node/reload/', { armId, nodeIds });
/** operation: SHUTDOWN / RESTART / POWER_ON */
export const nodeOperateApi = (nodeIds: string[], operation: string) => mccAppClient.post('node/update/', { nodeIds, operation });

function authHeader(): Record<string, string> {
  const t = useAccessStore().accessToken;
  return t ? { Authorization: t.startsWith('Bearer ') ? t : `Bearer ${t}` } : {};
}

/** 导入 xlsx（multipart，不能带 JSON 的 Content-Type，所以不用 mccAppClient） */
export async function uploadXlsx(path: 'arm' | 'node', file: File): Promise<{ code: number; msg: string }> {
  const form = new FormData();
  form.append('file', file);
  const r = await fetch(`/mcc/api/${path}/upload/`, { body: form, headers: authHeader(), method: 'POST' });
  const j = await r.json().catch(() => ({ code: r.status, msg: `请求失败（${r.status}）` }));
  return { code: Number(j.code ?? r.status), msg: String(j.msg ?? '') };
}

export const downloadTemplate = (path: 'arm' | 'node') =>
  downloadBlob(`/mcc/api/${path}/download/temp/`, path === 'arm' ? '服务器导入模板.xlsx' : '节点导入模板.xlsx');
