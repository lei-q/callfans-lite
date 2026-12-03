<script setup lang="ts">
import type { BatchConflictInfo, ScaleSize, TimelineEvent } from './types';

/**
 * Timeline Scheme B — 多主轴时间轴组件（剪映风格）
 *
 * Canvas 2D 渲染的多主轴时间轴，支持拖拽、缩放、跨轨道移动、
 * 子事件编辑和智能吸附。所有交互通过 pointer 事件驱动。
 *
 * 本组件只做状态编排，具体职责已拆分：
 * - Canvas 绘制：useTimelineRenderer.ts
 * - 项目结束线拖动：composables/useEndLineDrag.ts
 * - 右键菜单：composables/useTimelineContextMenu.ts
 * - 悬浮提示：components/EventTooltip.vue
 * - 纯函数：timelineHelpers.ts / utils.ts
 *
 * @module multi-track-timeline
 */
import {
  computed,
  onMounted,
  onUnmounted,
  provide,
  reactive,
  ref,
  watch,
} from 'vue';

import { useVbenDrawer } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

// import bgImage from '#/assets/image/2.jpg';
import { useDispatchTaskStore } from '#/store';

import ContextMenu from './components/ContextMenu.vue';
import EventFormDrawer from './components/EventFormDrawer.vue';
import EventTooltip from './components/EventTooltip.vue';
import { useClickInteraction } from './composables/useClickInteraction';
import { useDragInteraction } from './composables/useDragInteraction';
import { useEndLineDrag } from './composables/useEndLineDrag';
import { useEventManager } from './composables/useEventManager';
import { useEventOverlap } from './composables/useEventOverlap';
import { useOperationHistory } from './composables/useOperationHistory';
import { useThemeColors } from './composables/useThemeColors';
import { useTimelineContextMenu } from './composables/useTimelineContextMenu';
import { useTimelineScale } from './composables/useTimelineScale';
import { useTrackManager } from './composables/useTrackManager';
import {
  calcPanOffsetForNow,
  calcPanOffsetForProjectStart,
  computeDefaultTimelineStart,
  computeTimeWindowEnd,
  toTimestamp,
} from './timelineHelpers';
import { createTimelineRenderer } from './useTimelineRenderer';
import { evHit } from './utils';

// ====== Props & Emits ======

const props = withDefaults(
  defineProps<{
    allowSubEvents?: boolean;
    /** 是否在轨道区域拦截结束时间竖线拖动（true=全程可拖，false=轨道区拦截），默认 true */
    endLineTrackBlock?: boolean;
    events: TimelineEvent[];
    /** 是否锁定时间窗（禁止无限滚动），默认 true */
    fixedTimeWindow?: boolean;
    isEditEndTime?: boolean;
    isEditMode?: boolean;
    /** null = 不限制轨道数量 */
    maxTracks?: null | number;
    minTracks?: number;
    size?: ScaleSize;
  }>(),
  {
    events: () => [],
    size: 'medium',
    maxTracks: null,
    minTracks: 1,
    allowSubEvents: false,
    isEditMode: false,
    fixedTimeWindow: true,
    isEditEndTime: true,
    endLineTrackBlock: true,
  },
);

const emit = defineEmits<{
  'batch-select': [events: TimelineEvent[]];
  select: [event: null | TimelineEvent];
  /** 项目结束时间拖动完成，传递格式化后的时间字符串 */
  'update:endTime': [endTime: string];
  'update:events': [events: TimelineEvent[]];
}>();

// ====== 模态框 ======

const [EventDrawer, eventDrawerApi] = useVbenDrawer({
  connectedComponent: EventFormDrawer,
});

const dispatchStore = useDispatchTaskStore();
const { selectedProject, eventExecuteCounts } = storeToRefs(dispatchStore);

/** 将事件 ID 转换为完整事件对象后 emit select */
function emitSelectById(eventId: null | string) {
  if (eventId) {
    const ev = props.events.find((e) => e.eventId === eventId);
    emit('select', ev ?? null);
  } else {
    emit('select', null);
  }
}

