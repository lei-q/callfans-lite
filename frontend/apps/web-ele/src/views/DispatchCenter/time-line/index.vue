<script setup lang="ts">
import type {
  ScaleSize,
  TimelineEvent,
} from '../components/multi-track-timeline/types';

/**
 * CustomerManage 页面 — 多主轴时间轴原型演示
 *
 * ## 组件定位
 *
 * 本页面是 Scheme B（剪映风格多主轴时间轴组件）的**集成原型/示例页面**，
 * 演示如何将 multi-track-timeline Canvas 时间轴组件嵌入到 Vue 3 管理后台中使用。
 *
 * **生产版本**位于同目录下的 `index copy.vue`，基于 VxeTable 实现传统 CRUD 客户管理。
 * 本原型页面仅用于时间轴组件的能力展示和交互验证。
 *
 * ## 数据流架构
 *
 * ```
 * index.vue (父容器页面)
 *   │
 *   │  currentSize (ScaleSize ref)      ──→ :size
 *   │  timelineEvents (TimelineEvent[]) ──→ :events
 *   ├─────────────────────────────────→ SchemeB (子组件)
 *   │                                    │
 *   │  ←── @select(eventId)             │  用户点击/拖拽事件
 *   │  ←── @update:events(newEvents)    │  拖拽/拉伸/创建/删除后
 *   │
 *   ▼ 更新 selectedId / timelineEvents
 * ```
 *
 * ## 如何使用本页面作为模板
 *
 * 1. 将 `generateEvents()` 替换为实际的 API 数据获取逻辑
 * 2. 通过 props 传入业务事件数据而非生成随机演示数据
 * 3. 在 `onEventsUpdate()` 中添加数据持久化逻辑（调用 API 保存变更）
 * 4. 根据需要调整 `sizeOptions` 的标签文案和默认值
 *
 * ## 路由配置
 *
 * 路径：`/customerManage`（见 `src/router/routes/modules/customerManage.ts`）
 * 菜单图标：`lucide:users`，排序权重：9999
 *
 * @module customerManage
 * @requires multi-track-timeline — 多主轴 Canvas 时间轴核心组件
 * @see components/multi-track-timeline/index.vue
 */
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';

import { confirm, useVbenModal } from '@vben/common-ui';
import { $t } from '@vben/locales';

import {
  DArrowLeft,
  Delete,
  Location,
  Lock,
  Plus,
  RefreshLeft,
  RefreshRight,
  SwitchButton,
  Unlock,
  VideoPause,
  VideoPlay,
} from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

import {
  clearDispatchEventApi,
  continueDispatchProjectApi,
  editDispatchApi,
  getDispatchDetailApi,
  pauseDispatchProjectApi,
  redoEventApi,
  revokeEventApi,
  startDispatchTaskApi,
  terminateDispatchTaskApi,
} from '#/api';
import { useDispatchTaskStore } from '#/store';
/**
 * 5 分钟毫秒数（300,000ms）
 *
 * 来自 multi-track-timeline 的全局时间粒度常量。
 * 在本页面中用于：
 * - `generateEvents()` 中将当前时间向下取整到最近的 5 分钟整点
 * - 随机事件持续时长的最小单位计算
 */
import {
  ZOOM_MAX,
  ZOOM_MIN,
} from '#/views/DispatchCenter/components/multi-track-timeline/constants';

import { applyEventFlags } from '../components/multi-track-timeline/eventFlags';
import SchemeB from '../components/multi-track-timeline/index.vue';
import CETaskFormModal from '../components/task-form-modal/index.vue';
import { pruneSelection, useRemoteHistory } from './remoteHistory';
import { isEditableTarget, resolveUndoRedoShortcut } from './shortcuts';
import { useSliderZoomSync } from './useSliderZoomSync';

// ========================================================================
//  刻度密度切换
// ========================================================================
// 用户可通过工具栏按钮切换时间轴的缩放预设级别。
// 切换后 SchemeB 子组件会重新计算 pixelsPerMs，从而改变事件的像素宽度
// 和刻度线密度，实现"紧凑 / 标准 / 宽松"三种视图模式。

