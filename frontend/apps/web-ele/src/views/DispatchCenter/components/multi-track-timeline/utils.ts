/**
 * Timeline Scheme B — 纯工具函数
 *
 * 包含日期格式化、时间解析、事件状态判断和命中检测等无副作用的纯函数。
 * 所有函数均不依赖 Vue 响应式系统，必要时通过参数传入所需数据。
 *
 * @module multi-track-timeline/utils
 */

import { LAYOUT, STATUS_COLOR_MAP } from './constants';
import type { HZ, ScaleConfig, TimelineEvent } from './types';

// ====== 日期格式化 ======

/**
 * 将 Unix 时间戳格式化为 `HH:mm` 字符串
 *
 * 用于刻度标签和引导虚线的时间显示。
 *
 * @param t - Unix 时间戳（毫秒）
 * @returns 格式化的时间字符串，如 "14:30"
 *
 * @example
 * ```ts
 * formatTime(1700000400000) // → "14:20"
 * ```
 */
export function formatTime(t: number): string {
  const d = new Date(t);
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

/**
 * 将 Unix 时间戳格式化为 `HH:mm:ss` 字符串
 *
 * 用于高缩放比例下（秒级刻度）的刻度标签显示，
 * 确保用户能清晰识别具体时间点。
 *
 * @param t - Unix 时间戳（毫秒）
 * @returns 格式化的时间字符串，如 "01:15:25"
 *
 * @example
 * ```ts
 * formatTimeFull(3600000 + 900000 + 25000) // → "01:15:25"
 * ```
 */
export function formatTimeFull(t: number): string {
  const d = new Date(t);
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  const ss = String(d.getSeconds()).padStart(2, '0');
  return `${hh}:${mm}:${ss}`;
}

/**
 * 将毫秒时长格式化为简短单位字符串
 *
 * - 60 秒内：Xs（如 30s）
 * - 60 秒 ~ 60 分钟：Xm Ys（如 5m 30s）
 * - 超过 60 分钟：X.xx h（如 1.50 h）
 *
 * @param durationMs - 时长（毫秒）
 * @returns 格式化后的字符串
 */
export function formatDuration(durationMs: number): string {
  if (!Number.isFinite(durationMs) || durationMs < 0) return '0 s';

  const totalSec = durationMs / 1000;
  const [value, unit] = totalSec < 60
    ? [totalSec, 's']
    : totalSec < 3600
      ? [totalSec / 60, 'm']
      : [totalSec / 3600, 'h'];

  const numStr = value.toFixed(2).replace(/\.00$/, '').replace(/(\.\d)0$/, '$1');
  return `${numStr} ${unit}`;
}

// ====== 日期时间格式化 ======

/**
 * 将 Unix 时间戳格式化为 `YYYY-MM-DDTHH:mm` 字符串
 *
 * 用于对话框中的 datetime-local input 初始化和显示。
 *
 * @param t - Unix 时间戳（毫秒）
 * @returns ISO 8601 风格的日期时间字符串（不含秒和时区）
 *
 * @example
 * ```ts
 * formatDateTime(new Date('2024-01-15T14:30').getTime()) // → "2024-01-15T14:30"
 * ```
 */
export function formatDateTime(t: number): string {
  const d = new Date(t);
  const y = d.getFullYear();
  const mo = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  const h = String(d.getHours()).padStart(2, '0');
  const mi = String(d.getMinutes()).padStart(2, '0');
  return `${y}-${mo}-${day}T${h}:${mi}`;
}

// ====== 时间解析 ======

/**
 * 将 Date 对象或时间字符串安全转换为 Unix 时间戳
 *
 * 用于处理 DatePicker 返回的 Date 对象或字符串值。
 *
 * @param val - Date 对象、时间字符串或 null/undefined
 * @returns Unix 时间戳（毫秒），无效输入返回 NaN
 */
export function dateToTimestamp(val: Date | string | null | undefined): number {
  if (val instanceof Date) return val.getTime();
  if (typeof val === 'string') {
    const t = new Date(val).getTime();
    return isNaN(t) ? parseDateTime(val) : t;
  }
  return NaN;
}

/**
 * 解析日期时间字符串为 Unix 时间戳
 *
 * 支持以下格式：
 * - `YYYY-MM-DDTHH:mm`   （datetime-local input）
 * - `YYYY-MM-DD HH:mm:ss`（后端 API 返回格式）
 * - 其他 JS Date 可解析的字符串
 *
 * @param s - 日期时间字符串
 * @returns Unix 时间戳（毫秒），解析失败时返回 `NaN`
 */
export function parseDateTime(s: string): number {
  // 尝试 T 分隔格式（datetime-local）
  const tIndex = s.indexOf('T');
  if (tIndex > 0) {
    const dp = s.slice(0, tIndex);
    const tp = s.slice(tIndex + 1);
    const [y, mo, d] = dp.split('-').map(Number);
    const [h, mi] = tp.split(':').map(Number);
    if (y && mo && d && h != null && mi != null) {
      return new Date(y, (mo ?? 1) - 1, d!, h!, mi!).getTime();
    }
  }
  // 尝试空格分隔格式（后端 API）
  const parts = s.split(' ');
  if (parts.length === 2) {
    const [y, mo, d] = parts[0]!.split('-').map(Number);
    const timeParts = parts[1]!.split(':');
    const h = Number(timeParts[0]);
    const mi = Number(timeParts[1]);
    const ss = Number(timeParts[2] ?? 0);
    if (y && mo && d && !isNaN(h) && !isNaN(mi)) {
      return new Date(y, (mo ?? 1) - 1, d!, h!, mi!, ss).getTime();
    }
  }
  // 兜底：尝试 JS Date 原生解析
  const t = new Date(s).getTime();
  return isNaN(t) ? NaN : t;
}

// ====== 事件状态 ======

/**
 * 获取事件状态
 *
 * 所有状态由后端接口/WebSocket 返回，前端不基于时间计算状态。
 * 直接返回 event.eventStatus，若未设置则默认 'NOT_STARTED'。
 *
 * @param ev - 事件对象
 * @returns 事件状态字符串
 */
export function getEventState(ev: TimelineEvent): string {
  return ev.eventStatus ?? 'NOT_STARTED';
}

// ====== 子事件 Y 坐标计算 ======

/**
 * 计算子事件在 Canvas 上的 Y 坐标
 *
 * 子事件绘制在父事件内部底部位置，此函数统一计算该偏移量。
 * 在 drawOne、drawGuidelines、drawSelectionGuides、evHit 中共 4 处使用。
 *
 * @param ev - 子事件对象
 * @param trackY - 事件所在轨道的 Y 坐标（通过 getTrackY 获取）
 * @param subEventHeight - 子事件高度（通常为 LAYOUT.subEventH）
 * @param events - 所有事件列表（用于查找父事件）
 * @returns 子事件的 Y 坐标（Canvas 像素）
 *
 * @remarks
 * 如果找不到父事件（数据不一致），则返回轨道垂直居中对齐的位置。
 */
export function getSubEventY(
  ev: TimelineEvent,
  trackY: number,
  subEventHeight: number,
  events: TimelineEvent[],
): number {
  if (!ev.parentId) {
    return trackY + (LAYOUT.trackRowH - subEventHeight) / 2;
  }
  const parent = events.find((e) => e.eventId === ev.parentId);
  const parentY = parent
    ? trackY + (LAYOUT.trackRowH - LAYOUT.eventH) / 2
    : trackY + (LAYOUT.trackRowH - subEventHeight) / 2;
  return parentY + LAYOUT.eventH - subEventHeight;
}

// ====== 命中检测 ======

/**
 * 检测鼠标坐标是否命中某个事件块
 *
 * 遍历所有事件（子事件优先），判断鼠标坐标是否落在事件块的矩形范围内。
 * 子事件优先检测以确保子事件不会被父事件遮挡。
 *
 * @param mx - 鼠标 X 坐标（相对于 Canvas）
 * @param my - 鼠标 Y 坐标（相对于 Canvas）
 * @param events - 所有事件列表
 * @param sc - 当前缩放配置（用于 timeToX 坐标转换）
 * @param tracks - 当前轨道列表（用于 getTrackY）
 * @param timeToX - 时间转像素的函数引用
 * @param getTrackY - 获取轨道 Y 坐标的函数引用
 * @returns 被命中的事件对象，未命中时返回 `null`
 */
export function evHit(
  mx: number,
  my: number,
  events: TimelineEvent[],
  sc: ScaleConfig,
  timeToX: (t: number, sc?: ScaleConfig) => number,
  getTrackY: (tid: number) => number,
): TimelineEvent | null {
  // 子事件优先排序：子事件放在前面，避免被父事件遮挡
  const sorted = [...events].sort((a, b) =>
    a.parentId && !b.parentId ? -1 : !a.parentId && b.parentId ? 1 : 0,
  );
  for (const ev of sorted) {
    const isSub = !!ev.parentId;
    const eventH = isSub ? LAYOUT.subEventH : LAYOUT.eventH;
    const x1 = timeToX(ev.startTime, sc);
    const w = Math.max(timeToX(ev.endTime, sc) - x1, LAYOUT.minEventW);
    const ty = getTrackY(ev.trackId);

    // 计算事件 Y 坐标
    const ey = isSub
      ? getSubEventY(ev, ty, eventH, events)
      : ty + (LAYOUT.trackRowH - eventH) / 2;

    if (mx >= x1 && mx <= x1 + w && my >= ey && my <= ey + eventH) return ev;
  }
  return null;
}

// ====== 命中区域判断 ======

/**
 * 检测鼠标命中了事件块的哪个区域
 *
 * 用于判断用户意图：拖动主体（body）、调整左侧时间（left）、调整右侧时间（right）。
 *
 * @param mx - 鼠标 X 坐标（相对于 Canvas）
 * @param ev - 被命中的事件对象
 * @param timeToX - 时间转像素的函数引用
 * @returns 命中区域类型：`'left'` | `'right'` | `'body'` | `null`
 *
 * @remarks
 * 左右把手热区宽度由 `LAYOUT.handleHitW` 定义（默认 8px）。
 * 如果事件宽度小于最小宽度 `LAYOUT.minEventW`，使用最小宽度进行判断。
 */
export function htl(
  mx: number,
  ev: TimelineEvent,
  timeToX: (t: number) => number,
): HZ {
  const x1 = timeToX(ev.startTime);
  const w = Math.max(timeToX(ev.endTime) - x1, LAYOUT.minEventW);
  if (mx >= x1 && mx < x1 + LAYOUT.handleHitW) return 'left';
  if (mx > x1 + w - LAYOUT.handleHitW && mx <= x1 + w) return 'right';
  if (mx >= x1 + LAYOUT.handleHitW && mx <= x1 + w - LAYOUT.handleHitW)
    return 'body';
  return null;
}

// ====== 事件颜色 ======

/**
 * 获取事件对应的渲染颜色
 *
 * 基于事件 eventStatus 字段从 STATUS_COLOR_MAP 中查找对应颜色。
 * 未匹配到时返回默认蓝色（NOT_STARTED）。
 *
 * @param ev - 事件对象
 * @returns CSS rgba 颜色字符串
 */
export function getEventColor(ev: TimelineEvent): string {
  return STATUS_COLOR_MAP[ev.eventStatus ?? ''] ?? STATUS_COLOR_MAP['NOT_STARTED']!;
}

// ====== 时间边界判断 ======

/**
 * 判断事件是否已过期（结束时间已过）
 *
 * 用于非编辑模式下的操作权限控制：过期事件仅允许复制。
 *
 * @param ev - 事件对象
 * @param now - 可选，指定参考时间（默认 Date.now()）
 * @returns endTime 严格小于当前时间时返回 true
 */
export function isEventExpired(ev: TimelineEvent, now?: number): boolean {
  return (now ?? Date.now()) > ev.endTime;
}

/**
 * 判断事件是否正在运行中（已开始但未结束）
 *
 * 用于非编辑模式下对进行中事件的操作限制：
 * 仅允许右把手拉伸（调整结束时间）和终止操作。
 *
 * @param ev - 事件对象
 * @param now - 可选，指定参考时间（默认 Date.now()）
 * @returns startTime ≤ now ≤ endTime 时返回 true
 */
export function isEventRunning(ev: TimelineEvent, now?: number): boolean {
  const n = now ?? Date.now();
  return ev.startTime <= n && n <= ev.endTime;
}

/**
 * 判断事件是否为未来事件（尚未开始）
 *
 * @param ev - 事件对象
 * @param now - 可选，指定参考时间（默认 Date.now()）
 * @returns startTime > now 时返回 true
 */
export function isEventFuture(ev: TimelineEvent, now?: number): boolean {
  return (now ?? Date.now()) < ev.startTime;
}

/**
 * 统一入口：事件是否允许编辑操作
 *
 * 编辑模式（isEditMode=true）下始终允许。
 * 非编辑模式下，以当前时间为边界——已过期事件禁止除复制外的所有操作。
 *
 * @param ev - 事件对象
 * @param isEditMode - 是否处于编辑模式
 * @param now - 可选，指定参考时间（默认 Date.now()）
 * @returns 可编辑时返回 true
 */
export function isEventEditable(
  ev: TimelineEvent,
  _isEditMode?: boolean,
  _now?: number,
): boolean {
  // 按事件状态判断（不再依赖项目是否 CONFIGURING / 事件是否已过期）：
  // 运行中 / 已过期 / 待执行 / 暂停 均可编辑，已结束（FINISHED/CANCELLED/FAILED）只读。
  return !isEventReadonly(ev);
}

/** 已结束状态：事件只读（不可拖动 / 拉伸 / 编辑），但仍可复制 */
export const READONLY_EVENT_STATUSES: readonly string[] = [
  'FINISHED',
  'CANCELLED',
  'CANCELED',
  'FAILED',
];

export function isEventReadonly(ev: Pick<TimelineEvent, 'eventStatus'>): boolean {
  return READONLY_EVENT_STATUSES.includes(String(ev.eventStatus ?? ''));
}


export function formatTextareaCount(src: string) {
  return src.split('\n').filter((line) => line.trim() !== '').length || 0;
}
