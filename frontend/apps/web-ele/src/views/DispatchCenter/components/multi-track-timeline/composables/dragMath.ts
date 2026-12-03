/**
 * 拖拽交互中的纯计算函数
 *
 * 由 useDragInteraction.ts 抽出：时间钳制、吸附目标检测、跨轨道意图判定、
 * 子事件/批量选中事件的位移同步与回滚。不依赖 Vue 响应式与 DOM，
 * 带副作用的函数只会原地修改传入的事件对象（与抽取前行为一致）。
 *
 * @module multi-track-timeline/composables/dragMath
 */

import type { TimelineEvent, TrackInfo } from '../types';

import {
  LAYOUT,
  MIN_EVENT_MS,
  SNAP_PX,
  TRACK_ADD_MAX_MARGIN,
} from '../constants';

/** 批量选中事件拖拽开始时的原始时间快照 */
export type BatchOriginals = Map<string, { end: number; start: number }>;

/** Y 轴吸附目标 */
export interface SnapTarget {
  dragSide: 'end' | 'start';
  eventId: string;
  time: number;
  type: 'end' | 'start';
}

// ====== 时间钳制 ======

export interface BodyDragInput {
  /** 拖拽开始时的 startTime */
  origStart: number;
  /** 事件时长（保持不变） */
  durMs: number;
  /** 水平位移换算后的毫秒 */
  dxMs: number;
  /** 子事件的父事件（用于钳制在父事件范围内） */
  parent?: null | Pick<TimelineEvent, 'endTime' | 'startTime'>;
  isEditMode: boolean;
  now: number;
  /** 本次拖拽中 startTime 是否已被钳制到当前时间 */
  wasClamped: boolean;
  /** 项目时间窗（NaN = 未配置，对应钳制跳过） */
  windowStart: number;
  windowEnd: number;
  /**
   * 事件已开始（拖拽开始时 startTime < now：运行中 / 已过期）。
   * 已开始的事件允许移动，但新起点不得早于当前时间（不可拖回「已执行部分」造成时间倒置），
   * 后端会截断原事件并在新位置新增事件。
   */
  isStarted?: boolean;
}

/** drag-body：计算新的 startTime 及"被钳制到当前时间"标记 */
export function clampBodyDragStart(p: BodyDragInput): {
  /** 已开始事件因保护被钳制到当前时间（仅发生时为 true） */
  clampedToNow?: boolean;
  ns: number;
  wasClamped: boolean;
} {
  let ns = p.origStart + p.dxMs;
  let wasClamped = p.wasClamped;
  // 子事件：钳制在父事件时间范围内
  if (p.parent)
    ns = Math.max(p.parent.startTime, Math.min(ns, p.parent.endTime - p.durMs));
  // 防止将未来事件拖到过去（编辑模式下跳过此守卫）
  if (!p.isEditMode) {
    if (p.origStart >= p.now && ns <= p.now) {
      ns = p.now;
      wasClamped = true;
    }
    // 若事件被拖回到未来时间，清除钳位标志（最终位置决定是否弹窗）
    if (wasClamped && ns > p.now) wasClamped = false;
  }
  // 已开始事件：新起点不得早于当前时间（与是否编辑模式无关）
  let clampedToNow = false;
  if (p.isStarted && ns < p.now) {
    ns = p.now;
    clampedToNow = true;
  }
  // 钳制在项目时间窗内：startTime ≥ 当前时间，endTime ≤ 项目结束
  if (!Number.isNaN(p.windowStart)) ns = Math.max(ns, p.now);
  if (!Number.isNaN(p.windowEnd)) ns = Math.min(ns, p.windowEnd - p.durMs);
  return clampedToNow ? { clampedToNow, ns, wasClamped } : { ns, wasClamped };
}

export interface LeftDragInput {
  origStart: number;
  dxMs: number;
  parent?: null | Pick<TimelineEvent, 'startTime'>;
  /** 当前 endTime（最小时长约束基准） */
  endTime: number;
  isEditMode: boolean;
  now: number;
  wasClamped: boolean;
  windowStart: number;
  /** 事件已开始（startTime < now）：只能向右收缩到 ≥ now，或保持原起点，不得向左延伸到已执行部分 */
  isStarted?: boolean;
}

