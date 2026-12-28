import type { UserInfo } from '@vben/types';

import { authClient } from '#/api/request';

interface BackendUserInfoResponse {
  code?: number;
  data?: Record<string, any> | null;
  enterpriseAdmin?: boolean;
  msg?: string;
  grants?: string[];
  permissions?: string[];
  platform?: boolean;
  roles?: string[];
  user?: Record<string, any>;
}

/**
 * 获取用户信息
 */
export async function getUserInfoApi() {
  const response = await authClient.get<BackendUserInfoResponse>('/getInfo');
  const payload = response?.data && !response?.user
    ? (response.data as Record<string, any>)
    : (response as unknown as Record<string, any>);
  const rawUser = (payload?.user ?? payload ?? {}) as Record<string, any>;
  const roles = (payload?.roles ?? response?.roles ?? []) as string[];
  const grants = (payload?.grants ?? response?.grants ?? []) as string[];
  const platform = !!(payload?.platform ?? (response as any)?.platform);
  // 登录门户：consumer（个人）/ business（企业）。企业才显示分配入口
  const realm = String(payload?.realm ?? (response as any)?.realm ?? '');
  // 企业管理员：头像下拉菜单才显示「成员菜单」
  const enterpriseAdmin = !!(
    payload?.enterpriseAdmin ??
    response?.enterpriseAdmin ??
    (response as any)?.data?.enterpriseAdmin
  );
  const permissions = (payload?.permissions ??
    response?.permissions ??
    []) as string[];

  const mappedUser = {
    ...rawUser,
    // 对齐前端 UserInfo 常用字段
    avatar: rawUser.avatar || '',
    enterpriseAdmin,
    grants,
    platform,
    realm,
    desc: rawUser.email || rawUser.remark || '',
    homePath: rawUser.homePath || '/',
    permissions,
    realName: rawUser.nickName || '',
    roles,
    token: rawUser.token || '',
    userId: rawUser.userId,
    username: rawUser.userName || '',
  } as UserInfo;

  return mappedUser;
}
