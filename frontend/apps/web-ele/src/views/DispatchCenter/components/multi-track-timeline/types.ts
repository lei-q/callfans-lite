/**
 * Timeline Scheme B — 多主轴时间轴组件（剪映风格）类型定义
 *
 * @module multi-track-timeline/types
 */

import type {
  BlockStrategy,
  EntryMode,
  EntryRhythm,
  EventMode,
  ExecuteCycle,
  ExitRhythm,
  FrequencyOption,
  // InteractionMode,
  SimulationBehavior,
  TaskData,
  TopicItem,
} from './types/event-form';

// ====== 事件状态枚举 ======

/**
 * 事件状态枚举
 *
 * 所有状态由后端接口/WebSocket 返回，前端不可手动修改：
 * - NOT_STARTED: 未开始
 * - STARTED: 已开始（运行中）
 * - PAUSED: 已暂停
 * - FINISHED: 已完成
 * - FAILED: 已失败
 * - CANCELLED: 已取消
 */
export type EventStatus =
  | 'CANCELLED'
  | 'FAILED'
  | 'FINISHED'
  | 'NOT_STARTED'
  | 'PAUSED'
  | 'STARTED';

// ====== 核心数据结构 ======

/**
 * 时间轴事件数据
 *
 * 表示时间轴上的一个事件块，包含时间范围、所属轨道、标签和视觉样式。
 * 支持父子层级关系，子事件（parentId 非空）显示为父事件内部的嵌套块。
 *
 * @remarks
 * 所有时间字段均为 Unix 时间戳（毫秒）。
 * trackId 由轨道管理逻辑自动分配和维护。
 */
export interface TimelineEvent {
  /** 事件唯一标识 */
  eventId: string;
  /** 所属主轴的轨道 ID（0-based 编号，由 track manager 管理） */
  trackId: number;
  /** 事件开始时间（Unix 时间戳，毫秒） */
  startTime: number;
  /** 事件结束时间（Unix 时间戳，毫秒） */
  endTime: number;
  /** 事件名称 */
  eventName: string;
  /** 可选自定义颜色（CSS rgba 字符串），不提供时使用默认颜色 */
  color?: string;
  /** 可选父事件 ID，非空时表示该事件为子事件 */
  parentId?: string;
  /** 可选：设备已用数量（用于数据汇总显示） */
  executedDeviceCount?: number;
  /** 可选：设备总数量（用于数据汇总显示） */
  totalDevices?: number;
  /** 可选：提取的设备列表 */
  devices?: Array<{ deviceId: string; deviceIp: string }>;
  /** 可选：事件模式（once=单次, longStay=长期驻留） */
  eventMode?: EventMode;
  /** 可选：入场节奏（sCurve=S曲线, linear=线性, pulse=脉冲） */
  entryRhythm?: EntryRhythm;
  /** 可选：退场节奏（naturalDecay=自然衰减, linearExit=线性退出, directExit=直接退出） */
  exitRhythm?: ExitRhythm;
  /** 可选：入场模式（natural=自然, direct=直达, search=搜索） */
  entryMode?: EntryMode;
  /** 可选：频率选项 */
  operationFrequency?: FrequencyOption;
  /** 可选：自定义操作频率，格式 "min-max" 如 "1-2" */
  customOperationFrequency?: null | string;
  /** 可选：模拟行为（smartStay=智能驻留, staticLurk=静态潜伏） */
  simulationBehavior?: SimulationBehavior;
  /** 可选：动作失败率（%），默认 20 */
  actionFailureRate?: number;
  /** 可选：熔断策略（GLOBAL_PAUSE=全局行为暂停[默认], GLOBAL_EXIT=全局自然退出） */
  blockStrategy?: BlockStrategy;
  /** 可选：是否启用设备排除 */
  deviceExclusion?: boolean;
  /** 可选：互动模式（interactive=互动, nonInteractive=非互动） */
  // interactionMode?: InteractionMode;
  /** 可选：互动次数/分钟 */
  interactionIntimacy?: number;
  /** 可选：话题列表 */
  topics?: TopicItem[];
  /** 可选：执行周期（customTime=自定义时间, runUntilDone=运行至完成） — 对应字典 EXECUTE_CYCLE */
  executeCycle?: ExecuteCycle;
  /** 可选：任务脚本数据 */
  taskData?: null | TaskData;
  /**
   * 事件状态（后端接口/WebSocket 返回字段）
   *
   * 所有状态由后端返回，前端不可手动修改：
   * - NOT_STARTED: 未开始
   * - STARTED: 已开始（运行中）
   * - PAUSED: 已暂停
   * - FINISHED: 已完成
   * - FAILED: 已失败
   * - CANCELLED: 已取消
   */
  eventStatus?: string;
  /** 可选：水位值 */
  waterLevel?: number;
  /** 可选：任务分类 */
  taskCategory?: string;
  /** 可选：任务类型 */
  programName?: string;
  /** 可选：内容数量 */
  contentCount?: number;
  /** 是否霸屏事件 */
  isScreenDominance?: boolean;
  /**
   * 成功次数（后端接口 / WebSocket 返回）
   *
   * 实时值优先取 store.eventExecuteStats，接口返回值为回退。
   */
  successCount?: number;
  /** 失败次数（后端接口 / WebSocket 返回） */
  failureCount?: number;
  /** 失败原因（后端接口 / WebSocket 返回，文本描述；后端已按 key|计划数|实际数 展开） */
  failReason?: string;
  /** 设备不足：到事件结束仍凑不够计划设备数才为 true（爬坡中为 false） */
  deviceShortage?: boolean;
  /** 该事件当前是否处于霸屏中（后端接口 / WebSocket 返回） */
  screenDominance?: boolean;
  /** 正在霸屏的话题 id；null 表示取不到（事件级霸屏） */
  screenDominanceTopicId?: null | string;
}