// ====== Composables ======

const sizeRef = computed(() => props.size);
// null = 不限制轨道数量
const maxTracks = props.maxTracks ?? null;
const minTracksVal = props.minTracks ?? 1;

/** 计算时间轴起始时间：优先取项目有效时间范围起始，无项目时取当前往前推 12 小时 */
function computeTimelineStart(): number {
  const detail = dispatchStore.selectedProjectDetail;
  const effectiveStart = toTimestamp(detail?.startTime, Number.NaN);
  if (!Number.isNaN(effectiveStart)) return effectiveStart;
  // 未选中项目：展示当前 24 小时范围（前推 12 小时）
  return computeDefaultTimelineStart(Date.now());
}

let startTime = computeTimelineStart();
const panOffset = ref(0);

/**
 * 时间窗起止时间 — 仅在明确配置了有效时间范围（startTime/endTime）时返回有效值。
 * 无有效范围时返回 NaN，使拖拽钳位逻辑自然跳过（NaN 与任何值比较均为 false）。
 */
const timeWindowStart = computed(() => {
  const detail = dispatchStore.selectedProjectDetail;
  const effectiveStart = toTimestamp(detail?.startTime, Number.NaN);
  return Number.isNaN(effectiveStart) ? Number.NaN : effectiveStart;
});
const timeWindowEnd = computed(() => {
  const detail = dispatchStore.selectedProjectDetail;
  const projEnd = toTimestamp(detail?.endTime, Number.NaN);
  return computeTimeWindowEnd(timeWindowStart.value, projEnd);
});

const canvasRef = ref<HTMLCanvasElement | null>(null);

const {
  zoomLevel,
  scaleConfig,
  getTickIntervals,
  timeToX,
  xToTime,
  dxToMs,
  onWheel: scaleOnWheel,
} = useTimelineScale(sizeRef);

const trackManager = useTrackManager(
  computed(() => props.events),
  maxTracks,
  minTracksVal,
);

const overlap = useEventOverlap(computed(() => props.events));

const selectedEventId = ref<null | string>(null);
const selectedEventIds = ref(new Set<string>());
const eventBgImage = ref<HTMLImageElement | null>(null);
const history = useOperationHistory();

/** ResizeObserver 实例（卸载时 disconnect，避免泄漏） */
let resizeObserver: null | ResizeObserver = null;

/** 清空撤销/重做历史栈（供外部在「后端清空时间轴成功」后调用，避免撤销只恢复本地） */
function resetHistory() {
  history.clear();
}

/** 清空选中状态（后端撤销/重做刷新事件列表后，被选中事件可能已不存在） */
function clearSelection() {
  selectedEventId.value = null;
  selectedEventIds.value = new Set();
  clickState.resetToSingleMode(null);
}

/** 保存当前事件快照到撤销历史（供外部清空操作调用，保证清空后可撤销） */
function recordSnapshot() {
  history.pushSnapshot([...props.events]);
}
const editModeRef = computed(() => props.isEditMode ?? false);

// ====== 复制/剪切状态 ======

const copiedEvent = ref<null | (Partial<TimelineEvent> & { duration: number })>(
  null,
);
const cutEventId = ref<null | string>(null);

const hasSelection = computed(() => selectedEventId.value !== null);
const hasCopied = computed(() => copiedEvent.value !== null);

// ====== 锁定状态 ======

const isLocked = ref(false);

// ====== 项目结束时间拖动 ======

const {
  finishEndLineDrag,
  handlePointerMove: handleEndLinePointerMove,
  isDraggingEndLine,
  isEndLineBeforeNow,
  startEndLineDrag,
  stopEndLineAutoPan,
} = useEndLineDrag({
  canvasRef,
  getEndLineTrackBlock: () => props.endLineTrackBlock,
  getEvents: () => props.events,
  getIsEditEndTime: () => props.isEditEndTime,
  getProjectDetail: () => dispatchStore.selectedProjectDetail,
  getStartTime: () => startTime,
  hasSelectedProject: () => !!selectedProject.value,
  onEndTimeChange: (formatted) => emit('update:endTime', formatted as string),
  panOffset,
  scaleConfig,
  scheduleRender,
  timeToX,
  tracks: trackManager.tracks,
  xToTime,
});

