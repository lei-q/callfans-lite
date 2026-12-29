/** 显示模式（DISPLAY_MODE 字典 name） */
export type DisplayMode = string;

/** 矩阵显示模式枚举 */
export const MATRIX_DISPLAY_MODE = {
  BINDING: 'BINDING',
  ACCOUNT: 'ACCOUNT',
  NETWORK: 'NETWORK',
  NOTIFICATION: 'NOTIFICATION',
  DEVICE_INFO: 'DEVICE_INFO',
} as const;

/** 设备有效状态（接口 effectiveStatus） */
export type EffectiveStatus = string;

/** 账号风险等级（接口 riskLevel） */
export type RiskLevel = string;

/** 镜像区域（接口 mirrorRegion） */
export type MirrorRegion = string;

/** 设备状态筛选 */
export type DeviceStatusFilter = 'abnormal' | 'available' | 'unavailable';

/** 任务状态筛选 */
export type TaskStatusFilter =
  | 'completed'
  | 'executing'
  | 'hasFailed'
  | 'noTask'
  | 'pending';

export interface PlatformAccount {
  accountId?: string;
  appId?: string;
  appName?: string;
  appIcon?: string;
  /** 该设备下这个 APP 绑定的账号名（矩阵列表接口返回，如 zh003） */
  appAccount?: string;
  handle?: string;
  avatarUrl?: string;
  riskLevel?: string;
  unreadCount?: number;
  pendingReplies?: number;
  age?: number;
  location?: string;
  interests?: string[];
}

export interface DeviceNetwork {
  region?: string;
  flag?: string;
  latencyMs?: number;
  /** WS 推送的原始速度文案，如 1198ms / timeout */
  speed?: string;
  proxyType?: string;
  /** 代理是否启用 */
  proxyEnabled?: boolean;
}

/** 设备可用性（整卡样式·不可用）；unavailableReasons 不在卡片展示 */
export interface MatrixDeviceAvailability {
  status?: string;
  statusText?: string;
  unavailableReasons?: string[];
}

/**
 * 接口 taskSummary（底栏五态）
 * badge = CURRENT_TASK_STATUS：IDLE | PENDING | RUNNING | COMPLETED | FATAL
 * text = 底栏展示文案（接口直接给）
 */
export interface MatrixDeviceTaskSummary {
  badge?: string;
  text?: string;
}

/** 矩阵设备详情账号（GET /workstation/matrix/devices/{id} → device.accounts） */
export interface MatrixDeviceAccount {
  accountId: string;
  appId: string;
  appName: string;
  appIcon: string;
  handle: string;
  avatarUrl?: string;
  riskLevel?: string;
}

/** 矩阵设备详情近期任务（data.recentTasks） */
export interface MatrixDeviceRecentTask {
  taskId: string;
  taskStatus: string;
  triggerTime: string;
  programName: string;
  appId: string;
  appName: string;
  appIcon: string;
}

/** 矩阵设备代理（详情 data.proxy） */
export interface MatrixDeviceProxy {
  proxyId?: string;
  proxyIp?: string;
  proxyArea?: string;
}

/**
 * 矩阵单台设备详情 data
 * GET /workstation/matrix/devices/{id}
 * { device, proxy, chipName, recentTasks }
 */
export interface MatrixDeviceDetail {
  device: {
    accounts: MatrixDeviceAccount[];
    androidVersion: string;
    brand: string;
    conIdx: string;
    connIp?: string;
    connPort?: string;
    deviceIp: string;
    id: string;
    online: string;
    region: null | string;
  };
  proxy?: MatrixDeviceProxy;
  chipName?: string;
  recentTasks: MatrixDeviceRecentTask[];
  shared?: boolean;
  sharedOwnerNodeId?: string;
  sharedOwnerNodeName?: string;
  sharedOwnerOnline?: boolean;
}

/** 矩阵分页槽位：接口 device 字段原样 + 网格所需 chipId/slotNumber */
export interface DeviceSlot {
  chipId: string;
  slotNumber: number | string;
  projectIds: string[];
  /** 所属芯片透传 */
  chipName?: string;
  /** 云机识别：芯片编码（CLOUD_PHONE 等） */
  chipCode?: string;
  nodeIp?: string;
  id: string;
  conIdx?: string;
  deviceIp?: string;
  brand?: string;
  androidVersion?: string;
  /** 开关机乐观更新时可能回写；展示优先 runtime */
  effectiveStatus?: string;
  /** 设备运行时状态（RUNTIME_STATUS）：ONLINE / OFFLINE / ERROR / STARTING */
  runtime?: string;
  /** 当前用户是否有权限查看该设备 */
  hasPermission?: boolean;
  /** 设备是否锁定（接口 device.isLock 原样透传） */
  isLock?: boolean;
  /** 设备可用性 + 不可用原因 */
  availability?: MatrixDeviceAvailability;
  /** 卡片底部任务摘要五态 */
  taskSummary?: MatrixDeviceTaskSummary;
  /** 右上角提示原因（关机/未新机/无代理/无响应等），有值才显示问号 */
  cornerHintText?: string;
  /** 投屏连接 IP（page/详情可能带回） */
  connIp?: string;
  /** 是否集群共享设备（来自其他节点） */
  shared?: boolean;
  sharedOwnerNodeId?: string;
  sharedOwnerNodeName?: string;
  sharedOwnerOnline?: boolean;
  accounts: PlatformAccount[];
  network?: DeviceNetwork;
}