/** drag-left：计算新的 startTime（含最小时长约束）及钳制标记 */
export function clampLeftDragStart(p: LeftDragInput): {
  start: number;
  wasClamped: boolean;
} {
  let ns = p.origStart + p.dxMs;
  let wasClamped = p.wasClamped;
  if (p.parent) ns = Math.max(p.parent.startTime, ns);
  if (!p.isEditMode) {
    if (p.origStart >= p.now && ns <= p.now) {
      ns = p.now;
      wasClamped = true;
    }
    if (p.origStart < p.now && ns < p.origStart) ns = p.origStart;
    if (wasClamped && ns > p.now) wasClamped = false;
  }
  // 已开始事件：起点要么保持原值（不向左延伸），要么 ≥ now（不落入已执行部分）；
  // 与是否编辑模式无关
  if (p.isStarted) {
    ns = ns <= p.origStart ? p.origStart : Math.max(ns, p.now);
  }
  if (!Number.isNaN(p.windowStart) && !p.isStarted)
    ns = Math.max(ns, p.now);
  const me = p.endTime - MIN_EVENT_MS;
  return { start: Math.min(ns, me), wasClamped };
}

export interface RightDragInput {
  origEnd: number;
  dxMs: number;
  parent?: null | Pick<TimelineEvent, 'endTime'>;
  /** 事件当前是否进行中（结束时间不得早于当前时间） */
  isRunning: boolean;
  /** 事件已开始（运行中 / 已过期）：结束时间同样不得早于当前时间，避免倒置 */
  isStarted?: boolean;
  isEditMode: boolean;
  now: number;
  windowEnd: number;
  /** 当前 startTime（最小时长约束基准） */
  startTime: number;
}

/** drag-right：计算新的 endTime（含最小时长约束） */
export function clampRightDragEnd(p: RightDragInput): number {
  let ne = p.origEnd + p.dxMs;
  if (p.parent) ne = Math.min(p.parent.endTime, ne);
  if (p.isRunning || p.isStarted) ne = Math.max(p.now, ne);
  if (!Number.isNaN(p.windowEnd)) ne = Math.min(ne, p.windowEnd);
  return Math.max(p.startTime + MIN_EVENT_MS, ne);
}

// ====== 子事件 / 批量选中事件同步 ======

type ChildSnapshot = Record<string, number>;

/** 子事件按"快照 + delta"整体位移（父事件整体移动 / 吸附位移） */
export function shiftChildrenFromSnapshot(
  events: TimelineEvent[],
  parentId: string,
  childStarts: ChildSnapshot,
  childEnds: ChildSnapshot,
  delta: number,
): void {
  for (const ch of events) {
    if (ch.parentId === parentId && childStarts[ch.eventId] !== undefined) {
      ch.startTime = childStarts[ch.eventId]! + delta;
      ch.endTime = childEnds[ch.eventId]! + delta;
    }
  }
}

/** drag-body：批量选中事件（及其子事件）按主事件 delta 同步移动 */
export function syncBatchBodyMove(
  events: TimelineEvent[],
  selIds: Set<string>,
  draggingId: string,
  originals: BatchOriginals,
  delta: number,
): void {
  if (selIds.size <= 1) return;
  for (const other of events) {
    if (other.eventId === draggingId) continue;
    if (!selIds.has(other.eventId)) continue;
    if (other.parentId) continue; // 子事件由其父事件负责同步
    const orig = originals.get(other.eventId);
    if (orig) {
      other.startTime = orig.start + delta;
      other.endTime = orig.end + delta;
      other.executeCycle = 'CUSTOM_TIME';
    }
    for (const ch of events) {
      if (ch.parentId === other.eventId) {
        ch.startTime += delta;
        ch.endTime += delta;
      }
    }
  }
}

/** drag-left：批量选中事件同步拉伸左把手（逐事件独立最小宽度钳制） */
export function syncBatchLeftResize(
  events: TimelineEvent[],
  selIds: Set<string>,
  draggingId: string,
  originals: BatchOriginals,
  delta: number,
): void {
  if (selIds.size <= 1) return;
  for (const other of events) {
    if (other.eventId === draggingId) continue;
    if (!selIds.has(other.eventId)) continue;
    if (other.parentId) continue;
    const orig = originals.get(other.eventId);
    const newStart = (orig?.start ?? other.startTime) + delta;
    const otherMe = (orig?.end ?? other.endTime) - MIN_EVENT_MS;
    other.startTime = Math.min(newStart, otherMe);
    other.executeCycle = 'CUSTOM_TIME';
  }
}

/** drag-right：批量选中事件同步拉伸右把手（逐事件独立最小宽度钳制） */
export function syncBatchRightResize(
  events: TimelineEvent[],
  selIds: Set<string>,
  draggingId: string,
  originals: BatchOriginals,
  delta: number,
): void {
  if (selIds.size <= 1) return;
  for (const other of events) {
    if (other.eventId === draggingId) continue;
    if (!selIds.has(other.eventId)) continue;
    if (other.parentId) continue;
    const orig = originals.get(other.eventId);
    const newEnd = (orig?.end ?? other.endTime) + delta;
    const otherMe = (orig?.start ?? other.startTime) + MIN_EVENT_MS;
    other.endTime = Math.max(newEnd, otherMe);
    other.executeCycle = 'CUSTOM_TIME';
  }
}

