<script setup lang="ts">
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';
import { useRouter } from 'vue-router';
import type { MatrixViewContext } from '../composables/useMatrixView';
import type {
  MatrixDeviceAccount,
  MatrixDeviceRecentTask,
  MatrixDeviceSelectorChip,
} from '../data';

import { $t } from '@vben/locales';

import { ArrowDown, Bell } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import LiteScreen from '#/components/LiteScreen/index.vue';
import AppIcon from '#/components/AppIcon/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import type { NotifyAlertMessageView } from '#/composables/useNotifyAlert';
import { useRouteEmbeddedScrcpyVisible } from '#/composables/useRouteEmbeddedScrcpyVisible';

import {
  formatProxyLocationIp,
  getDeviceRuntime,
  MATRIX_DISPLAY_MODE,
  toolbarActions,
} from '../data';
import taskFailedIcon from '../svg/task-failed.svg?url';
import PlatformLogo from './PlatformLogo.vue';

const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  selectedDevice,
  deviceDetail,
  deviceSelector,
  selectedDevices,
  activeSelectedDevices,
  projectDeviceSelectionActive,
  showDetailPanel,
  clearSelection,
  isBatchSlotDimmed,
  toggleBatchSlotDim,
  smartSupplementTo,
  requestNextStep,
  runDeviceOp,
  registerDetailScrcpyRefresh,
  scrcpyFloats,
  openScrcpyFloat,
  displayMode,
  getDeviceNotifyMessages,
  getDeviceNotifyUnreadCount,
  markNotifyMessageRead,
  markNotifyDeviceRead,
  clearNotifyDevice,
} = ctx;

const router = useRouter();
const { scrcpyStore, scrcpyVisible, setEmbeddedScrcpyRow } =
  useRouteEmbeddedScrcpyVisible();

/** 近期任务失败态：TASK_STATUS.FAIL（与列表底栏 FATAL 不是同一套枚举） */
function isRecentTaskFailed(item: MatrixDeviceRecentTask): boolean {
  return item.taskStatus === 'FAIL';
}

/** 点击失败警告：带 taskId 跳转任务管理，并以 taskIds 筛出对应任务 */
function jumpFailedTaskToManage(item: MatrixDeviceRecentTask, event: Event) {
  event.stopPropagation();
  if (!item.taskId) {
    ElMessage.warning($t('common.noData'));
    return;
  }

  scrcpyStore.setPendingMatrixTask({
    devices: [],
    taskId: item.taskId,
    taskName: item.programName,
  });
  router.push({ path: '/Task' });
}

/** 点击绑定账号：跳转对应社媒中心，带账号 id 查询并勾选 */
function jumpAccountToSocialCenter(account: MatrixDeviceAccount, event: Event) {
  event.stopPropagation();
  if (!account.accountId || !account.appId) {
    ElMessage.warning($t('common.noData'));
    return;
  }
  scrcpyStore.setPendingMatrixAccount({ accountId: account.accountId });
  router.push({ path: `/account/${account.appId}` });
}

/** 信息提醒：右侧小铃铛（对齐顶部消息通知：已读 / 未读） */
const showNotifyBell = computed(
  () =>
    displayMode.value === MATRIX_DISPLAY_MODE.NOTIFICATION &&
    !!selectedDevice.value,
);

const notifyBellOpen = ref(false);

const notifyMessageList = computed(() => {
  const device = selectedDevice.value;
  if (!device || !showNotifyBell.value) return [];
  return getDeviceNotifyMessages(device);
});

const notifyUnreadCount = computed(() => {
  const device = selectedDevice.value;
  if (!device || !showNotifyBell.value) return 0;
  return getDeviceNotifyUnreadCount(device);
});

function resolveNotifyAppIcon(msg: NotifyAlertMessageView) {
  const name = (msg.appName ?? '').trim();
  if (!name || !selectedDevice.value) return '';
  return (
    (selectedDevice.value.accounts || []).find((a) => a.appName === name)
      ?.appIcon || ''
  );
}

function formatNotifyTime(ts?: number) {
  if (!ts) return '';
  const sec = Math.floor(Math.max(0, Date.now() - ts) / 1000);
  if (sec < 60) return $t('notification.time.justNow');
  const min = Math.floor(sec / 60);
  if (min < 60) return $t('notification.time.minutesAgo', { n: min });
  const hour = Math.floor(min / 60);
  if (hour < 24) return $t('notification.time.hoursAgo', { n: hour });
  return $t('notification.time.daysAgo', { n: Math.floor(hour / 24) });
}

function notifyItemTitle(msg: NotifyAlertMessageView) {
  return (
    `${msg.title ?? ''}`.trim() ||
    `${msg.appName ?? ''}`.trim() ||
    msg.appPackage
  );
}