/**
 * 当前选中的刻度密度级别
 *
 * - `small` (30px/5min)：紧凑视图，适合浏览长时间跨度的排期
 * - `medium` (40px/5min)：默认视图，平衡密度与可读性
 * - `large` (60px/5min)：宽松视图，适合精细查看密集事件
 *
 * @default 'medium'
 */
const currentSize = ref<ScaleSize>('large');

/**
 * 刻度密度选项列表
 *
 * 每个选项的 label 显示给用户（含像素密度说明），
 * value 对应 SchemeB 的 `:size` prop（ScaleSize 类型）。
 * 按钮切换时直接修改 `currentSize`，通过单向绑定传递给子组件。
 */
const sizeOptions: { label: string; value: ScaleSize }[] = [
  { label: $t('dispatchCenter.timeLine.small'), value: 'small' },
  { label: $t('dispatchCenter.timeLine.medium'), value: 'medium' },
  { label: $t('dispatchCenter.timeLine.large'), value: 'large' },
];

// ========================================================================
//  时间轴事件数据（从 Pinia store 获取）
// ========================================================================

/**
 * 当前时间轴上的事件数据
 *
 * 初始化为空数组，通过 Pinia store 的 fetchTimelineEvents() 加载。
 * 子组件 SchemeB 通过 emit('update:events', newEvents) 更新此状态。
 */
const timelineEvents = ref<TimelineEvent[]>([]);

/**
 * 当前被选中的事件 ID
 *
 * `null` 表示无选中（用户点击空白区域或松手后位移不足 3px 时自动清除）。
 * 此状态仅用于页面工具栏的"已选中"提示显示，不参与 SchemeB 的交互逻辑
 * （SchemeB 内部有自己的 selectedEventId 状态管理）。
 */
const selectedId = ref<null | string>(null);

/** SchemeB 组件实例引用，用于调用 goToNow() 等暴露方法 */
const timelineRef = ref<InstanceType<typeof SchemeB> | null>(null);

// ========================================================================
//  Slider 与时间轴缩放双向同步（逻辑见 useSliderZoomSync.ts）
// ========================================================================
const { applyInitialZoom, sliderZoom, startSliderSync, stopSliderSync } =
  useSliderZoomSync(timelineRef);

// ========================================================================
//  锁定/解锁
// ========================================================================

const dispatchStore = useDispatchTaskStore();
const {
  abnormalEvents,
  isTimelineLocked,
  selectedProject,
  selectedProjectDetail,
  eventFlags,
  eventStatusMap,
} = storeToRefs(dispatchStore);

// task-form-modal — 用于无 targetUrl 时打开项目编辑弹窗
const [TaskFormModal, taskFormModalApi] = useVbenModal({
  connectedComponent: CETaskFormModal,
});

function handleTaskFormSuccess({
  values,
}: {
  id: string;
  type: string;
  values: Record<string, any>;
}) {
  // 刷新项目详情以确保数据同步
  const pid = selectedProject.value;
  if (pid) {
    getDispatchDetailApi({ projectId: pid })
      .then((res) => {
        if (selectedProject.value !== pid) return;
        dispatchStore.selectedProjectDetail = res.data ?? null;
      })
      .catch(() => {});
  }
  // 刷新项目列表
  dispatchStore.fetchTaskList();
}

/** 异常事件入口：把指令监视台过滤到该事件（纯前端联动，不改后端） */
function onLocateAbnormalEvent(eventId: string) {
  const item = abnormalEvents.value.find((x: { eventId: string }) => x.eventId === eventId);
  dispatchStore.setCommandFilter({
    eventId,
    label: item?.eventName,
  });
}

/** 当前项目的状态，用于控制项目级操作按钮的显示 */
const projectStatus = computed(
  () => selectedProjectDetail.value?.projectStatus as string | undefined,
);

function toggleLock() {
  dispatchStore.toggleTimelineLock();
  if (isTimelineLocked.value) {
    timelineRef.value?.lock();
  } else {
    timelineRef.value?.unlock();
  }
}

// ========================================================================
//  事件回调（父 → 子通信）
// ========================================================================

