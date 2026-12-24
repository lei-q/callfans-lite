<script lang="ts" setup>
import type { EnableTaskVO } from '#/api/core/platform-asset';

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';

import {
  CircleCheckFilled,
  CircleCloseFilled,
  Loading,
  WarningFilled,
} from '#/components/AppIcon/element-plus';

import {
  formatEnableDuration,
  getEnableRollbackLabel,
  getEnableStageLabel,
  getEnableStepLabel,
  getEnableStepTagType,
  isEnableTaskTerminal,
  parseEnableTaskTime,
} from '../composables/enableTaskFormat';
import { useEnableTaskCenter } from '../composables/useEnableTaskCenter';

const center = useEnableTaskCenter();
const router = useRouter();

/** 已耗时刷新时钟：仅对进行中的任务每秒推进 */
const now = ref(Date.now());
let tickTimer = 0;

const visible = computed({
  get: () => center.state.dialogVisible,
  set: (value: boolean) => {
    if (!value) center.requestClose();
  },
});

const confirmStats = computed(() => {
  const accountIds = new Set<string>();
  const proxyIds = new Set<string>();
  for (const device of center.state.confirmDevices) {
    for (const accountId of device.accountIds ?? []) accountIds.add(accountId);
    if (device.proxyId) proxyIds.add(device.proxyId);
  }
  return {
    accountCount: accountIds.size,
    deviceCount: center.state.confirmDevices.length,
    proxyCount: proxyIds.size,
  };
});

const taskId = computed(() => center.state.dialogTaskId ?? '');
const detail = computed<EnableTaskVO | undefined>(
  () => center.activeTaskDetail.value,
);
const summary = computed(() => center.activeTaskSummary.value);
const liveTask = computed(() => detail.value ?? summary.value);
const taskStatus = computed(() => liveTask.value?.status);
const terminal = computed(() => isEnableTaskTerminal(taskStatus.value));
const showTaskContent = computed(() => Boolean(detail.value || terminal.value));

const displayPercent = computed(() => {
  const task = liveTask.value;
  return task ? center.displayPercent(task) : 0;
});

const progressClass = computed(() => {
  switch (taskStatus.value) {
    case 'FAILED': {
      return 'is-failed';
    }
    case 'PENDING': {
      return 'is-pending';
    }
    case 'RUNNING': {
      return 'is-running';
    }
    case 'SUCCESS': {
      return 'is-success';
    }
    case 'UNKNOWN': {
      return 'is-unknown';
    }
    default: {
      return 'is-pending';
    }
  }
});

const currentStage = computed(
  () =>
    detail.value?.current?.stage ?? detail.value?.stage ?? summary.value?.stage,
);
const currentTarget = computed(
  () => detail.value?.current?.deviceIp || detail.value?.current?.proxyId || '',
);

const statusLine = computed(() => {
  const task = liveTask.value;
  if (!task) return '';
  const processed = task.processedCount ?? 0;
  const total = task.totalCount ?? 0;
  const stageText = getEnableStageLabel(currentStage.value);
  switch (task.status) {
    case 'FAILED': {
      const failStageText = getEnableStageLabel(task.failStage);
      return failStageText
        ? `在「${failStageText}」阶段失败`
        : '正式启用失败';
    }
    case 'PENDING': {
      return '任务排队中，等待执行';
    }
    case 'RUNNING': {
      return currentTarget.value
        ? `正在处理 ${processed}/${total}，${stageText || '执行中'}：${currentTarget.value}`
        : `正在处理 ${processed}/${total}，${stageText || '执行中'}`;
    }
    case 'SUCCESS': {
      return `全部 ${total} 台设备已正式启用`;
    }
    case 'UNKNOWN': {
      return '任务执行中断，结果未知';
    }
    default: {
      return '';
    }
  }
});