/** drag-left：父事件左把手向右收缩时子事件随之后移，且不超出父事件结束 */
export function syncChildrenLeftResize(
  events: TimelineEvent[],
  parent: TimelineEvent,
  childStarts: ChildSnapshot,
  childEnds: ChildSnapshot,
  delta: number,
): void {
  for (const ch of events) {
    if (ch.parentId !== parent.eventId || childStarts[ch.eventId] === undefined)
      continue;
    if (delta > 0) {
      ch.startTime = childStarts[ch.eventId]! + delta;
      ch.endTime = childEnds[ch.eventId]! + delta;
      if (ch.endTime > parent.endTime) ch.endTime = parent.endTime;
    } else {
      ch.startTime = childStarts[ch.eventId]!;
      ch.endTime = childEnds[ch.eventId]!;
    }
  }
}

/** drag-right：父事件右把手向左收缩时子事件结束时间不超出父事件 */
export function syncChildrenRightResize(
  events: TimelineEvent[],
  parent: TimelineEvent,
  childStarts: ChildSnapshot,
  childEnds: ChildSnapshot,
  delta: number,
): void {
  for (const ch of events) {
    if (ch.parentId !== parent.eventId || childStarts[ch.eventId] === undefined)
      continue;
    if (delta < 0) {
      ch.startTime = childStarts[ch.eventId]!;
      ch.endTime = Math.min(childEnds[ch.eventId]!, parent.endTime);
    } else {
      ch.startTime = childStarts[ch.eventId]!;
      ch.endTime = childEnds[ch.eventId]!;
    }
  }
}

/** 将批量选中事件回滚到原始时间 */
export function rollbackBatchOriginals(
  events: TimelineEvent[],
  originals: BatchOriginals,
): void {
  for (const [id, original] of originals) {
    const e = events.find((item) => item.eventId === id);
    if (e) {
      e.startTime = original.start;
      e.endTime = original.end;
    }
  }
}

// ====== 冲突检测 ======

/** 子事件与同级子事件的时间重叠（闭区间，端点相接也算冲突） */
export function findSiblingConflictIds(
  ev: TimelineEvent,
  events: TimelineEvent[],
): string[] {
  return events
    .filter((e) => e.parentId === ev.parentId && e.eventId !== ev.eventId)
    .filter((s) => ev.startTime <= s.endTime && ev.endTime >= s.startTime)
    .map((s) => s.eventId);
}

/**
 * 批量 resize 结束后：选中的主事件是否与同轨道的未选中主事件重叠
 * （选中事件之间的重叠是预期行为，不算冲突）
 */
export function hasBatchResizeConflict(
  events: TimelineEvent[],
  selectedIds: Set<string>,
): boolean {
  const nonSelected = events.filter(
    (e) => !selectedIds.has(e.eventId) && !e.parentId,
  );
  for (const sel of events) {
    if (!selectedIds.has(sel.eventId) || sel.parentId) continue;
    const peers = nonSelected.filter((o) => o.trackId === sel.trackId);
    for (const peer of peers) {
      if (sel.startTime < peer.endTime && sel.endTime > peer.startTime)
        return true;
    }
  }
  return false;
}

// ====== Y 轴吸附 ======

/**
 * 检测拖拽事件起止与其它主事件起止的对齐（阈值 SNAP_PX 像素）
 *
 * start 侧对齐时，若参考时间点已过去且拖拽事件原始 startTime 在未来，则不吸附；
 * end 侧始终允许。
 */
export function computeSnapTargets(
  events: TimelineEvent[],
  ev: TimelineEvent,
  origStart: number,
  msPerPixel: number,
  now: number,
): SnapTarget[] {
  const targets: SnapTarget[] = [];
  if (ev.parentId) return targets;
  const snapMs = msPerPixel * SNAP_PX;
  for (const other of events) {
    if (other.eventId === ev.eventId || other.parentId) continue;
    const ds = Math.abs(ev.startTime - other.startTime);
    if (ds <= snapMs && !(other.startTime < now && origStart >= now)) {
      targets.push({
        eventId: other.eventId,
        time: other.startTime,
        type: 'start',
        dragSide: 'start',
      });
    }
    const de = Math.abs(ev.startTime - other.endTime);
    if (de <= snapMs && !(other.endTime < now && origStart >= now)) {
      targets.push({
        eventId: other.eventId,
        time: other.endTime,
        type: 'end',
        dragSide: 'start',
      });
    }
    const ds2 = Math.abs(ev.endTime - other.startTime);
    if (ds2 <= snapMs)
      targets.push({
        eventId: other.eventId,
        time: other.startTime,
        type: 'start',
        dragSide: 'end',
      });
    const de2 = Math.abs(ev.endTime - other.endTime);
    if (de2 <= snapMs)
      targets.push({
        eventId: other.eventId,
        time: other.endTime,
        type: 'end',
        dragSide: 'end',
      });
  }
  return targets;
}

