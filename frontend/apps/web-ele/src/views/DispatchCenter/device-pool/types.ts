/** 设备连通性状态 */
export type DeviceStatus = 'ONLINE' | 'OFFLINE';

/** 设备任务状态 */
export type DeviceTaskStatus = 'active' | 'queued' | 'idle';

/** Tabs 选项 */
export type DevicePoolTab = 'standby' | 'event-related';

/** 设备列表项（主视图与弹窗共用数据模型） */
export interface DeviceItem {
  id: string;
  /** 设备 ID */
  deviceId: string;
  /** 设备名称 */
  name: string;
  /** 核心号 */
  coreId: string;
  /** 连通性状态 */
  status: DeviceStatus;
  /** 设备任务状态 */
  taskStatus: DeviceTaskStatus;
  /** 运行次数 */
  operationNum: number;
  accountStatus: string;
  accountStatusName: string;
  deviceTagList: string[];
  deviceIp: string;
  accountName: string;
  /** 设备名称 / 别名（后端新增） */
  deviceName?: string;
  /** 平台账号类型名称（后端新增） */
  platformName?: string;
  /** 今日运行次数（自然日，后端新增；operationNum 为累计） */
  todayOperationNum?: number;
  /** 「活动中」原因（后端新增）：EXECUTING 执行中 / STANDBY_IN_ROOM 在直播间待命 / NONE */
  activeReason?: 'EXECUTING' | 'NONE' | 'STANDBY_IN_ROOM' | string;
}

/** 状态筛选 chip 数据结构 */
export interface StatusFilterChip {
  key: DeviceStatus | 'all';
  label: string;
  count: number;
  color: string;
}

/** 弹窗中设备行数据（含更多业务字段） */
export interface DeviceClusterRow {
  deviceId: string;
  /** 节点编号 */
  deviceIp: string;
  /** 身份 */
  accountName: string;
  /** 连通性 */
  deviceStatus: DeviceStatus;
  /** 业务调度状态 */
  dispatchStatus: string;
  /** 运行次数（累计） */
  operationNum: number;
  /** 今日运行次数（后端新增） */
  todayOperationNum?: number;
  /** 设备名称 / 别名（后端新增） */
  deviceName?: string;
  /** 平台账号类型名称（后端新增） */
  platformName?: string;
  /** 标签列表 */
  deviceTagList: string[];
  /** 关联任务 ID（null=未分配, string=已分配） */
  taskId: string | null;
  /** 事件关联列表 */
  eventList: any[];
}

/** Tab 数据源 */
export interface DevicePoolTabSource {
  tab: DevicePoolTab;
  label: string;
  devices: DeviceItem[];
}

// ======================== 仪表盘（CoreDataDashboard）类型 ========================

/** 仪表盘卡片扩展字段项（后端返回格式，结构与主卡片项一致，parentId 指向父卡片） */
export interface DashboardCardExtensionItem {
  /** 扩展字段配置 ID */
  id: string;
  /** 父卡片配置 ID */
  parentId: string;
  /** 项目类型 */
  projectType: string;
  /** 字段编码（对应 cardData 的 key） */
  fieldCode: string;
  /** 字段名称（展示文案） */
  fieldName: string;
  /** 单位提示文案 */
  unit: string;
  /** 显示标志：0=隐藏, 1=显示 */
  showFlag: number;
  /** 排序号（升序） */
  sortNum: number;
  /** 字段数值颜色 */
  color: string;
}

/** 仪表盘卡片配置项（后端返回格式） */
export interface DashboardCardItem {
  /** 配置 ID */
  id: string;
  /** 项目类型 */
  projectType: string;
  /** 字段编码（对应 cardData 的 key，水位卡为 target_water_level） */
  fieldCode: string;
  /** 字段名称（卡片标题） */
  fieldName: string;
  /** 单位提示文案 */
  unit: string;
  /** 显示标志：0=隐藏, 1=显示 */
  showFlag: number;
  /** 排序号（升序） */
  sortNum: number;
  /** 卡片数值颜色 */
  color: string;
  /** 扩展字段项（卡片主数值后的扩展指标，按 sortNum 升序展示） */
  extensionField?: DashboardCardExtensionItem[];
  /** 可选阈值：超限时卡片变色并闪烁（direction 默认 above，即 ≥ 阈值触发） */
  threshold?: {
    danger?: number;
    direction?: 'above' | 'below';
    warn?: number;
  };
}

