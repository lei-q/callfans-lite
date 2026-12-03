<script setup lang="ts">
/**
 * CoreDataDashboard — 核心数据看板
 *
 * 使用 el-splitter 分栏布局：
 * - 左侧：设备总数概览卡片 + 仪表盘卡片列表 + 水位图表
 * - 右侧：调度指令面板
 *
 * 数据来自 Pinia store (`useDispatchTaskStore`)，通过 storeToRefs 保持响应式。
 *
 * @module DispatchCenter/core-data-dashboard
 */
import { computed, h, onUnmounted, ref, watch } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ElInputNumber, ElMessage, ElMessageBox } from 'element-plus';
import { storeToRefs } from 'pinia';

import { getDispatchDetailApi, liveOverContinueApi } from '#/api';
import { useDispatchTaskStore } from '#/store';
import { formatDuration } from '#/views/DispatchCenter/utils';

import CETaskFormModal from '../components/task-form-modal/index.vue';
import CardList from './card-list/index.vue';
import Command from './command/index.vue';
import ProjectExportDropdown from './project-export-dropdown/index.vue';
import ProjectInfo from './project-info/index.vue';
import WaterLevelChart from './water-level-chart/index.vue';

const dispatchStore = useDispatchTaskStore();
const {
  dashboardCardConfig,
  dashboardCardData,
  waterLevelChartData,
  selectedProject,
  selectedProjectDetail,
  waterLevelOver,
  continueEndTime,
  lastContinueTime,
  liveCountdownMinutes,
  liveCountdownMs,
  devicePoolProjectData,
} = storeToRefs(dispatchStore);

/** 卡片数据：水位 WS 字段 + 前端统计的「异常设备数」（设备池 WS 中 EXCEPTION 状态台数） */
const cardDataWithDerived = computed(() => ({
  ...dashboardCardData.value,
  exception_device_num: (devicePoolProjectData.value ?? []).filter(
    (d: Record<string, any>) =>
      String(d.accountStatus ?? d.deviceStatus ?? d.status ?? '').toUpperCase() ===
      'EXCEPTION',
  ).length,
}));

/** 项目名称（用于看板标题） */
const projectName = computed(() => selectedProjectDetail.value?.projectName);
const projectStatus = computed(
  () => selectedProjectDetail.value?.projectStatus,
);
const projectStatusName = computed(
  () => selectedProjectDetail.value?.projectStatusName,
);

/** 项目开始时间（毫秒时间戳） */
const projectStartTime = computed(() => {
  const t = selectedProjectDetail.value?.projectStartTime;
  if (!t) return null;
  const ts = typeof t === 'string' ? new Date(t).getTime() : t;
  return isNaN(ts) ? null : ts;
});

/** 项目结束时间（毫秒时间戳） */
const projectEndTime = computed(() => {
  const t = selectedProjectDetail.value?.endTime;
  if (!t) return null;
  const ts = typeof t === 'string' ? new Date(t).getTime() : t;
  return isNaN(ts) ? null : ts;
});

/** 项目业务类型（来自 selectedProjectDetail.business） */
const business = computed(() => selectedProjectDetail.value?.business ?? null);

/** 是否直播间运营业务：水位图/仪表盘卡片仍展示（数据为 0），但「直播间已结束」提醒仅直播间业务生效 */
const isLiveRoomOperation = computed(
  () => business.value === 'LIVE_ROOM_OPERATION',
);

/** 项目水位值（来自 selectedProjectDetail.waterLevel） */
const waterLevel = computed(() => {
  const val = selectedProjectDetail.value?.waterLevel;
  if (val == null) return null;
  return Number(val);
});

/** 水位阶梯点位列表（目标水位曲线数据源） */
const waterLevelSteps = computed(
  () => selectedProjectDetail.value?.waterLevelSteps ?? [],
);

/** 实时剩余时间（毫秒，<=0 表示已结束，null 表示无数据） */
const remainingMs = ref<null | number>(null);
/** 实时已执行时间 */
const executedTime = ref('--');

/** 前端定时器：实时更新剩余时间与已执行时间 */
let timerId: null | ReturnType<typeof setInterval> = null;

/**
 * 计算剩余时间（毫秒）
 *
 * isOver 逻辑是原倒计时逻辑之上的扩展，仅优先级更高，原逻辑仍然有效：
 * 1. isOver 已触发（continueEndTime 非空）→ 走续播倒计时（continueEndTime - now）
 * 2. isOver 未触发 → 走原逻辑：项目结束时间 - now
 * 3. 两者都无 → null
 */
function computeRemainingMs(now: number): null | number {
  if (continueEndTime.value != null) {
    return continueEndTime.value - now;
  }
  const et = projectEndTime.value;
  return et == null ? null : et - now;
}