/** 在吸附目标中取距离最近者（并列取先出现的） */
export function pickNearestSnapTarget(
  targets: SnapTarget[],
  ev: Pick<TimelineEvent, 'endTime' | 'startTime'>,
): null | SnapTarget {
  let best: null | SnapTarget = null;
  let bestDist = Infinity;
  for (const st of targets) {
    const refTime = st.dragSide === 'start' ? ev.startTime : ev.endTime;
    const dist = Math.abs(refTime - st.time);
    if (dist < bestDist) {
      bestDist = dist;
      best = st;
    }
  }
  return best;
}

// ====== 跨轨道意图 ======

export type CrossTrackIntent =
  /** 无状态变化 */
  | { ctt: number; floatY: number; nth: number; type: 'newTrack' }
  /** 多选模式下 Y 方向拖动被阻止（需标记 yBlockMsg 并设置 not-allowed 光标） */
  | { ctt: number; floatY: number; type: 'track' }
  /** 回到原轨道：清除跨轨道意图 */
  | { type: 'blocked' }
  /** 进入已有轨道 */
  | { type: 'none' }
  /** 在上/下方新建轨道 */
  | { type: 'reset' };

export interface CrossTrackInput {
  /** 当前鼠标 Y（相对 Canvas） */
  my: number;
  /** pointerdown 时鼠标 Y */
  startMouseY: number;
  origTrackId: number;
  /** 多选（>1）时禁止跨轨道 */
  multiSelected: boolean;
  tracks: TrackInfo[];
  getTrackY: (tid: number) => number;
  getTrackAtY: (y: number) => null | number;
}

/** 根据鼠标 Y 判定跨轨道意图（updateCT 的纯计算部分） */
export function resolveCrossTrackIntent(p: CrossTrackInput): CrossTrackIntent {
  const dy = p.my - p.startMouseY;
  if (p.multiSelected) {
    return Math.abs(dy) > 8 ? { type: 'blocked' } : { type: 'none' };
  }
  const origTrackCenter = p.getTrackY(p.origTrackId) + LAYOUT.trackRowH / 2;
  let floatY = origTrackCenter + dy - LAYOUT.trackRowH / 2;
  if (floatY < LAYOUT.trackAreaTop) floatY = LAYOUT.trackAreaTop;
  const tt = p.getTrackAtY(floatY + LAYOUT.trackRowH / 2);

  // 死区检查：须移出原轨道中心 ≥ crossTrackDeadZone 才允许跨轨道操作
  if (Math.abs(p.my - origTrackCenter) < LAYOUT.crossTrackDeadZone)
    return { type: 'none' };
  if (tt === p.origTrackId) return { type: 'reset' };
  if (tt !== null) return { type: 'track', ctt: tt, floatY };

  // 鼠标在轨道区域之外 → 检查是否需要在上方/下方新建轨道
  const ft = p.tracks[0];
  const lt = p.tracks[p.tracks.length - 1];
  if (!ft || !lt) return { type: 'none' };
  if (p.my < ft.y - LAYOUT.crossTrackDeadZone) {
    const margin = ft.y - p.my;
    if (margin <= TRACK_ADD_MAX_MARGIN && margin >= LAYOUT.crossTrackDeadZone) {
      let nth = p.my - LAYOUT.trackRowH / 2;
      if (nth < LAYOUT.trackAreaTop) nth = LAYOUT.trackAreaTop;
      return { type: 'newTrack', ctt: -1, floatY, nth };
    }
  } else if (p.my > lt.y + LAYOUT.trackRowH / 2) {
    const margin = p.my - (lt.y + LAYOUT.trackRowH / 2);
    if (margin <= TRACK_ADD_MAX_MARGIN && margin >= LAYOUT.crossTrackDeadZone) {
      return {
        type: 'newTrack',
        ctt: lt.id + 1,
        floatY,
        nth: p.my - LAYOUT.trackRowH / 2,
      };
    }
  }
  return { type: 'none' };
}
