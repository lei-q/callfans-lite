/**
 * 事件管理（useEventManager）使用的纯函数
 *
 * 由 composables/useEventManager.ts 抽出：事件 ID 生成、默认轨道选择、
 * 无冲突轨道查找、子事件/主事件时间校验、API payload 与后端数据的互转。
 *
 * @module multi-track-timeline/eventManagerHelpers
 */

import type { TimelineEvent, TrackInfo } from './types';

import { formatDateTime } from '#/utils/date';

/** 生成本地事件 ID：`{prefix}-{时间戳}-{4 位随机}` */
export function genEventId(prefix: 'ev' | 'sub'): string {
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
}

/** 默认轨道：位于轨道列表中间位置，无轨道时为 0 */
export function pickMiddleTrackId(
  tracks: Array<Pick<TrackInfo, 'id'>>,
): number {
  return tracks[Math.floor((tracks.length - 1) / 2)]?.id ?? 0;
}

/**
 * 在已有轨道中查找可容纳 [ns, ne] 的无冲突轨道（闭区间，端点相接算冲突）
 *
 * 子事件不参与；`excludeEventId` 用于粘贴时忽略被剪切事件。
 * 按 trackIds 的迭代顺序返回第一个可用轨道，找不到返回 null。
 */
export function findConflictFreeTrackId(
  events: TimelineEvent[],
  trackIds: Iterable<number>,
  currentTrackId: number,
  ns: number,
  ne: number,
  excludeEventId?: null | string,
): null | number {
  for (const tid of trackIds) {
    if (tid === currentTrackId) continue;
    const peers = events.filter(
      (e) => e.trackId === tid && !e.parentId && e.eventId !== excludeEventId,
    );
    if (!peers.some((e) => ns <= e.endTime && ne >= e.startTime)) return tid;
  }
  return null;
}

/** 时间区间是否与任一事件重叠（inclusive=true 时端点相接也算） */
export function hasTimeOverlap(
  peers: Array<Pick<TimelineEvent, 'endTime' | 'startTime'>>,
  ns: number,
  ne: number,
  inclusive: boolean,
): boolean {
  return peers.some((e) =>
    inclusive
      ? ns <= e.endTime && ne >= e.startTime
      : ns < e.endTime && ne > e.startTime,
  );
}

/**
 * 校验子事件时间：必须在父事件范围内（按分钟精度）且不与同级子事件重叠
 * @returns 失败时返回 i18n key，通过返回 null
 */
export function validateSubEventTime(
  ns: number,
  ne: number,
  parent: Pick<TimelineEvent, 'endTime' | 'startTime'>,
  siblings: Array<Pick<TimelineEvent, 'endTime' | 'startTime'>>,
): null | string {
  if (
    Math.floor(ns / 60_000) < Math.floor(parent.startTime / 60_000) ||
    Math.floor(ne / 60_000) > Math.floor(parent.endTime / 60_000)
  ) {
    return 'multiTrackTimeline.subEventMustBeWithinParent';
  }
  if (hasTimeOverlap(siblings, ns, ne, false)) {
    return 'multiTrackTimeline.subEventTimeOverlap';
  }
  return null;
}

/**
 * 校验主事件时间（仅非编辑模式生效）：
 * - 待执行：开始时间不得早于当前（容忍 3 秒）
 * - 其它状态：结束时间必须在未来
 * @returns 失败时返回 i18n key，通过返回 null
 */
export function validateMainEventTime(
  ns: number,
  ne: number,
  eventStatus: string,
  isEditMode: boolean,
  now: number,
): null | string {
  if (isEditMode) return null;
  if (eventStatus === 'NOT_STARTED') {
    return ns + 3000 < now ? 'multiTrackTimeline.cannotCreateEditInPast' : null;
  }
  return ne <= now ? 'multiTrackTimeline.endTimeMustBeInFuture' : null;
}

/**
 * 将 TimelineEvent 的本地字段映射为后端 API payload 格式
 *
 * 字段映射: trackId→track（排除 trackId 避免冗余），时间转为 `YYYY-MM-DD HH:mm:ss`
 */
export function toApiPayload(
  ev: TimelineEvent,
  projectId: null | string,
): Record<string, any> {
  const { trackId, ...rest } = ev;
  return {
    ...rest,
    track: trackId,
    projectId,
    startTime: formatDateTime(rest.startTime),
    endTime: formatDateTime(rest.endTime),
  };
}

/** 将后端返回事件的 track→trackId（数字）、时间字符串→毫秒时间戳 */
export function normalizeEventTimes(ev: any): any {
  const normalized = { ...ev };
  // 后端返回 track（字符串），前端使用 trackId（数字）
  if ('track' in normalized) {
    normalized.trackId = Number(normalized.track);
    delete normalized.track;
  }
  // 确保 trackId 为数字类型
  if (typeof normalized.trackId === 'string') {
    normalized.trackId = Number(normalized.trackId);
  }
  for (const key of ['startTime', 'endTime']) {
    const val = normalized[key];
    if (typeof val === 'string') {
      const ts = new Date(val).getTime();
      normalized[key] = Number.isNaN(ts) ? val : ts;
    }
  }
  return normalized;
}