/** 仪表盘卡片数据（键值对） */
export interface DashboardCardData {
  [key: string]: string | number;
}

/**
 * 水位图数据点（单个时间切片）
 *
 * 来自统一 WebSocket 端点 ws://test.callfansai.cn/ws/dispatch/waterLevel/{projectId}。
 * 除水位图时序字段外，同时承载仪表盘卡片数值字段（字段名即 cardConfig.fieldCode）。
 */
export interface WaterLevelDataPoint {
  /** X 轴时间标签，如 "2026-07-10 00:00" */
  time: string;
  /** 当前水位（蓝色渐变区域线 / 目标水位卡片第一值） */
  currentLevel: number;
  /** 是否为数据帧；false 时目标水位第一值需向前找 true 的帧 */
  isDataFrame?: boolean;
  /** 自然流量（绿色虚线） */
  naturalFlow: number;
  /** 进入数量（紫色虚线） */
  entryCount: number;
  /** 动作失败率（仪表盘卡片字段） */
  action_fail_rate?: string | number;
  /** 线索转化率（仪表盘卡片字段） */
  clue_convert?: string | number;
  /** 目标水位值（仪表盘卡片字段） */
  target_water_level?: string | number;
  /** 最近未来阶梯目标水位（后端新增，无未来阶梯为 null） */
  nextWaterLevelTarget?: null | number;
  /** 最近未来阶梯生效时间 yyyy-MM-dd HH:mm:ss（后端新增，无则 null） */
  nextWaterLevelTime?: null | string;
  /** 完成互动数（仪表盘卡片字段） */
  complete_interact?: string | number;
  /** 动作吞吐量（仪表盘卡片字段） */
  action_throughput?: string | number;
  /** 活跃设备数（仪表盘卡片字段） */
  active_device?: string | number;
  /** 是否结束（仪表盘卡片字段） */
  isOver?: boolean;
  /** 继续点击的时间（解决 isOver 残留问题：该时间之前的 isOver 可无视） */
  continueTime?: string;
  /** 峰值（仪表盘卡片字段） */
  peak?: string | number;
}

/** 水位图 WS 原始消息中承载的仪表盘字段 key 列表 */
export const WATER_LEVEL_DASHBOARD_FIELDS = [
  'action_fail_rate',
  'clue_convert',
  'target_water_level',
  'complete_interact',
  'action_throughput',
  'active_device',
  'peak',
  'entryCount',
] as const;

/** 水位图完整数据（在 store 中由 WS 原始数组组装，组件直接消费） */
export interface WaterLevelChartData {
  /** X 轴时间标签（已格式化，跨天时显示 "MM-DD HH:mm"，否则 "HH:mm"） */
  timePoints: string[];
  /** 当前水位数据（蓝色渐变区域线），未来点为 null */
  liveData: (number | null)[];
  /** 进入数量数据（紫色虚线），未来点为 null */
  deviceData: (number | null)[];
  /** 自然流量数据（绿色虚线），未来点为 null */
  naturalFlowData: (number | null)[];
  /** 解析后的 Date 对象数组（含补齐点，用于 markLine / 时间比较） */
  _datetimes: (Date | null)[];
}

// ======================== 调度任务（JobTask）类型 ========================

/** 调度任务执行记录（来自 /ws/dispatch/jobTask/{projectId}） */
export interface JobTaskItem {
  id: number;
  projectId: number;
  eventId: number;
  strategyId: number;
  jobId: number;
  deviceId: number;
  deviceIp: string;
  triggerType: string;
  taskStatus: string;
  /** 任务状态名称（后端回显，可能缺失） */
  taskStatusName?: string;
  triggerTime: string;
  finishTime: string | null;
  rpaJobId: string;
  creatorId: string;
  createTime: string;
  updatorId: string | null;
  updateTime: string;
  programName: string;
  likeNum: number|string;
}

/** 仪表盘 Store 状态 */
export interface DashboardStoreState {
  cardConfig: DashboardCardItem[];
  cardData: DashboardCardData;
  chartData: WaterLevelChartData;
}
