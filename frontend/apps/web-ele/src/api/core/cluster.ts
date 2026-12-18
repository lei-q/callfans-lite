import { createBackendClient } from '#/api/request';

/**
 * 多机集群共享：节点身份、局域网发现、节点邀请与互注册、心跳状态、设备路由、共享设备、离线记录。
 * 接口都在 /social/cluster/**（始终走本机后端，不会被团队/主节点数据代理转发）。
 */
const clusterClient = createBackendClient('/social/cluster');

interface Body<T> {
  code: number;
  data: T;
  msg?: string;
}

export interface ClusterStatus {
  clusterEnabled: boolean;
  deviceHash: string;
  deviceVersion: number;
  fingerprint: string;
  name: string;
  nodeId: string;
  onlinePeers: number;
  routes: number;
  sharedDevices: number;
  totalPeers: number;
  urls: string[];
}

export interface ClusterInvite {
  code: string;
  expiresAt: number;
  fingerprint: string;
  invite: string;
  nodeId: string;
  nodeName: string;
  urls: string[];
}

export interface DiscoveredNode {
  deviceCount: number;
  fingerprint: string;
  host: string;
  name: string;
  nodeId: string;
  port: number;
  seenAt: number;
}

export interface ClusterPeer {
  baseUrl: string;
  fingerprint: string;
  joinedAt: number;
  lastSeenAt?: null | number;
  latencyMs?: null | number;
  name: string;
  nodeId: string;
  online: boolean;
  permission: 'operate' | 'view';
}

export interface ClusterRoute {
  connectionType?: string;
  deviceKey: string;
  deviceName?: string;
  direct: boolean;
  expiresAt: number;
  ownerName?: string;
  ownerNodeId: string;
  ownerUrl?: string;
  path?: string;
  status: string;
  verifiedAt?: number;
}

export interface ClusterDevice {
  busy?: boolean;
  connectionType: 'usb' | 'wifi' | string;
  deviceId: number;
  deviceKey: string;
  lastSeenAt?: null | number;
  name?: string;
  ownerName?: string;
  ownerNodeId: string;
  ownerOnline?: boolean;
  refId?: null | number;
  remoteDeviceId?: null | number;
  remoteTaskHint?: string;
  routePath?: null | string;
  routeType: 'cached' | 'direct' | 'local' | 'none' | string;
  self: boolean;
  shared?: boolean;
  status: string;
  taskNote?: string;
}

export interface ClusterAuditRecord {
  action: string;
  nodeId: string;
  nodeName: string;
  occurredAt: number;
  result?: string;
  target?: string;
}

export interface ClusterAuditPage {
  page: number;
  records: ClusterAuditRecord[];
  size: number;
  total: number;
}

export interface ClusterEventRecord {
  detail?: string;
  detectedBy: string;
  durationMs?: null | number;
  eventId: string;
  kind: string;
  occurredAt: number;
  ownerNodeId?: string;
  ownerNodeName?: string;
  reason?: string;
  recoveredAt?: null | number;
  state: string;
  targetId: string;
  targetName?: string;
}

export interface ClusterEventsPage {
  page: number;
  records: ClusterEventRecord[];
  size: number;
  total: number;
}

export async function getClusterStatusApi() {
  const r = await clusterClient.get<Body<ClusterStatus>>('/status');
  return r.data;
}

export async function renameClusterNodeApi(name: string) {
  const r = await clusterClient.post<Body<{ name: string }>>('/node', { name });
  return r.data;
}

export async function createClusterInviteApi(payload?: { hours?: number }) {
  const r = await clusterClient.post<Body<ClusterInvite>>('/invite', payload ?? {});
  return r.data;
}

export async function joinClusterApi(invite: string) {
  const r = await clusterClient.post<Body<Record<string, unknown>>>(
    '/join',
    { invite },
    { timeout: 60_000 },
  );
  return r.data;
}

export async function getDiscoveredNodesApi() {
  const r = await clusterClient.get<Body<DiscoveredNode[]>>('/discover');
  return r.data;
}

export async function getClusterPeersApi() {
  const r = await clusterClient.get<Body<ClusterPeer[]>>('/peers');
  return r.data;
}

export async function removeClusterPeerApi(nodeId: string) {
  const r = await clusterClient.delete<Body<{ removed: boolean }>>(
    `/peers/${encodeURIComponent(nodeId)}`,
  );
  return r.data;
}

export async function setClusterPeerPermissionApi(
  nodeId: string,
  permission: 'operate' | 'view',
) {
  const r = await clusterClient.post<Body<{ permission: string }>>(
    `/peers/${encodeURIComponent(nodeId)}/permission`,
    { permission },
  );
  return r.data;
}

export async function getClusterRoutesApi() {
  const r = await clusterClient.get<Body<ClusterRoute[]>>('/routes');
  return r.data;
}

export async function refreshClusterRoutesApi() {
  const r = await clusterClient.post<Body<{ refreshed: number }>>(
    '/routes/refresh',
  );
  return r.data;
}

export async function getClusterDevicesApi() {
  const r = await clusterClient.get<Body<ClusterDevice[]>>('/devices');
  return r.data;
}

/** 开启/关闭某台本机设备的集群共享（默认开启；关闭后立即对集群隐藏） */
export async function setClusterDeviceShareApi(
  deviceKey: string,
  shared: boolean,
) {
  const r = await clusterClient.post<Body<{ deviceKey: string; shared: boolean }>>(
    `/devices/${encodeURIComponent(deviceKey)}/share`,
    { shared },
  );
  return r.data;
}

export async function getClusterAuditApi(params: {
  nodeId?: string;
  page?: number;
  size?: number;
}) {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') qs.set(k, String(v));
  }
  const r = await clusterClient.get<Body<ClusterAuditPage>>(
    `/audit?${qs.toString()}`,
  );
  return r.data;
}

export async function getClusterEventsApi(params: {
  from?: number;
  kind?: string;
  nodeId?: string;
  page?: number;
  size?: number;
  state?: string;
  to?: number;
}) {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') qs.set(k, String(v));
  }
  const r = await clusterClient.get<Body<ClusterEventsPage>>(
    `/events?${qs.toString()}`,
  );
  return r.data;
}

export async function stopClusterApi() {
  const r = await clusterClient.post<Body<{ clusterEnabled: boolean }>>('/off');
  return r.data;
}
