// 【差分测试夹具】抽取前 index.vue 中 Canvas 绘制代码的原样副本（仅替换 props/store 取值方式），
// 仅供 rendererDiff.test.ts 对比使用；浏览器实测确认后可与该测试一并删除。
/* eslint-disable */
// @ts-nocheck
/**
 * 多主轴时间轴 — Canvas 渲染器（工厂）
 *
 * 由 index.vue 中抽出的全部 Canvas 绘制逻辑（刻度尺 / 轨道 / 事件块 / 引导线 / 吸附线 /
 * 项目起止边界 / 当前时间线 / 缩放角标）。渲染所需的响应式状态与交互 getter 均通过
 * `deps` 注入，渲染逻辑本身与抽取前逐行一致。
 *
 * 注意：`getStartTime` 必须是 getter——时间轴起点在项目切换时会被重新赋值。
 *
 * @module multi-track-timeline/useTimelineRenderer
 */

import type { Ref } from 'vue';

import { $t } from '@vben/locales';

import { ALLOCATION_WARN_COLOR, resolveAllocation } from '../deviceAllocation';
import type { ThemeColors } from '../constants';
import {
  BOUNDARY_COLORS,
  BOUNDARY_VISIBLE_MARGIN,
  LAYOUT,
  ONE_MIN_MS,
} from '../constants';
import type { useTrackManager } from '../composables/useTrackManager';
import {
  formatRulerLabel,
  formatSlashDateTime,
  getEventBlockY,
  getSameTimeHighlightIds,
  toTimestamp,
} from '../timelineHelpers';
import type { PS, ScaleConfig, TimelineEvent } from '../types';
import {
  formatDuration,
  getSubEventY,
  formatTime,
  formatTimeFull,
  getEventColor,
  isEventReadonly,
} from '../utils';

export interface TimelineRendererDeps {
  canvasRef: Ref<HTMLCanvasElement | null>;
  colors: Ref<ThemeColors>;
  /** 悬停的"拖拽中事件"等拖拽状态 getter（来自 useDragInteraction） */
  drag: {
    getConflictIds: () => string[];
    getCrossTrackTarget: () => null | number;
    getDgId: () => null | string;
    getDragFloatY: () => null | number;
    getHasConflict: () => boolean;
    getNearEndB: () => boolean;
    getNearStartB: () => boolean;
    getNewTrackY: () => null | number;
    getNlh: () => boolean;
    getPs: () => PS;
    getSnapTargets: () => Array<{ time: number }>;
  };
  eventBgImage: Ref<HTMLImageElement | null>;
  eventExecuteCounts: Ref<Map<string, number>>;
  cutEventId: Ref<null | string>;
  getEvents: () => TimelineEvent[];
  getProjectDetail: () => any;
  getStartTime: () => number;
  getTickIntervals: () => { majorMs: number; minorMs: number };
  isDraggingEndLine: Ref<boolean>;
  isEndLineBeforeNow: Ref<boolean>;
  isLocked: Ref<boolean>;
  panOffset: Ref<number>;
  scaleConfig: Ref<ScaleConfig>;
  selectedEventId: Ref<null | string>;
  selectedEventIds: Ref<Set<string>>;
  timeToX: (t: number, po: number, bt: number, sc?: ScaleConfig) => number;
  trackManager: ReturnType<typeof useTrackManager>;
  xToTime: (x: number, po: number, bt: number, sc?: ScaleConfig) => number;
  zoomLevel: Ref<number>;
}

export function createTimelineRenderer(deps: TimelineRendererDeps) {
  const {
    canvasRef,
    colors,
    cutEventId,
    eventBgImage,
    eventExecuteCounts,
    getTickIntervals,
    isDraggingEndLine,
    isEndLineBeforeNow,
    isLocked,
    panOffset,
    scaleConfig,
    selectedEventId,
    selectedEventIds,
    timeToX,
    trackManager,
    xToTime,
    zoomLevel,
  } = deps;
  const {
    getConflictIds,
    getCrossTrackTarget,
    getDgId,
    getDragFloatY,
    getHasConflict,
    getNearEndB,
    getNearStartB,
    getNewTrackY,
    getNlh,
    getPs,
    getSnapTargets,
  } = deps.drag;

  let ctx: CanvasRenderingContext2D | null = null;
  let rp = false;

  /** 绑定 2D 上下文（onMounted 中调用） */
  function setContext(c: CanvasRenderingContext2D | null) {
    ctx = c;
  }

function truncateText(
  ctx2: CanvasRenderingContext2D,
  text: string,
  maxW: number,
): string {
  if (maxW <= 0) return '';
  if (ctx2.measureText(text).width <= maxW) return text;
  let hi = text.length;
  let lo = 0;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if (ctx2.measureText(`${text.slice(0, mid)}\u2026`).width <= maxW) lo = mid;
    else hi = mid - 1;
  }
  return `${text.slice(0, lo)}\u2026`;
}

function hexToRgb(hex: string): [number, number, number] | null {
  const m = /^#([0-9a-f]{6})$/i.exec(hex);
  if (!m) return null;
  const v = Number.parseInt(m[1]!, 16);
  return [(v >> 16) & 0xff, (v >> 8) & 0xff, v & 0xff];
}