// ...

/**
 * 处理子组件 SchemeB 的选中事件
 *
 * 接收完整的 TimelineEvent 对象（或 null），
 * 同步更新本地 selectedId（用于 UI 提示）和 Pinia selectedEvent（供跨组件读取）。
 *
 * @param event - 被选中的完整事件对象，或 `null` 表示取消选中
 */
function onSelect(event: null | TimelineEvent) {
  selectedId.value = event?.eventId ?? null;
  dispatchStore.setSelectedEvent(event);
  // 单事件选中时重置 Pinia 更新标志（非编辑触发）
  dispatchStore.isUpdatingFromPinia = false;
}

/**
 * 处理子组件 SchemeB 的批量选中事件
 *
 * 接收完整的 TimelineEvent[] 数组，写入 Pinia 的 batchSelectedEvents。
 * 批量选中时自动清空 selectedEvent（Pinia store 内部保证互斥）。
 *
 * 注意：当批量选中仅剩 1 个事件时（非 NOT_STARTED 事件被过滤掉导致），
 * 按单选处理，避免错误触发批量编辑蒙版。
 *
 * @param events - 被批量选中的完整事件对象数组
 */
function handleBatchSelect(events: TimelineEvent[]) {
  if (events.length <= 1) {
    // 单事件批量选中 → 按单选处理，避免误触发批量覆盖蒙版
    dispatchStore.setSelectedEvent(events[0] ?? null);
  } else {
    dispatchStore.setBatchSelectedEvents(events);
  }
  dispatchStore.isUpdatingFromPinia = false;
}

// =======
// Pinia → timelineEvents 双向同步 watches
// =======

/**
 * 监听 Pinia selectedEvent 变化 → 同步到 timelineEvents
 *
 * 仅在 isUpdatingFromPinia === true 时执行（StrategyCommandConsole 编辑触发），
 * 避免其他来源的 Pinia 变更引起不必要的同步或死循环。
 *
 * 同步完成后重置 isUpdatingFromPinia 标志。
 */
watch(
  () => dispatchStore.selectedEvent,
  (newEvent) => {
    if (!dispatchStore.isUpdatingFromPinia) return;
    if (!newEvent) return;
    const idx = timelineEvents.value.findIndex(
      (e) => e.eventId === newEvent.eventId,
    );
    if (idx === -1) return;
    timelineEvents.value[idx] = { ...newEvent };
    // 触发 timeline 子组件重渲染
    timelineRef.value?.scheduleRender?.();
    dispatchStore.isUpdatingFromPinia = false;
  },
  { deep: true },
);

/**
 * 监听 Pinia batchSelectedEvents 变化 → 批量同步到 timelineEvents
 *
 * 遍历 batchSelectedEvents 中每个事件，在 timelineEvents 中找到对应 id 并更新。
 * 同样仅由 isUpdatingFromPinia 标志控制执行。
 */
watch(
  () => dispatchStore.batchSelectedEvents,
  (newBatchEvents) => {
    if (!dispatchStore.isUpdatingFromPinia) return;
    for (const updatedEvent of newBatchEvents) {
      const idx = timelineEvents.value.findIndex(
        (e) => e.eventId === updatedEvent.eventId,
      );
      if (idx !== -1) {
        timelineEvents.value[idx] = { ...updatedEvent };
      }
    }
    timelineRef.value?.scheduleRender?.();
    dispatchStore.isUpdatingFromPinia = false;
  },
  { deep: true },
);

/**
 * 监听 WebSocket 推送的事件状态变化 → 同步到 timelineEvents
 *
 * store.eventStatusMap 由 EventWebSocket 实时更新，
 * 携带后端返回的 eventStatus（NOT_STARTED/RUNNING/PAUSED/FINISHED/FAILED/CANCELED）。
 * 此处将状态同步到本地 timelineEvents，触发 Canvas 按状态颜色重新渲染。
 */
