<script lang="ts" setup>
import { computed, inject, nextTick, provide, ref, watch } from 'vue';
import { $t } from '@vben/locales';
import { useVbenDrawer, useVbenModal, alert } from '@vben/common-ui';
import { ElMessage } from 'element-plus';
import type { ElTabs } from 'element-plus';
import { storeToRefs } from 'pinia';
import { useDictStore, useDispatchTaskStore } from '#/store';
import type { EventFormData } from '../types/event-form';
import type { TopicItem } from '../types/event-form';
import EventInfoSection from './EventInfoSection.vue';
import DeviceSelectionSection from './DeviceSelectionSection.vue';
import DefaultStrategySection from './DefaultStrategySection.vue';
import RiskControlSection from './RiskControlSection.vue';
import ContentStrategySection from './ContentStrategySection.vue';
import ExecutionTimeSection from './ExecutionTimeSection.vue';
import TaskForm from '#/views/DispatchCenter/components/TaskForm/index.vue';
import DeviceClusterModal from '#/views/DispatchCenter/components/device-cluster/modal.vue';
import { formatDateTime } from '#/utils/date';
import { resolveNewEventDefaults } from '#/views/DispatchCenter/strategy-command-console/projectStrategy';

import {
  buildValidationFailureMessage,
  collectSectionFailures,
  resolveTimeRange,
  validateContentStrategy as validateContentStrategyFn,
} from '../eventFormValidation';

const dictStore = useDictStore();
import {
  getDispatchScreenDominanceApi,
  checkDispatchLabelDeviceApi,
} from '#/api';
interface DrawerContext {
  mode: 'createEvent' | 'editEvent' | 'createSub' | 'editSub';
  eventId?: string;
  parentId?: string;
  targetTrackId?: number;
}
interface DrawerData {
  title: string;
  taskCategory: string;
  initialName?: string;
  initialStartTime?: Date | null;
  initialEndTime?: Date | null;
  startTimeDisabled?: boolean;
  dialogMode: DrawerContext['mode'];
  dialogContext: DrawerContext;
  /** 编辑模式下的完整业务数据（useEventManager.editEvent 传入） */
  initialData?: Record<string, any>;
  /** 是否从右键菜单触发（true=需设置执行时间+CUSTOM_TIME，false=按钮触发无需默认值） */
  isFromContextMenu?: boolean;
}

const activeTab = ref('eventInfo');
const tabsRef = ref<InstanceType<typeof ElTabs>>();
const eventInfoRef = ref<InstanceType<typeof EventInfoSection>>();
const deviceSelectionRef = ref<InstanceType<typeof DeviceSelectionSection>>();
const defaultStrategyRef = ref<InstanceType<typeof DefaultStrategySection>>();
const riskControlRef = ref<InstanceType<typeof RiskControlSection>>();
const executionTimeRef = ref<InstanceType<typeof ExecutionTimeSection>>();
const contentStrategyRef = ref<InstanceType<typeof ContentStrategySection>>();
const taskScriptRef = ref<InstanceType<typeof TaskForm>>();

const dispatchStore = useDispatchTaskStore();
const { selectedProjectDetail } = storeToRefs(dispatchStore);
/** 当前项目业务场景（直接使用后端枚举 PROJECT_BUSINESS 编码）；无业务时不传，保持全量 */
const projectBizTypes = computed(() => {
  const business = selectedProjectDetail.value?.business;
  return business ? [business] : undefined;
});
const eventDetail = ref<EventFormData>({});

/** 当前编辑事件的 eventStatus，用于控制执行时间 section 的开始时间可编辑性 */
const eventStatus = computed(
  () => (eventDetail.value as any)?.eventStatus as string | undefined,
);

const programCategory = ref('');
const showContentStrategy = computed(() =>
  (programCategory.value?.toUpperCase?.() || '').includes('PL'),
);

// contentStrategy tab 条件出现时，标签栏自动滚动到最右侧以提示用户
watch(showContentStrategy, (visible) => {
  if (visible) {
    nextTick(() => {
      const navScroll = tabsRef.value?.$el?.querySelector(
        '.el-tabs__nav-scroll',
      ) as HTMLElement | null;
      if (navScroll) {
        navScroll.scrollTo({
          left: navScroll.scrollWidth - navScroll.clientWidth,
          behavior: 'smooth',
        });
      }
      const data = drawerApi.getData<DrawerData>();
      if (!data) return;
      const d = data.initialData;
      contentStrategyRef.value?.setValues(d);
    });
  }
});
const isRemoveEvent = ref(false);