function render() {
  if (!ctx || !canvasRef.value) return;
  const dpr = window.devicePixelRatio || 1;
  const rect = canvasRef.value.getBoundingClientRect();
  canvasRef.value.width = rect.width * dpr;
  canvasRef.value.height = rect.height * dpr;
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  const W = rect.width;
  const H = rect.height;
  ctx.fillStyle = colors.value.bg;
  ctx.fillRect(0, 0, W, H);
  const vs = xToTime(0, panOffset.value, deps.getStartTime());
  const ve = xToTime(W, panOffset.value, deps.getStartTime());
  const sc = scaleConfig.value;
  drawRuler(W, vs, ve, sc);
  trackManager.computeTracks(
    getPs() === 'drag-body' && getNewTrackY() !== null,
    getCrossTrackTarget(),
  );
  drawTracks(W);
  drawCrossTrackHint(W);
  drawEvents(sc);
  drawGuidelines(sc);
  drawSelectionGuides(sc);
  drawSnapHighlight(W, sc);
  const areaH = trackManager.getTrackAreaH(false);
  const areaBottom = LAYOUT.trackAreaTop + areaH;
  drawTimeBoundaries(W, areaBottom, H, sc);
  drawNowLine(W, areaBottom, sc);
  if (isLocked.value && ctx) {
    ctx.font = 'bold 20px sans-serif';
    ctx.textAlign = 'left';
    ctx.fillStyle = 'rgba(255,100,100,0.6)';
    ctx.fillText('\uD83D\uDD12', 12, LAYOUT.axisY + 18);
  }
  const zoomText = $t('multiTrackTimeline.zoomScale', {
    percent: Math.round(zoomLevel.value * 100),
  });
  ctx.font = '11px monospace';
  ctx.textAlign = 'right';
  const tw = ctx.measureText(zoomText).width + 8;
  ctx.fillStyle = colors.value.zoomBg;
  ctx.fillRect(W - tw - 8, areaBottom - 16, tw, 16);
  ctx.fillStyle = colors.value.zoomText;
  ctx.fillText(zoomText, W - 12, areaBottom - 4);
}

// ====== drawRuler / drawTracks / drawOne / ... ======
// (完整 Canvas 渲染函数 — 保持与原文件一致)

function drawRuler(W: number, vs: number, ve: number, sc: any) {
  if (!ctx) return;
  const { majorMs, minorMs } = getTickIntervals();
  const se = selectedEventId.value
    ? deps.getEvents().find((e) => e.eventId === selectedEventId.value)
    : null;
  const hlTimes = se ? new Set([se.endTime, se.startTime]) : new Set<number>();
  const SNAP = Math.max(minorMs, 1000);
  const isHL = (t: number) => {
    for (const ht of hlTimes) if (Math.abs(t - ht) < SNAP) return true;
    return false;
  };
  const fM = Math.ceil(vs / majorMs) * majorMs;
  const lM = Math.floor(ve / majorMs) * majorMs;
  ctx.font = '10px "Courier New",monospace';
  ctx.textAlign = 'center';
  const labelSpacing = majorMs * sc.pixelsPerMs;
  const labelStep = Math.max(1, Math.ceil(70 / Math.max(labelSpacing, 1)));
  let labelIdx = 0;
  for (let t = fM; t <= lM; t += majorMs) {
    const x = timeToX(t, panOffset.value, deps.getStartTime(), sc);
    if (x < -20 || x > W + 20) continue;
    const showLabel = labelIdx % labelStep === 0;
    labelIdx++;
    const hl = isHL(t);
    ctx.strokeStyle = hl ? colors.value.rulerHighlight : colors.value.tickMajor;
    ctx.lineWidth = hl ? 2.5 : 2;
    ctx.beginPath();
    ctx.moveTo(x, LAYOUT.axisY - 14);
    ctx.lineTo(x, LAYOUT.axisY + 6);
    ctx.stroke();
    if (!showLabel) continue;
    const d = new Date(t);
    const hh = String(d.getHours()).padStart(2, '0');
    const mm = String(d.getMinutes()).padStart(2, '0');
    const ss = String(d.getSeconds()).padStart(2, '0');
    const mid = hh === '00' && mm === '00' && ss === '00';
    let lb: string;
    if (mid && majorMs >= ONE_MIN_MS) {
      const y = d.getFullYear();
      const mo = String(d.getMonth() + 1).padStart(2, '0');
      const day = String(d.getDate()).padStart(2, '0');
      lb = `${y}-${mo}-${day} 00:00:00`;
    } else if (minorMs < 60_000) {
      lb = formatTimeFull(t);
    } else {
      lb = `${hh}:${mm}`;
    }
    ctx.fillStyle = hl ? colors.value.rulerHighlight : colors.value.tickLabel;
    ctx.fillText(lb, x, LAYOUT.axisY - 18);
  }
  const fm = Math.ceil(vs / minorMs) * minorMs;
  const lm = Math.floor(ve / minorMs) * minorMs;
  ctx.strokeStyle = colors.value.tickMinor;
  ctx.lineWidth = 1;
  for (let t = fm; t <= lm; t += minorMs) {
    if (t % majorMs === 0) continue;
    const x = timeToX(t, panOffset.value, deps.getStartTime(), sc);
    const hl = isHL(t);
    if (x < -20 || x > W + 20) continue;
    ctx.strokeStyle = hl
      ? colors.value.rulerHighlightMinor
      : colors.value.tickMinor;
    ctx.lineWidth = hl ? 1.5 : 1;
    ctx.beginPath();
    ctx.moveTo(x, LAYOUT.axisY - 8);
    ctx.lineTo(x, LAYOUT.axisY);
    ctx.stroke();
  }
  ctx.strokeStyle = colors.value.tickMajor;
  ctx.lineWidth = 1;
  ctx.beginPath();
  ctx.moveTo(0, LAYOUT.axisY);
  ctx.lineTo(W, LAYOUT.axisY);
  ctx.stroke();
}

