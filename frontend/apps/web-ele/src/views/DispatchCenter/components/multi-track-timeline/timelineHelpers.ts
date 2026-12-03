/**
 * 多主轴时间轴 — 与 Vue / Canvas 状态无关的纯函数集合
 *
 * 由 index.vue 中抽出：时间换算、视口平移目标计算、右键菜单位置估算、
 * Canvas 文本截断、颜色解析、事件 Y 坐标与"同时刻高亮"计算等。
 * 行为与抽取前完全一致，单测见 __tests__/timelineHelpers.test.ts。
 *
 * @module multi-track-timeline/timelineHelpers
 */

import type { TimelineEvent } from './types';

import {
  CONTEXT_MENU,
  FIVE_MIN_MS,
  HALF_DAY_MS,
  LAYOUT,
  MIN_VISIBLE_OFFSET,
  ONE_DAY_MS,
  ONE_MIN_MS,
  PAN_TARGET_RATIO,
} from './constants';
import { formatTimeFull, getSubEventY, isEventExpired } from './utils';

/** 将日期值（字符串 / 数字）转为毫秒时间戳，无效时返回 fallback */
export function toTimestamp(v: any, fallback: number): number {
  if (v == null) return fallback;
  const ts = typeof v === 'string' ? new Date(v).getTime() : Number(v);
  return Number.isNaN(ts) ? fallback : ts;
}

/** 未选中项目时的默认时间轴起点：当前往前推 12 小时，向下对齐到 5 分钟 */
export function computeDefaultTimelineStart(now: number): number {
  return Math.floor((now - HALF_DAY_MS) / FIVE_MIN_MS) * FIVE_MIN_MS;
}

/** 时间窗结束：优先项目结束时间；仅有开始时间时 +24h 兜底；都没有返回 NaN */
export function computeTimeWindowEnd(
  windowStart: number,
  projectEnd: number,
): number {
  if (!Number.isNaN(projectEnd)) return projectEnd;
  if (!Number.isNaN(windowStart)) return windowStart + ONE_DAY_MS;
  return Number.NaN;
}

/** 所有事件的最晚结束时间；无事件返回 0 */
export function computeEventMaxEnd(
  events: Array<Pick<TimelineEvent, 'endTime'>> | null | undefined,
): number {
  if (!events?.length) return 0;
  let maxEnd = 0;
  for (const ev of events) {
    const et = toTimestamp(ev.endTime, 0);
    if (et > maxEnd) maxEnd = et;
  }
  return maxEnd;
}

/** goToNow：让"当前时间"落在视口宽度 1/5 处的 panOffset；非有限值回退 0 */
export function calcPanOffsetForNow(
  now: number,
  startTime: number,
  pixelsPerMs: number,
  viewWidth: number,
): number {
  const target = (now - startTime) * pixelsPerMs - viewWidth / PAN_TARGET_RATIO;
  return Number.isFinite(target) ? target : 0;
}

/**
 * goToProjectStart：让项目开始时间落在视口 1/5 处；
 * 若该位置距左右边缘不足 MIN_VISIBLE_OFFSET 则回退到边缘偏移位置。
 */
export function calcPanOffsetForProjectStart(
  projStart: number,
  startTime: number,
  pixelsPerMs: number,
  viewWidth: number,
): number {
  const abs = (projStart - startTime) * pixelsPerMs;
  let target = abs - viewWidth / PAN_TARGET_RATIO;
  const projX = abs - target;
  if (projX < MIN_VISIBLE_OFFSET) {
    target = abs - MIN_VISIBLE_OFFSET;
  } else if (projX > viewWidth - MIN_VISIBLE_OFFSET) {
    target = abs - (viewWidth - MIN_VISIBLE_OFFSET);
  }
  return Number.isFinite(target) ? target : 0;
}

/** 时间戳 → `YYYY/MM/DD HH:mm:ss` */
export function formatSlashDateTime(t: Date | number): string {
  const d = t instanceof Date ? t : new Date(t);
  const y = d.getFullYear();
  const mo = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  const ss = String(d.getSeconds()).padStart(2, '0');
  return `${y}/${mo}/${day} ${hh}:${mm}:${ss}`;
}

/**
 * 刻度尺主刻度标签：
 * 零点且主刻度 >= 1 分钟显示完整日期；次刻度 < 1 分钟显示到秒；否则 HH:mm。
 */