function notifyItemText(msg: NotifyAlertMessageView) {
  return (
    `${msg.summary ?? ''}`.trim() ||
    `${msg.text ?? ''}`.trim() ||
    notifyItemTitle(msg)
  );
}

function onNotifyItemClick(msg: NotifyAlertMessageView) {
  if (msg.isRead) return;
  markNotifyMessageRead(msg);
}

async function onNotifyMarkAllRead() {
  const device = selectedDevice.value;
  if (!device) return;
  await markNotifyDeviceRead(device);
}

async function onNotifyClearAll() {
  const device = selectedDevice.value;
  if (!device) return;
  await clearNotifyDevice(device);
}

const scrcpyRef = ref<InstanceType<typeof ScrcpyAll>>();
const scrcpyMount = ref(false);
const scrcpyHostRef = ref<HTMLElement | null>(null);
const supplementTarget = ref<number | undefined>();

/** 投屏基准宽；详情区变窄时等比压到可用宽度，保证手机始终可见 */
const SCRCPY_BASE_WIDTH = 360;
const SCRCPY_MIN_WIDTH = 200;
const scrcpyWidth = ref(SCRCPY_BASE_WIDTH);
let scrcpyResizeObserver: ResizeObserver | null = null;

function updateScrcpyWidth() {
  const host = scrcpyHostRef.value;
  if (!host) return;
  const available = Math.floor(host.clientWidth);
  if (available <= 0) return;
  const next = Math.max(
    SCRCPY_MIN_WIDTH,
    Math.min(SCRCPY_BASE_WIDTH, available),
  );
  // 忽略 1～2px 抖动（滚动条进出），避免投屏宽高来回抽
  if (Math.abs(next - scrcpyWidth.value) < 2) return;
  scrcpyWidth.value = next;
}

/** 投屏重挂载时占住高度，减少右侧塌缩抖动 */
const scrcpyHostMinHeight = computed(() => Math.ceil(scrcpyWidth.value * 2));

const isBatch = computed(() => selectedDevices.value.length > 1);

/** 当前设备已浮出为浮窗：右侧释放预览连接，避免同设备双连接被判占用 */
const isSelectedFloating = computed(() => {
  const id = selectedDevice.value?.id;
  if (!id) return false;
  return scrcpyFloats.value.some((f) => f.deviceId === id);
});

/** 原型「纽约 + IP」：取详情 data.proxy.proxyArea / proxyIp */
const proxyLocationIp = computed(() =>
  formatProxyLocationIp(deviceDetail.value?.proxy),
);

/** 仅展示已选槽位（含暂暗）；空槽不展示 */
const batchChips = computed(() => {
  const chips = deviceSelector.value?.chips ?? [];
  return chips
    .map((chip) => ({
      ...chip,
      slots: (chip.slots ?? []).filter((s) => s.selected),
    }))
    .filter((chip) => chip.slots.length > 0) as MatrixDeviceSelectorChip[];
});

function syncScrcpy() {
  scrcpyMount.value = false;
  const slot = selectedDevice.value;
  if (!slot || isBatch.value) {
    scrcpyStore.clearActivityScrcpyContext();
    return;
  }
  const connIp = deviceDetail.value?.device?.connIp || slot.connIp;
  const runtime = getDeviceRuntime(slot);
  const detailDevice = deviceDetail.value?.device as Record<string, any> | undefined;
  setEmbeddedScrcpyRow({
    deviceId: slot.id,
    chipCode: slot.chipCode || detailDevice?.chipCode,
    deviceType: (slot as any).deviceType || detailDevice?.deviceType,
    deviceIp: slot.deviceIp,
    deviceNum: slot.slotNumber,
    shared: slot.shared === true,
    sharedOwnerNodeName:
      slot.sharedOwnerNodeName || deviceDetail.value?.sharedOwnerNodeName,
    check: true,
    ...(connIp
      ? { connIp, deviceStatus: runtime }
      : runtime === 'OFFLINE'
        ? { deviceStatus: 'OFFLINE' }
        : {}),
  });
  void nextTick(() => {
    scrcpyMount.value = true;
  });
}

watch(
  [selectedDevice, isBatch],
  () => {
    syncScrcpy();
    void nextTick(() => updateScrcpyWidth());
  },
  { immediate: true },
);
watch(
  () => deviceDetail.value?.device?.connIp,
  (connIp) => {
    if (!connIp || !selectedDevice.value || isBatch.value) return;
    const row = scrcpyStore.scrcpyRows[0];
    if (!row || row.deviceId !== selectedDevice.value.id) return;
    const wasEmpty = !row.connIp;
    row.connIp = connIp;
    if (!row.deviceStatus) {
      row.deviceStatus = getDeviceRuntime(selectedDevice.value);
    }
    // 开机后 connIp 晚到：补一次重连，避免右侧一直卡在连接中
    if (wasEmpty && getDeviceRuntime(selectedDevice.value) !== 'OFFLINE') {
      void scrcpyRef.value?.refreshSuccess?.();
    }
  },
);
watch(isBatch, (batch) => {
  if (batch) {
    scrcpyMount.value = false;
    scrcpyStore.clearActivityScrcpyContext();
  }
});

