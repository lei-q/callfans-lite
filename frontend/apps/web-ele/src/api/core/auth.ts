import { authClient } from '#/api/request';

export namespace AuthApi {
  /** 登录接口参数 */
  export interface LoginParams {
    password?: string;
    username?: string;
  }

  /** 登录接口返回值 */
  export interface LoginResult {
    accessToken: string;
  }

  export interface RefreshTokenResult {
    data: string;
    status: number;
  }

  export interface MenuTreeItem {
    appId?: number;
    children?: MenuTreeItem[];
    component?: null | string;
    menuId: number;
    menuType: 'C' | 'F' | 'M';
    orderNum?: number;
    parentId?: number;
    path?: string;
    perms?: string;
    status?: string;
    [key: string]: any;
  }

  export interface BackendEnvelope<T> {
    code?: number;
    data?: T;
    msg?: string;
  }
}

/**
 * 登录
 */
export async function loginApi(data: AuthApi.LoginParams) {
  const response = await authClient.post<{ token?: string }>('/login', data);
  return { accessToken: response?.token || '' };
}

/**
 * 刷新accessToken
 */
export async function refreshTokenApi() {
  return authClient.post<AuthApi.RefreshTokenResult>('/refresh', {
    withCredentials: true,
  });
}

/**
 * 获取菜单树
 */
export async function getMenuTreeApi(appId = 4) {
  const response = await authClient.get<
    AuthApi.BackendEnvelope<AuthApi.MenuTreeItem[]> | AuthApi.MenuTreeItem[]
  >(
    `/system/menu/${appId}/tree`,
  );
  const payload = (response as AuthApi.BackendEnvelope<AuthApi.MenuTreeItem[]>)
    ?.data;
  if (Array.isArray(payload)) return payload;
  return Array.isArray(response) ? response : [];
}