// ====== 悬浮提示状态 ======

const tooltip = reactive({
  visible: false,
  x: 0,
  y: 0,
  event: null as null | TimelineEvent,
});

function hideTooltip() {
  tooltip.visible = false;
  tooltip.event = null;
}

function updateTooltip(
  clientX: number,
  clientY: number,
  ev: null | TimelineEvent,
) {
  // 右键菜单展示时隐藏 tooltip，防止层叠遮挡
  if (cm.visible) {
    hideTooltip();
    return;
  }
  if (ev && getPs() === 'idle') {
    tooltip.visible = true;
    tooltip.x = clientX + 14;
    tooltip.y = clientY + 14;
    tooltip.event = ev;
  } else {
    hideTooltip();
  }
}

/** 点击交互状态管理器 */
const clickState = useClickInteraction(
  selectedEventId,
  selectedEventIds,
  (id) => emitSelectById(id),
);

const { colors } = useThemeColors();

// ====== 右键菜单（cm 必须在使用前定义） ======

const { clMenu, cm, onCanvasContextMenu } = useTimelineContextMenu({
  canvasRef,
  clickState,
  getEvents: () => props.events,
  getIsEditMode: () => props.isEditMode,
  getProjectStatus: () => dispatchStore.selectedProjectDetail?.projectStatus,
  getStartTime: () => startTime,
  getTrackY: trackManager.getTrackY,
  hideTooltip,
  isLocked,
  panOffset,
  scaleConfig,
  timeToX,
  timeWindowEnd,
  timeWindowStart,
  xToTime,
});

const {
  onPD,
  onPM,
  onPU,
  getDgId,
  getPs,
  getNlh,
  getNearStartB,
  getNearEndB,
  getConflictIds,
  getHasConflict,
  getCrossTrackTarget,
  getNewTrackY,
  getDragFloatY,
  getSnapTargets,
} = useDragInteraction(
  computed(() => props.events),
  selectedEventId,
  selectedEventIds,
  (id) => emitSelectById(id),
  (events, isDragUpdate) => {
    // 拖拽中间态：仅更新本地渲染，跳过后端批量同步
    if (isDragUpdate) dispatchStore.skipNextBatchSync = true;
    emit('update:events', events);
  },
  scaleConfig,
  (t, sc?) => timeToX(t, panOffset.value, startTime, sc),
  (x, sc?) => xToTime(x, panOffset.value, startTime, sc),
  dxToMs,
  getTickIntervals,
  trackManager.tracks,
  trackManager.getTrackY,
  trackManager.getTrackAtY,
  trackManager.addTrack,
  trackManager.renumberTracks,
  overlap.snapOverlap,
  overlap.snapSubOverlap,
  overlap.detectConflicts,
  overlap.resolveOverlaps,
  overlap.detectBatchConflicts,
  scheduleRender,
  showRevertMsg,
  canvasRef,
  clickState,
  trackManager.trackLimitReached,
  editModeRef,
  (events) => history.pushSnapshot(events),
  timeWindowStart,
  timeWindowEnd,
  () => dispatchStore.cancelPendingBatchSync(),
);

// ====== Canvas 渲染器 ======

const renderer = createTimelineRenderer({
  canvasRef,
  colors,
  cutEventId,
  drag: {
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
  },
  eventBgImage,
  eventExecuteCounts,
  getEvents: () => props.events,
  getProjectDetail: () => dispatchStore.selectedProjectDetail,
  getStartTime: () => startTime,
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
});

function scheduleRender() {
  renderer.scheduleRender();
}

// ====== 事件管理 composable ======