watch(
  () => scrcpyStore.scrcpyRows.length,
  (len) => {
    if (selectedDevice.value && !isBatch.value && len === 0) {
      clearSelection();
    }
  },
);

onBeforeUnmount(() => {
  scrcpyResizeObserver?.disconnect();
  scrcpyResizeObserver = null;
  scrcpyHostRef.value?.removeEventListener('dblclick', handleFloatRequest);
  scrcpyStore.dismissRouteEmbeddedScrcpy();
  registerDetailScrcpyRefresh(null);
});

onMounted(() => {
  registerDetailScrcpyRefresh(refreshDetailScrcpy);
  void nextTick(() => {
    updateScrcpyWidth();
    if (typeof ResizeObserver === 'undefined') return;
    scrcpyResizeObserver = new ResizeObserver(() => updateScrcpyWidth());
    if (scrcpyHostRef.value) {
      scrcpyResizeObserver.observe(scrcpyHostRef.value);
    }
  });
});

watch(scrcpyHostRef, (el, prev) => {
  if (prev && scrcpyResizeObserver) {
    scrcpyResizeObserver.unobserve(prev);
  }
  // 切换宿主：搬迁双击浮出监听（ScrcpyAll 内部会 stop 冒泡，故直接监听宿主）
  if (prev) prev.removeEventListener('dblclick', handleFloatRequest);
  if (el) {
    el.addEventListener('dblclick', handleFloatRequest);
    updateScrcpyWidth();
    if (!scrcpyResizeObserver && typeof ResizeObserver !== 'undefined') {
      scrcpyResizeObserver = new ResizeObserver(() => updateScrcpyWidth());
    }
    scrcpyResizeObserver?.observe(el);
  }
});

function handleSupplement() {
  if (supplementTarget.value == null) return;
  void smartSupplementTo(supplementTarget.value);
}

function setScrcpyOp(params: Record<string, unknown>) {
  scrcpyRef.value?.scrcpyCustomizeFn?.(params.operation as string, params);
}

async function refreshDetailScrcpy() {
  // 先按最新 runtime/connIp 重挂，再拉详情重连，清掉关机末帧 / 卡在连接中
  if (selectedDevice.value && !isBatch.value) {
    syncScrcpy();
    await nextTick();
  }
  await scrcpyRef.value?.refreshSuccess?.();
}

/** 详情栏刷新：只跑右侧投屏，不给左侧设备卡盖 loading */
function handleRefreshCommand(key: string) {
  void runDeviceOp(key, { quietCards: true });
}

/** 双击右侧投屏：浮出独立浮窗（最多 2 个，超出提示） */
function handleFloatRequest() {
  const slot = selectedDevice.value;
  if (!slot?.id) return;
  // 已是浮窗状态则忽略，避免重复触发
  if (scrcpyFloats.value.some((f) => f.deviceId === slot.id)) return;
  const connIp = deviceDetail.value?.device?.connIp || slot.connIp;
  const runtime = getDeviceRuntime(slot);
  openScrcpyFloat({
    deviceId: slot.id,
    chipCode: slot.chipCode || (deviceDetail.value?.device as any)?.chipCode,
    deviceType:
      (slot as any).deviceType ||
      (deviceDetail.value?.device as any)?.deviceType,
    deviceIp: slot.deviceIp,
    deviceNum: slot.slotNumber,
    shared: slot.shared === true,
    sharedOwnerNodeName:
      slot.sharedOwnerNodeName || deviceDetail.value?.sharedOwnerNodeName,
    ...(connIp
      ? { connIp, deviceStatus: runtime }
      : runtime === 'OFFLINE'
        ? { deviceStatus: 'OFFLINE' }
        : {}),
  });
}

defineExpose({ setScrcpyOp });
</script>

