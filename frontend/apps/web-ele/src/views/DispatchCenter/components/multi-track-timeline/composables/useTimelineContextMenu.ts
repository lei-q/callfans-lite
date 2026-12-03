/**
 * 时间轴右键菜单状态与触发逻辑
 *
 * 由 index.vue 抽出（cm 状态、菜单位置估算/钳制、canvas contextmenu 事件处理）。
 * 命中事件 → 事件菜单；空白区 → 新增事件菜单（需通过项目状态 / 时间范围三层校验）。
 *
 * @module multi-track-timeline/composables/useTimelineContextMenu
 */

import type { ComputedRef, Ref } from 'vue';

import type { ScaleConfig, TimelineEvent } from '../types';

import { reactive } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { CONTEXT_MENU } from '../constants';
import {
  clampMenuPosition,
  estimateMainEventItemCount,
  estimateMenuHeight,
} from '../timelineHelpers';
import { evHit } from '../utils';

export interface TimelineContextMenuDeps {
  canvasRef: Ref<HTMLCanvasElement | null>;
  clickState: {
    getBatchEventIds: () => Set<string>;
    isInBatchMode: () => boolean;
    resetToSingleMode: (id: null | string) => void;
  };
  getEvents: () => TimelineEvent[];
  getIsEditMode: () => boolean;
  getProjectStatus: () => string | undefined;
  getStartTime: () => number;
  getTrackY: (tid: number) => number;
  /** 菜单展示时需隐藏悬浮提示 */
  hideTooltip: () => void;
  isLocked: Ref<boolean>;
  panOffset: Ref<number>;
  scaleConfig: Ref<ScaleConfig>;
  timeToX: (t: number, po: number, bt: number, sc?: ScaleConfig) => number;
  timeWindowEnd: ComputedRef<number>;
  timeWindowStart: ComputedRef<number>;
  xToTime: (x: number, po: number, bt: number, sc?: ScaleConfig) => number;
}

export function useTimelineContextMenu(deps: TimelineContextMenuDeps) {
  const cm = reactive({
    visible: false,
    x: 0,
    y: 0,
    /** 视口坐标 X（用于 fixed 定位的 ContextMenu） */
    clientX: 0,
    /** 视口坐标 Y（用于 fixed 定位的 ContextMenu） */
    clientY: 0,
    evId: '',
    isSub: false,
    createMode: false,
    eventStatus: 'NOT_STARTED' as string,
    /** 右键点击时计算的时间戳（避免 openCreateDlg 重新计算时 startTime 已变） */
    clickTime: 0,
  });

  function clMenu() {
    cm.visible = false;
  }

  function setClientPosition(cx: number, cy: number, estH: number) {
    const pos = clampMenuPosition(
      cx,
      cy,
      estH,
      window.innerWidth,
      window.innerHeight,
    );
    cm.clientX = pos.x;
    cm.clientY = pos.y;
  }

  /** 展示事件右键菜单 */
  function openEventMenu(e: MouseEvent, ev: TimelineEvent) {
    e.preventDefault();
    const r = deps.canvasRef.value!.getBoundingClientRect();
    cm.evId = ev.eventId;
    cm.isSub = !!ev.parentId;
    // 根据状态预估实际可见菜单项数 → 高度（子事件固定 2 项）
    const itemCount = cm.isSub
      ? 2
      : estimateMainEventItemCount(
          ev.eventStatus ?? 'NOT_STARTED',
          deps.getIsEditMode(),
        );
    const estH = estimateMenuHeight(itemCount);
    // canvas 相对坐标（供 paste/create 的 hit-testing 使用）
    cm.x = e.clientX - r.left;
    cm.y = e.clientY - r.top;
    setClientPosition(e.clientX, e.clientY, estH);
    deps.hideTooltip();
    cm.visible = true;
  }

  /** canvas contextmenu 事件处理 */
  function onCanvasContextMenu(e: MouseEvent) {
    if (deps.isLocked.value) {
      e.preventDefault();
      return;
    }
    const { clickState } = deps;
    const r = deps.canvasRef.value!.getBoundingClientRect();
    const mx = e.clientX - r.left;
    const my = e.clientY - r.top;
    const startTime = deps.getStartTime();

    // 先检测是否右键命中已有事件
    const hit = evHit(
      mx,
      my,
      deps.getEvents(),
      deps.scaleConfig.value,
      (t, sc?) => deps.timeToX(t, deps.panOffset.value, startTime, sc),
      deps.getTrackY,
    );

    // 命中已有事件：直接展示事件右键菜单，跳过时间范围校验
    if (hit) {
      e.preventDefault();
      // 批量模式下命中已选集合内的事件保持批量；其余情况重置为单选
      if (
        !(
          clickState.isInBatchMode() &&
          clickState.getBatchEventIds().has(hit.eventId)
        )
      ) {
        clickState.resetToSingleMode(hit.eventId);
      }
      cm.eventStatus = hit.eventStatus ?? 'NOT_STARTED';
      cm.createMode = false;
      openEventMenu(e, hit);
      return;
    }

    // 空白区域右键（新增事件模式）：校验时间范围
    const clickTime = deps.xToTime(mx, deps.panOffset.value, startTime);
    const tws = deps.timeWindowStart.value; // 项目开始时间 ms
    const twe = deps.timeWindowEnd.value; // 项目结束时间 ms
    const nowTime = Date.now();

    const projectStatus = deps.getProjectStatus();
    const isConfiguring = projectStatus === 'CONFIGURING';
    const isFinished = projectStatus === 'FINISHED';

    // 第一层：项目已完成，全部禁止
    if (isFinished) {
      e.preventDefault();
      ElMessage.warning($t('multiTrackTimeline.projectFinishedCannotAddEvent'));
      return;
    }

    // 第二层：点击时间必须在【项目开始，项目结束】区间内（起止未加载完成直接拦截）
    if (Number.isNaN(tws) || Number.isNaN(twe)) {
      e.preventDefault();
      ElMessage.warning($t('multiTrackTimeline.projectTimeRangeNotLoaded'));
      return;
    }
    if (!(clickTime >= tws && clickTime <= twe)) {
      e.preventDefault();
      ElMessage.warning($t('multiTrackTimeline.eventTimeMustInProjectRange'));
      return;
    }

    // 第三层：非配置状态禁止创建当前时间之前的事件
    if (!isConfiguring && clickTime < nowTime) {
      e.preventDefault();
      ElMessage.warning($t('multiTrackTimeline.eventCannotCreatePastTime'));
      return;
    }

    e.preventDefault();
    clickState.resetToSingleMode(null);
    cm.evId = '';
    cm.isSub = false;
    cm.createMode = true;
    cm.x = mx;
    cm.y = my;
    // 直接将时间戳存入 cm，避免 openCreateDlg 重新计算时 startTime 已变化
    cm.clickTime = clickTime;
    setClientPosition(e.clientX, e.clientY, CONTEXT_MENU.createModeH);
    deps.hideTooltip();
    cm.visible = true;
  }

  return { clMenu, cm, onCanvasContextMenu, openEventMenu };
}
