/**
 * 事件设备分配情况（纯函数）
 *
 * 设备数不足时后端会按实际可用设备分配；前端展示「实际分配 X/N」。
 * 警告色 / 该行仅在后端 deviceShortage===true（到事件结束仍凑不够计划数）时使用，
 * 爬坡中（X<N 但仍在补设备）不再告警。
 * - X：优先取 WS 实时 executedDeviceCount，回退事件自身字段；
 * - N：PL（内容类）取 contentCount，其余取 totalDevices。
 */
export interface AllocationSource {
  contentCount?: number;
  /** 后端：到事件结束仍凑不够计划设备数 */
  deviceShortage?: boolean;
  executedDeviceCount?: number;
  taskCategory?: string;
  totalDevices?: number;
}

export interface Allocation {
  actual: number;
  /** 设备不足（后端 deviceShortage===true） */
  short: boolean;
  total: number;
}

export function resolveAllocation(
  ev: AllocationSource,
  realtimeExecuted?: null | number,
  realtimeShortage?: boolean | null,
): Allocation | null {
  const total = ev.taskCategory === 'PL' ? ev.contentCount : ev.totalDevices;
  const actual = realtimeExecuted ?? ev.executedDeviceCount;
  if (
    typeof total !== 'number' ||
    typeof actual !== 'number' ||
    Number.isNaN(total) ||
    Number.isNaN(actual)
  ) {
    return null;
  }
  return { actual, total, short: (realtimeShortage ?? ev.deviceShortage) === true };
}

/** 设备不足时的警告色 */
export const ALLOCATION_WARN_COLOR = '#e6a23c';