function drawGhostTracks(W: number) {
  if (!ctx) return;
  if (getPs() !== 'drag-body') return;
  const dragFltY = getDragFloatY();
  if (dragFltY === null) return;
  const cttVal = getCrossTrackTarget();
  const nthVal = getNewTrackY();
  if (cttVal === null && nthVal === null) return;
  const trs = trackManager.tracks.value;
  if (trs.length === 0) return;
  const limitReached = trackManager.trackLimitReached.value;
  const first = trs[0]!;
  const last = trs[trs.length - 1]!;
  const centerY = dragFltY + LAYOUT.trackRowH / 2;
  if (centerY < first.y) {
    const ghostAboveY = first.y - LAYOUT.trackRowH;
    if (ghostAboveY >= LAYOUT.trackAreaTop) {
      const bgColor = limitReached
        ? colors.value.ghostTrackReject
        : trs.length % 2 === 0
          ? colors.value.trackBgEven
          : colors.value.trackBgAlt;
      ctx.fillStyle = bgColor;
      ctx.globalAlpha = limitReached ? 0.4 : 0.35;
      ctx.fillRect(0, ghostAboveY, W, LAYOUT.trackRowH);
      ctx.globalAlpha = 1;
      ctx.strokeStyle = limitReached
        ? 'rgba(255,80,80,0.6)'
        : trs.length % 2 === 0
          ? colors.value.trackLine
          : 'rgba(170,170,170,0.5)';
      ctx.lineWidth = limitReached ? 2 : 1;
      ctx.setLineDash([4, 4]);
      ctx.beginPath();
      ctx.moveTo(0, ghostAboveY);
      ctx.lineTo(W, ghostAboveY);
      ctx.moveTo(0, ghostAboveY + LAYOUT.trackRowH);
      ctx.lineTo(W, ghostAboveY + LAYOUT.trackRowH);
      ctx.stroke();
      ctx.setLineDash([]);
      ctx.font = '14px sans-serif';
      ctx.textAlign = 'center';
      if (limitReached) {
        ctx.fillStyle = 'rgba(255,100,100,0.8)';
        ctx.fillText(
          `\u26D4 ${$t('multiTrackTimeline.newTrackAbove')}`,
          W / 2,
          ghostAboveY + LAYOUT.trackRowH / 2 + 5,
        );
      } else {
        ctx.fillStyle = colors.value.ghostTrackLabel;
        ctx.fillText(
          $t('multiTrackTimeline.newTrackAbove'),
          W / 2,
          ghostAboveY + LAYOUT.trackRowH / 2 + 5,
        );
      }
    }
  } else if (centerY > last.y + LAYOUT.trackRowH) {
    const ghostBelowY = last.y + LAYOUT.trackRowH;
    if (ghostBelowY >= LAYOUT.trackAreaTop) {
      const bgColor = limitReached
        ? colors.value.ghostTrackReject
        : trs.length % 2 === 1
          ? colors.value.trackBgEven
          : colors.value.trackBgAlt;
      ctx.fillStyle = bgColor;
      ctx.globalAlpha = limitReached ? 0.4 : 0.35;
      ctx.fillRect(0, ghostBelowY, W, LAYOUT.trackRowH);
      ctx.globalAlpha = 1;
      ctx.strokeStyle = limitReached
        ? 'rgba(255,80,80,0.6)'
        : trs.length % 2 === 1
          ? colors.value.trackLine
          : 'rgba(170,170,170,0.5)';
      ctx.lineWidth = limitReached ? 2 : 1;
      ctx.setLineDash([4, 4]);
      ctx.beginPath();
      ctx.moveTo(0, ghostBelowY);
      ctx.lineTo(W, ghostBelowY);
      ctx.moveTo(0, ghostBelowY + LAYOUT.trackRowH);
      ctx.lineTo(W, ghostBelowY + LAYOUT.trackRowH);
      ctx.stroke();
      ctx.setLineDash([]);
      ctx.font = '14px sans-serif';
      ctx.textAlign = 'center';
      if (limitReached) {
        ctx.fillStyle = 'rgba(255,100,100,0.8)';
        ctx.fillText(
          `\u26D4 ${$t('multiTrackTimeline.newTrackBelow')}`,
          W / 2,
          ghostBelowY + LAYOUT.trackRowH / 2 + 5,
        );
      } else {
        ctx.fillStyle = colors.value.ghostTrackLabel;
        ctx.fillText(
          $t('multiTrackTimeline.newTrackBelow'),
          W / 2,
          ghostBelowY + LAYOUT.trackRowH / 2 + 5,
        );
      }
    }
  }
}