<template>
  <div v-if="showDetailPanel" class="detail-panel">
    <!-- 多选：按图一原型 -->
    <template v-if="isBatch">
      <div class="batch-summary">
        <template v-if="deviceSelector">
          <div class="batch-title">
            {{
              $t('matrixView.detail.selectedCount', {
                n: deviceSelector.selectedCount,
              })
            }}
          </div>

          <div class="batch-stats">
            <div class="batch-stats-line">
              <span>{{ $t('matrixView.detail.statusLabel') }}</span>
              <span>
                {{ $t('matrixView.detail.available') }}
                <em class="num-ok">{{ deviceSelector.availableCount }}</em>
                {{ $t('matrixView.detail.unitTai') }}
              </span>
              <span>
                {{ $t('matrixView.detail.unavailable') }}
                <em class="num-bad">{{ deviceSelector.unavailableCount }}</em>
                {{ $t('matrixView.detail.unitTai') }}
              </span>
            </div>
            <div class="batch-stats-line">
              <span>
                {{ $t('matrixView.detail.lastTaskFailed') }}
                <em class="num-warn">{{
                  deviceSelector.failedLastTaskCount
                }}</em>
                {{ $t('matrixView.detail.unitTai') }}
              </span>
            </div>
            <div class="batch-stats-line">
              <span>
                {{ $t('matrixView.detail.rangeMaxConcurrent') }}
                <em class="num-info">{{ deviceSelector.maxConcurrency }}</em>
                {{ $t('matrixView.detail.unitTai') }}
              </span>
            </div>
          </div>

          <div class="supplement-row">
            <span>{{ $t('matrixView.detail.supplementPrefix') }}</span>
            <input
              v-model.number="supplementTarget"
              type="number"
              min="1"
              class="supplement-underline"
              @change="handleSupplement"
              @keyup.enter="handleSupplement"
            />
            <span>{{ $t('matrixView.detail.unitTai') }}</span>
          </div>

          <div class="batch-groups">
            <div
              v-for="chip in batchChips"
              :key="chip.chipId"
              class="batch-chip-group"
            >
              <div class="chip-label">{{ chip.chipName || chip.chipCode }}</div>
              <div class="slot-tags">
                <button
                  v-for="slot in chip.slots"
                  :key="slot.deviceId || `${chip.chipId}-${slot.slotNumber}`"
                  type="button"
                  class="slot-tag"
                  :class="{
                    dimmed: isBatchSlotDimmed(slot.deviceId) || slot.dimmed,
                    filled: slot.addedByFill,
                  }"
                  :title="slot.deviceId || undefined"
                  @click="toggleBatchSlotDim(slot.deviceId)"
                >
                  #{{ slot.slotNumber }}
                </button>
              </div>
            </div>
          </div>
        </template>
      </div>
    </template>

    <!-- 单选 -->
    <template v-else>
      <div v-if="selectedDevice" class="single-detail">
        <template v-if="deviceDetail?.device">
          <div class="device-title">
            <span class="title-text">
              {{ deviceDetail.chipName || selectedDevice.chipName }} - #{{
                deviceDetail.device.conIdx || selectedDevice.slotNumber
              }}
            </span>
            <span class="title-right">
              <!-- 信息提醒：小铃铛 + 已读/未读（对齐顶部消息通知） -->
              <el-popover
                v-if="showNotifyBell"
                v-model:visible="notifyBellOpen"
                placement="bottom-end"
                :width="360"
                trigger="click"
                popper-class="matrix-notify-bell-popper"
                :show-arrow="false"
                :offset="8"
              >
                <template #reference>
                  <button
                    type="button"
                    class="matrix-notify-bell"
                    :aria-label="$t('matrixView.detail.notifyTitle')"
                  >
                    <el-badge
                      :value="notifyUnreadCount"
                      :hidden="notifyUnreadCount <= 0"
                      :max="99"
                    >
                      <el-icon :size="18">
                        <Bell />
                      </el-icon>
                    </el-badge>
                  </button>
                </template>
                <div class="matrix-notify-panel">
                  <div class="matrix-notify-panel__header">
                    <div class="matrix-notify-panel__title">
                      {{ $t('matrixView.detail.notifyTitle') }}
                    </div>
                    <div class="matrix-notify-panel__actions">
                      <button
                        type="button"
                        class="matrix-notify-link"
                        :disabled="notifyUnreadCount <= 0"
                        @click="onNotifyMarkAllRead"
                      >
                        {{ $t('matrixView.detail.notifyMarkAllRead') }}
                      </button>
                      <button
                        type="button"
                        class="matrix-notify-link"
                        :disabled="notifyMessageList.length <= 0"
                        @click="onNotifyClearAll"
                      >
                        {{ $t('notification.clearAll') }}
                      </button>
                    </div>
                  </div>
                  <div
                    v-if="notifyMessageList.length"
                    class="matrix-notify-list"
                  >
                    <button
                      v-for="msg in notifyMessageList"
                      :key="msg.eventId"
                      type="button"
                      class="matrix-notify-item"
                      :class="{ 'is-read': msg.isRead }"
                      @click="onNotifyItemClick(msg)"
                    >
                      <span
                        class="matrix-notify-item__dot"
                        :class="{ 'is-read': msg.isRead }"
                      />
                      <PlatformLogo
                        v-if="resolveNotifyAppIcon(msg)"
                        :app-icon="resolveNotifyAppIcon(msg)"
                        :size="20"
                        plain
                      />
                      <span v-else class="matrix-notify-item__icon-fallback">
                        <el-icon :size="16"><Bell /></el-icon>
                      </span>
                      <div class="matrix-notify-item__body">
                        <div class="matrix-notify-item__row">
                          <div class="matrix-notify-item__title">
                            {{ notifyItemTitle(msg) }}
                          </div>
                          <div class="matrix-notify-item__time">
                            {{ formatNotifyTime(msg.eventTs) }}
                          </div>
                        </div>
                        <div class="matrix-notify-item__desc">
                          {{ notifyItemText(msg) }}
                        </div>
                      </div>
                    </button>
                  </div>
                  <div v-else class="matrix-notify-empty">
                    {{ $t('common.noData') }}
                  </div>
                </div>
              </el-popover>
              <el-tooltip
                placement="top"
                :content="
                  $t('projectionMatrix.btnOptions.refreshScreenContainer')
                "
              >
                <span class="refresh-dropdown-wrap">
                  <el-dropdown
                    trigger="hover"
                    popper-class="matrix-toolbar-dropdown"
                    @command="handleRefreshCommand"
                  >
                    <span
                      class="refresh-btn"
                      tabindex="0"
                      @click.stop="handleRefreshCommand('refresh')"
                    >
                      <AppIcon name="icon-reset" class="iconfont icon" />
                    </span>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <el-dropdown-item command="refresh">
                          {{ $t('projectionMatrix.btnOptions.refresh') }}
                        </el-dropdown-item>
                        <el-dropdown-item command="forceRefresh">
                          {{ $t('projectionMatrix.btnOptions.forceRefresh') }}
                        </el-dropdown-item>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </span>
              </el-tooltip>
              <span class="region-code">{{ deviceDetail.device.region }}</span>
              <span
                class="status-dot"
                :class="{ offline: deviceDetail.device.online !== 'ONLINE' }"
              ></span>
            </span>
          </div>

          <div class="device-info-row">
            <span class="loc-ip">{{ proxyLocationIp }}</span>
            <span class="model">{{ deviceDetail.device.brand }}</span>
          </div>
          <div v-if="deviceDetail.shared" class="shared-owner-row">
            <span class="shared-owner-tag">
              {{ $t('matrixView.detail.sharedFrom', { name: deviceDetail.sharedOwnerNodeName || '' }) }}
            </span>
            <span
              v-if="deviceDetail.sharedOwnerOnline === false"
              class="shared-owner-offline"
            >
              {{ $t('matrixView.detail.ownerOffline') }}
            </span>
          </div>

          <div class="bound-platforms">
            <div
              v-for="p in deviceDetail.device.accounts"
              :key="p.accountId"
              class="platform-tile is-clickable"
              :title="p.handle || String(p.accountId)"
              @click="jumpAccountToSocialCenter(p, $event)"
            >
              <PlatformLogo :app-icon="p.appIcon" :size="20" plain />
              <span class="account-name">{{ p.handle }}</span>
            </div>
            <span v-if="!deviceDetail.device.accounts?.length" class="empty">
              {{ $t('matrixView.detail.noPlatform') }}
            </span>
          </div>
        </template>

        <div
          id="matrix-detail-scrcpy-host"
          ref="scrcpyHostRef"
          class="matrix-detail-scrcpy-host"
          :style="{ minHeight: `${scrcpyHostMinHeight}px` }"
        />

        <div v-if="deviceDetail" class="recent-tasks">
          <div class="section-title">
            {{ $t('matrixView.detail.recentTasks') }}
          </div>
          <div v-if="deviceDetail.recentTasks?.length" class="task-grid">
            <div
              v-for="(item, index) in deviceDetail.recentTasks"
              :key="item.taskId || index"
              class="task-item"
              :class="{ 'is-failed': isRecentTaskFailed(item) }"
            >
              <PlatformLogo :app-icon="item.appIcon" :size="18" plain />
              <span class="task-time">{{ item.triggerTime }}</span>
              <span class="task-name">{{ item.programName }}</span>
              <el-tooltip
                v-if="isRecentTaskFailed(item)"
                :content="$t('matrixView.detail.jumpFailedTask')"
                placement="top"
              >
                <button
                  type="button"
                  class="task-fail-warn"
                  @click="jumpFailedTaskToManage(item, $event)"
                >
                  <img :src="taskFailedIcon" alt="" draggable="false" />
                </button>
              </el-tooltip>
            </div>
          </div>
          <div v-else class="empty">
            {{ $t('matrixView.detail.noRecentTasks') }}
          </div>
        </div>
      </div>
    </template>

    <div
      v-if="isBatch || projectDeviceSelectionActive"
      class="batch-actions"
      :class="projectDeviceSelectionActive ? 'batch-actions--bottom' : 'batch-actions--top'"
    >
      <el-button class="btn-cancel" @click="clearSelection">
        {{ $t('matrixView.detail.cancelSelection') }}
      </el-button>
      <el-dropdown
        trigger="click"
        popper-class="matrix-toolbar-dropdown"
        :disabled="activeSelectedDevices.length === 0"
        @command="requestNextStep"
      >
        <el-button class="btn-next" :disabled="activeSelectedDevices.length === 0">
          {{ $t('matrixView.toolbar.nextStep') }}
          <el-icon class="btn-caret"><ArrowDown /></el-icon>
        </el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="item in toolbarActions.nextSteps"
              :key="item.key"
              :command="item.key"
            >
              {{ $t(item.labelKey) }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>

    <div
      v-if="
        scrcpyMount &&
        scrcpyVisible &&
        scrcpyStore.scrcpyRows[0] &&
        selectedDevice &&
        !isBatch &&
        !isSelectedFloating
      "
      class="matrix-scrcpy-source"
    >
      <LiteScreen
        v-if="resolveViewerKind(scrcpyStore.scrcpyRows[0] as any) !== 'vmaos'"
        :key="selectedDevice.id"
        :device="scrcpyStore.scrcpyRows[0]!"
        embedded
        start-large
        teleport-to="#matrix-detail-scrcpy-host"
        @large-close="scrcpyStore.dismissMatrixEmbeddedScrcpy()"
      />
      <ScrcpyAll
        v-else
        ref="scrcpyRef"
        :key="selectedDevice.id"
        :device="scrcpyStore.scrcpyRows[0]!"
        :is-header-btn="false"
        :show-checkbox="false"
        :show-operation-tab="true"
        :show-operating-placeholder="false"
        :width-large="scrcpyWidth"
        :show-live-manage="true"
        embedded-modal-mode
        teleport-to="#matrix-detail-scrcpy-host"
      />
    </div>
  </div>
</template>

<style lang="scss" scoped>
.detail-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
  background: var(--el-bg-color);
}