const eventManager = useEventManager(
  computed(() => props.events),
  (event: string, ...args: any[]) => emit(event as any, ...args),
  (event: string, id: null | string) => emit(event as any, id),
  selectedEventId,
  selectedEventIds,
  copiedEvent,
  cutEventId,
  clickState,
  history,
  trackManager as any,
  eventDrawerApi as any,
  scaleConfig,
  (x: number, po?: number, bt?: number, sc?: any) =>
    xToTime(x, po ?? panOffset.value, bt ?? startTime, sc),
  (t: number, po?: number, bt?: number, sc?: any) =>
    timeToX(t, po ?? panOffset.value, bt ?? startTime, sc),
  colors as any,
  scheduleRender,
  editModeRef,
  panOffset,
  startTime,
  cm,
  clMenu,
  isLocked,
  hasSelection,
  hasCopied,
  selectedProject,
  maxTracks,
);

// 解构事件管理函数供模板使用
const {
  copySelectedEvent,
  copyEventById,
  cutEvent,
  pasteEvent,
  osDlg,
  editEvent,
  openCreateDlg,
  clearAllEvents,
  pauseEvents,
  pauseEvent,
  enableEvent,
  terminateEvent,
  deleteEvent,
  lock,
  unlock,
  confirmEvent,
} = eventManager;

provide('confirmEventDrawer', confirmEvent);
provide('isLocked', isLocked);

// ====== 批量选中向外 emit ======

/**
 * 监听批量选中变化，将完整事件数组通过 emit 传递到父组件
 *
 * 仅在 batch 模式下触发，single 模式下由现有的 select emit 处理。
 * 使用深度对比避免重复触发相同内容的 emit。
 */
let lastBatchIds = '';
watch(
  [selectedEventIds, () => clickState.getOperationMode()],
  () => {
    if (clickState.getOperationMode() !== 'batch') return;
    const ids = [...selectedEventIds.value].sort().join(',');
    if (ids === lastBatchIds) return; // 集合内容未真实变化，跳过
    lastBatchIds = ids;
    const selectedEvents = props.events.filter(
      (e) =>
        selectedEventIds.value.has(e.eventId) &&
        (e.eventStatus ?? 'NOT_STARTED') === 'NOT_STARTED',
    );
    emit('batch-select', selectedEvents);
  },
  { deep: true },
);

/**
 * 获取当前选中模式下的完整事件对象数组
 *
 * batch 模式返回所有批量选中事件，single 模式返回单个事件的数组。
 * 供父组件通过 template ref 调用。
 */
function getSelectedEvents(): TimelineEvent[] {
  if (clickState.getOperationMode() === 'batch') {
    return props.events.filter((e) => selectedEventIds.value.has(e.eventId));
  }
  if (selectedEventId.value) {
    const ev = props.events.find((e) => e.eventId === selectedEventId.value);
    return ev ? [ev] : [];
  }
  return [];
}

// ====== Watchers ======

watch(
  () => props.size,
  () => scheduleRender(),
);
watch(
  () => props.events,
  () => scheduleRender(),
  { deep: true },
);
watch(colors, () => scheduleRender());

// WS 数据更新时触发 Canvas 重绘（eventExecuteCounts 来自 /ws/dispatch/event/{projectId}）
watch(eventExecuteCounts, () => scheduleRender(), { deep: true });

// 项目切换时重新计算时间轴起点，确保刻度尺时间范围与当前项目一致
watch(
  () => dispatchStore.selectedProjectDetail,
  (detail) => {
    const oldStartTime = startTime;
    const effectiveStart = toTimestamp(detail?.startTime, Number.NaN);
    if (!Number.isNaN(effectiveStart)) {
      // startTime 变化时同步补偿 panOffset，保持视口内绝对时间不变
      // 否则 goToNow 用旧 startTime 算出的 panOffset 会在 render 时对不上新 startTime
      if (!Number.isNaN(oldStartTime) && oldStartTime !== effectiveStart) {
        const deltaMs = oldStartTime - effectiveStart;
        const pxPerMs = scaleConfig.value.pixelsPerMs;
        panOffset.value += deltaMs * pxPerMs;
      }
      startTime = effectiveStart;
      scheduleRender();
    }
  },
);