function drawTracks(W: number) {
  if (!ctx) return;
  const areaH = trackManager.getTrackAreaH(
    getPs() === 'drag-body' && getCrossTrackTarget() !== null,
  );
  const areaBottom = LAYOUT.trackAreaTop + areaH;
  for (let i = 0; i < trackManager.tracks.value.length; i++) {
    const t = trackManager.tracks.value[i]!;
    ctx.fillStyle =
      i % 2 === 0 ? colors.value.trackBgEven : colors.value.trackBgAlt;
    ctx.fillRect(0, t.y, W, LAYOUT.trackRowH);
    ctx.strokeStyle = colors.value.trackLine;
    ctx.lineWidth = 8;
    ctx.beginPath();
    ctx.moveTo(0, t.y + LAYOUT.trackRowH);
    ctx.lineTo(W, t.y + LAYOUT.trackRowH);
    ctx.stroke();
  }
  drawGhostTracks(W);
  ctx.fillStyle = colors.value.trackFloor;
  ctx.fillRect(
    0,
    areaBottom,
    W,
    trackManager.containerHeight.value - areaBottom,
  );
  const gradH = 10;
  const gradY = areaBottom - gradH;
  if (gradY > LAYOUT.trackAreaTop && gradH > 0) {
    const floorRgb = hexToRgb(colors.value.trackFloor);
    const [r, g, b] = floorRgb ?? [38, 38, 38];
    const grad = ctx.createLinearGradient(0, gradY, 0, areaBottom);
    grad.addColorStop(0, `rgba(${r},${g},${b},0)`);
    grad.addColorStop(0.4, `rgba(${r},${g},${b},0.5)`);
    grad.addColorStop(1, `rgba(${r},${g},${b},1)`);
    ctx.fillStyle = grad;
    ctx.fillRect(0, gradY, W, gradH);
  }
  ctx.strokeStyle = trackManager.trackLimitReached.value
    ? colors.value.trackLimitWarn
    : colors.value.trackFloorBorder;
  ctx.lineWidth = trackManager.trackLimitReached.value ? 3 : 2;
  ctx.beginPath();
  ctx.moveTo(0, areaBottom);
  ctx.lineTo(W, areaBottom);
  ctx.stroke();
  if (
    trackManager.trackLimitReached.value &&
    trackManager.trackLimitFlash.value > 0
  ) {
    const elapsed = Date.now() - trackManager.trackLimitFlash.value;
    if (elapsed < 2000) {
      const alpha = 0.5 * (1 - Math.abs((elapsed % 800) / 400 - 1));
      ctx.fillStyle = `rgba(255,150,30,${alpha.toFixed(2)})`;
      ctx.fillRect(0, areaBottom - 4, W, 4);
    }
    if (elapsed >= 2000) trackManager.trackLimitFlash.value = 0;
  }
}

