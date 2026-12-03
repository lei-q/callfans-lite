<script setup lang="ts">
import type { TimelineEvent } from '#/views/DispatchCenter/components/multi-track-timeline/types';

import { computed, nextTick, provide, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

import { getDispatchScreenDominanceApi } from '#/api';
import { useDispatchTaskStore } from '#/store';

import BehavioralStrategy from './BehavioralStrategy/index.vue';
import ContentStrategy from './ContentStrategy/index.vue';
import EventInfoStrategy from './EventInfoStrategy/index.vue';
import ProjectDefaultStrategy from './ProjectDefaultStrategy/index.vue';
import TaskScriptStrategy from './TaskScriptStrategy/index.vue';
import {
  diffFromProject,
  projectDefaultsForEvent,
  type ProjectStrategyKey,
} from './projectStrategy';

// ====== Props ======

const props = defineProps({
  /** 批量编辑权限控制：true=允许批量编辑，false=显示蒙版禁止操作 */
  batchEditable: {
    type: Boolean,
    default: true,
  },
});

// ====== Pinia Store ======

const dispatchStore = useDispatchTaskStore();
const { isTimelineLocked, projectStrategy, selectedProject, timelineEvents } =
  storeToRefs(dispatchStore);

// 向子组件 provide 锁定状态，Section 组件可 inject 后自行禁用表单
provide('isTimelineLocked', isTimelineLocked);

// ====== 选中状态（从 Pinia 读取） ======

const isSingleSelected = computed(() => dispatchStore.selectedEvent !== null);
const isBatchSelected = computed(
  () => dispatchStore.batchSelectedEvents.length > 0,
);
const isEmpty = computed(
  () => !isSingleSelected.value && !isBatchSelected.value,
);

/** 无选中事件但已选项目：右栏展示/编辑「项目默认策略」 */
const showProjectDefault = computed(
  () => isEmpty.value && !!selectedProject.value,
);

// ====== 覆盖项（事件策略 vs 项目默认） ======

const OVERRIDE_LABEL_KEYS: Record<ProjectStrategyKey, string> = {
  actionFailureRate: 'dispatchCenter.eventForm.actionFailureRate',
  blockStrategy: 'dispatchCenter.eventForm.blockStrategy',
  customOperationFrequency: 'dispatchCenter.eventForm.customOperationFrequency',
  deviceExclusion: 'dispatchCenter.eventForm.deviceExclusion',
  entryRhythm: 'dispatchCenter.eventForm.entryRhythm',
  exitRhythm: 'dispatchCenter.eventForm.exitRhythm',
  operationFrequency: 'dispatchCenter.eventForm.operationFrequency',
};

/** 选中单个事件时：与项目默认策略不同的字段 */
const overrideKeys = computed<ProjectStrategyKey[]>(() =>
  isSingleSelected.value
    ? diffFromProject(dispatchStore.selectedEvent, projectStrategy.value)
    : [],
);

/** 一键恢复为项目默认：回填项目默认值后立即走「更新」流程（含校验与提示） */
async function handleRestoreProjectDefault() {
  if (!isSingleSelected.value) return;
  activeTab.value = 'BehavioralStrategy';
  await nextTick();
  await nextTick();
  const defaults = projectDefaultsForEvent(projectStrategy.value);
  behavioralRef.value?.defaultStrategyRef?.setValues(defaults);
  behavioralRef.value?.riskControlRef?.setValues(defaults);
  await nextTick();
  await handleUpdate();
}

/** 当前选中事件的 taskCategory 是否为 'PL'，控制内容策略标签页显隐 */
const showContentStrategy = computed(() => {
  const event = dispatchStore.selectedEvent;
  return event?.taskCategory === 'PL';
});

watch(
  () => showContentStrategy.value,
  () => {
    activeTab.value = 'BehavioralStrategy';
  },
);

/** 选中标签（显示在卡片标题旁） */
const selectionLabel = computed(() => {
  if (isBatchSelected.value) {
    return $t('dispatchCenter.strategyConsole.selectedCount', {
      count: dispatchStore.batchSelectedEvents.length,
    });
  }
  if (isSingleSelected.value) {
    return $t('dispatchCenter.strategyConsole.selectedOne');
  }
  if (showProjectDefault.value) {
    return $t('dispatchCenter.strategyConsole.projectDefaultLabel');
  }
  return '';
});

// ====== 子组件引用 ======

const activeTab = ref('BehavioralStrategy');
const behavioralRef = ref<InstanceType<typeof BehavioralStrategy>>();
const contentRef = ref<InstanceType<typeof ContentStrategy>>();
const formErrors = ref<string[]>([]);

/** 只读标签页（事件信息 / 任务脚本）：不展示「更新」按钮，不参与 handleUpdate 流程 */
const isReadOnlyTab = computed(() =>
  ['EventInfo', 'TaskScript'].includes(activeTab.value),
);

// ====== Tab 切换时清空校验 ======

watch(activeTab, () => {
  formErrors.value = [];
});

// ====== 单事件选中 → 回显策略数据 ======

/**
 * 将 TimelineEvent 策略字段映射到各 Section 并回显
 *
 * 调用前必须先 resetAllSections() 确保旧事件字段被清空，
 * 否则 setValues 不会覆盖 undefined 字段（旧值残留）。
 */
function populateFormFromEvent(event: TimelineEvent) {
  const baseData: Record<string, any> = { ...event };

  behavioralRef.value?.defaultStrategyRef?.setValues(baseData);

  behavioralRef.value?.riskControlRef?.setValues(baseData);
  contentRef.value?.contentStrategyRef?.setValues(baseData);
}

/** 重置所有 Section 到默认值 */
async function resetAllSections() {
  await Promise.all([
    behavioralRef.value?.defaultStrategyRef?.reset(),
    behavioralRef.value?.riskControlRef?.reset(),
    contentRef.value?.contentStrategyRef?.reset(),
  ]);
}

/**
 * 统一响应选中状态变化
 *
 * 关键：单选模式下先 reset 再 populate，确保旧事件数据被清空。
 * 合并为单一 watch 避免 populate/reset 竞态。
 */
watch(
  () => ({
    event: dispatchStore.selectedEvent,
    batchCount: dispatchStore.batchSelectedEvents.length,
  }),
  ({ event, batchCount }) => {
    if (batchCount > 0) {
      // 批量模式 → 重置为默认值
      nextTick(() => resetAllSections());
    } else if (event) {
      // 单选模式 → 先清空旧值，再回显新事件数据
      nextTick(async () => {
        await resetAllSections();
        populateFormFromEvent(event);
      });
    } else {
      // 无选中 → 清空
      nextTick(() => resetAllSections());
    }
  },
  { immediate: true },
);

// ====== 批量编辑蒙版控制 ======

/** 是否显示蒙版：批量选中 + batchEditable=false */
const showBatchOverlay = computed(
  () => isBatchSelected.value && !props.batchEditable,
);

/** 是否显示批量编辑界面：批量选中 + batchEditable=true */
const showBatchEdit = computed(
  () => isBatchSelected.value && props.batchEditable,
);

/** 当前项目状态（EXECUTING 时显示队列跳跃按钮）与选中事件 ID */
const currentProjectStatus = computed(
  () => dispatchStore.selectedProjectDetail?.projectStatus ?? '',
);
const currentEventId = computed(
  () => dispatchStore.selectedEvent?.eventId ?? '',
);

// ====== 更新按钮处理 ======

/**
 * 收集当前标签页各 Section 的表单数据
 */
function getCurrentSections(): { name: string; ref: any }[] {
  if (activeTab.value === 'BehavioralStrategy') {
    return [
      {
        ref: behavioralRef.value?.defaultStrategyRef,
        name: $t('dispatchCenter.eventForm.defaultStrategy'),
      },
      {
        ref: behavioralRef.value?.riskControlRef,
        name: $t('dispatchCenter.eventForm.riskControl'),
      },
    ];
  }
  // ContentStrategy
  return [
    {
      ref: contentRef.value?.contentStrategyRef,
      name: $t('dispatchCenter.eventForm.contentStrategy'),
    },
  ];
}

async function handleUpdate() {
  formErrors.value = [];

  // 无选中 → 不执行更新
  if (isEmpty.value) {
    ElMessage.warning($t('dispatchCenter.strategyConsole.selectEventFirst'));
    return;
  }

  const sections = getCurrentSections();

  // 并行校验
  const results = await Promise.all(
    sections.map((s) => {
      if (s.ref?.validate) return s.ref.validate();
      return true;
    }),
  );

  const failed: string[] = [];
  sections.forEach((s, i) => {
    const result = results[i];
    if (result === false) {
      failed.push(s.name);
    } else if (result === 'editing') {
      failed.push($t('dispatchCenter.topic.contentStrategyEditingHint'));
    }
  });

  if (failed.length > 0) {
    formErrors.value = failed;
    ElMessage.warning(
      `${$t(
        'dispatchCenter.strategyConsole.validationFailed',
      )}\n${failed.map((s) => `• ${s}`).join('\n')}`,
    );
    return;
  }

  // 收集表单数据
  const allValues = await Promise.all(
    sections.map((s) => (s.ref?.getValues ? s.ref.getValues() : {})),
  );
  const mergedData = Object.assign({}, ...allValues);

  // 提取策略相关字段（只取 Pinia store 中 updateSelectedEvent 支持的 Partial<TimelineEvent> 字段）
  const strategyFields: Partial<TimelineEvent> = {};
  const allowedKeys = new Set([
    'actionFailureRate',
    'blockStrategy',
    'customOperationFrequency',
    'deviceExclusion',
    'entryMode',
    'entryRhythm',
    'eventMode',
    'exitRhythm',
    // 'interactionMode',
    'interactionIntimacy',
    'operationFrequency',
    'simulationBehavior',
    'topics',
  ]);

  for (const key of Object.keys(mergedData)) {
    if (allowedKeys.has(key)) {
      (strategyFields as any)[key] = mergedData[key];
    }
  }

  // 根据选中模式调用不同的 Pinia 更新方法
  // 所有更新通过 store action 中转：获取当前数据 → 调用接口 → 刷新列表
  try {
    if (isSingleSelected.value && dispatchStore.selectedEvent) {
      const updatedEvent: TimelineEvent = {
        ...dispatchStore.selectedEvent,
        ...strategyFields,
      };
      await dispatchStore.updateTimelineEvent(updatedEvent);
      // 同步更新 Pinia selectedEvent 以保持 UI 回显一致
      dispatchStore.isUpdatingFromPinia = true;
      dispatchStore.selectedEvent = {
        ...dispatchStore.selectedEvent,
        ...strategyFields,
      };
      ElMessage.success($t('dispatchCenter.strategyConsole.strategyUpdated'));
    } else if (isBatchSelected.value) {
      const updatedEvents = dispatchStore.batchSelectedEvents.map((ev) => ({
        ...ev,
        ...strategyFields,
      }));
      await dispatchStore.batchUpdateTimelineEvents(updatedEvents);
      ElMessage.success(
        $t('dispatchCenter.strategyConsole.batchUpdated', {
          count: dispatchStore.batchSelectedEvents.length,
        }),
      );
    }
  } catch (error) {
    console.error('[StrategyConsole] 更新策略失败:', error);
    ElMessage.error($t('dispatchCenter.strategyConsole.updateFailed'));
  }
}

/**
 * 立即霸屏：收集所有 Section 表单数据 + 计算新时间 → 更新事件 → 调用霸屏 API
 * 复用 handleUpdate 的数据收集与合并逻辑，供 TopicManager 通过 inject 调用
 */
async function handleImmediateQueueJump(
  topicName: string,
  topicId: string,
): Promise<boolean> {
  const ev = dispatchStore.selectedEvent;
  if (!ev) {
    ElMessage.warning($t('dispatchCenter.topic.immediateJumpOnlyEdit'));
    return false;
  }
  const st = ev.startTime as number;
  const et = ev.endTime as number;
  if (!st || !et) {
    ElMessage.warning($t('dispatchCenter.topic.immediateJumpNoTime'));
    return false;
  }
  const eventStatus = (ev as any)?.eventStatus as string | undefined;
  const isNotStarted = eventStatus === 'NOT_STARTED';

  let newStart: number;
  let newEnd: number;
  if (isNotStarted) {
    const now = Date.now();
    const duration = et - st;
    if (duration <= 0) {
      ElMessage.warning($t('dispatchCenter.topic.endTimeBeforeStartTime'));
      return false;
    }
    newStart = now + 2000;
    newEnd = newStart + duration;
  } else {
    newStart = st;
    newEnd = et;
  }

  // 收集所有 Section 数据（不限于当前 activeTab）
  const allSections = [
    { ref: behavioralRef.value?.defaultStrategyRef },
    { ref: behavioralRef.value?.riskControlRef },
    { ref: contentRef.value?.contentStrategyRef },
  ].filter((s) => s.ref);

  const allValues = await Promise.all(
    allSections.map((s) => (s.ref?.getValues ? s.ref.getValues() : {})),
  );
  const mergedData = Object.assign({}, ...allValues);

  const strategyFields: Partial<TimelineEvent> = {};
  const allowedKeys = new Set([
    'actionFailureRate',
    'blockStrategy',
    'customOperationFrequency',
    'deviceExclusion',
    'entryMode',
    'entryRhythm',
    'eventMode',
    'exitRhythm',
    // 'interactionMode',
    'interactionIntimacy',
    'operationFrequency',
    'simulationBehavior',
    'topics',
  ]);
  for (const key of Object.keys(mergedData)) {
    if (allowedKeys.has(key)) (strategyFields as any)[key] = mergedData[key];
  }

  // 一次性标记：仅本次更新接口携带，不进入事件集合
  const updatedEvent: TimelineEvent = {
    ...ev,
    ...strategyFields,
    startTime: newStart,
    endTime: newEnd,
    isScreenDominance: true,
  };
  // 从 updatedEvent 中剥离 isScreenDominance，用于同步到 selectedEvent / timelineEvents
  const { isScreenDominance: _, ...cleanEvent } = updatedEvent as any;

  // 轨道冲突检测 + 自动迁移
  if (isNotStarted) {
    const allTrackIds = new Set(
      timelineEvents.value.map((e: any) => e.trackId),
    );
    let targetTrack = ev.trackId;

    // 检查当前轨道是否有冲突
    const currentPeers = timelineEvents.value.filter(
      (e: any) =>
        e.trackId === ev.trackId && !e.parentId && e.eventId !== ev.eventId,
    );
    if (
      currentPeers.some(
        (e: any) => newStart <= e.endTime && newEnd >= e.startTime,
      )
    ) {
      // 寻找其他无冲突轨道
      let found = false;
      for (const tid of allTrackIds) {
        if (tid === ev.trackId) continue;
        const peers = timelineEvents.value.filter(
          (e: any) => e.trackId === tid && !e.parentId,
        );
        if (
          !peers.some(
            (e: any) => newStart <= e.endTime && newEnd >= e.startTime,
          )
        ) {
          targetTrack = tid;
          found = true;
          break;
        }
      }
      if (!found) {
        // 所有轨道均冲突 → 新增轨道（轨道号 = 最大轨道号 + 1）
        const maxTrack = allTrackIds.size > 0 ? Math.max(...allTrackIds) : -1;
        targetTrack = maxTrack + 1;
      }
      updatedEvent.trackId = targetTrack;
    }
  }

  try {
    await dispatchStore.updateTimelineEvent(updatedEvent);
    dispatchStore.isUpdatingFromPinia = true;
    // 同步 cleanEvent（不含 isScreenDominance）到 selectedEvent，
    // watcher 会将 cleanEvent 写入 timelineEvents，确保事件集合干净
    dispatchStore.selectedEvent = cleanEvent;

    await getDispatchScreenDominanceApi({ eventId: ev.eventId, topicId });

    ElMessage.success(
      $t('dispatchCenter.topic.jumpExecuted', { name: topicName }),
    );
    return true;
  } catch {
    ElMessage.error($t('dispatchCenter.topic.immediateJumpFailed'));
    return false;
  }
}
provide('handleImmediateQueueJump', handleImmediateQueueJump);
</script>

<template>
  <div class="strategy-command-console-page h-full p-2.5 pt-0">
    <el-card shadow="never" class="time-line flex h-full flex-col">
      <template #header>
        <div class="flex items-center justify-between">
          <span>{{ $t('dispatchCenter.strategyConsole.title') }}</span>
          <span
            v-if="selectionLabel"
            class="text-gray-606266 text-xs font-medium"
          >
            {{ selectionLabel }}
          </span>
        </div>
      </template>

      <div class="console-body relative flex flex-1 flex-col">
        <!-- 无选中且已选项目：项目默认策略（新建事件的默认值，保存后对之后新建的事件生效） -->
        <ProjectDefaultStrategy v-if="showProjectDefault" class="flex-1" />

        <!-- 空状态：无选中且无项目 -->
        <div
          v-else-if="isEmpty"
          class="empty-state absolute inset-0 flex items-center justify-center"
        >
          <div class="text-center text-gray-400">
            <!-- <div class="mb-2 text-4xl">📋</div> -->
            <div class="text-sm">
              {{ $t('dispatchCenter.strategyConsole.emptyHint') }}
            </div>
          </div>
        </div>

        <!-- 批量编辑蒙版：batchEditable=false -->
        <div
          v-if="showBatchOverlay"
          class="batch-overlay absolute inset-0 z-[100] flex items-center justify-center"
        >
          <div class="overlay-text px-6 text-center text-white">
            <div class="mb-3 text-3xl">🔒</div>
            <div class="whitespace-pre-line text-base font-bold">
              {{ $t('dispatchCenter.strategyConsole.batchOverlay') }}
            </div>
          </div>
        </div>

        <!-- 编辑区：单事件或批量编辑（batchEditable=true） -->
        <template v-if="isSingleSelected || showBatchEdit">
          <!-- 与项目默认策略不同的「覆盖项」 -->
          <div
            v-if="isSingleSelected && overrideKeys.length > 0"
            class="override-banner mb-2 flex flex-shrink-0 flex-wrap items-center gap-1 text-xs"
          >
            <span class="text-gray-500">
              {{ $t('dispatchCenter.strategyConsole.overrideItems') }}
            </span>
            <el-tag
              v-for="key in overrideKeys"
              :key="key"
              size="small"
              type="warning"
              effect="light"
            >
              {{ $t(OVERRIDE_LABEL_KEYS[key]) }}
            </el-tag>
            <el-button
              v-if="!isTimelineLocked"
              link
              type="primary"
              size="small"
              @click="handleRestoreProjectDefault"
            >
              {{ $t('dispatchCenter.strategyConsole.restoreProjectDefault') }}
            </el-button>
          </div>
          <el-tabs
            v-model="activeTab"
            class="h-full flex-1 overflow-hidden"
            type="card"
          >
            <el-tab-pane
              :label="$t('dispatchCenter.eventForm.eventInfo')"
              name="EventInfo"
              class="h-full overflow-y-auto"
            >
              <EventInfoStrategy />
            </el-tab-pane>
            <el-tab-pane
              :label="$t('dispatchCenter.strategyConsole.tabBehavioral')"
              name="BehavioralStrategy"
              class="h-full overflow-y-auto"
            >
              <BehavioralStrategy ref="behavioralRef" />
            </el-tab-pane>
            <el-tab-pane
              v-if="showContentStrategy"
              :label="$t('dispatchCenter.strategyConsole.tabContent')"
              name="ContentStrategy"
              class="h-full overflow-y-auto"
            >
              <ContentStrategy
                ref="contentRef"
                :project-status="currentProjectStatus"
                :event-id="currentEventId"
              />
            </el-tab-pane>
            <el-tab-pane
              :label="$t('dispatchCenter.strategyConsole.tabTaskScript')"
              name="TaskScript"
              class="h-full overflow-y-auto"
            >
              <TaskScriptStrategy />
            </el-tab-pane>
          </el-tabs>

          <el-button
            v-if="!isTimelineLocked && !isReadOnlyTab"
            type="primary"
            class="w-full flex-shrink-0"
            @click="handleUpdate"
          >
            {{
              isBatchSelected
                ? $t('dispatchCenter.strategyConsole.batchUpdate')
                : $t('dispatchCenter.strategyConsole.update')
            }}
          </el-button>
        </template>
      </div>
    </el-card>
  </div>
</template>

<style lang="scss" scoped>
:deep(.el-card__body) {
  height: 100%;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  overflow: hidden;
  overflow-y: auto;
  padding: 5px 10px 10px;
}

.console-body {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.empty-state {
  color: #999;
}

.batch-overlay {
  background: rgba(0, 0, 0, 0.6);
  backdrop-filter: blur(2px);
  border-radius: var(--el-border-radius-base);
}

.overlay-text {
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.5);
}

:deep(.el-collapse-item__wrap) {
  border: none;
  .el-collapse-item__content {
    padding-bottom: 10px;
  }
}
</style>