const elapsedText = computed(() => {
  const task = liveTask.value;
  if (!task) return '00:00';
  if (isEnableTaskTerminal(task.status) && typeof task.costMs === 'number') {
    return formatEnableDuration(task.costMs);
  }
  const baseTime = parseEnableTaskTime(
    detail.value?.startTime ?? detail.value?.createTime ?? task.createTime,
  );
  if (!baseTime) return '00:00';
  return formatEnableDuration(now.value - baseTime);
});

const failedDeviceText = computed(() => {
  const items = detail.value?.items ?? [];
  return items
    .filter((item) => item.status === 'FAILED')
    .map((item) => item.deviceIp || item.deviceId)
    .filter(Boolean)
    .join(', ');
});

const dialogTitle = computed(() => {
  if (center.state.dialogMode === 'confirm') {
    return '确认正式启用';
  }
  switch (taskStatus.value) {
    case 'FAILED': {
      return '正式启用失败';
    }
    case 'SUCCESS': {
      return '正式启用成功';
    }
    case 'UNKNOWN': {
      return '正式启用结果未知';
    }
    default: {
      return '正式启用进度';
    }
  }
});

function goDeviceList() {
  center.acknowledge(taskId.value);
  void router.push({ path: '/platform', query: { m: 3025 } });
}

watch(
  () => [
    center.state.dialogVisible,
    center.state.dialogMode,
    center.state.dialogTaskId,
  ],
  () => {
    now.value = Date.now();
  },
);

onMounted(() => {
  tickTimer = window.setInterval(() => {
    if (
      center.state.dialogVisible &&
      center.state.dialogMode === 'task' &&
      !terminal.value
    ) {
      now.value = Date.now();
    }
  }, 1000);
});

onBeforeUnmount(() => {
  clearInterval(tickTimer);
});
</script>