/**
 * 向子组件提供获取事件级 totalDevices 的方法
 * TopicFormDialog 打开设备选择弹窗时以此限制最大可选设备数
 */
async function getEventTotalDevices(): Promise<number> {
  const values = await deviceSelectionRef.value?.getValues();
  return (values?.totalDevices as number) ?? 100;
}
/** 获取事件级已选设备 ID 列表（逗号分隔），用于限制弹窗只显示这些设备 */
async function getEventSelectedDeviceIds(): Promise<string | null> {
  const values = await deviceSelectionRef.value?.getValues();
  const devices = (values?.devices as any[]) ?? [];
  return devices.length > 0
    ? devices.map((d: any) => d.deviceId).join(',')
    : null;
}
provide('getEventTotalDevices', getEventTotalDevices);
provide('getEventSelectedDeviceIds', getEventSelectedDeviceIds);

/**
 * 插队霸屏：将事件时间移至当前时间并执行插队霸屏
 * 由 TopicManager 通过 inject 调用
 */
async function handleImmediateQueueJump(
  topicName: string,
  topicId: string,
): Promise<boolean> {
  const ev = eventDetail.value;
  if (!ev || drawerMode.value === 'createEvent') {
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

  // 仅 "待执行" 状态需要调整事件起止时间
  let newStart: number;
  let newEnd: number;
  if (isNotStarted) {
    const now = Date.now();
    const duration = et - st;
    if (duration <= 0) {
      ElMessage.warning($t('dispatchCenter.topic.endTimeBeforeStartTime'));
      return false;
    }
    // 添加 2 秒缓冲，避免 async 延迟 + formatDateTime 精度损失导致 confirmEvent 误判 ns < NOW
    newStart = now + 2000;
    newEnd = newStart + duration;
  } else {
    newStart = st;
    newEnd = et;
  }

  // 收集所有表单值
  const [
    eventInfo,
    deviceSel,
    defaultStrat,
    riskCtrl,
    execTime,
    taskData,
    contentStrat,
  ] = await Promise.all([
    eventInfoRef.value?.getValues(),
    deviceSelectionRef.value?.getValues(),
    defaultStrategyRef.value?.getValues(),
    riskControlRef.value?.getValues(),
    executionTimeRef.value?.getValues(),
    taskScriptRef.value?.getValues(),
    contentStrategyRef.value?.getValues(),
  ]);

  const allValues = {
    eventName: eventInfo?.eventName ?? ev.eventName ?? '',
    startTime: formatDateTime(newStart),
    endTime: formatDateTime(newEnd),
    // 一次性标记：仅本次更新接口携带，霸屏 API 调用后立即清除
    isScreenDominance: true,
    ...deviceSel,
    ...defaultStrat,
    ...riskCtrl,
    ...execTime,
    ...(contentStrat || {}),
    ...(taskData?.taskData || {}),
  };

  // 调用统一确认逻辑（含轨道冲突检测）,
  const ok = await continueFn(allValues, drawerMode.value, drawerCtx.value);
  if (!ok) return false;

  // 插队霸屏 API
  try {
    await getDispatchScreenDominanceApi({
      eventId: drawerCtx.value.eventId ?? (ev.eventId as string),
      topicId,
    });

    // 一次性标记清理：从事件集合中移除 isScreenDominance，防止污染后续操作
    const evId = drawerCtx.value.eventId ?? (ev.eventId as string);
    const cleanIdx = dispatchStore.timelineEvents.findIndex(
      (e) => e.eventId === evId,
    );
    if (cleanIdx !== -1) {
      const { isScreenDominance: _, ...cleanEvent } = dispatchStore.timelineEvents[
        cleanIdx
      ] as any;
      dispatchStore.timelineEvents[cleanIdx] = cleanEvent;
    }

    ElMessage.success(
      $t('dispatchCenter.topic.jumpExecuted', { name: topicName }),
    );
    drawerApi.close();
    return true;
  } catch (error) {
    console.error('handleImmediateQueueJump error', error);
    ElMessage.error($t('dispatchCenter.topic.immediateJumpFailed'));
    return false;
  }
}
provide('handleImmediateQueueJump', handleImmediateQueueJump);

// ============== onConfirm 辅助校验函数 ==============

/** 起止时间解析所需的上下文（当前编辑事件 + 项目结束时间） */
function getTimeRangeCtx() {
  return {
    eventId: eventDetail.value.eventId,
    eventStartTime: eventDetail.value.startTime,
    projectEndRaw: selectedProjectDetail.value?.endTime,
  };
}

/**
 * 校验话题设备标签是否存在
 * @returns true=通过，false=已弹出错误提示需中断
 */
async function validateTopicDeviceTags(topics: any[]): Promise<boolean> {
  if (!topics.length) return true;

  const deviceIdsStr = await getEventSelectedDeviceIds();
  const deviceIds = deviceIdsStr ? deviceIdsStr.split(',').filter(Boolean) : [];
  if (!deviceIds.length) return true;

  for (const topic of topics) {
    const tagIds: string[] = topic.deviceType || [];
    if (!tagIds.length) continue;
    try {
      const res = await checkDispatchLabelDeviceApi({ tagIds, deviceIds });
      if (!res?.data) {
        throw { msg: res.msg };
      }
    } catch {
      alert(
        $t('dispatchCenter.topic.deviceTypeCheckFailed') +
          `\n${$t('dispatchCenter.topic.topicName')}: ${topic.name || ''}`,
      );
      return false;
    }
  }
  return true;
}

/** 内容策略校验（并发模拟 + 话题内容/设备容量），详见 eventFormValidation.ts */
function validateContentStrategy(
  merged: Record<string, any>,
  topics: TopicItem[],
): boolean {
  return validateContentStrategyFn(merged, topics, {
    getDictOptions: (type) => dictStore.getDictOptions(type),
    showContentStrategy: showContentStrategy.value,
    timeRangeCtx: getTimeRangeCtx(),
  });
}

const [DeviceClusterModalComponent, deviceClusterModalApi] = useVbenModal({
  connectedComponent: DeviceClusterModal,
  onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      const data = deviceClusterModalApi.getData<{
        selectedRows?: any[];
        isRemoveEvent?: boolean;
      }>();
      isRemoveEvent.value = data?.isRemoveEvent || false;
      if (data?.selectedRows?.length) {
        const devices = data.selectedRows;
        deviceSelectionRef.value?.setValues({ devices });
        deviceSelectionRef.value?.syncDeviceCount?.(devices);
      }
    }
  },
});