watch(
  eventStatusMap,
  (newMap) => {
    if (newMap.size === 0) return;
    let changed = false;
    for (const ev of timelineEvents.value) {
      const newStatus = newMap.get(ev.eventId);
      if (newStatus && ev.eventStatus !== newStatus) {
        ev.eventStatus = newStatus;
        changed = true;
      }
    }
    if (changed) {
      timelineRef.value?.scheduleRender?.();
    }
  },
  { deep: true },
);

/**
 * 监听 WebSocket 推送的事件级标记（deviceShortage / screenDominance / screenDominanceTopicId）
 * → 同步到 timelineEvents，Canvas 警告色与时间轴霸屏状态以后端为准。
 */
watch(
  eventFlags,
  (newMap) => {
    if (newMap.size === 0) return;
    if (applyEventFlags(timelineEvents.value as any[], newMap)) {
      timelineRef.value?.scheduleRender?.();
    }
  },
  { deep: true },
);

/**
 * 处理子组件 SchemeB 的事件数据更新
 *
 * 所有事件变更统一通过 Pinia store action 持久化：
 * - 拖拽/拉伸/创建/编辑/删除操作完成后，将完整事件列表提交给 store
 * - store 内部模拟 API 调用 → 成功后刷新 timelineEvents
 *
 * @param events - 更新后的完整 TimelineEvent 数组
 */
function onEventsUpdate(events: TimelineEvent[]) {
  timelineEvents.value = events;
  dispatchStore.timelineEvents = events;
  // 新增/编辑操作已调用单独 API → skipNextBatchSync=true → 跳过全量推送
  // 拖动/删除等操作 → skipNextBatchSync=false → 正常触发全量推送
  if (!dispatchStore.skipNextBatchSync) {
    dispatchStore.batchUpdateTimelineEvents(events);
  }
  dispatchStore.skipNextBatchSync = false;
}
/** 项目是否处于「可编辑」状态（非 EXECUTING 时可编辑时间轴） */
const isEditMode = computed(() => projectStatus.value == 'CONFIGURING');
const isEditEndTime = computed(() => projectStatus.value != 'FINISHED');

/** 确保已选中项目，否则提示用户 */
function ensureProject(): boolean {
  if (!selectedProject.value) {
    ElMessage.warning($t('dispatchCenter.common.pleaseSelectProject'));
    return false;
  }
  return true;
}

/**
 * 处理子组件 SchemeB 的项目结束时间拖动完成事件
 *
 * @param formattedEndTime - 格式化后的结束时间字符串（"YYYY-MM-DD HH:mm:ss"）
 */
async function onEndTimeUpdate(formattedEndTime: string) {
  if (!selectedProject.value || !selectedProjectDetail.value) return;
  try {
    await editDispatchApi({
      ...selectedProjectDetail.value,
      projectId: selectedProject.value,
      endTime: formattedEndTime,
    });
    await refreshProjectDetail();
  } catch (error) {
    console.error('[TimeLine] 更新项目结束时间失败:', error);
    ElMessage.error($t('dispatchCenter.timeline.updateEndTimeFailed'));
  }
}

// ========================================================================
//  项目级操作按钮（项目开始 / 暂停 / 终止）
// ========================================================================

/** 操作后刷新项目详情，确保 selectedProjectDetail 与后端同步 */
async function refreshProjectDetail() {
  const pid = selectedProject.value;
  if (!pid) return;
  try {
    const res = await getDispatchDetailApi({ projectId: pid });
    // 竞态保护：等待期间已切换项目则丢弃
    if (selectedProject.value !== pid) return;
    selectedProjectDetail.value = res.data ?? null;
    // 同步刷新任务列表，确保 taskManager 中的项目状态等数据为最新
    dispatchStore.fetchTaskList();
  } catch {
    // 刷新失败不阻塞
  }
}