.batch-actions {
  display: flex;
  flex-shrink: 0;
  gap: 12px;
  align-items: center;
  justify-content: center;
  padding: 12px 16px 8px;

  :deep(.el-dropdown) {
    width: 112px;

    .el-tooltip__trigger,
    .btn-next {
      width: 100%;
    }
  }
}

.batch-actions--top {
  order: -1;
}

.batch-actions--bottom {
  justify-content: flex-end;
  margin-top: auto;
  padding-bottom: 12px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.btn-cancel,
.btn-next {
  box-sizing: border-box;
  width: 112px;
  height: 32px;
  margin: 0;
  border-radius: var(--el-border-radius-base);
}

.btn-cancel {
  color: var(--el-text-color-regular) !important;
  background: var(--el-fill-color-light) !important;
  border: 1px solid var(--el-border-color) !important;
  box-shadow: none !important;

  &:hover,
  &:focus {
    color: var(--el-text-color-primary) !important;
    background: var(--el-fill-color) !important;
    border-color: var(--el-border-color-darker) !important;
  }
}

.btn-next {
  color: #fff !important;
  background: #f0a020 !important;
  border: 1px solid #f0a020 !important;

  &:hover,
  &:focus {
    color: #fff !important;
    background: #e09210 !important;
    border-color: #e09210 !important;
  }

  .btn-caret {
    margin-left: 4px;
  }
}

.batch-summary {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 18px;
  min-height: 0;
  padding: 12px 16px 20px;
  overflow: auto;
}

.batch-title {
  font-size: 16px;
  font-weight: 700;
  line-height: 1.4;
}

.batch-stats {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.batch-stats-line {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-regular);

  em {
    margin: 0 2px;
    font-style: normal;
    font-weight: 700;
  }
}

.num-ok {
  color: #00d952;
}

.num-bad {
  color: var(--el-text-color-regular);
}

.num-warn {
  color: #e6a23c;
}

.num-info {
  color: var(--el-color-primary);
}

.supplement-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
  margin-top: 2px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}

