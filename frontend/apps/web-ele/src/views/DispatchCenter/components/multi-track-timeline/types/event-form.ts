/**
 * Timeline Scheme B — 事件表单相关类型定义
 *
 * 所有策略字段的类型值均从 `#/dic-data` 的 Options 数组中派生，
 * 确保类型定义与下拉选项的 value 完全一致，消除重复维护风险。
 *
 * @module multi-track-timeline/types/event-form
 */

import type {
  DeviceRangeOptions,
  EntryModeOptions,
  EntryRhythmOptions,
  EventModeOptions,
  ExecutionCycleOptions,
  ExitRhythmOptions,
  FrequencyOptions,
  FuseStrategyOptions,
  // InteractionModeOptions,
  SimulationBehaviorOptions,
} from '#/dic-data';

// ====== 从 dic-data Options 派生的业务类型 ======

export type DeviceRange = (typeof DeviceRangeOptions)[number]['value'];

export type EventMode = (typeof EventModeOptions)[number]['value'];

export type EntryRhythm = (typeof EntryRhythmOptions)[number]['value'];

export type ExitRhythm = (typeof ExitRhythmOptions)[number]['value'];

export type EntryMode = (typeof EntryModeOptions)[number]['value'];

export type FrequencyOption = (typeof FrequencyOptions)[number]['value'];

export type SimulationBehavior =
  (typeof SimulationBehaviorOptions)[number]['value'];

export type BlockStrategy = (typeof FuseStrategyOptions)[number]['value'];

// export type InteractionMode =
//   (typeof InteractionModeOptions)[number]['value'];

export type ExecuteCycle = (typeof ExecutionCycleOptions)[number]['value'];

// ====== 无对应 dic-data Option 的独立类型 ======

// export type MatchTag = 'weight' | 'force';

export type ExpansionMode = 'MAX_CYCLE' | 'CONTINUOUS_RANDOM';

export type PresetTopicPoolMode = 'manual' | 'synonym';

// ====== 接口定义 ======

export interface CustomFilterDevice {
  deviceId: string;
  deviceIp: string;
  accountName: string;
}

export interface TopicItem {
  id: string;
  name: string;
  percentage: number;
  completed: number;
  total: number;
  /** 匹配标签：权重匹配 | 强制绑定 */
  // matchTag: MatchTag;
  /** 设备类型 */
  deviceType: DeviceRange;
  /** 提交时从 devices 提取的设备列表（回显用） */
  devices?: Array<CustomFilterDevice>;
  /** 扩容模式：最大循环XX遍 | 持续乱序抽取XX条 */
  expansionMode: ExpansionMode;
  /** 扩容数量（次/条） */
  expansionCount?: number;
  /** 预设话题池模式：手动编辑 | 同义置换 */
  presetTopicPoolMode: PresetTopicPoolMode;
  /** 预设话题池内容 */
  presetTopicPoolContent: string;
}

export interface TagItem {
  tagId: string;
  tagName: string;
}



export type TaskData = Record<string, any>;

export interface EventFormData {
  eventId?: string;
  eventName: string;
  totalDevices: number;
  customFilterValue: CustomFilterDevice[] | null;
  eventMode: EventMode | undefined;
  entryRhythm: EntryRhythm;
  exitRhythm: ExitRhythm;
  entryMode: EntryMode;
  operationFrequency: FrequencyOption;
  /** 自定义操作频率，格式 "min-max" 如 "1-2" */
  customOperationFrequency?: string | null;
  simulationBehavior: SimulationBehavior;
  actionFailureRate: number | undefined;
  blockStrategy: BlockStrategy;
  deviceExclusion: boolean;
  // interactionMode: InteractionMode;
  interactionIntimacy: number;
  topics: TopicItem[];
  executeCycle: ExecuteCycle | undefined;
  executeTimeRange: [string, string] | null;
  taskData: TaskData | null;
  startTime: any;
  endTime: any;
  isScreenDominance: boolean;
}