const continueFn = inject<
  (
    data: EventFormData,
    mode: DrawerContext['mode'],
    context: DrawerContext,
  ) => boolean | Promise<boolean>
>('confirmEventDrawer', () => true);

const drawerCtx = ref<DrawerContext>({ mode: 'createEvent' });
const drawerMode = ref<DrawerContext['mode']>('createEvent');

const [DrawerModal, drawerApi] = useVbenDrawer({
  showCancelButton: true,
  showConfirmButton: true,
  destroyOnClose: true,
  class: 'w-[800px]',
  contentClass: 'event-drawer-scroll-wrap',
  closeOnClickModal: false,
  onBeforeClose() {
    eventInfoRef.value?.reset();
    deviceSelectionRef.value?.reset();
    defaultStrategyRef.value?.reset();
    riskControlRef.value?.reset();
    executionTimeRef.value?.reset();
    contentStrategyRef.value?.reset();
    taskScriptRef.value?.reset();
    programCategory.value = '';
    if (isRemoveEvent.value) {
      isRemoveEvent.value = false;
      dispatchStore.fetchTimelineEvents(selectedProjectDetail.value?.projectId);
    }
  },
  onCancel() {
    eventInfoRef.value?.reset();
    deviceSelectionRef.value?.reset();
    defaultStrategyRef.value?.reset();
    riskControlRef.value?.reset();
    executionTimeRef.value?.reset();
    contentStrategyRef.value?.reset();
    taskScriptRef.value?.reset();
    programCategory.value = '';
    drawerApi.close();
  },
  onConfirm: async () => {
    const sections = [
      { ref: eventInfoRef, group: 'eventInfo' },
      { ref: deviceSelectionRef, group: 'eventInfo' },
      { ref: defaultStrategyRef, group: 'eventInfo' },
      { ref: riskControlRef, group: 'eventInfo' },
      { ref: executionTimeRef, group: 'eventInfo' },
      { ref: taskScriptRef, group: 'taskScript' },
    ];
    if (showContentStrategy.value) {
      sections.push({ ref: contentStrategyRef, group: 'contentStrategy' });
    }

    // 1. 校验所有分区
    const results = await Promise.all(
      sections.map((s) => s.ref.value?.validate()),
    );
    const failedDetails = collectSectionFailures(sections, results);

    if (failedDetails.length > 0) {
      alert(buildValidationFailureMessage(failedDetails));
      return;
    }

    // 2. 收集所有表单值
    const allValues = await Promise.all(
      sections.map((s) => s.ref.value?.getValues()),
    );
    const merged = Object.assign({}, ...allValues);
    if (!showContentStrategy.value) {
      merged.topics = [];
    }

    // 3. 解析起止时间
    const { startTime, endTime } = resolveTimeRange(merged, getTimeRangeCtx());
    merged.startTime = startTime;
    merged.endTime = endTime;

    // 4. 校验话题设备标签
    const topics: TopicItem[] = merged.topics || [];
    if (!(await validateTopicDeviceTags(topics))) return;

    // 5. 内容策略校验
    if (!validateContentStrategy(merged, topics)) return;

    // 6. 提交
    const ok = await continueFn(
      merged as EventFormData,
      drawerMode.value,
      drawerCtx.value,
    );
    if (ok) drawerApi.close();
  },
  async onOpenChange(isOpen: boolean) {
    if (isOpen) {
      activeTab.value = 'eventInfo';

      // 重置抽屉滚动位置到顶部
      nextTick(() => {
        const body = document.querySelector('.event-drawer-scroll-wrap');
        if (body) body.scrollTop = 0;
      });

      // 先重置所有子组件（await 确保完成后才进行后续 setValues）
      await Promise.all([
        eventInfoRef.value?.reset(),
        deviceSelectionRef.value?.reset(),
        defaultStrategyRef.value?.reset(),
        riskControlRef.value?.reset(),
        executionTimeRef.value?.reset(),
        contentStrategyRef.value?.reset(),
        taskScriptRef.value?.reset(),
      ]);

      // ⚠️ 重置时清零 programCategory，防止残留状态污染新表单
      programCategory.value = '';

      // ⚠️ 事件必然属于当前选中项目，appId 字段始终禁用，
      // 由项目详情（selectedProjectDetail.appId）自动填充
      taskScriptRef.value?.setAppIdDisabled(true);
      await nextTick();
      const projectAppId = selectedProjectDetail.value?.appId;
      if (projectAppId != null) {
        taskScriptRef.value?.setValues({ appId: projectAppId });
      }
      const data = drawerApi.getData<DrawerData>();
      if (!data) return;

      eventDetail.value = data.initialData || {};
      drawerApi.setState({ title: data.title });
      drawerMode.value = data.dialogMode;
      drawerCtx.value = data.dialogContext;
      if (data.initialName)
        eventInfoRef.value?.setValues({ eventName: data.initialName });
      if (data.initialStartTime && data.isFromContextMenu) {
        executionTimeRef.value?.setValues({
          executeCycle: 'CUSTOM_TIME',
          executeTimeRange: [data.initialStartTime, data.initialEndTime],
        });
      }

      programCategory.value = data.taskCategory || '';
      // 新建模式：策略默认值取「项目默认策略」，缺省回退 event-form-defaults 常量
      if (!data.initialData) {
        const strategyDefaults = resolveNewEventDefaults(
          dispatchStore.projectStrategy,
        );
        defaultStrategyRef.value?.setValues(strategyDefaults);
        riskControlRef.value?.setValues(strategyDefaults);
      }
      // 编辑模式：回填完整业务数据
      // VbenForm.setValues 会自动忽略 schema 中不存在的 key，
      // 因此直接传入整个 initialData 对象，未定义字段不会覆盖默认值
      if (data.initialData) {
        const d = data.initialData;
        // 设备选择（schema: totalDevices, deviceRange, devices）
        deviceSelectionRef.value?.setValues(d);
        // 默认策略（schema: entryRhythm, exitRhythm, operationFrequency, customOperationFrequency；eventMode/entryMode/simulationBehavior 已注释）
        defaultStrategyRef.value?.setValues({
          ...d,
          // customOperationFrequency 为 "min-max" 字符串，或兼容旧 customIntervalMin/Max 格式
          customOperationFrequency:
            d.customOperationFrequency ??
            (d.customIntervalMin != null || d.customIntervalMax != null
              ? `${d.customIntervalMin ?? ''}-${d.customIntervalMax ?? ''}`
              : undefined),
        });
        // 风控策略（schema: actionFailureRate, blockStrategy, deviceExclusion）
        riskControlRef.value?.setValues(d);
        // 内容策略（schema: interactionMode, interactionIntimacy；topics 由 setValues 内 d.topics 单独处理）
        contentStrategyRef.value?.setValues(d);
        // 执行时间（schema: executeCycle, executeTimeRange）
        let executeTimeRange = [d.startTime, d.endTime];
        executionTimeRef.value?.setValues({
          ...d,
          executeTimeRange,
        });
        // 任务脚本（taskData 不含 appId/programId，需从顶层补充；appId 已由项目自动填充，不再覆盖）
        const tsData = {
          ...(d.taskData ?? {}),
          ...(d.programId != null ? { programId: d.programId } : {}),
        };
        taskScriptRef.value?.setValues({ taskData: tsData });
        // formApi.setValues 不触发 onChange → 手动加载动态列并等待完成
        if (tsData.programId != null) {
          await taskScriptRef.value?.loadProgramColumns?.(tsData.programId);
        }
        // loadProgramColumns → onProgramIdChange 内部 emit 可能覆盖 programCategory
        // （ApiSelect 选项未加载完成时 getOptions() 返回 []，emit '' 破坏显式设置的值）
        programCategory.value = data.taskCategory || '';
      }
    }
  },
});