let eventsInitDone = false;
watch(
  () => props.events,
  () => {
    if (!eventsInitDone) {
      eventsInitDone = true;
      return;
    }
    if (cutEventId.value) {
      cutEventId.value = null;
      scheduleRender();
    }
    copiedEvent.value = null;
  },
  { deep: true },
);

// ====== 拖动还原提示 ======

function showRevertMsg(msg: string, conflictInfos?: BatchConflictInfo[]) {
  if (conflictInfos && conflictInfos.length > 0) {
    const lines = [$t('multiTrackTimeline.batchOperationInvalidTimeOverlap')];
    for (const info of conflictInfos.slice(0, 3)) {
      const targetLabel =
        info.conflictLabels[0] ?? $t('multiTrackTimeline.otherEvent');
      lines.push(
        $t('multiTrackTimeline.eventConflict', {
          name1: info.eventLabel,
          name2: targetLabel,
        }),
      );
    }
    if (conflictInfos.length > 3) {
      lines.push(
        $t('multiTrackTimeline.moreConflicts', {
          count: conflictInfos.length - 3,
        }),
      );
    }
    (ElMessage as any).warning({ message: lines.join('；'), duration: 4000 });
  } else {
    (ElMessage as any).warning({ message: msg, duration: 2000 });
  }
}

// ====== 视口定位 ======

function goToNow() {
  if (!canvasRef.value) return;
  const W = canvasRef.value.getBoundingClientRect().width;
  panOffset.value = calcPanOffsetForNow(
    Date.now(),
    startTime,
    scaleConfig.value.pixelsPerMs,
    W,
  );
  scheduleRender();
}

function goToProjectStart() {
  if (!canvasRef.value) {
    return;
  }

  const detail = dispatchStore.selectedProjectDetail;
  const projStart = toTimestamp(detail?.startTime, Number.NaN);
  if (Number.isNaN(projStart)) {
    ElMessage.warning($t('multiTrackTimeline.currentProjectNoStartTime'));
    return;
  }
  const W = canvasRef.value.getBoundingClientRect().width;
  panOffset.value = calcPanOffsetForProjectStart(
    projStart,
    startTime,
    scaleConfig.value.pixelsPerMs,
    W,
  );
  scheduleRender();
}

// ====== 滚轮缩放 ======

function onWheel(e: WheelEvent) {
  if (!canvasRef.value) return;
  const rect = canvasRef.value.getBoundingClientRect();
  scaleOnWheel(e, rect, panOffset, startTime);
  scheduleRender();
}

// ====== 指针交互 ======

/** 命中检测：返回鼠标（canvas 相对坐标）下的事件 */
function hitEventAt(mx: number, my: number): null | TimelineEvent {
  return evHit(
    mx,
    my,
    props.events,
    scaleConfig.value,
    (t, sc?) => timeToX(t, panOffset.value, startTime, sc),
    trackManager.getTrackY,
  );
}

function onCanvasPointerDown(e: PointerEvent) {
  if (!canvasRef.value) return;
  const rect = canvasRef.value.getBoundingClientRect();
  const mx = e.clientX - rect.left;
  const my = e.clientY - rect.top;

  // 先检测是否命中事件（事件拖动层级高于项目结束时间线拖动）
  const hit = hitEventAt(mx, my);

  // 若命中事件，优先使用事件拖拽逻辑（包括锁定状态下的选中）
  if (hit) {
    if (isLocked.value) {
      if (!e.ctrlKey && !e.metaKey) {
        clickState.resetToSingleMode(hit.eventId);
        emitSelectById(hit.eventId);
        scheduleRender();
      }
      return;
    }
    onPD(e, rect, panOffset);
    if (getPs() !== 'idle') {
      clMenu();
    }
    return;
  }

  // 未命中事件 → 检测项目结束时间线拖动（仅在刻度尺区域 + 非锁定状态 + 允许编辑结束时间时）
  if (!isLocked.value && props.isEditEndTime) {
    startEndLineDrag(mx, my, rect);
    if (isDraggingEndLine.value) {
      clMenu();
      return; // 拖动结束时间线时，不触发平移/选择
    }
  }

  // 锁定状态下点击空白区域：清除选中
  if (isLocked.value) {
    if (!e.ctrlKey && !e.metaKey) {
      clickState.resetToSingleMode(null);
      emitSelectById(null);
      scheduleRender();
    }
    return;
  }

  // 未命中任何交互目标 → 默认平移模式
  onPD(e, rect, panOffset);
  if (getPs() !== 'idle') {
    clMenu();
  }
}