<template>
  <el-dialog
    v-model="visible"
    :close-on-click-modal="false"
    :close-on-press-escape="false"
    :show-close="!center.state.submitting"
    :title="dialogTitle"
    class="enable-task-dialog"
    destroy-on-close
    width="660px"
  >
    <!-- 确认视图 -->
    <div v-if="center.state.dialogMode === 'confirm'" class="confirm-view">
      <p class="confirm-summary">
        将正式启用 {{ confirmStats.deviceCount }} 台设备、{{ confirmStats.accountCount }} 个账号、{{ confirmStats.proxyCount }} 个代理
      </p>
      <p class="confirm-hint">
        任务会在后台执行并逐个绑定设备、启用代理，进度可在右上角「启用任务」查看；中途失败会自动回滚本次改动。
      </p>
      <el-alert
        v-if="center.state.submitError"
        :closable="false"
        :title="center.state.submitError"
        class="confirm-error"
        show-icon
        type="error"
      />
      <div class="dialog-footer">
        <el-button
          :disabled="center.state.submitting"
          @click="center.cancelConfirm()"
        >
          取消
        </el-button>
        <el-button
          :loading="center.state.submitting"
          type="success"
          @click="center.submitConfirm()"
        >
          确认启用
        </el-button>
      </div>
    </div>

    <!-- 进度 / 结果视图 -->
    <div v-else class="task-view">
      <div v-if="!showTaskContent" class="detail-loading">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>正在获取任务详情...</span>
      </div>

      <template v-else>
        <div class="progress-header">
          <span class="progress-status">{{ statusLine }}</span>
          <span class="progress-percent">{{ displayPercent }}%</span>
        </div>
        <div class="enable-progress">
          <div
            :class="progressClass"
            :style="{ width: `${displayPercent}%` }"
            class="enable-progress__fill"
          ></div>
        </div>
        <div class="meta-row">
          <span>耗时：{{ elapsedText }}</span>
          <span class="meta-stage">{{ getEnableStageLabel(currentStage) }}</span>
        </div>

        <div v-if="center.state.refreshFailed[taskId]" class="refresh-failed">
          <span class="refresh-failed__text">进度刷新失败，正在自动重试</span>
          <el-button link type="primary" @click="center.retryTask(taskId)">
            重试
          </el-button>
        </div>

        <!-- 逐设备 / 代理明细 -->
        <el-collapse
          v-if="detail && (detail.items.length > 0 || detail.proxies.length > 0)"
          class="detail-collapse"
        >
          <el-collapse-item
            v-if="detail.items.length > 0"
            :title="`设备明细（${detail.items.length}）`"
            name="devices"
          >
            <div
              v-for="item in detail.items"
              :key="item.deviceId"
              class="step-row"
            >
              <div class="step-row__main">
                <span class="step-row__device">
                  {{ item.deviceIp || item.deviceId }}
                </span>
                <el-tag
                  :type="getEnableStepTagType(item.status)"
                  effect="light"
                  size="small"
                >
                  {{ getEnableStepLabel(item.status) }}
                </el-tag>
              </div>
              <div class="step-row__meta">
                <span>账号：{{ getEnableStepLabel(item.accountStatus) }}</span>
                <span>代理：{{ getEnableStepLabel(item.proxyBindStatus) }}</span>
              </div>
              <div v-if="item.failReason" class="step-row__fail">
                {{ item.failReason }}
              </div>
            </div>
          </el-collapse-item>
          <el-collapse-item
            v-if="detail.proxies.length > 0"
            :title="`代理启用明细（${detail.proxies.length}）`"
            name="proxies"
          >
            <div
              v-for="proxy in detail.proxies"
              :key="proxy.proxyId"
              class="step-row"
            >
              <div class="step-row__main">
                <span class="step-row__device">{{ proxy.proxyId }}</span>
                <el-tag
                  :type="getEnableStepTagType(proxy.status)"
                  effect="light"
                  size="small"
                >
                  {{ getEnableStepLabel(proxy.status) }}
                </el-tag>
              </div>
              <div v-if="proxy.failReason" class="step-row__fail">
                {{ proxy.failReason }}
              </div>
            </div>
          </el-collapse-item>
        </el-collapse>

        <!-- 成功结果 -->
        <div v-if="taskStatus === 'SUCCESS'" class="result result--success">
          <div class="result-title">
            <el-icon><CircleCheckFilled /></el-icon>
            <span>正式启用成功</span>
          </div>
          <p class="result-text">
            共启用 {{ detail?.totalCount ?? summary?.totalCount ?? 0 }} 台设备、{{ detail?.proxies?.length ?? 0 }} 个代理，耗时 {{ elapsedText }}。
          </p>
        </div>

        <!-- 失败结果 -->
        <div v-else-if="taskStatus === 'FAILED'" class="result result--failed">
          <div class="result-title">
            <el-icon><CircleCloseFilled /></el-icon>
            <span>正式启用失败</span>
          </div>
          <p v-if="detail?.failStage || summary?.failStage" class="result-text">
            失败阶段：{{ getEnableStageLabel(detail?.failStage ?? summary?.failStage) }}
          </p>
          <p
            v-if="detail?.failReason || summary?.failReason"
            class="result-text result-reason"
          >
            {{ detail?.failReason ?? summary?.failReason }}
          </p>
          <p v-if="failedDeviceText" class="result-text">
            失败设备：{{ failedDeviceText }}
          </p>
          <p class="result-text">
            回滚状态：{{ getEnableRollbackLabel(detail?.rollbackStatus ?? summary?.rollbackStatus) }}
          </p>
          <div
            v-if="detail?.rollbackFailures?.length"
            class="rollback-failures"
          >
            <div class="rollback-failures__title">回滚未成功的项</div>
            <div
              v-for="(failure, index) in detail.rollbackFailures"
              :key="index"
              class="rollback-failures__item"
            >
              {{ failure.type }} · {{ failure.target }} · {{ failure.reason }}
            </div>
          </div>
        </div>

        <!-- 结果未知 -->
        <div
          v-else-if="taskStatus === 'UNKNOWN'"
          class="result result--unknown"
        >
          <div class="result-title">
            <el-icon><WarningFilled /></el-icon>
            <span>正式启用结果未知</span>
          </div>
          <p
            v-if="detail?.failReason || summary?.failReason"
            class="result-text result-reason"
          >
            {{ detail?.failReason ?? summary?.failReason }}
          </p>
          <el-alert
            :closable="false"
            title="任务中断时部分绑定或代理可能已经生效，请到设备列表确认实际状态后再决定是否重试。"
            show-icon
            type="warning"
          />
        </div>

        <!-- 操作按钮 -->
        <div class="dialog-footer">
          <template v-if="!terminal">
            <el-button @click="center.backgroundRun()">
              转入后台
            </el-button>
          </template>
          <template v-else-if="taskStatus === 'SUCCESS'">
            <el-button type="success" @click="center.acknowledge(taskId)">
              完成
            </el-button>
          </template>
          <template v-else-if="taskStatus === 'FAILED'">
            <el-button @click="center.acknowledge(taskId)">
              关闭
            </el-button>
          </template>
          <template v-else>
            <el-button @click="center.acknowledge(taskId)">
              知道了
            </el-button>
            <el-button type="warning" @click="goDeviceList">
              去设备列表
            </el-button>
          </template>
        </div>
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.enable-task-dialog {
  max-width: 92vw;
}

