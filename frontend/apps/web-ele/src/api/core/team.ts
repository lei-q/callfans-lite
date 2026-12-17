import { createBackendClient } from '#/api/request';

/**
 * 团队共享（主机模式）：不区分个人 / 企业账号。
 * - 主机：创建团队、生成一次性邀请串、查看 / 移除成员、停止共享；
 * - 成员：输入邀请串加入主机，切换「查看主机数据 / 返回本机数据」。
 * 接口都在 /social/team/**（始终走本机后端，不会被主机模式转发）。
 */
const teamClient = createBackendClient('/social/team');

interface Body<T> {
  code: number;
  data: T;
  msg?: string;
}

export type TeamPermission = 'operate' | 'view';

export interface TeamInfo {
  createdAt: number;
  id: number;
  name: string;
  permission: TeamPermission;
}

export interface TeamServerStatus {
  enabled: boolean;
  fingerprint?: string;
  port: number;
  urls: string[];
}

export interface TeamStatus {
  canManage: boolean;
  server?: TeamServerStatus;
  team: null | TeamInfo;
}

export interface TeamInvite {
  code: string;
  expiresAt: number;
  invite: string;
  permission: TeamPermission;
  urls: string[];
}

export interface TeamMember {
  clientIp?: string;
  id: number;
  joinedAt: number;
  lastSeenAt?: number;
  name?: string;
  permission: TeamPermission;
  realm?: string;
  status: string;
  username?: string;
}

export interface TeamHostConnection {
  active: boolean;
  createdAt: number;
  hostUrl: string;
  id: number;
  online?: boolean;
  permission: TeamPermission;
  teamName?: string;
}

export interface TeamHostList {
  activeId: null | number;
  hosts: TeamHostConnection[];
}

export async function getTeamStatusApi() {
  const r = await teamClient.get<Body<TeamStatus>>('/status');
  return r.data;
}

export async function saveTeamApi(payload: {
  name: string;
  permission: TeamPermission;
}) {
  const r = await teamClient.post<Body<TeamInfo>>('', payload);
  return r.data;
}

export async function createTeamInviteApi(payload?: {
  hours?: number;
  permission?: TeamPermission;
}) {
  const r = await teamClient.post<Body<TeamInvite>>('/invite', payload ?? {});
  return r.data;
}

export async function getTeamMembersApi() {
  const r = await teamClient.get<Body<TeamMember[]>>('/members');
  return r.data;
}

export async function revokeTeamMemberApi(id: number) {
  const r = await teamClient.post<Body<{ revoked: boolean }>>(
    `/members/${id}/revoke`,
  );
  return r.data;
}

export async function stopTeamServerApi() {
  const r = await teamClient.post<Body<{ enabled: boolean }>>('/off');
  return r.data;
}

export async function getHostListApi() {
  const r = await teamClient.get<Body<TeamHostList>>('/host/list');
  return r.data;
}

export async function joinHostApi(invite: string) {
  const r = await teamClient.post<Body<Record<string, unknown>>>(
    '/host/join',
    { invite },
    { timeout: 60_000 },
  );
  return r.data;
}

export async function activateHostApi(id: number) {
  const r = await teamClient.post<Body<{ activeId: number }>>(
    `/host/${id}/activate`,
  );
  return r.data;
}

export async function deactivateHostApi() {
  const r = await teamClient.post<Body<{ activeId: string }>>(
    '/host/deactivate',
  );
  return r.data;
}

export async function removeHostApi(id: number) {
  const r = await teamClient.delete<Body<{ removed: boolean }>>(`/host/${id}`);
  return r.data;
}

// ───────────────────────── 把主机资源拉到本机（分配到本机） ─────────────────────────

export type PullResourceType = 'account' | 'device' | 'proxy';

export interface PullableResource {
  detail: string;
  id: number;
  name: string;
}

export interface PullableList {
  rows: PullableResource[];
  total: number;
}

export interface PullToLocalResult {
  failed: { hostId: number; msg: string }[];
  items: { hostId: number; localId: number; status: 'created' | 'exists' }[];
  pulled: number;
  skipped: number;
}

/** 列出当前启用主机上可拉到本机的账号 / 代理 / 设备 */
export async function listPullableApi(payload: {
  current?: number;
  keyword?: string;
  size?: number;
  type: PullResourceType;
}) {
  const r = await teamClient.post<Body<PullableList>>(
    '/host/pull/list',
    payload,
    { timeout: 30_000 },
  );
  return r.data;
}

/** 把选中的主机资源复制进本机库并分配给当前本机用户 */
export async function pullToLocalApi(payload: {
  ids: number[];
  type: PullResourceType;
}) {
  const r = await teamClient.post<Body<PullToLocalResult>>(
    '/host/pull',
    payload,
    { timeout: 120_000 },
  );
  return r.data;
}
