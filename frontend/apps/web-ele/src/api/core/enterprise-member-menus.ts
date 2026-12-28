/**
 * 企业成员菜单分配（Lite 本机后端 /lite/enterprise/member-menus/*）。
 * 后端用当前企业账号令牌代理 OneCloud 外部接口；这里所有请求 silentError=true，由抽屉自己展示错误。
 */
import { createBackendClient } from '#/api/request';

const client = createBackendClient('/lite/enterprise/member-menus');

interface Body<T> {
  code: number;
  data: T;
  msg?: string;
}

export interface EnterpriseMember {
  active: boolean;
  displayName: string;
  email: string;
  id: string;
  isSelf: boolean;
  memberRef: string;
  status: string;
  username: string;
}

export interface EnterpriseMembersResult {
  members: EnterpriseMember[];
  tenantId: string;
}

export interface CatalogPermission {
  code: string;
  description: string;
  menuId?: null | number;
  risk: string;
}

export interface CatalogGroup {
  appId: string;
  appName: string;
  groupLabel: string;
  groupName: string;
  permissions: CatalogPermission[];
}

export interface MenuDefMeta {
  appId: null | number | string;
  icon?: string;
  logoPath?: string;
  menuId: number;
  menuName: string;
  menuType: string;
  orderNum: number;
  parentId: number;
  path?: string;
  perms?: string;
}

export interface MemberMenuCatalogResult {
  groups: CatalogGroup[];
  menus: MenuDefMeta[];
  tenantId: string;
}

export interface MemberPermissionsResult {
  selected: string[];
  userId?: string;
}

export interface SaveMemberPermissionsPayload {
  email?: string;
  permissions: string[];
  username?: string;
}

export function enterpriseMemberMenuError(e: any, fallback = '操作失败'): string {
  const data = e?.response?.data ?? e;
  return String(data?.msg || data?.message || e?.msg || e?.message || fallback);
}

export async function getEnterpriseMembersApi() {
  const r = await client.get<Body<EnterpriseMembersResult>>('/members', {
    silentError: true,
  });
  return r.data;
}

export async function getEnterpriseMemberCatalogApi() {
  const r = await client.get<Body<MemberMenuCatalogResult>>('/catalog', {
    silentError: true,
  });
  return r.data;
}

export async function getEnterpriseMemberPermissionsApi(memberRef: string) {
  const r = await client.get<Body<MemberPermissionsResult>>(
    `/members/${encodeURIComponent(memberRef)}/permissions`,
    { silentError: true },
  );
  return r.data;
}

export async function saveEnterpriseMemberPermissionsApi(
  memberRef: string,
  payload: SaveMemberPermissionsPayload,
) {
  const r = await client.put<Body<MemberPermissionsResult>>(
    `/members/${encodeURIComponent(memberRef)}/permissions`,
    payload,
    { silentError: true },
  );
  return r.data;
}