/** 项目开始（CONFIGURING → startDispatchTaskApi / PAUSED → continueDispatchProjectApi） */
async function handleProjectStart() {
  if (!ensureProject()) return;
  const status = projectStatus.value;
  const pid = selectedProject.value!;

  // 仅直播间运营场景才要求先配置目标链接、直播间用户名等信息
  const detail = selectedProjectDetail.value;
  if (!detail) {
    // 详情尚未加载完成（或加载失败）：先提示并尝试刷新，避免空指针
    ElMessage.warning($t('dispatchCenter.timeline.message.detailNotReady'));
    refreshProjectDetail();
    return false;
  }
  const isLiveRoomOperation = detail.business === 'LIVE_ROOM_OPERATION';
  if (
    isLiveRoomOperation &&
    !(
      detail.targetUrl?.length &&
      detail.anchorId?.length &&
      detail.anchorName?.length
    )
  ) {
    ElMessage.warning(
      $t('dispatchCenter.timeline.message.warningNoTargetUrlAndAnchorId'),
    );
    // 无 targetUrl 或 anchorId 时打开项目编辑弹窗，允许用户补充配置
    taskFormModalApi
      .setData({
        title: $t('dispatchCenter.taskForm.titleEdit'),
        values: {
          ...detail,
          timeRange: [detail.startTime, detail.endTime],
        },
      })
      .open();
    return false;
  }

  try {
    if (status === 'PAUSED') {
      await continueDispatchProjectApi({ projectId: pid });
      ElMessage.success($t('dispatchCenter.timeline.message.resumed'));
    } else {
      await startDispatchTaskApi({ projectId: pid });
      ElMessage.success($t('dispatchCenter.timeline.message.started'));
    }
    await refreshProjectDetail();

    nextTick(() => {
      if (status != 'PAUSED') {
        timelineRef.value?.scheduleRender?.();
      }
    });
  } catch {
    ElMessage.error($t('dispatchCenter.timeline.message.operationFailed'));
  }
}

/** 项目暂停 */
async function handleProjectPause() {
  if (!ensureProject()) return;
  confirm({
    title: $t('dispatchCenter.timeline.confirm.pauseTitle'),
    content: $t('dispatchCenter.timeline.confirm.pauseContent'),
  }).then(async () => {
    try {
      await pauseDispatchProjectApi({
        projectId: selectedProject.value!,
      });
      ElMessage.success($t('dispatchCenter.timeline.message.paused'));
      await refreshProjectDetail();
    } catch {
      ElMessage.error($t('dispatchCenter.timeline.message.pauseFailed'));
    }
  });
}

/** 项目终止 */
async function handleProjectTerminate() {
  if (!ensureProject()) return;
  confirm({
    title: $t('dispatchCenter.timeline.confirm.terminateTitle'),
    content: $t('dispatchCenter.timeline.confirm.terminateContent'),
  }).then(async () => {
    try {
      await terminateDispatchTaskApi({
        projectId: selectedProject.value!,
      });
      ElMessage.success($t('dispatchCenter.timeline.message.terminated'));
      await refreshProjectDetail();
    } catch {
      ElMessage.error($t('dispatchCenter.timeline.message.terminateFailed'));
    }
  });
}

function handleCreateEvent() {
  if (!ensureProject()) return;
  timelineRef.value?.openCreateDlg();
}

function handleClearAll() {
  if (!ensureProject()) return;
  confirm({
    title: $t('dispatchCenter.timeline.confirm.clearTitle'),
    content: $t('dispatchCenter.timeline.confirm.clearContent'),
  }).then(async () => {
    try {
      // 1. （原先在此记录撤销快照；清空是后端不可逆操作，改为成功后重置历史栈）
      // 2. 调用后端清空接口
      await clearDispatchEventApi({
        projectId: selectedProject.value!,
      });
      // 3. 清空前端状态
      // 后端撤销栈支持恢复清空（revokeEvent），清空后不重置历史，用户可直接撤销
      timelineEvents.value = [];
      dispatchStore.timelineEvents = [];
      selectedId.value = null;
      dispatchStore.clearEventSelection();
      // 4. 通知时间轴重渲染
      timelineRef.value?.scheduleRender?.();
      ElMessage.success($t('dispatchCenter.timeline.message.cleared'));
      ElMessage.info($t('dispatchCenter.timeline.message.clearedUndoable'));
    } catch {
      ElMessage.error($t('dispatchCenter.timeline.message.clearFailed'));
    }
  });
}

// TODO: 预设导入功能 — 待后端接口就绪后实现
function handlePresetImport() {
  if (!ensureProject()) return;
  ElMessage.info($t('dispatchCenter.timeline.presetDev'));
}