function onCanvasPointerMove(e: PointerEvent) {
  if (!canvasRef.value) return;
  if (isDraggingEndLine.value) {
    const rect = canvasRef.value.getBoundingClientRect();
    handleEndLinePointerMove(e.clientX - rect.left, rect.width);
    return;
  }
  // hover 在项目结束时间线上时显示拖动光标
  if (getNearEndB() && props.isEditEndTime && canvasRef.value)
    canvasRef.value.style.cursor = 'e-resize';
  onPM(e, canvasRef.value.getBoundingClientRect(), panOffset);
  // 悬浮提示
  const rect = canvasRef.value.getBoundingClientRect();
  const hit = hitEventAt(e.clientX - rect.left, e.clientY - rect.top);
  updateTooltip(e.clientX, e.clientY, hit);
}

const handleDocPointerUp = () => {
  if (isDraggingEndLine.value) {
    stopEndLineAutoPan();
    finishEndLineDrag();
    return;
  }
  onPU(panOffset);
};

// ====== 右键菜单操作（模板事件处理） ======

/** 当前右键菜单对应的事件 */
function menuEvent(): TimelineEvent | undefined {
  return props.events.find((e) => e.eventId === cm.evId);
}

/** 右键所在事件是否属于当前多选集合（>1 个时批量操作） */
function isMultiSelectedMenuTarget(): boolean {
  return selectedEventIds.value.size > 1 && selectedEventIds.value.has(cm.evId);
}

function onMenuEdit() {
  if (cm.isSub) {
    osDlg(
      props.events.find((e) => e.eventId === menuEvent()?.parentId)!,
      menuEvent(),
    );
  } else {
    editEvent(menuEvent()!);
  }
}

function onMenuAddSub() {
  osDlg(menuEvent()!);
}

function onMenuPause() {
  if (isMultiSelectedMenuTarget()) {
    pauseEvents([...selectedEventIds.value]);
  } else {
    pauseEvent(cm.evId);
  }
  clMenu();
}

function onMenuEnable() {
  if (isMultiSelectedMenuTarget()) {
    for (const id of selectedEventIds.value) enableEvent(id);
  } else {
    enableEvent(cm.evId);
  }
  clMenu();
}

function onMenuTerminate() {
  if (isMultiSelectedMenuTarget()) {
    for (const id of selectedEventIds.value) terminateEvent(id);
  } else {
    terminateEvent(cm.evId);
  }
}

// ====== 生命周期 ======

let nowLineTimer: null | ReturnType<typeof setInterval> = null;
let isFirstResize = true;

onMounted(() => {
  const c = canvasRef.value;
  if (!c) return;
  renderer.setContext(c.getContext('2d'));
  const img = new Image();
  img.addEventListener('load', () => {
    eventBgImage.value = img;
    scheduleRender();
  });
  // img.src = bgImage;
  c.addEventListener('wheel', onWheel, { passive: false });
  c.addEventListener('pointerdown', onCanvasPointerDown);
  c.addEventListener('pointermove', onCanvasPointerMove);
  document.addEventListener('pointerup', handleDocPointerUp);
  c.addEventListener('contextmenu', onCanvasContextMenu);
  document.addEventListener('click', clMenu);
  resizeObserver = new ResizeObserver(() => {
    if (isFirstResize && canvasRef.value) {
      const w = canvasRef.value.getBoundingClientRect().width;
      if (w > 0) {
        isFirstResize = false;
        const projectStatus =
          dispatchStore.selectedProjectDetail?.projectStatus;
        if (['FINISHED', 'PAUSED'].includes(projectStatus)) {
          goToProjectStart();
        } else {
          goToNow();
        }
      }
    }
    scheduleRender();
  });
  resizeObserver.observe(c);
  nowLineTimer = setInterval(() => scheduleRender(), 200);
  scheduleRender();
});