function startTimer() {
  stopTimer();
  timerId = setInterval(() => {
    const now = Date.now();
    const st = projectStartTime.value;

    if (st == null) {
      remainingMs.value = null;
      executedTime.value = '--';
      return;
    }

    // 已执行时间 = 当前时间 - 项目开始时间
    const executed = now - st;
    executedTime.value =
      executed > 0
        ? formatDuration(executed)
        : $t('dispatchCenter.dashboard.zeroMinutes');

    // 剩余时间（isOver 倒计时优先，否则按项目结束时间原逻辑）
    const prevRemaining = remainingMs.value;
    const nextRemaining = computeRemainingMs(now);
    remainingMs.value = nextRemaining;

    // 倒计时结束（从 >0 变为 <=0，含 isOver 倒计时与原 endTime 倒计时）→ 重新拉取项目详情
    if (
      prevRemaining != null &&
      prevRemaining > 0 &&
      nextRemaining != null &&
      nextRemaining <= 0
    ) {
      dispatchStore.refreshProjectDetail();
    }
  }, 1000);
}

function stopTimer() {
  if (timerId) {
    clearInterval(timerId);
    timerId = null;
  }
}

watch(
  projectStartTime,
  (st) => {
    if (st == null) {
      stopTimer();
      remainingMs.value = null;
      executedTime.value = '--';
    } else {
      startTimer();
      // 立即更新一次，避免初始化时的空白
      const now = Date.now();
      const executed = now - st;
      executedTime.value =
        executed > 0
          ? formatDuration(executed)
          : $t('dispatchCenter.dashboard.zeroMinutes');
      remainingMs.value = computeRemainingMs(now);
    }
  },
  { immediate: true },
);

onUnmounted(() => stopTimer());

// ======================== 直播间结束提醒 ========================

// task-form-modal — 用于「修改直播间信息」（参考 time-line 的 handleProjectStart）
const [TaskFormModal, taskFormModalApi] = useVbenModal({
  connectedComponent: CETaskFormModal,
});

/** 是否已为当前「已结束」状态弹过窗（避免 WS 重复推送导致重复弹窗） */
let overNotified = false;

/** 弹窗是否正在显示（防重入：直播间状态可能自动 true→false→true，避免弹窗叠加） */
let isDialogOpen = false;

/** 是否处于继续冷却期（最后一次继续时间 + 续播窗口时长内，时长取自详情 liveRoomOverCountdownMinutes，默认 15 分钟） */
function isInContinueCooldown(): boolean {
  const last = lastContinueTime.value;
  return last != null && Date.now() <= last + liveCountdownMs.value;
}

/**
 * 「直播间已结束」弹窗内续播时长的绑定值（分钟）
 *
 * 每次弹窗打开前重置为详情 liveRoomOverCountdownMinutes（默认 15），用户可调整后传给「直播继续」接口。
 */
const continueMinutes = ref<number>(liveCountdownMinutes.value);

/** 最大可填写的续播时长（分钟）：24 小时 */
const MAX_CONTINUE_MINUTES = 24 * 60;

/** 打开「修改直播间信息」弹窗 */
function openModifyLiveRoomModal() {
  taskFormModalApi
    .setData({
      title: $t('dispatchCenter.taskForm.titleEdit'),
      values: {
        ...selectedProjectDetail.value,
        timeRange: [
          selectedProjectDetail.value?.startTime,
          selectedProjectDetail.value?.endTime,
        ],
      },
    })
    .open();
}

/** 修改直播间信息成功后刷新项目详情与列表 */
function handleTaskFormSuccess() {
  if (selectedProject.value) {
    getDispatchDetailApi({ projectId: selectedProject.value })
      .then((res) => {
        dispatchStore.selectedProjectDetail = res.data ?? null;
      })
      .catch(() => {});
  }
  dispatchStore.fetchTaskList();
}

/**
 * 直播间结束弹窗：isOver=true 且续播倒计时还未结束、且不在继续冷却期内时提醒用户。
 * 文案中「预计 xx 分钟后自动结束项目」的 xx 位置内嵌续播时长输入框
 * （默认值取自详情 liveRoomOverCountdownMinutes，后端暂未返回时为 15 分钟），
 * 点击「继续直播」把该时长传给后端继续直播接口；
 * 点击「修改直播间信息」打开项目编辑弹窗。
 */