// TODO: 配置保存功能 — 待后端接口就绪后实现
function handleConfigSave() {
  if (!ensureProject()) return;
  ElMessage.info($t('dispatchCenter.timeline.configSaveDev'));
}

// ========================================================================
//  生命周期
// ========================================================================

/**
 * 监听选中任务变化，重新加载时间轴事件数据
 * 所有事件数据均按 selectedProject（任务 ID）关联过滤
 * 取消选中时清空时间轴事件
 */
watch(
  selectedProject,
  async (projectId) => {
    if (!projectId) {
      timelineEvents.value = [];
      return;
    }
    await dispatchStore.fetchTimelineEvents(projectId);
    timelineEvents.value = dispatchStore.timelineEvents;
  },
  { immediate: true },
);

/**
 * 监听 store.timelineEvents 外部变更 → 同步到本地 ref
 *
 * 当 handleUnbindEvent 等外部操作直接调用 fetchTimelineEvents 时，
 * selectedProject 未变，仅 store ref 更新，需要此 watch 将数据同步到
 * 本地 timelineEvents → SchemeB :events prop → Canvas 重绘。
 *
 * onEventsUpdate 中先写本地再写 store（同一引用），此 watch 触发时
 * newVal === 本地值，Vue 不重复触发下游 watcher，无死循环风险。
 */
watch(
  () => dispatchStore.timelineEvents,
  (newVal) => {
    timelineEvents.value = newVal;
  },
  { deep: true },
);

onMounted(() => {
  // 从 localStorage 恢复缩放比例到 timeline 组件（需在 startSliderSync 之前设置，
  // 否则 sync 会读到组件默认值 100% 并反向覆盖 sliderZoom）
  applyInitialZoom();
  startSliderSync();
  document.addEventListener('keydown', handleKeydown);
});

onUnmounted(() => {
  stopSliderSync();
  document.removeEventListener('keydown', handleKeydown);
});

// ========================================================================
//  撤销 / 重做
// ========================================================================

/**
 * 撤销 / 重做：调用后端 revokeEvent / redoEvent，成功后重新拉取事件并同步选中状态。
 * 不回放本地快照（本地回放无法恢复后端已删除的事件）。
 */
const remoteHistory = useRemoteHistory({
  call: (kind, projectId) =>
    kind === 'undo'
      ? revokeEventApi({ projectId })
      : redoEventApi({ projectId }),
  refetch: async (projectId) => {
    await dispatchStore.fetchTimelineEvents(projectId);
    timelineEvents.value = dispatchStore.timelineEvents;
    const kept = pruneSelection(selectedId.value, timelineEvents.value);
    if (kept === null && selectedId.value !== null) {
      selectedId.value = null;
      dispatchStore.clearEventSelection();
    }
    timelineRef.value?.clearSelection?.();
    timelineRef.value?.scheduleRender?.();
  },
  onEmpty: (kind) =>
    ElMessage.info(
      $t(
        kind === 'undo'
          ? 'dispatchCenter.timeline.message.undoEmpty'
          : 'dispatchCenter.timeline.message.redoEmpty',
      ),
    ),
  onSuccess: (kind) =>
    ElMessage.success(
      $t(
        kind === 'undo'
          ? 'dispatchCenter.timeline.message.undone'
          : 'dispatchCenter.timeline.message.redone',
      ),
    ),
  onError: (kind) =>
    ElMessage.error(
      $t(
        kind === 'undo'
          ? 'dispatchCenter.timeline.message.undoFailed'
          : 'dispatchCenter.timeline.message.redoFailed',
      ),
    ),
});

function handleUndo() {
  if (!ensureProject()) return;
  void remoteHistory.run('undo', selectedProject.value);
}

function handleRedo() {
  if (!ensureProject()) return;
  void remoteHistory.run('redo', selectedProject.value);
}