onUnmounted(() => {
  resizeObserver?.disconnect();
  resizeObserver = null;
  document.removeEventListener('click', clMenu);
  document.removeEventListener('pointerup', handleDocPointerUp);
  if (nowLineTimer) {
    clearInterval(nowLineTimer);
    nowLineTimer = null;
  }
});

defineExpose({
  goToNow,
  goToProjectStart,
  openCreateDlg,
  clearAllEvents,
  pauseEvent,
  pauseEvents,
  enableEvent,
  terminateEvent,
  copySelectedEvent,
  copyEventById,
  cutEvent,
  pasteEvent,
  lock,
  unlock,
  isLocked,
  zoomLevel,
  selectedEventIds,
  getSelectedEvents,
  // 撤销/重做由后端维护（见 time-line/remoteHistory.ts），不再暴露本地快照回放
  recordSnapshot,
  // 新增：转发到内部重绘 / 清空历史栈
  scheduleRender,
  resetHistory,
  clearSelection,
});
</script>

<template>
  <div
    class="timeline-multitrack"
    :style="{ height: `${trackManager.containerHeight.value}px` }"
  >
    <canvas ref="canvasRef" class="timeline-canvas"></canvas>

    <!-- 主轴上限警告 -->
    <div v-if="trackManager.trackLimitReached.value" class="track-limit-warn">
      ⚠ {{ $t('multiTrackTimeline.maxTracksReached', { maxTracks }) }}
    </div>

    <!-- 上下文菜单 -->
    <ContextMenu
      :visible="cm.visible"
      :x="cm.clientX"
      :y="cm.clientY"
      :create-mode="cm.createMode"
      :is-sub="cm.isSub"
      :allow-sub-events="props.allowSubEvents"
      :batch-delete-count="
        selectedEventIds.size > 1 ? selectedEventIds.size : 0
      "
      :is-in-selection="selectedEventIds.has(cm.evId)"
      :operation-mode="clickState.getOperationMode()"
      :disable-edit="selectedEventIds.size > 1"
      :event-status="cm.eventStatus"
      :is-edit-mode="props.isEditMode"
      :event-start-time="menuEvent()?.startTime"
      :event-end-time="menuEvent()?.endTime"
      :has-selection="hasSelection"
      :has-copied="hasCopied"
      :is-cut="cutEventId === cm.evId"
      @create="openCreateDlg()"
      @copy="copySelectedEvent()"
      @copy-event="copyEventById(cm.evId)"
      @cut="cutEvent(cm.evId)"
      @paste="pasteEvent()"
      @edit="onMenuEdit"
      @add-sub="onMenuAddSub"
      @delete="deleteEvent(cm.evId)"
      @batch-delete="deleteEvent(cm.evId)"
      @pause="onMenuPause"
      @enable="onMenuEnable"
      @terminate="onMenuTerminate"
    />

    <!-- 事件编辑对话框 -->
    <EventDrawer />

    <!-- 悬浮提示 -->
    <EventTooltip
      :visible="tooltip.visible"
      :x="tooltip.x"
      :y="tooltip.y"
      :event="tooltip.event"
    />
  </div>
</template>

<style lang="less" scoped>
.timeline-multitrack {
  width: 100%;
  background: var(--el-fill-color-blank);
  position: relative;
  overflow: hidden;
}

.timeline-canvas {
  display: block;
  width: 100%;
  height: 100%;
  cursor: grab;

  &:active {
    cursor: grabbing;
  }
}

.track-limit-warn {
  position: absolute;
  bottom: 4px;
  right: 12px;
  z-index: 50;
  padding: 3px 10px;
  background: rgba(255, 150, 30, 0.85);
  color: #fff;
  font-size: 11px;
  border-radius: var(--el-border-radius-base);
  pointer-events: none;
  letter-spacing: 0.5px;
}
</style>
