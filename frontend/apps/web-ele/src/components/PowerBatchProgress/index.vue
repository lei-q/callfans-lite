<script setup lang="ts">
import type { AiboxPowerBatchDevice, AiboxPowerBatchView } from '#/api';
import type { PowerBatchDeviceMeta } from '#/store';

import {
  computed,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { useAiboxPowerBatchStore } from '#/store';
import { isPowerBatchDeviceRetryable } from '#/utils/power-batch';

type OrderedDevice = AiboxPowerBatchDevice & { meta: PowerBatchDeviceMeta };
type TagType = 'danger' | 'info' | 'primary' | 'success' | 'warning';

const emit = defineEmits<{
  (e: 'refresh'): void;
  (e: 'snapshot', view: AiboxPowerBatchView): void;
}>();

const store = useAiboxPowerBatchStore();
const now = ref(Date.now());
let clockTimer: null | number = null;

const STATE_KEY_MAP: Record<string, string> = {
  failed: 'powerBatch.state.failed',
  online: 'powerBatch.state.online',
  pending: 'powerBatch.state.pending',
  queued: 'powerBatch.state.queued',
  started: 'powerBatch.state.started',
  starting: 'powerBatch.state.starting',
  unknown: 'powerBatch.state.unknown',
  waitingIp: 'powerBatch.state.waitingIp',
};

const REASON_KEY_MAP: Record<string, string> = {
  boxLockWaitTimeout: 'powerBatch.reason.boxLockWaitTimeout',
  boxRejected: 'powerBatch.reason.boxRejected',
  boxSnapshotUnavailable: 'powerBatch.reason.boxSnapshotUnavailable',
  boxTaskBlocking: 'powerBatch.reason.boxTaskBlocking',
  deviceNotFound: 'powerBatch.reason.deviceNotFound',
  ipTimeout: 'powerBatch.reason.ipTimeout',
  noFreeVmSN: 'powerBatch.reason.noFreeVmSN',
  phoneConfigMissing: 'powerBatch.reason.phoneConfigMissing',
  submitFailed: 'powerBatch.reason.submitFailed',
  waitingIp: 'powerBatch.reason.waitingIp',
};

const devices = computed<OrderedDevice[]>(() => store.orderedDevices);
const onlineCount = computed(() => store.onlineCount);
const summaryText = computed(() =>
  $t('powerBatch.summary', {
    total: store.view?.total ?? store.total,
    success: store.view?.success ?? 0,
    failed: store.view?.failed ?? 0,
    running: (store.view?.running ?? 0) + (store.view?.pending ?? 0),
  }),
);
const statusBanner = computed<null | { text: string; type: TagType }>(() => {
  if (store.phase === 'expired') {
    return { text: $t('powerBatch.expired'), type: 'warning' };
  }
  if (store.phase === 'timeout') {
    return { text: $t('powerBatch.timeout'), type: 'warning' };
  }
  if (store.phase === 'finished') {
    return { text: $t('powerBatch.finished'), type: 'success' };
  }
  return null;
});
const hasWaitingIp = computed(() =>
  devices.value.some(
    (device) => device.state === 'waitingIp' || device.state === 'started',
  ),
);

function startClock() {
  stopClock();
  now.value = Date.now();
  clockTimer = window.setInterval(() => {
    now.value = Date.now();
  }, 1000);
}

function stopClock() {
  if (clockTimer !== null) {
    window.clearInterval(clockTimer);
    clockTimer = null;
  }
}

function stateLabel(device: AiboxPowerBatchDevice) {
  return $t(STATE_KEY_MAP[device.state] ?? 'powerBatch.state.unknown');
}

function stateTagType(device: AiboxPowerBatchDevice): TagType {
  switch (device.state) {
    case 'failed': {
      return 'danger';
    }
    case 'online': {
      return 'success';
    }
    case 'queued': {
      return 'warning';
    }
    case 'starting':
    case 'started':
    case 'waitingIp': {
      return 'primary';
    }
    default: {
      return 'info';
    }
  }
}

function reasonLabel(device: AiboxPowerBatchDevice) {
  const reason = device.reason ?? '';
  if (!reason) return '';
  const key = REASON_KEY_MAP[reason];
  return key ? $t(key) : reason;
}

function deviceTitle(device: OrderedDevice) {
  return device.meta.name || $t('powerBatch.deviceUnknown', { id: device.deviceId });
}

/** queued 超过 20s 才标记可重试（被盒子 task is blocking / 无空闲槽位不会自动重试） */
function isRetryable(device: AiboxPowerBatchDevice) {
  return isPowerBatchDeviceRetryable(device, store.startedAt, now.value);
}

function queuedRetryable(device: AiboxPowerBatchDevice) {
  return device.state === 'queued' && isRetryable(device);
}

const retryableDevices = computed(() =>
  devices.value.filter((device) => isRetryable(device)),
);

function formatTime(timestamp?: null | number) {
  if (!timestamp) return '-';
  const date = new Date(timestamp);
  return date.toLocaleTimeString([], { hour12: false });
}

function handleVisibleChange(visible: boolean) {
  if (!visible) store.close();
}

async function handleRetry(ids: string[]) {
  if (!ids.length || store.retrying) return;
  const result = await store.retryDevices(ids);
  if (result.ok) {
    if (result.code !== undefined && result.code !== 200 && result.msg) {
      ElMessage.warning(result.msg);
    }
    ElMessage.success($t('powerBatch.retryStarted'));
    return;
  }
  if (!result.legacy) return;
  if (result.code === 200) {
    ElMessage.success($t('common.operationSuccess'));
    store.close();
    emit('refresh');
    return;
  }
  if (result.msg) {
    ElMessage.error(result.msg);
  }
}

watch(
  () => store.visible,
  (visible) => {
    if (visible) startClock();
    else stopClock();
  },
  { immediate: true },
);

watch(
  () => store.view,
  (view) => {
    if (view) emit('snapshot', view);
  },
  { immediate: true },
);

watch(
  () => store.finishedTick,
  () => emit('refresh'),
);

onMounted(() => {
  store.restore();
  if (store.visible) startClock();
});

onActivated(() => {
  store.restore();
  if (store.visible) startClock();
});

onDeactivated(() => {
  stopClock();
  store.stopPolling();
});

onBeforeUnmount(() => {
  stopClock();
  store.stopPolling();
});
</script>

<template>
  <el-dialog
    :model-value="store.visible"
    :title="$t('powerBatch.title')"
    width="820px"
    top="8vh"
    append-to-body
    :close-on-click-modal="false"
    class="power-batch-dialog"
    @update:model-value="handleVisibleChange"
  >
    <div class="power-batch">
      <div class="power-batch__summary">
        <span class="summary-main">{{ summaryText }}</span>
        <span v-if="onlineCount > 0" class="summary-online">
          {{ $t('powerBatch.onlineCount', { online: onlineCount }) }}
        </span>
        <span class="summary-batch">
          {{ $t('powerBatch.batchId') }}: {{ store.batchId }}
        </span>
      </div>

      <el-alert
        v-if="statusBanner"
        :title="statusBanner.text"
        :type="statusBanner.type"
        :closable="false"
        show-icon
        class="power-batch__alert"
      />
      <el-alert
        v-if="hasWaitingIp && store.phase !== 'expired'"
        :title="$t('powerBatch.waitingIpHint')"
        type="info"
        :closable="false"
        show-icon
        class="power-batch__alert"
      />

      <div class="power-batch__list">
        <div
          v-for="device in devices"
          :key="device.deviceId"
          class="power-batch__item"
          :class="{ 'is-failed': device.state === 'failed' }"
        >
          <div class="item-head">
            <div class="item-title">
              <span class="device-name">{{ deviceTitle(device) }}</span>
              <span class="device-id">{{ device.deviceId }}</span>
              <span v-if="device.meta.phoneSN" class="device-extra">
                phoneSN: {{ device.meta.phoneSN }}
              </span>
            </div>
            <div class="item-actions">
              <el-tag
                v-if="queuedRetryable(device)"
                size="small"
                type="warning"
                effect="plain"
              >
                {{ $t('powerBatch.queuedRetryable') }}
              </el-tag>
              <el-tag size="small" :type="stateTagType(device)" effect="light">
                {{ stateLabel(device) }}
              </el-tag>
              <el-button
                v-if="isRetryable(device)"
                size="small"
                type="primary"
                plain
                :loading="store.retrying"
                @click="handleRetry([device.deviceId])"
              >
                {{ $t('powerBatch.retry') }}
              </el-button>
            </div>
          </div>

          <div class="item-info">
            <span v-if="device.reason" class="info-reason">
              {{ reasonLabel(device) }}
            </span>
            <span v-if="device.vmSN !== null && device.vmSN !== undefined" class="info-cell">
              {{ $t('powerBatch.vmSN') }}: {{ device.vmSN }}
            </span>
            <span v-if="device.deviceIp" class="info-cell">
              {{ $t('powerBatch.deviceIp') }}: {{ device.deviceIp }}
            </span>
            <span v-if="device.updatedAt" class="info-cell">
              {{ $t('powerBatch.updatedAt') }}: {{ formatTime(device.updatedAt) }}
            </span>
          </div>

          <div v-if="device.boxMsg" class="item-box-msg">
            <div class="box-msg-label">{{ $t('powerBatch.boxMsg') }}</div>
            <pre class="box-msg-text">{{ device.boxMsg }}</pre>
          </div>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="power-batch__footer">
        <el-button
          v-if="retryableDevices.length > 0"
          type="primary"
          :loading="store.retrying"
          @click="handleRetry(retryableDevices.map((device) => device.deviceId))"
        >
          {{ $t('powerBatch.retryAll') }}
        </el-button>
        <el-button @click="emit('refresh')">
          {{ $t('powerBatch.refresh') }}
        </el-button>
        <el-button @click="store.close()">
          {{ $t('powerBatch.close') }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style lang="less" scoped>
.power-batch {
  display: flex;
  flex-direction: column;
  gap: 12px;

  &__summary {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 12px;
    color: var(--el-text-color-primary);
    font-size: 14px;
  }

  .summary-main {
    font-weight: 600;
  }

  .summary-online {
    color: var(--el-color-success);
  }

  .summary-batch {
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }

  &__alert {
    margin: 0;
  }

  &__list {
    display: flex;
    flex-direction: column;
    gap: 10px;
    max-height: 52vh;
    overflow-y: auto;
    padding-right: 4px;
  }

  &__item {
    border: 1px solid var(--el-border-color-lighter);
    border-radius: var(--el-border-radius-base);
    padding: 10px 12px;

    &.is-failed {
      border-color: var(--el-color-danger-light-5);
    }
  }

  .item-head {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 12px;
  }

  .item-title {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    min-width: 0;
  }

  .device-name {
    color: var(--el-text-color-primary);
    font-weight: 600;
  }

  .device-id,
  .device-extra {
    color: var(--el-text-color-secondary);
    font-size: 12px;
    word-break: break-all;
  }

  .item-actions {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 8px;
  }

  .item-info {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    margin-top: 6px;
    color: var(--el-text-color-regular);
    font-size: 12px;
  }

  .info-reason {
    color: var(--el-color-warning-dark-2);
  }

  .info-cell {
    color: var(--el-text-color-secondary);
  }

  .item-box-msg {
    margin-top: 8px;
  }

  .box-msg-label {
    margin-bottom: 4px;
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }

  .box-msg-text {
    margin: 0;
    padding: 6px 8px;
    border-radius: var(--el-border-radius-small);
    background: var(--el-fill-color-light);
    color: var(--el-text-color-regular);
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 12px;
    line-height: 1.5;
    white-space: pre-wrap;
    word-break: break-all;
    max-height: 120px;
    overflow-y: auto;
  }

  &__footer {
    display: flex;
    justify-content: flex-end;
    gap: 8px;
  }
}
</style>