function handleKeydown(e: KeyboardEvent) {
  const shortcut = resolveUndoRedoShortcut(e);
  // 输入框内保留浏览器原生撤销；时间轴锁定时不响应
  if (shortcut && (isEditableTarget(e.target) || isTimelineLocked.value)) {
    return;
  }
  if (shortcut === 'undo') {
    e.preventDefault();
    handleUndo();
  } else if (shortcut === 'redo') {
    e.preventDefault();
    handleRedo();
  }
}
</script>

<template>
  <div class="flex h-full flex-col gap-2.5 p-2.5">
    <div class="flex gap-2" v-if="selectedProject">
      <!-- 项目开始：PAUSED / CONFIGURING -->
      <el-button
        v-if="['CONFIGURING', 'PAUSED'].includes(projectStatus)"
        type="primary"
        :disabled="isTimelineLocked"
        @click="handleProjectStart"
      >
        <el-icon class="mr-1"><VideoPlay /></el-icon>
        {{
          projectStatus === 'PAUSED'
            ? $t('dispatchCenter.timeline.projectEnable')
            : $t('dispatchCenter.timeline.projectStart')
        }}
      </el-button>

      <!-- 项目暂停：EXECUTING -->
      <el-button
        v-if="['EXECUTING'].includes(projectStatus)"
        type="warning"
        :disabled="isTimelineLocked"
        @click="handleProjectPause"
      >
        <el-icon class="mr-1"><VideoPause /></el-icon>
        {{ $t('dispatchCenter.timeline.projectPause') }}
      </el-button>

      <!-- 项目终止：EXECUTING -->
      <el-button
        v-if="!['CONFIGURING', 'FINISHED'].includes(projectStatus)"
        type="danger"
        :disabled="isTimelineLocked"
        @click="handleProjectTerminate"
      >
        <el-icon class="mr-1"><SwitchButton /></el-icon>
        {{ $t('dispatchCenter.timeline.projectTerminate') }}
      </el-button>
    </div>

    <el-card shadow="never" class="time-line h-full">
      <template #header>
        <div class="header_wrap flex items-center justify-between">
          <div class="left_wrap">
            <span>{{ $t('dispatchCenter.timeline.title') }}</span>
          </div>
          <!-- <div class="content_wrap">
            <el-button
              type="primary"
              plain
              :disabled="isTimelineLocked"
              @click="handlePresetImport"
              >{{ $t('dispatchCenter.timeline.presetImport') }}</el-button
            >
            <el-button type="primary" plain @click="handleConfigSave"
              >{{ $t('dispatchCenter.timeline.configSave') }}</el-button
            >
          </div> -->
          <div class="right_wrap flex items-center gap-2.5">
            <div class="w-[180px] pr-[10px]">
              <el-slider
                v-model="sliderZoom"
                :min="ZOOM_MIN * 100"
                :max="ZOOM_MAX * 100"
                :step="1"
                :format-tooltip="(v) => `${v}%`"
              />
            </div>

            <!-- 异常事件入口：点击后指令监视台过滤到该事件 -->
            <el-dropdown
              v-if="abnormalEvents.length > 0"
              trigger="click"
              @command="onLocateAbnormalEvent"
            >
              <el-badge :value="abnormalEvents.length" type="danger">
                <el-button plain size="small" type="danger">
                  {{ $t('dispatchCenter.timeline.abnormalEvents') }}
                </el-button>
              </el-badge>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    v-for="item in abnormalEvents"
                    :key="item.eventId"
                    :command="item.eventId"
                  >
                    {{ item.eventName }}
                    <span class="ml-2 text-xs text-gray-400">
                      {{
                        $t('dispatchCenter.timeline.abnormalFailCount', {
                          count: item.failureCount,
                        })
                      }}
                    </span>
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>

            <el-tooltip
              :content="$t('dispatchCenter.timeline.goToProjectStart')"
              v-if="selectedProject"
            >
              <el-button
                plain
                circle
                :disabled="isTimelineLocked"
                @click="timelineRef?.goToProjectStart()"
              >
                <el-icon><DArrowLeft /></el-icon>
              </el-button>
            </el-tooltip>

            <el-tooltip :content="$t('dispatchCenter.timeline.goToNow')">
              <el-button
                plain
                circle
                :disabled="isTimelineLocked"
                @click="timelineRef?.goToNow()"
              >
                <el-icon><Location /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip :content="$t('dispatchCenter.timeline.undo')">
              <el-button
                plain
                circle
                :disabled="isTimelineLocked || remoteHistory.busy.value"
                @click="handleUndo"
              >
                <el-icon><RefreshLeft /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip :content="$t('dispatchCenter.timeline.redo')">
              <el-button
                plain
                circle
                :disabled="isTimelineLocked || remoteHistory.busy.value"
                @click="handleRedo"
              >
                <el-icon><RefreshRight /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip :content="$t('dispatchCenter.timeline.createEvent')">
              <el-button
                plain
                circle
                :disabled="isTimelineLocked"
                @click="handleCreateEvent"
              >
                <el-icon><Plus /></el-icon>
              </el-button>
            </el-tooltip>

            <el-tooltip
              :content="$t('dispatchCenter.timeline.clearAll')"
              v-if="['CONFIGURING'].includes(projectStatus)"
            >
              <el-button
                type="danger"
                plain
                circle
                :disabled="isTimelineLocked"
                @click="handleClearAll"
              >
                <el-icon><Delete /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip
              :content="
                isTimelineLocked
                  ? $t('dispatchCenter.timeline.unlock')
                  : $t('dispatchCenter.timeline.lock')
              "
            >
              <el-button
                :type="isTimelineLocked ? 'success' : 'warning'"
                plain
                circle
                @click="toggleLock"
              >
                <el-icon>
                  <Unlock v-if="isTimelineLocked" />
                  <Lock v-else />
                </el-icon>
              </el-button>
            </el-tooltip>
          </div>
        </div>
      </template>
      <div class="prototype-container h-full overflow-hidden overflow-y-auto">
        <!--
      工具栏 — 页面上方的操作条
      包含刻度密度切换按钮组 + 当前选中事件信息显示。
      使用半透明深色背景与圆角，与下方的 dark 主题时间轴形成视觉层次。
    -->
        <!-- <div class="toolbar"> -->
        <!-- 刻度密度标签（静态文字提示） -->
        <!-- <span class="toolbar-label">刻度密度：</span> -->

        <!-- <div>
          <el-button
            v-for="opt in sizeOptions"
            :key="opt.value"
            type="primary"
            plain
            :class="{ active: currentSize === opt.value }"
            @click="currentSize = opt.value"
          >
            {{ opt.value }}
          </el-button>
        </div>

        <el-button type="warning" plain @click="timelineRef?.goToNow()">
          回到当前
        </el-button> -->

        <!--
        当前选中事件信息 — 仅在 selectedId 不为 null 时显示
        margin-left: auto 使其对齐到工具栏右侧
      -->

        <!-- <span v-if="selectedId" class="selected-info">
            已选中: {{ selectedId }}
          </span> -->
        <!-- </div> -->

        <!--
      时间轴网格容器
      使用 flex column 布局，gap: 20px 为未来可能的多时间轴横向堆叠预留空间。
      当前仅包含一个 SchemeB 组件实例。
    -->
        <div class="timeline-grid">
          <!--
        Scheme B 多主轴时间轴组件（Canvas 渲染）
        :events — 事件数据（双向通信：传入初始数据，通过 @update:events 接收变更）
        :size  — 刻度密度预设级别
        @select          — 事件选中/取消选中
        @update:events   — 事件数据变更（拖拽/拉伸/创建/删除后）
      -->
          <SchemeB
            ref="timelineRef"
            :key="
              selectedProjectDetail?.projectStartTime ??
              selectedProject ??
              'no-project'
            "
            :events="timelineEvents"
            :size="currentSize"
            :is-edit-end-time="isEditEndTime"
            :is-edit-mode="isEditMode"
            @select="onSelect"
            @batch-select="handleBatchSelect"
            @update:events="onEventsUpdate"
            @update:end-time="onEndTimeUpdate"
          />
        </div>
      </div>
    </el-card>
    <TaskFormModal @success-after="handleTaskFormSuccess" />
  </div>
</template>

<style lang="scss" scoped>
@use './index.scss';
</style>
