/**
 * 项目结束时间线拖动（含边缘自动滚动）
 *
 * 由 index.vue 抽出，逻辑保持不变：
 * - pointerdown 命中结束线（±END_LINE_HIT_PX）后进入拖动
 * - 拖动中仅钳制到"事件最晚结束时间"，允许拖到当前时间之前以提供红色警告反馈
 * - 松手时再校验：不得早于任一事件结束时间、不得早于当前时间，通过后交给 onEndTimeChange
 *
 * @module multi-track-timeline/composables/useEndLineDrag
 */

import type { Ref } from 'vue';

import type { ScaleConfig, TimelineEvent, TrackInfo } from '../types';

import { ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { formatDateTime } from '#/utils/date';

import {
  AUTO_PAN_SPEED,
  AUTO_PAN_ZONE,
  END_LINE_HIT_PX,
  LAYOUT,
} from '../constants';
import { computeEventMaxEnd, toTimestamp } from '../timelineHelpers';

export interface EndLineDragDeps {
  canvasRef: Ref<HTMLCanvasElement | null>;
  /** 是否仅在非轨道区域允许拖动（endLineTrackBlock prop） */
  getEndLineTrackBlock: () => boolean;
  getEvents: () => TimelineEvent[];
  getIsEditEndTime: () => boolean;
  /** 返回 store 中的项目详情（需可写，拖动时实时修改 endTime） */
  getProjectDetail: () => any;
  getStartTime: () => number;
  hasSelectedProject: () => boolean;
  /** 松手校验通过：交给父组件调用 API */
  onEndTimeChange: (formatted: number | string) => void;
  panOffset: Ref<number>;
  scaleConfig: Ref<ScaleConfig>;
  scheduleRender: () => void;
  timeToX: (t: number, po: number, bt: number, sc?: ScaleConfig) => number;
  tracks: Ref<TrackInfo[]>;
  xToTime: (x: number, po: number, bt: number, sc?: ScaleConfig) => number;
}

export function useEndLineDrag(deps: EndLineDragDeps) {
  const {
    canvasRef,
    panOffset,
    scaleConfig,
    scheduleRender,
    timeToX,
    xToTime,
  } = deps;

  /** 是否正在拖动项目结束时间线 */
  const isDraggingEndLine = ref(false);
  /** 拖动时结束时间是否早于当前时间（用于实时视觉反馈） */
  const isEndLineBeforeNow = ref(false);
  /** 拖动前的原始结束时间（用于回滚） */
  let dragEndLineOrigTime = 0;
  /** 拖动后的新结束时间戳（ms） */
  let dragEndLineNewTime = 0;
  let endLineAutoPanRafId: null | number = null;
  let endLineAutoPanDir: -1 | 1 | null = null;
  let endLineAutoPanMx = 0;
  let endLineAutoPanCw = 0;

  /**
   * 开始拖动项目结束时间线
   *
   * 拖动区域由 endLineTrackBlock 控制：true（默认）→ 竖线全段可拖；
   * false → 轨道行区域拦截，仅轴区和底部空白区可拖
   */
  function startEndLineDrag(mx: number, my: number, canvasRect: DOMRect) {
    if (!deps.getIsEditEndTime()) return;
    if (!deps.getEndLineTrackBlock()) {
      const trs = deps.tracks.value;
      if (trs.length > 0) {
        const firstTrack = trs[0]!;
        const lastTrack = trs[trs.length - 1]!;
        const trackYTop = firstTrack.y;
        const trackYBottom = lastTrack.y + LAYOUT.trackRowH;
        if (my >= trackYTop && my <= trackYBottom) {
          return;
        }
      }
    }
    const effectiveEnd = toTimestamp(
      deps.getProjectDetail()?.endTime,
      Number.NaN,
    );
    if (Number.isNaN(effectiveEnd)) return;
    const sc = scaleConfig.value;
    const endX = timeToX(
      effectiveEnd,
      panOffset.value,
      deps.getStartTime(),
      sc,
    );
    const W = canvasRect.width;
    if (endX < -10 || endX > W + 10) {
      return;
    }
    if (Math.abs(mx - endX) >= END_LINE_HIT_PX) {
      return;
    }

    isDraggingEndLine.value = true;
    isEndLineBeforeNow.value = false;
    dragEndLineOrigTime = effectiveEnd;
    dragEndLineNewTime = effectiveEnd;
    if (canvasRef.value) canvasRef.value.style.cursor = 'e-resize';
  }

  /** 更新项目结束时间（pointermove 时调用）：仅钳制到事件最晚结束时间 */
  function updateEndLineDrag(mx: number) {
    if (!isDraggingEndLine.value) return;
    const sc = scaleConfig.value;
    const rawEnd = xToTime(mx, panOffset.value, deps.getStartTime(), sc);
    const eventBoundary = computeEventMaxEnd(deps.getEvents());
    const clampedEnd = Math.max(rawEnd, eventBoundary);
    if (clampedEnd === dragEndLineNewTime) return;
    dragEndLineNewTime = clampedEnd;
    // 实时视觉反馈：拖动到当前时间之前时标记为无效状态
    isEndLineBeforeNow.value = clampedEnd < Date.now();
    const detail = deps.getProjectDetail();
    if (detail) {
      detail.endTime = clampedEnd;
    }
    scheduleRender();
  }

  /** 停止结束线拖动的自动滚动 */
  function stopEndLineAutoPan() {
    if (endLineAutoPanRafId !== null) {
      cancelAnimationFrame(endLineAutoPanRafId);
      endLineAutoPanRafId = null;
    }
    endLineAutoPanDir = null;
  }

  /** 启动结束线拖动的自动滚动 RAF 循环 */
  function startEndLineAutoPan(dir: -1 | 1) {
    endLineAutoPanDir = dir;
    if (endLineAutoPanRafId !== null) return;

    function loop() {
      if (endLineAutoPanDir === null || !isDraggingEndLine.value) {
        stopEndLineAutoPan();
        return;
      }
      // 检查鼠标是否仍在边缘区域
      const stillInZone =
        endLineAutoPanDir === -1
          ? endLineAutoPanMx < AUTO_PAN_ZONE
          : endLineAutoPanMx > endLineAutoPanCw - AUTO_PAN_ZONE;
      if (!stillInZone) {
        stopEndLineAutoPan();
        return;
      }
      panOffset.value += endLineAutoPanDir * AUTO_PAN_SPEED;
      const sc = scaleConfig.value;
      const startTime = deps.getStartTime();
      const rawEnd = xToTime(endLineAutoPanMx, panOffset.value, startTime, sc);
      const eventBoundary = computeEventMaxEnd(deps.getEvents());
      const clampedEnd = Math.max(rawEnd, eventBoundary);
      // 如果向左滚动导致边界已超出视野，停止向左的自动滚动
      const boundaryX = timeToX(eventBoundary, panOffset.value, startTime, sc);
      if (endLineAutoPanDir === -1 && boundaryX >= endLineAutoPanCw) {
        stopEndLineAutoPan();
        return;
      }
      dragEndLineNewTime = clampedEnd;
      const detail = deps.getProjectDetail();
      if (detail) {
        detail.endTime = clampedEnd;
      }
      scheduleRender();
      endLineAutoPanRafId = requestAnimationFrame(loop);
    }
    endLineAutoPanRafId = requestAnimationFrame(loop);
  }

  /** 拖动中的 pointermove：更新结束时间并按边缘区域启停自动滚动 */
  function handlePointerMove(mx: number, canvasWidth: number) {
    updateEndLineDrag(mx);
    endLineAutoPanMx = mx;
    endLineAutoPanCw = canvasWidth;
    if (mx < AUTO_PAN_ZONE) {
      if (endLineAutoPanDir !== -1) startEndLineAutoPan(-1);
    } else if (mx > endLineAutoPanCw - AUTO_PAN_ZONE) {
      if (endLineAutoPanDir !== 1) startEndLineAutoPan(1);
    } else {
      stopEndLineAutoPan();
    }
  }

  /** 取消拖动时回滚视觉状态 */
  function resetEndLineVisual() {
    if (dragEndLineOrigTime > 0 && deps.hasSelectedProject()) {
      const detail = deps.getProjectDetail();
      if (detail) detail.endTime = dragEndLineOrigTime;
    }
    scheduleRender();
  }

  /** 完成项目结束时间拖动（pointerup 时调用） */
  function finishEndLineDrag() {
    if (!isDraggingEndLine.value) return;
    isDraggingEndLine.value = false;
    isEndLineBeforeNow.value = false;
    stopEndLineAutoPan();

    const detail = deps.getProjectDetail();
    if (!detail || !deps.hasSelectedProject()) {
      resetEndLineVisual();
      return;
    }

    // 每次松手重新计算边界，确保拿到最新值
    const eventMaxEnd = computeEventMaxEnd(deps.getEvents());
    const now = Date.now();

    // 校验 1：项目结束时间不得早于任意事件的结束时间
    if (eventMaxEnd > 0 && dragEndLineNewTime < eventMaxEnd) {
      detail.endTime = dragEndLineOrigTime;
      dragEndLineNewTime = dragEndLineOrigTime;
      ElMessage.warning($t('dispatchCenter.timeline.message.endTimeConflict'));
      scheduleRender();
      return;
    }

    // 校验 2：项目结束时间不得早于当前时间
    if (dragEndLineNewTime < now) {
      detail.endTime = dragEndLineOrigTime;
      dragEndLineNewTime = dragEndLineOrigTime;
      ElMessage.warning($t('dispatchCenter.timeline.message.endTimeBeforeNow'));
      scheduleRender();
      return;
    }

    deps.onEndTimeChange(formatDateTime(dragEndLineNewTime));
    scheduleRender();
  }

  return {
    finishEndLineDrag,
    handlePointerMove,
    isDraggingEndLine,
    isEndLineBeforeNow,
    startEndLineDrag,
    stopEndLineAutoPan,
  };
}