function getSameTimeHighlightIds(): Set<string> {
  const ids = new Set<string>();
  if (
    getPs() !== 'drag-body' &&
    getPs() !== 'drag-left' &&
    getPs() !== 'drag-right'
  )
    return ids;
  const dgEv = deps.getEvents().find((e) => e.eventId === getDgId());
  if (!dgEv) return ids;
  for (const e of deps.getEvents()) {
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

function drawEvents(sc: any) {
  if (!ctx) return;
  const me = deps.getEvents().filter((e) => !e.parentId);
  const se = deps.getEvents().filter((e) => !!e.parentId);
  for (const e of me) drawOne(e, sc, false);
  for (const e of se) drawOne(e, sc, true);
}

function drawOne(ev: TimelineEvent, sc: any, isSub: boolean) {
  if (!ctx) return;
  const eh = isSub ? LAYOUT.subEventH : LAYOUT.eventH;
  const x1 = timeToX(ev.startTime, panOffset.value, deps.getStartTime(), sc);
  const rawW = timeToX(ev.endTime, panOffset.value, deps.getStartTime(), sc) - x1;
  const w = Math.max(rawW, LAYOUT.minEventW);
  const isDrg = getDgId() === ev.eventId && getPs() !== 'idle';
  const isCut = cutEventId.value === ev.eventId;
  const cttVal = getCrossTrackTarget();
  const dragFltY = getDragFloatY();
  const tid = isDrg && cttVal !== null ? cttVal : ev.trackId;
  let ty = trackManager.getTrackY(tid);
  if (isDrg && dragFltY !== null) ty = dragFltY;
  let ey: number;
  ey =
    isSub && ev.parentId
      ? getSubEventY(ev, ty, eh, deps.getEvents())
      : ty + (LAYOUT.trackRowH - eh) / 2;
  const isSel = selectedEventId.value === ev.eventId;
  const isMultiSel = selectedEventIds.value.has(ev.eventId);
  const isCf = getHasConflict() && getConflictIds().includes(ev.eventId);
  const stHiIds = getSameTimeHighlightIds();
  const isSameTimeHL = !isDrg && stHiIds.has(ev.eventId);
  let effX = x1;
  let effW = w;
  if (isSub && ev.parentId) {
    const p = deps.getEvents().find((e) => e.eventId === ev.parentId);
    if (p) {
      const pX1 = timeToX(p.startTime, panOffset.value, deps.getStartTime(), sc);
      const pX2 = timeToX(p.endTime, panOffset.value, deps.getStartTime(), sc);
      if (effX < pX1) {
        effW -= pX1 - effX;
        effX = pX1;
      }
      if (effX + effW > pX2) effW = pX2 - effX;
      if (effW < 0) effW = 0;
    }
  }
  const isAnySelected = isSel || isMultiSel;
  // 事件内文字统一使用白色
  const useImageBg = !isSub && !isCf && eventBgImage.value;
  const labelColor = '#ffffff';
  const detailColor = 'rgba(255,255,255,0.65)';
  if (useImageBg) {
    ctx.save();
    ctx.beginPath();
    ctx.roundRect(effX, ey, effW, eh, isSub ? 2 : LAYOUT.eventRadius);
    ctx.clip();
    ctx.globalAlpha = isDrg ? 0.3 : 1;
    ctx.drawImage(eventBgImage.value!, effX, ey, effW, eh);
    ctx.globalAlpha = 1;
    ctx.restore();
  } else {
    let fc =
      ev.color || (isSub ? colors.value.subEventDefault : getEventColor(ev));
    if (isCf) fc = colors.value.conflictFill;
    ctx.globalAlpha = isDrg ? 0.3 : 1;
    ctx.fillStyle = fc;
    ctx.beginPath();
    ctx.roundRect(effX, ey, effW, eh, isSub ? 2 : LAYOUT.eventRadius);
    ctx.fill();
    ctx.globalAlpha = 1;
  }
  ctx.strokeStyle = isCf
    ? colors.value.conflictBorder
    : isAnySelected
      ? colors.value.selectionBorder
      : isSub
        ? colors.value.subEventBorder
        : colors.value.eventBorder;
  ctx.lineWidth = isAnySelected || isCf ? 2.5 : 1.5;
  if (isAnySelected) {
    ctx.shadowColor = isCf
      ? 'rgba(255,50,50,0.6)'
      : colors.value.selectionShadow;
    ctx.shadowBlur = 6;
  }
  if (isSameTimeHL) {
    ctx.shadowColor = colors.value.alignmentHighlight;
    ctx.shadowBlur = 10;
    ctx.lineWidth = LAYOUT.alignmentBorderWidth;
    ctx.strokeStyle = colors.value.alignmentBorder;
  }
  ctx.beginPath();
  ctx.roundRect(effX, ey, effW, eh, isSub ? 2 : LAYOUT.eventRadius);
  ctx.stroke();
  ctx.shadowBlur = 0;
  if (isCut) {
    ctx.fillStyle = 'rgba(255,255,255,0.45)';
    ctx.beginPath();
    ctx.roundRect(effX, ey, effW, eh, isSub ? 2 : LAYOUT.eventRadius);
    ctx.fill();
    ctx.save();
    ctx.setLineDash([5, 3]);
    ctx.strokeStyle = 'rgba(255,255,255,0.7)';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.roundRect(effX, ey, effW, eh, isSub ? 2 : LAYOUT.eventRadius);
    ctx.stroke();
    ctx.restore();
    ctx.fillStyle = 'rgba(255,255,255,0.6)';
    ctx.font = 'bold 14px sans-serif';
    ctx.textAlign = 'center';
    ctx.fillText('\u2702', effX + effW / 2, ey + eh / 2 + 5);
  }
  if (!isEventReadonly(ev) && !isSub && !isCut) {
    ctx.fillStyle = colors.value.handleColor;
    ctx.fillRect(effX, ey, LAYOUT.handleW, eh);
    ctx.fillRect(effX + effW - LAYOUT.handleW, ey, LAYOUT.handleW, eh);
  }
  if (!isEventReadonly(ev) && isSub && !isCut) {
    ctx.fillStyle = colors.value.handleColor;
    ctx.fillRect(effX, ey, 4, eh);
    ctx.fillRect(effX + effW - 4, ey, 4, eh);
  }
  ctx.save();
  ctx.beginPath();
  const labelX = effX + (isSub ? 5 : LAYOUT.handleW + 4);
  const labelMaxW = effW - (isSub ? 5 : LAYOUT.handleW + 4) - 4;
  if (labelMaxW > 0) {
    ctx.rect(labelX, ey, labelMaxW, eh);
    ctx.clip();
  }
  ctx.fillStyle = labelColor;
  ctx.textAlign = 'left';
  if (isSub) {
    ctx.font = '10px sans-serif';
    ctx.fillText(ev.eventName, labelX, ey + eh / 2 + 10 / 3);
  } else {
    ctx.font = '12px sans-serif';
    ctx.fillText(truncateText(ctx, ev.eventName, labelMaxW), labelX, ey + 15);
    ctx.font = '11px sans-serif';
    const dur = ev.endTime - ev.startTime;
    const durText = formatDuration(dur);
    ctx.fillStyle = detailColor;
    const durLength = 42;
    const durDisplay = truncateText(ctx, durText, durLength);
    ctx.fillText(durDisplay, labelX, ey + eh - 5);

    // 设备数量：executedDeviceCount 从 WebSocket 实时获取，totalDevices 优先事件字段
    const realtimeExecCount = eventExecuteCounts.value.get(ev.eventId);
    const totalDev =
      ev.taskCategory == 'PL' ? ev.contentCount : ev.totalDevices;
    if (realtimeExecCount !== undefined && totalDev !== undefined) {
      // 线性手机图标（替代原 📱 emoji），与下方数字基线对齐
      const iconX = labelX + durLength + 6;
      const iconY = ey + eh - 14;
      const iconW = 7;
      const iconH = 11;
      ctx.save();
      ctx.strokeStyle = detailColor;
      ctx.lineWidth = 1;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.beginPath();
      ctx.roundRect(iconX, iconY, iconW, iconH, 1.5);
      // 顶部听筒线
      ctx.moveTo(iconX + 2, iconY + 2);
      ctx.lineTo(iconX + iconW - 2, iconY + 2);
      // 底部 Home 键线
      ctx.moveTo(iconX + 2.5, iconY + iconH - 2);
      ctx.lineTo(iconX + iconW - 2.5, iconY + iconH - 2);
      ctx.stroke();
      ctx.restore();

      // R3（有意修改）：仅后端 deviceShortage===true 时用警告色（判定在共享的 resolveAllocation 内）
      if (resolveAllocation(ev, realtimeExecCount)?.short) {
        ctx.fillStyle = ALLOCATION_WARN_COLOR;
      }
      ctx.fillText(
        truncateText(
          ctx,
          `${realtimeExecCount} / ${totalDev}`,
          labelMaxW - (durLength + 6) - iconW - 2,
        ),
        iconX + iconW + 2,
        ey + eh - 5,
      );
    }
  }
  ctx.restore();
  if (isSel && !isSub) {
    ctx.font = '8px monospace';
    ctx.fillStyle = colors.value.eventZoomText;
    ctx.textAlign = 'right';
    ctx.fillText(
      `${zoomLevel.value.toFixed(2)}x`,
      effX + effW - LAYOUT.handleW - 4,
      ey + eh / 2 + 3,
    );
  }
}

function drawGuidelines(sc: any) {
  if (!ctx) return;
  const ps = getPs();
  if (!['drag-body', 'drag-left', 'drag-right'].includes(ps)) return;
  const ev = deps.getEvents().find((e) => e.eventId === getDgId());
  if (!ev) return;
  const isSub = !!ev.parentId;
  const eh = isSub ? LAYOUT.subEventH : LAYOUT.eventH;
  const cttVal = getCrossTrackTarget();
  const tid = cttVal === null ? ev.trackId : cttVal;
  const ty = trackManager.getTrackY(tid);
  let ey: number;
  ey =
    isSub && ev.parentId
      ? getSubEventY(ev, ty, eh, deps.getEvents())
      : ty + (LAYOUT.trackRowH - eh) / 2;
  ctx.save();
  ctx.setLineDash([3, 3]);
  ctx.strokeStyle = colors.value.guidelineColor;
  ctx.lineWidth = 1;
  ctx.textAlign = 'center';
  ctx.fillStyle = colors.value.guidelineText;
  ctx.font = '10px monospace';
  const { minorMs: gMinorMs } = getTickIntervals();
  const showSec = gMinorMs < 60_000;
  if (ps === 'drag-body' || ps === 'drag-left') {
    const sx = timeToX(ev.startTime, panOffset.value, deps.getStartTime(), sc);
    ctx.beginPath();
    ctx.moveTo(sx, ey);
    ctx.lineTo(sx, LAYOUT.axisY);
    ctx.stroke();
    ctx.fillText(
      showSec ? formatTimeFull(ev.startTime) : formatTime(ev.startTime),
      sx,
      LAYOUT.axisY + 24,
    );
  }
  if (ps === 'drag-body' || ps === 'drag-right') {
    const ex = timeToX(ev.endTime, panOffset.value, deps.getStartTime(), sc);
    ctx.beginPath();
    ctx.moveTo(ex, ey);
    ctx.lineTo(ex, LAYOUT.axisY);
    ctx.stroke();
    ctx.fillText(
      showSec ? formatTimeFull(ev.endTime) : formatTime(ev.endTime),
      ex,
      LAYOUT.axisY + 24,
    );
  }
  ctx.setLineDash([]);
  ctx.restore();
}

function drawSelectionGuides(sc: any) {
  if (!ctx) return;
  const ps = getPs();
  if (ps !== 'idle' && ps !== 'pan') return;
  const ev = deps.getEvents().find((e) => e.eventId === selectedEventId.value);
  if (!ev) return;
  const isSub = !!ev.parentId;
  const eh = isSub ? LAYOUT.subEventH : LAYOUT.eventH;
  const ty = trackManager.getTrackY(ev.trackId);
  let ey: number;
  ey =
    isSub && ev.parentId
      ? getSubEventY(ev, ty, eh, deps.getEvents())
      : ty + (LAYOUT.trackRowH - eh) / 2;
  ctx.save();
  ctx.setLineDash([4, 4]);
  ctx.strokeStyle = colors.value.selectionGuideLine;
  ctx.lineWidth = 1;
  ctx.textAlign = 'center';
  ctx.fillStyle = colors.value.selectionGuideText;
  ctx.font = '9px monospace';
  const { minorMs: sMinorMs } = getTickIntervals();
  const showSec = sMinorMs < 60_000;
  const sx = timeToX(ev.startTime, panOffset.value, deps.getStartTime(), sc);
  ctx.beginPath();
  ctx.moveTo(sx, ey);
  ctx.lineTo(sx, LAYOUT.axisY);
  ctx.stroke();
  ctx.fillText(
    showSec ? formatTimeFull(ev.startTime) : formatTime(ev.startTime),
    sx,
    LAYOUT.axisY + 24,
  );
  const ex = timeToX(ev.endTime, panOffset.value, deps.getStartTime(), sc);
  ctx.beginPath();
  ctx.moveTo(ex, ey);
  ctx.lineTo(ex, LAYOUT.axisY);
  ctx.stroke();
  ctx.fillText(
    showSec ? formatTimeFull(ev.endTime) : formatTime(ev.endTime),
    ex,
    LAYOUT.axisY + 24,
  );
  ctx.setLineDash([]);
  ctx.restore();
}

function drawSnapHighlight(W: number, sc: any) {
  const targets = getSnapTargets();
  if (targets.length === 0 || !ctx) return;
  const { minorMs } = getTickIntervals();
  const showSec = minorMs < 60_000;
  ctx.save();
  ctx.strokeStyle = colors.value.snapLine;
  ctx.lineWidth = 2;
  ctx.setLineDash([6, 3]);
  ctx.fillStyle = colors.value.snapHighlight;
  ctx.font = '11px monospace';
  ctx.textAlign = 'center';
  for (const st of targets) {
    const x = timeToX(st.time, panOffset.value, deps.getStartTime(), sc);
    if (x < 0 || x > W) continue;
    ctx.beginPath();
    ctx.moveTo(x, LAYOUT.axisY);
    ctx.lineTo(
      x,
      LAYOUT.trackAreaTop + trackManager.getTrackAreaH(false) - LAYOUT.areaPadB,
    );
    ctx.stroke();
    ctx.fillText(
      showSec ? formatTimeFull(st.time) : formatTime(st.time),
      x,
      LAYOUT.axisY - 6,
    );
  }
  ctx.setLineDash([]);
  ctx.restore();
}

function drawCrossTrackHint(W: number) {
  if (!ctx) return;
  if (getPs() !== 'drag-body') return;
  const cttVal = getCrossTrackTarget();
  if (cttVal === null || cttVal === -1 || getNewTrackY() !== null) return;
  const ty = trackManager.getTrackY(cttVal);
  ctx.fillStyle = colors.value.trackHighlight;
  ctx.fillRect(0, ty, W, LAYOUT.trackRowH);
}

function drawTimeBoundaries(
  W: number,
  areaBottom: number,
  canvasH: number,
  sc: any,
) {
  if (!ctx) return;
  const detail = deps.getProjectDetail();
  const effectiveStart = toTimestamp(detail?.startTime, Number.NaN);
  const effectiveEnd = toTimestamp(detail?.endTime, Number.NaN);

  // 有效时间范围起始边界线（绿色虚线 + 三角箭头 + 标签）
  if (!isNaN(effectiveStart)) {
    const x = timeToX(effectiveStart, panOffset.value, deps.getStartTime(), sc);
    if (x >= -10 && x <= W + 10) {
      ctx.save();
      ctx.strokeStyle = '#52c41a';
      ctx.lineWidth = 2;
      ctx.setLineDash([8, 4]);
      ctx.beginPath();
      ctx.moveTo(x, LAYOUT.axisY);
      ctx.lineTo(x, canvasH);
      ctx.stroke();
      ctx.setLineDash([]);
      // 三角箭头
      ctx.fillStyle = '#52c41a';
      ctx.beginPath();
      ctx.moveTo(x, LAYOUT.axisY);
      ctx.lineTo(x - 5, LAYOUT.axisY - 8);
      ctx.lineTo(x + 5, LAYOUT.axisY - 8);
      ctx.closePath();
      ctx.fill();
      // 标签：悬停时显示完整时间，否则显示静态文案
      const d = new Date(effectiveStart);
      const y = d.getFullYear();
      const mo = String(d.getMonth() + 1).padStart(2, '0');
      const day = String(d.getDate()).padStart(2, '0');
      const hh = String(d.getHours()).padStart(2, '0');
      const mm = String(d.getMinutes()).padStart(2, '0');
      const ss = String(d.getSeconds()).padStart(2, '0');
      const lb = getNearStartB()
        ? `${y}/${mo}/${day} ${hh}:${mm}:${ss}`
        : $t('dispatchCenter.timeline.projectStartTime');
      ctx.font = '10px monospace';
      ctx.textAlign = 'center';
      const tw = ctx.measureText(lb).width + 10;
      ctx.fillStyle = 'rgba(82,196,26,0.85)';
      ctx.beginPath();
      // 标签在刻度文字上方，bg: axisY-46，文字: axisY-33，避免与刻度重叠
      ctx.roundRect(x - tw / 2, LAYOUT.axisY - 46, tw, 18, 4);
      ctx.fill();
      ctx.fillStyle = '#fff';
      ctx.fillText(lb, x, LAYOUT.axisY - 33);
      ctx.restore();
    }
  }

  // 有效时间范围结束边界线（橙色虚线 + 三角箭头 + 标签）
  // 拖动中且结束时间早于当前时间时使用红色警告态
  if (!isNaN(effectiveEnd)) {
    const x = timeToX(effectiveEnd, panOffset.value, deps.getStartTime(), sc);
    if (x >= -10 && x <= W + 10) {
      ctx.save();
      const isInvalidDrag = isDraggingEndLine.value && isEndLineBeforeNow.value;
      const lineColor = isInvalidDrag ? '#ff4d4f' : '#fa8c16';
      ctx.strokeStyle = lineColor;
      ctx.lineWidth = 2;
      ctx.setLineDash([8, 4]);
      ctx.beginPath();
      ctx.moveTo(x, LAYOUT.axisY);
      ctx.lineTo(x, canvasH);
      ctx.stroke();
      ctx.setLineDash([]);
      // 三角箭头
      ctx.fillStyle = lineColor;
      ctx.beginPath();
      ctx.moveTo(x, LAYOUT.axisY);
      ctx.lineTo(x - 5, LAYOUT.axisY - 8);
      ctx.lineTo(x + 5, LAYOUT.axisY - 8);
      ctx.closePath();
      ctx.fill();
      // 标签：悬停时显示完整时间，拖动无效时显示警告文案，否则显示静态文案
      const d = new Date(effectiveEnd);
      const y = d.getFullYear();
      const mo = String(d.getMonth() + 1).padStart(2, '0');
      const day = String(d.getDate()).padStart(2, '0');
      const hh = String(d.getHours()).padStart(2, '0');
      const mm = String(d.getMinutes()).padStart(2, '0');
      const ss = String(d.getSeconds()).padStart(2, '0');
      let lb: string;
      if (isInvalidDrag) {
        lb = `⚠ ${$t('dispatchCenter.timeline.message.endTimeBeforeNow')}`;
      } else if (getNearEndB()) {
        lb = `${y}/${mo}/${day} ${hh}:${mm}:${ss}`;
      } else {
        lb = $t('dispatchCenter.timeline.projectEndTime');
      }
      ctx.font = '10px monospace';
      ctx.textAlign = 'center';
      const tw = ctx.measureText(lb).width + 10;
      ctx.fillStyle = isInvalidDrag
        ? 'rgba(255,77,79,0.85)'
        : 'rgba(250,140,22,0.85)';
      ctx.beginPath();
      // 标签在刻度文字上方，bg: axisY-46，文字: axisY-33，避免与刻度重叠
      ctx.roundRect(x - tw / 2, LAYOUT.axisY - 46, tw, 18, 4);
      ctx.fill();
      ctx.fillStyle = '#fff';
      ctx.fillText(lb, x, LAYOUT.axisY - 33);
      ctx.restore();
    }
  }
}

function drawNowLine(W: number, H: number, sc: any) {
  if (!ctx) return;
  const n = Date.now();
  const x = timeToX(n, panOffset.value, deps.getStartTime(), sc);
  if (x < -10 || x > W + 10) return;
  ctx.save();
  ctx.strokeStyle = colors.value.nowLine;
  ctx.lineWidth = 2;
  ctx.setLineDash([]);
  ctx.beginPath();
  ctx.moveTo(x, LAYOUT.axisY);
  ctx.lineTo(x, H);
  ctx.stroke();
  ctx.fillStyle = colors.value.nowLine;
  ctx.beginPath();
  ctx.moveTo(x, LAYOUT.axisY);
  ctx.lineTo(x - 5, LAYOUT.axisY - 8);
  ctx.lineTo(x + 5, LAYOUT.axisY - 8);
  ctx.closePath();
  ctx.fill();
  if (getNlh()) {
    const d = new Date();
    const y = d.getFullYear();
    const mo = String(d.getMonth() + 1).padStart(2, '0');
    const day = String(d.getDate()).padStart(2, '0');
    const hh = String(d.getHours()).padStart(2, '0');
    const mm = String(d.getMinutes()).padStart(2, '0');
    const ss = String(d.getSeconds()).padStart(2, '0');
    const lb = `${y}/${mo}/${day} ${hh}:${mm}:${ss}`;
    const tw = ctx.measureText(lb).width + 10;
    ctx.fillStyle = colors.value.nowLabelBg;
    ctx.beginPath();
    // 与项目起止时间标签对齐：bg: axisY-46，文字: axisY-33
    ctx.roundRect(x - tw / 2, LAYOUT.axisY - 46, tw, 18, 4);
    ctx.fill();
    ctx.fillStyle = colors.value.nowLabelText;
    ctx.font = '10px monospace';
    ctx.textAlign = 'center';
    ctx.fillText(lb, x, LAYOUT.axisY - 33);
  }
  ctx.restore();
}
  function scheduleRender(){}
  return { render, scheduleRender, setContext };
}