.dialog-footer {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 20px;
}

.confirm-view {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.confirm-summary {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.confirm-hint {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.detail-loading {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: center;
  padding: 32px 0;
  color: var(--el-text-color-secondary);
}

.progress-header {
  display: flex;
  gap: 12px;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 10px;
}

.progress-status {
  font-size: 14px;
  color: var(--el-text-color-primary);
}

.progress-percent {
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.enable-progress {
  height: 10px;
  overflow: hidden;
  background: var(--el-fill-color-light);
  border-radius: 999px;
}

.enable-progress__fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.3s ease;
}

.enable-progress__fill.is-pending {
  background: var(--el-color-info-light-3);
  animation: enable-progress-breathe 1.6s ease-in-out infinite;
}

.enable-progress__fill.is-running {
  background: var(--el-color-primary);
}

.enable-progress__fill.is-success {
  background: var(--el-color-success);
}

.enable-progress__fill.is-failed {
  background: var(--el-color-danger);
}

.enable-progress__fill.is-unknown {
  background: var(--el-color-warning);
}

@keyframes enable-progress-breathe {
  0%,
  100% {
    opacity: 0.55;
  }

  50% {
    opacity: 1;
  }
}

.meta-row {
  display: flex;
  justify-content: space-between;
  margin-top: 8px;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.refresh-failed {
  display: flex;
  gap: 8px;
  align-items: center;
  padding: 8px 10px;
  margin-top: 12px;
  font-size: 13px;
  background: var(--el-color-warning-light-9);
  border-radius: 6px;
}

.refresh-failed__text {
  color: var(--el-color-warning-dark-2);
}

.detail-collapse {
  margin-top: 16px;
}

.step-row {
  padding: 6px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.step-row:last-child {
  border-bottom: none;
}

.step-row__main {
  display: flex;
  gap: 8px;
  align-items: center;
}

.step-row__device {
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-primary);
}

.step-row__meta {
  display: flex;
  gap: 16px;
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.step-row__fail {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-color-danger);
}

.result {
  padding: 12px 14px;
  margin-top: 16px;
  border-radius: 8px;
}

.result--success {
  background: var(--el-color-success-light-9);
}

.result--failed {
  background: var(--el-color-danger-light-9);
}

.result--unknown {
  background: var(--el-color-warning-light-9);
}

.result-title {
  display: flex;
  gap: 6px;
  align-items: center;
  margin-bottom: 8px;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.result-text {
  margin: 4px 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.result-reason {
  word-break: break-word;
}

.rollback-failures {
  padding: 8px 10px;
  margin-top: 8px;
  font-size: 12px;
  background: var(--el-bg-color);
  border-radius: 6px;
}

.rollback-failures__title {
  margin-bottom: 4px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.rollback-failures__item {
  color: var(--el-color-danger);
  word-break: break-word;
}
</style>
