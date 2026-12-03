/** 「左右分配」面板（AllocationPanel）的配置类型。社媒账号 / 代理 / 容器三个页面各给一份配置。 */

export interface AllocationApp {
  id: number | string;
  logo?: string;
  name: string;
}

export interface AllocationColumn {
  formatter?: (row: any) => string;
  label: string;
  minWidth?: number;
  prop?: string;
}

export interface AllocationPageResult {
  records: any[];
  total: number;
}

/** users：为资源分配系统用户（先选资源，再选用户）；resources：为系统用户分配资源（先选用户，再选资源） */
export type AllocationMode = 'resources' | 'users';

export interface AllocationLockContext {
  mode: AllocationMode;
  /** 当前已勾选的资源 / 用户 */
  selectedResources: any[];
  selectedUsers: any[];
}

export interface AllocationSubmitPayload {
  appId?: number | string;
  /** 被删除的绑定：mode=users 时是用户 id；mode=resources 时是资源 id */
  delIds: string[];
  mode: AllocationMode;
  resourceIds: string[];
  userIds: string[];
}

export interface AllocationConfig {
  /** 页面标题（结果弹窗里用） */
  directionLabels: [string, string];
  /** 左侧「平台图标」条（社媒账号用），选中后资源列表按应用筛选 */
  fetchApps?: () => Promise<AllocationApp[]>;
  fetchResources: (params: {
    appId?: number | string;
    current: number;
    keyword?: string;
    size: number;
  }) => Promise<AllocationPageResult>;
  /** 按用户查已分配的资源 */
  fetchResourcesByUsers: (
    userIds: string[],
    appId?: number | string,
  ) => Promise<any[]>;
  fetchUsers: (params: {
    current: number;
    keyword?: string;
    size: number;
  }) => Promise<AllocationPageResult>;
  /** 按资源查已分配的用户 */
  fetchUsersByResources: (
    resourceIds: string[],
    appId?: number | string,
  ) => Promise<any[]>;
  /** 资源行是否不可勾选（默认：isLock 为真） */
  isResourceLocked?: (row: any, ctx: AllocationLockContext) => boolean;
  /** 用户行是否不可勾选（默认：status 为 1 即停用） */
  isUserLocked?: (row: any, ctx: AllocationLockContext) => boolean;
  normalizeResource?: (row: any) => any;
  normalizeUser?: (row: any) => any;
  resourceColumns: AllocationColumn[];
  resourceKey: (row: any) => string;
  resourceSearchPlaceholder: string;
  resourceUnit: string;
  submit: (payload: AllocationSubmitPayload) => Promise<void>;
  /** 两个页签的文字：[为资源分配用户, 为用户分配资源] */
  tabs: [string, string];
  userSearchPlaceholder: string;
}