export function formatRulerLabel(
  t: number,
  majorMs: number,
  minorMs: number,
): string {
  const d = new Date(t);
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  const ss = String(d.getSeconds()).padStart(2, '0');
  const mid = hh === '00' && mm === '00' && ss === '00';
  if (mid && majorMs >= ONE_MIN_MS) {
    const y = d.getFullYear();
    const mo = String(d.getMonth() + 1).padStart(2, '0');
    const day = String(d.getDate()).padStart(2, '0');
    return `${y}-${mo}-${day} 00:00:00`;
  }
  if (minorMs < 60_000) return formatTimeFull(t);
  return `${hh}:${mm}`;
}

/** Canvas 文本按最大宽度二分截断并追加省略号 */
export function truncateText(
  ctx: Pick<CanvasRenderingContext2D, 'measureText'>,
  text: string,
  maxW: number,
): string {
  if (maxW <= 0) return '';
  if (ctx.measureText(text).width <= maxW) return text;
  let hi = text.length;
  let lo = 0;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if (ctx.measureText(`${text.slice(0, mid)}…`).width <= maxW) lo = mid;
    else hi = mid - 1;
  }
  return `${text.slice(0, lo)}…`;
}

/** `#rrggbb` → [r,g,b]；格式不符返回 null */
export function hexToRgb(hex: string): [number, number, number] | null {
  const m = /^#([0-9a-f]{6})$/i.exec(hex);
  if (!m) return null;
  const v = Number.parseInt(m[1]!, 16);
  return [(v >> 16) & 0xff, (v >> 8) & 0xff, v & 0xff];
}

/** 事件块在 Canvas 上的 Y 坐标（子事件贴父事件底部，主事件在轨道行内垂直居中） */
export function getEventBlockY(
  ev: TimelineEvent,
  trackY: number,
  eventHeight: number,
  events: TimelineEvent[],
): number {
  return ev.parentId
    ? getSubEventY(ev, trackY, eventHeight, events)
    : trackY + (LAYOUT.trackRowH - eventHeight) / 2;
}

/**
 * 拖拽中与被拖事件"起止时间相同"的其他事件 ID（用于对齐高亮）。
 * 同轨道主事件之间不参与。
 */
export function getSameTimeHighlightIds(
  events: TimelineEvent[],
  draggingId: null | string | undefined,
): Set<string> {
  const ids = new Set<string>();
  const dgEv = events.find((e) => e.eventId === draggingId);
  if (!dgEv) return ids;
  for (const e of events) {
    if (e.eventId === dgEv.eventId) continue;
    if (e.trackId === dgEv.trackId && !dgEv.parentId && !e.parentId) continue;
    if (
      e.startTime === dgEv.startTime ||
      e.startTime === dgEv.endTime ||
      e.endTime === dgEv.endTime ||
      e.endTime === dgEv.startTime
    )
      ids.add(e.eventId);
  }
  return ids;
}

/**
 * 估算主事件右键菜单可见项数（用于计算菜单高度、避免溢出视口）。
 *
 * 注意：沿用原实现——以 endTime=0 的占位事件判断过期，因此在非编辑模式下恒为"已过期"，返回 1。
 */
export function estimateMainEventItemCount(
  status: string,
  isEditMode: boolean,
): number {
  const expired = isEventExpired({
    eventId: '',
    trackId: 0,
    startTime: 0,
    endTime: 0,
    eventName: '',
    eventStatus: status,
  });
  if (!isEditMode && expired) return 1; // 仅复制
  switch (status) {
    case 'NOT_STARTED': {
      return 5;
    } // 编辑/子事件/复制/剪切/删除
    case 'PAUSED': {
      return 5;
    } // 编辑/子事件/启用/复制/剪切
    case 'STARTED': {
      return 6;
    } // 编辑/子事件/暂停/复制/剪切/终止
    default: {
      return 1;
    } // FINISHED/FAILED/CANCELLED → 仅复制
  }
}

/** 右键菜单高度估算 */
export function estimateMenuHeight(itemCount: number): number {
  return itemCount * CONTEXT_MENU.itemH + CONTEXT_MENU.padding;
}

/** 将菜单视口坐标钳制在窗口内 */
export function clampMenuPosition(
  cx: number,
  cy: number,
  estH: number,
  viewportW: number,
  viewportH: number,
): { x: number; y: number } {
  let x = cx;
  let y = cy;
  if (x + CONTEXT_MENU.width > viewportW)
    x = Math.max(0, viewportW - CONTEXT_MENU.width);
  if (y + estH > viewportH) y = Math.max(0, viewportH - estH);
  return { x, y };
}