async function handleOpenDeviceFilter(selectedRows: CustomFilterDevice[]) {
  const values = await deviceSelectionRef.value?.getValues();
  // 已选设备 ID 列表，用于限制后端只返回这些设备
  deviceClusterModalApi
    .setData({
      selectedRows,
      projectId: selectedProjectDetail.value?.projectId,
      eventProjectId: selectedProjectDetail.value?.projectId,
    })
    .open();
}
</script>

<template>
  <DrawerModal>
    <div class="event-form-drawer">
      <el-tabs ref="tabsRef" v-model="activeTab" type="border-card">
        <el-tab-pane
          :label="$t('dispatchCenter.eventForm.eventInfo')"
          name="eventInfo"
        >
          <EventInfoSection ref="eventInfoRef" />
          <DeviceSelectionSection
            ref="deviceSelectionRef"
            @open-device-filter="handleOpenDeviceFilter"
          />
          <ExecutionTimeSection
            ref="executionTimeRef"
            :event-status="eventStatus"
          />
          <DefaultStrategySection ref="defaultStrategyRef" />
          <RiskControlSection ref="riskControlRef" />
        </el-tab-pane>

        <el-tab-pane
          :label="$t('dispatchCenter.eventForm.taskScript')"
          name="taskScript"
        >
          <TaskForm
            ref="taskScriptRef"
            :biz-types="projectBizTypes"
            @update:program-category="(v) => (programCategory = v)"
          />
        </el-tab-pane>
        <el-tab-pane
          v-if="showContentStrategy"
          :label="$t('dispatchCenter.eventForm.contentStrategy')"
          name="contentStrategy"
        >
          <ContentStrategySection
            ref="contentStrategyRef"
            :project-status="selectedProjectDetail?.projectStatus"
            :event-id="eventDetail.eventId"
          />
        </el-tab-pane>
      </el-tabs>
    </div>
    <DeviceClusterModalComponent
      :showProjectFilter="true"
      :showEventDeviceFilter="true"
    />
  </DrawerModal>
</template>

<style lang="scss" scoped>
.event-form-drawer {
  // padding: 0;
}
</style>