/** 矩阵分页芯片行：接口 record 字段原样 */
export interface Chip {
  id: string;
  chipName?: string;
  chipCode?: string;
  nodeIp?: string;
  androidVersion?: string;
  mirrorRegion?: MirrorRegion;
  runningConcurrency?: number;
  maxConcurrency?: number;
  cpu?: number;
  pinned?: boolean;
  slots: DeviceSlot[];
}

export interface Project {
  id: string;
  name: string;
  /** 接口 slotCount，侧栏直接展示，不做前端重算 */
  slotCount: number;
  /** chipId -> slotNumbers */
  slotMap: Record<string, number[]>;
  createTime?: string;
  updateTime?: string;
  driftedFromSnapshot?: boolean;
  parentId?: null | string;
  level?: number;
  childCount?: number;
  filterSnapshot?: Record<string, unknown>;
  /** 子项目（树形） */
  children?: Project[];
}

/** 单个项目详情 GET /workstation/matrix/projects/{id} */
export interface MatrixProjectDetail {
  projectId: string;
  projectName: string;
  chipCount: number;
  scopeCount: number;
  availableCount: number;
  unavailableCount: number;
  /** ALL_AVAILABLE | PARTIAL | UNAVAILABLE | NONE */
  deviceStatus: string;
}

/** 全局统计：与 GET /workstation/matrix/stats 的 data 结构一致 */
export interface GlobalStats {
  devices: {
    anomaly: number;
    available: number;
    maxConcurrency: number;
    running: number;
    total: number;
    unavailable: number;
  };
  accounts: {
    anomaly: number;
    bound: number;
    total: number;
    unbound: number;
  };
  networks: {
    expiringSoon: number;
    normal: number;
    offline: number;
    total: number;
  };
}

export interface FilterState {
  keyword: string;
  userName: string;
  /** 芯片树多选节点 id（OverviewQueryDTO.chipNodeIds） */
  chipNodeIds: string[];
  mirrorRegion: string;
  availability: string;
  taskStatus: string;
  appId: number | string;
  loginStatus: string[];
  accountTags: string[];
  networkRegions: string[];
  suiteIds: Array<number | string>;
}

/** GET /workstation/matrix/chip-tree 节点 */
export interface MatrixChipTreeNode {
  nodeId: string;
  nodeIp?: string;
  nodeState?: string;
}

/** GET /workstation/matrix/chip-tree 芯片类型项 */
export interface MatrixChipTreeItem {
  chip: string;
  chipName?: string;
  nodes?: MatrixChipTreeNode[];
}

/** 芯片树级联下拉 option */
export interface MatrixChipCascaderOption {
  value: string;
  label: string;
  children?: MatrixChipCascaderOption[];
}

/** 本地/服务端保存的筛选条件（快捷搜索） */
export interface FilterPreset {
  id: string;
  name: string;
  filters: FilterState;
  displayMode?: string;
}

export interface PlatformFilterOption {
  id: number | string;
  applicationName: string;
  logoPath?: string;
}

export interface AccountTagOption {
  tagId: string;
  tagName: string;
}

export interface MatrixNetworkOption {
  region: string;
  countryCode: string;
  proxyCount: number;
  status: string;
}

export interface SuiteOption {
  id: string;
  suiteName: string;
}

/** 设备选择面板 POST /workstation/matrix/device-selector */
export interface MatrixDeviceSelectorSlot {
  slotNumber: number;
  chipId: string;
  deviceId?: null | string;
  selected: boolean;
  dimmed?: boolean;
  addedByFill?: boolean;
}

export interface MatrixDeviceSelectorChip {
  chipId: string;
  chipCode?: string;
  chipName?: string;
  nodeIp?: string;
  capacity?: number;
  slots: MatrixDeviceSelectorSlot[];
}

export interface MatrixDeviceSelector {
  selectedCount: number;
  availableCount: number;
  unavailableCount: number;
  failedLastTaskCount: number;
  maxConcurrency: number;
  chips: MatrixDeviceSelectorChip[];
}