.supplement-underline {
  width: 64px;
  padding: 2px 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  text-align: center;
  background: transparent;
  border: none;
  border-bottom: 1px solid var(--el-text-color-primary);
  outline: none;
  appearance: textfield;

  &::-webkit-outer-spin-button,
  &::-webkit-inner-spin-button {
    margin: 0;
    appearance: none;
  }
}

.batch-groups {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 4px;
}

.batch-chip-group {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 10px;
  align-items: center;
}

.chip-label {
  min-width: 88px;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.slot-tags {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.slot-tag {
  box-sizing: border-box;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 28px;
  padding: 0;
  color: var(--el-text-color-regular);
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  text-align: center;
  cursor: pointer;
  background: var(--el-fill-color);
  border: none;
  border-radius: 6px;
  outline: none;
  box-shadow: none;
  transition:
    opacity 0.15s,
    background 0.15s,
    color 0.15s;

  &:hover {
    color: var(--el-text-color-primary);
    background: var(--el-fill-color-dark);
  }

  &:focus,
  &:focus-visible,
  &:active {
    outline: none;
    box-shadow: none;
  }

  &.dimmed {
    color: var(--el-text-color-placeholder);
    background: var(--el-fill-color-lighter);
    opacity: 0.45;
  }

  &.filled:not(.dimmed) {
    color: var(--el-color-success);
    background: var(--el-color-success-light-9);
  }
}

.single-detail {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 10px;
  min-height: 0;
  padding: 12px 14px;
  /* 设备完整展示，内容超出时在外层滚动 */
  overflow: auto;
  /* 预留滚动条槽，避免有/无滚动条时宽度跳动 */
  scrollbar-gutter: stable;
  scrollbar-width: thin;
  scrollbar-color: var(--el-border-color) transparent;

  &::-webkit-scrollbar {
    width: 5px;
    height: 5px;
  }

  &::-webkit-scrollbar-thumb {
    background: var(--el-border-color);
    border-radius: 999px;

    &:hover {
      background: var(--el-border-color-darker, #c0c4cc);
    }
  }

  &::-webkit-scrollbar-track {
    background: transparent;
  }
}

.single-detail > .device-title,
.single-detail > .device-info-row,
.single-detail > .bound-platforms,
.single-detail > .recent-tasks {
  flex-shrink: 0;
}

.matrix-notify-bell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  margin-right: 4px;
  padding: 0;
  color: var(--el-text-color-primary);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 6px;

  &:hover {
    color: var(--el-color-primary);
  }

  :deep(.el-badge) {
    display: inline-flex;
    line-height: 1;
  }
}

.single-detail > .matrix-detail-scrcpy-host {
  flex: 0 1 auto;
  min-width: 0;
  width: 100%;
  max-width: 100%;
  flex-shrink: 0;
}

.device-title {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;

  .title-text {
    font-size: 14px;
    font-weight: 700;
  }

  .title-right {
    display: flex;
    gap: 8px;
    align-items: center;
  }

  .refresh-dropdown-wrap {
    display: inline-flex;
    align-items: center;
  }

  .refresh-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    padding: 0;
    color: var(--el-color-primary);
    cursor: pointer;
    background: transparent;
    border: none;
    outline: none;
    box-shadow: none;

    .icon {
      font-size: 16px;
      line-height: 1;
    }

    &:hover,
    &:focus,
    &:focus-visible {
      opacity: 0.8;
      outline: none;
      box-shadow: none;
    }
  }

  .region-code {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .status-dot {
    width: 12px;
    height: 12px;
    background: #67c23a;
    border-radius: 50%;

    &.offline {
      background: #909399;
    }
  }
}

.device-info-row {
  display: flex;
  gap: 12px;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: var(--el-text-color-secondary);

  .loc-ip {
    min-width: 0;
    overflow: hidden;
    color: var(--el-text-color-primary);
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .model {
    flex-shrink: 0;
  }
}

/* 对齐原型：账号胶囊网格，文案取接口 handle */
.bound-platforms {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;

  > .empty {
    grid-column: 1 / -1;
    color: var(--el-text-color-secondary);
    font-size: 12px;
  }
}

.platform-tile {
  display: flex;
  gap: 6px;
  align-items: center;
  box-sizing: border-box;
  min-width: 0;
  height: 36px;
  padding: 0 10px;
  background: var(--el-fill-color-dark);
  border-radius: var(--el-border-radius-base);

  &.is-clickable {
    cursor: pointer;

    &:hover {
      background: var(--el-fill-color);
    }
  }

  :deep(img) {
    flex-shrink: 0;
    border-radius: 4px;
  }

  .account-name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    color: var(--el-text-color-primary);
    font-size: 12px;
    line-height: 1.2;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

:global(html.dark) .platform-tile {
  background: rgb(255 255 255 / 10%);
}

/* 单设备投屏：宽度随详情区自适应，窄屏也能完整显示手机 */
.matrix-detail-scrcpy-host {
  position: relative;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  box-sizing: border-box;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  overflow: hidden;
  background: transparent;
  border-radius: var(--el-border-radius-base);

  :deep(.gy-drag-modal.fixed) {
    position: relative !important;
    top: 0 !important;
    left: 0 !important;
    z-index: 1 !important;
    flex-shrink: 0;
    max-width: 100%;
    max-height: none;
    /* 内嵌场景不要机身描边/投影（透出深色底会像黑框），顺带清掉可能被外部主题补上的 border */
    border: none;
    box-shadow: none;
    /*
     * 去掉金属倒角描边后，机身可见外沿就是元素本身；
     * 覆写这组「机身外沿」变量，侧键位置、跑马灯光带、裁剪余量、额头/下巴内圆角全部自动贴回机身边缘。
     * 注意 --scrcpy-clip-margin 是独立变量（overflow-clip-margin 不认 calc()），
     * 这里机身外沿 0px、侧键仍探出 3px，故给 4px 余量，否则侧键会被裁掉
     * （忙碌跑马灯是 box-shadow，不受 overflow clip 影响，不占这个余量）。
     */
    --scrcpy-silhouette: 0px;
    --scrcpy-silhouette-radius: var(--scrcpy-corner);
    --scrcpy-inner-radius: var(--scrcpy-corner);
    --scrcpy-clip-margin: 4px;

    /* busy：跑马灯的外发光用阴影实现（对齐 AndroidPhone taskActive），颜色跟随主题主色 */
    &.work-state {
      box-shadow:
        0 0 8px 1px var(--scrcpy-marquee-glow-near),
        0 0 18px 2px var(--scrcpy-marquee-glow-far);
    }
  }
}

.recent-tasks {
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow: visible;
}

.section-title {
  font-size: 13px;
  font-weight: 600;
}

.task-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.task-item {
  display: flex;
  gap: 6px;
  align-items: center;
  min-width: 0;
  padding: 6px 8px;
  font-size: 11px;
  background: var(--el-fill-color-light);
  border-radius: var(--el-border-radius-base);

  .task-time {
    flex-shrink: 0;
    color: var(--el-text-color-secondary);
  }

  .task-name {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &.is-failed {
    background: color-mix(in srgb, #ed0000 6%, var(--el-fill-color-light));
  }

  .task-fail-warn {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 18px;
    height: 18px;
    padding: 0;
    cursor: pointer;
    background: transparent;
    border: none;
    outline: none;

    img {
      width: 16px;
      height: 16px;
    }

    &:hover,
    &:focus-visible {
      opacity: 0.85;
    }
  }
}

.empty {
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.matrix-scrcpy-source {
  position: absolute;
  width: 0;
  height: 0;
  overflow: visible;
  pointer-events: none;
  opacity: 0;

  :deep(> .scrcpy-container) {
    width: 0 !important;
    height: 0 !important;
    min-height: 0 !important;
    overflow: visible;
    pointer-events: auto;
  }
}
</style>

<style lang="scss">
/* popover 挂到 body，需非 scoped */
.matrix-notify-bell-popper.el-popover.el-popper {
  padding: 0;
}

.matrix-notify-panel__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px 8px;
}

.matrix-notify-panel__title {
  color: var(--el-text-color-primary);
  font-size: 14px;
  font-weight: 700;
}

.matrix-notify-panel__actions {
  display: flex;
  gap: 10px;
  align-items: center;
}

.matrix-notify-link {
  padding: 0;
  color: var(--el-color-primary);
  font-size: 13px;
  cursor: pointer;
  background: transparent;
  border: 0;

  &:hover:not(:disabled) {
    text-decoration: underline;
  }

  &:disabled {
    color: var(--el-text-color-placeholder);
    cursor: not-allowed;
  }
}

.matrix-notify-list {
  max-height: 320px;
  overflow: auto;
}

.matrix-notify-item {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  width: 100%;
  padding: 10px 14px;
  text-align: left;
  cursor: pointer;
  background: #fff;
  border: 0;
  border-bottom: 1px solid var(--el-border-color-extra-light);

  &:hover {
    background: var(--el-fill-color-lighter);
  }

  &.is-read {
    opacity: 0.72;
  }
}

.matrix-notify-item__dot {
  flex-shrink: 0;
  width: 8px;
  height: 8px;
  margin-top: 6px;
  background: #ef4444;
  border-radius: 50%;

  &.is-read {
    background: transparent;
  }
}

.matrix-notify-item__icon-fallback {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  color: var(--el-text-color-secondary);
}

.matrix-notify-item__body {
  flex: 1;
  min-width: 0;
}

.matrix-notify-item__row {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  justify-content: space-between;
}

.matrix-notify-item__title {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  min-width: 0;
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;

  .unread-n {
    min-width: 16px;
    height: 16px;
    padding: 0 4px;
    color: #fff;
    font-size: 10px;
    font-style: normal;
    font-weight: 700;
    line-height: 16px;
    text-align: center;
    background: #d40000;
    border-radius: 999px;
  }
}

.matrix-notify-item__time {
  flex-shrink: 0;
  color: var(--el-text-color-placeholder);
  font-size: 11px;
}

.matrix-notify-item__desc {
  margin-top: 2px;
  overflow: hidden;
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.4;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.matrix-notify-empty {
  padding: 28px 16px;
  color: var(--el-text-color-placeholder);
  font-size: 13px;
  text-align: center;
}

.shared-owner-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  margin-top: 4px;
}

.shared-owner-row .shared-owner-tag {
  padding: 1px 6px;
  font-size: 11px;
  color: #4b4bd6;
  background: #eef0ff;
  border-radius: 4px;
}

.shared-owner-row .shared-owner-offline {
  font-size: 11px;
  color: #e6a23c;
}
</style>