async function handleWaterLevelOver() {
  // 已有弹窗在显示时不重复弹，避免直播间状态自动 true→false→true 导致弹窗叠加
  if (isDialogOpen) return;
  const projectId = selectedProject.value;
  if (!projectId) return;
  isDialogOpen = true;
  // 每次打开都同步为最新详情的 liveRoomOverCountdownMinutes，避免沿用上一次弹窗的手改值
  continueMinutes.value = liveCountdownMinutes.value;
  try {
    await ElMessageBox.confirm(
      // message 传渲染函数而非静态 VNode：输入框的值变化时可响应式重渲染
      // 共三行：第一行是直播间已结束前缀文案，第二行是「预计 + 续播时长输入框 + 后缀文案」，第三行是询问是否继续直播
      () =>
        h('div', null, [
          h(
            'p',
            { style: { margin: '0' } },
            $t('dispatchCenter.dashboard.liveEndedContentPrefix', {
              name: projectName.value,
            }),
          ),
          // 第二行：预计 + 续播时长输入框 + 后缀文案
          h('div', { style: { marginTop: '8px' } }, [
            h(
              'span',
              { style: { marginRight: '4px' } },
              $t('dispatchCenter.dashboard.liveEndedCountdownPrefix'),
            ),
            h(ElInputNumber, {
              modelValue: continueMinutes.value,
              min: 1,
              max: MAX_CONTINUE_MINUTES,
              step: 1,
              stepStrictly: true,
              size: 'small',
              controlsPosition: 'right',
              style: {
                width: '110px',
                marginRight: '4px',
                verticalAlign: 'middle',
              },
              'onUpdate:modelValue': (val: null | number | undefined) => {
                continueMinutes.value = val || 1;
              },
            }),
            $t('dispatchCenter.dashboard.liveEndedContentSuffix'),
          ]),
          // 第三行：是否继续直播
          h(
            'p',
            { style: { margin: '8px 0 0' } },
            $t('dispatchCenter.dashboard.liveEndedContentQuestion'),
          ),
        ]),
      $t('dispatchCenter.dashboard.liveEndedTitle'),
      {
        confirmButtonText: $t('dispatchCenter.dashboard.continueLive'),
        cancelButtonText: $t('dispatchCenter.dashboard.modifyLiveRoomInfo'),
        type: 'warning',
        closeOnClickModal: false,
        distinguishCancelAndClose: true,
      },
    );

    await liveOverContinueApi({
      projectId,
      liveRoomOverCountdownMinutes: continueMinutes.value,
    });
    // 续播成功后刷新详情：后端如已回写 liveRoomOverCountdownMinutes，续播倒计时与弹窗默认值即同步为最新值
    await dispatchStore.refreshProjectDetail();
    ElMessage.success($t('common.operationSuccess', '操作成功'));
  } catch (error) {
    // 用户点击「修改直播间信息」→ 打开项目编辑弹窗（关闭 X 或接口异常则不做处理）
    if (error === 'cancel') {
      openModifyLiveRoomModal();
    }
  } finally {
    isDialogOpen = false;
  }
}

watch(waterLevelOver, (isOver) => {
  if (!isOver) {
    overNotified = false;
    return;
  }
  // 非直播间运营业务无「直播间已结束」概念，不弹提醒
  if (!isLiveRoomOperation.value) return;
  // isOver=true 且项目未结束（非 FINISHED）且续播倒计时未结束、且不在继续冷却期内时才弹窗
  if (
    !overNotified &&
    projectStatus.value !== 'FINISHED' &&
    continueEndTime.value != null &&
    continueEndTime.value > Date.now() &&
    !isInContinueCooldown()
  ) {
    overNotified = true;
    handleWaterLevelOver();
  }
});
</script>

<template>
  <div class="core-data_dashboard h-full overflow-hidden">
    <el-splitter lazy>
      <el-splitter-panel collapsible :resizable="false">
        <div
          class="flex min-h-full flex-1 flex-col gap-2.5 overflow-hidden pb-2.5 pl-2.5 pr-2.5"
        >
          <el-card shadow="never" class="card-wrap shrink-0">
            <div class="flex items-center justify-between">
              <ProjectInfo
                :project-name="projectName"
                :project-id="selectedProject"
                :project-status="projectStatus"
                :project-status-name="projectStatusName"
                :project-start-time="projectStartTime"
                :remaining-ms="remainingMs"
                :executed-time="executedTime"
              />
              <ProjectExportDropdown
                v-if="projectStatus && projectStatus != 'CONFIGURING'"
              />
            </div>
          </el-card>

          <CardList
            class="shrink-0"
            :card-config="dashboardCardConfig"
            :card-data="cardDataWithDerived"
            :water-level="waterLevel"
            :water-level-steps="waterLevelSteps"
            :business="business"
          />

          <WaterLevelChart
            :key="selectedProject ?? undefined"
            class="flex-1 shrink-0"
            :chart-data="waterLevelChartData"
            :water-level="waterLevel"
            :water-level-steps="waterLevelSteps"
          />
        </div>
      </el-splitter-panel>
      <el-splitter-panel collapsible :resizable="false" size="360px">
        <div class="h-full pb-2.5 pl-2.5 pr-2.5">
          <Command class="h-full w-full" />
        </div>
      </el-splitter-panel>
    </el-splitter>
  </div>
  <TaskFormModal @success-after="handleTaskFormSuccess" />
</template>

<style lang="scss" scoped></style>