/**
 * 缩放级别预设
 *
 * 控制基础缩放率（pixels per 5 minutes）：
 * - `small`: 30px/5min，紧凑视图
 * - `medium`: 40px/5min，默认
 * - `large`: 60px/5min，宽敞视图
 */
export type ScaleSize = 'large' | 'medium' | 'small';

/**
 * 缩放配置（计算属性产物）
 *
 * 由当前的 scale size 和 zoom level 动态计算。
 *
 * @remarks
 * `pixelsPerMs` 和 `msPerPixel` 互为倒数关系。
 * 所有坐标映射函数（timeToX / xToTime / dxToMs）依赖此配置。
 */
export interface ScaleConfig {
  /** 每毫秒对应的像素数 */
  pixelsPerMs: number;
  /** 每像素对应的毫秒数 */
  msPerPixel: number;
}

/**
 * 轨道信息
 *
 * 描述一条主轴的渲染信息。
 *
 * @remarks
 * `y` 坐标从 Canvas 顶部计算，已通过 `computeTracks()` 动态计算偏移量。
 */
export interface TrackInfo {
  /** 轨道唯一 ID */
  id: number;
  /** 轨道在 Canvas 上的 Y 坐标（像素） */
  y: number;
}

// ====== 交互状态类型 ======

/**
 * 交互状态（有限状态机）
 *
 * 描述 pointer 事件驱动的当前操作模式：
 * - `idle`: 无操作，空闲状态
 * - `pan`: 拖拽平移时间轴视口
 * - `drag-body`: 拖拽事件主体（保持不变时长）
 * - `drag-left`: 拖拽左侧把手（调整开始时间）
 * - `drag-right`: 拖拽右侧把手（调整结束时间）
 */
export type PS = 'drag-body' | 'drag-left' | 'drag-right' | 'idle' | 'pan';

/**
 * 操作模式 — 区分单事件操作与批量事件操作
 *
 * - `single`: 单选模式，仅一个事件被选中（左键单击、右键切换）
 * - `batch`: 批量多选模式，多个事件同时选中（Ctrl+左键单击）
 *
 * 此状态用于确保两种操作类型的逻辑完全隔离：
 * 进入一种模式时，另一种模式的相关判断状态和临时变量会被重置。
 */
export type OperationMode = 'batch' | 'single';

/**
 * 命中区域类型
 *
 * 描述鼠标指针命中了事件块的哪个区域：
 * - `left`: 左侧拉伸把手（6px 热区）
 * - `right`: 右侧拉伸把手（6px 热区）
 * - `body`: 事件主体（可拖拽移动）
 * - `null`: 未命中任何事件
 */
export type HZ = 'body' | 'left' | 'right' | null;

/**
 * 批量冲突信息
 *
 * 描述批量操作中单个事件与其他事件发生时间重叠的详情，
 * 由 `detectBatchConflicts()` 返回。
 *
 * @module multi-track-timeline/types
 */
export interface BatchConflictInfo {
  /** 发生冲突的事件 ID */
  eventId: string;
  /** 发生冲突的事件标签 */
  eventLabel: string;
  /** 冲突的对方事件 ID 列表 */
  conflictWith: string[];
  /** 冲突的对方事件标签列表 */
  conflictLabels: string[];
}
