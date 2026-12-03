<script lang="ts" setup>
/**
 * DevicePool — 设备池组件
 *
 * 展示设备待命池和事件关联设备两个 Tab 列表，
 * 支持按连通性状态筛选、查看设备集群详情和 Scrcpy 投屏。
 *
 * ## 数据流
 * - 通过 Pinia store (`useDispatchTaskStore`) 管理 Tab 切换状态
 * - Mock 数据来自 `./data.ts`（待后端 API 就绪后替换）
 * - 设备状态常量（DeviceStatusOptions）来自 `#/dic-data`
 *
 * ## 主要功能
 * - 设备列表渲染（状态圆点、名称、核心号、任务状态、运行次数）
 * - 连通性状态筛选 chips（在线/离线）
 * - 设备集群弹窗（device-cluster/modal.vue）
 * - Scrcpy 投屏抽屉
 *
 * @module DispatchCenter/device-pool
 */
import { computed, nextTick, onActivated, onMounted, ref, watch } from 'vue';
import { $t } from '@vben/locales';
import { useVbenModal } from '@vben/common-ui';
import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';
import { useDispatchTaskStore } from '#/store';
import { takeMatrixHandoff } from '#/store/modules/AccountPromotionScrcpy';
// import { Grid } from '@element-plus/icons-vue';

import { DeviceStatusOptions } from '#/dic-data';
import type { DeviceItem, DevicePoolTab } from './types';
import { collectTags, filterByTags, sortIdleFirst } from './deviceFilters';
import { editDispatchApi, getDispatchDetailApi } from '#/api';
import moreSvg from '#/assets/image/svg/more.svg';
import scrcpySvg from '#/assets/image/svg/scrcpy.svg';

import DeviceClusterModal from '#/views/DispatchCenter/components/device-cluster/modal.vue';
import ScrcpyDrawer from '#/views/DispatchCenter/components/ScrcpyDrawer/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import DeviceList from '#/views/DispatchCenter/components/deviceList/index.vue';
import { useDispatchTaskScrcpyStore } from '#/store/modules/dispatchTaskScrcpy';
defineOptions({ name: 'DevicePool' });

// ========== Pinia Store ==========
const dispatchStore = useDispatchTaskStore();
const dispatchScrcpyStore = useDispatchTaskScrcpyStore();
const {
  devicePoolTab,
  devicePoolProjectData,
  devicePoolEventData,
  selectedProject,
  selectedEvent,
  batchSelectedEvents,
  selectedProjectDetail,
} = storeToRefs(dispatchStore);

// ========== 弹窗 ==========
/** 打开设备集群弹窗时记录当前选中的设备ID，用于关闭时对比差异 */
const selectedDeviceIdsOnOpen = ref<string[]>([]);

const [DeviceClusterModalComp, deviceClusterModalApi] = useVbenModal({
  connectedComponent: DeviceClusterModal,
  /** 弹窗关闭时统一同步选中设备数据 */
  async onBeforeClose() {
    try {
      const data = deviceClusterModalApi.getData<{ selectedRows?: any[] }>();
      const selectedDevices = data?.selectedRows || [];

      updateSelectedDevices(selectedDevices.map((item) => item.deviceId));
    } catch (error) {
      console.error('弹窗关闭时同步选中设备数据失败:', error);
    }
  },
});

/**
 * 更新项目选中设备列表
 * @param deviceIds 新选中设备ID数组
 */
async function updateSelectedDevices(deviceIds: string[]) {
  if (!selectedProjectDetail.value) return;

  // 兜底空数组，防止undefined调用sort报错
  const newDeviceIds = [...new Set(deviceIds)].sort();
  const oldDeviceIds = [
    ...new Set(selectedProjectDetail.value?.deviceIds || []),
  ].sort();

  // 计算本次操作中移除的设备ID（打开弹窗时选中 - 关闭弹窗时选中）
  const removeDeviceIds = selectedDeviceIdsOnOpen.value.filter(
    (id) => !newDeviceIds.includes(id),
  );

  // 数组转字符串对比，完全一致且无移除设备则无需提交
  if (
    newDeviceIds.join(',') === oldDeviceIds.join(',') &&
    removeDeviceIds.length === 0
  ) {
    return;
  }

  try {
    const payload: Record<string, any> = {
      ...selectedProjectDetail.value,
      deviceIds,
    };
    if (removeDeviceIds.length > 0) {
      payload.removeDeviceIds = removeDeviceIds;
    }
    // 调用编辑接口，覆盖 deviceIds 字段
    await editDispatchApi(payload);

    const res = await getDispatchDetailApi({
      projectId: selectedProject.value,
    });
    selectedProjectDetail.value = res.data ?? null;
    // 同步刷新任务列表，确保 taskManager 中的项目状态等数据为最新
    dispatchStore.fetchTaskList();
  } catch (error) {
    console.error('更新设备列表失败：', error);
  }
}

const scrcpyDrawerRef = ref<InstanceType<typeof ScrcpyDrawer>>();

// ========== 状态筛选 ==========
const activeFilter = ref<string | null>(null);

/** 将 WS 原始数据映射为 DeviceItem 格式 */
function wsToDeviceItem(raw: Record<string, any>): DeviceItem {
  return {
    id: raw.deviceId || raw.id || '',
    deviceId: raw.deviceId || raw.id || '',
    name: raw.accountName || raw.deviceIp || '',
    coreId: '',
    status: 'ONLINE',
    taskStatus: 'idle',
    operationNum: raw.operationNum ?? 0,
    accountStatus: raw.accountStatus || raw.deviceStatus || raw.status || '',
    accountStatusName:
      raw.accountStatusName || raw.deviceStatusName || raw.statusName || '',
    deviceTagList: raw.deviceTagList ?? [],
    deviceIp: raw.deviceIp || '',
    accountName: raw.accountName || '',
    deviceName: raw.deviceName || '',
    platformName: raw.platformName || '',
    todayOperationNum: raw.todayOperationNum ?? undefined,
    activeReason: raw.activeReason ?? undefined,
  };
}

/** 当前 tab 对应的完整设备列表（直接读取 WS 原始数据） */
const sourceDevices = computed<DeviceItem[]>(() => {
  const rawList =
    devicePoolTab.value === 'standby'
      ? devicePoolProjectData.value
      : devicePoolEventData.value;
  return rawList.map(wsToDeviceItem);
});

/** 面板内标签筛选（多选，并集） */
const activeTags = ref<string[]>([]);
/** 空闲优先排序（空闲→队列中→活动中→异常→禁用） */
const idleFirst = ref(true);

/** 当前 tab 设备出现过的标签（供筛选下拉） */
const tagOptions = computed(() => collectTags(sourceDevices.value));

/** 当前 tab 设备总数 */
const sourceDevicesTotal = computed<number>(() => sourceDevices.value.length);

/** 筛选后的设备列表 */
const filteredDevices = computed<DeviceItem[]>(() => {
  let list = sourceDevices.value;
  if (activeFilter.value && activeFilter.value !== 'all') {
    list = list.filter((d) => d.accountStatus === activeFilter.value);
  }
  list = filterByTags(list, activeTags.value);
  return idleFirst.value ? sortIdleFirst(list) : list;
});

// ========== 初始化数据（按当前选中任务过滤） ==========

/** 各状态设备数（从当前设备列表派生） */
const statusCounts = computed(() => {
  const counts: Record<string, number> = {};
  for (const d of sourceDevices.value) {
    const key = (d.accountStatus || '').toLowerCase() + 'Num';
    counts[key] = (counts[key] || 0) + 1;
  }
  return counts;
});

/** 状态筛选 chips */
const chips = computed(() => [
  ...DeviceStatusOptions.map((opt) => ({
    ...opt,
    label: $t(opt.label),
    key: opt.value,
    count:
      statusCounts.value[
        `${opt.value.toLowerCase()}Num` as keyof typeof statusCounts.value
      ] ?? 0,
  })).filter((c) => c.count > 0),
]);

// ========== 事件处理 ==========

/**
 * 切换设备池 Tab（待命池 ↔ 事件关联设备）
 * 切换时自动重置状态筛选条件
 *
 * @param tab - 目标 Tab 标识
 */
function handleTabChange(tab: DevicePoolTab) {
  dispatchStore.setDevicePoolTab(tab);
  activeFilter.value = null;
  activeTags.value = [];
}

/**
 * 切换连通性状态筛选
 * 点击 chip 时在客户端筛选 WS 返回的完整设备列表
 *
 * @param statusKey - 状态键值（'IDLE' | 'ACTIVE' | 'QUEUE' | 'EXCEPTION' | 'DISABLED'）
 */
function toggleFilter(statusKey: string) {
  const newFilter = activeFilter.value === statusKey ? null : statusKey;
  activeFilter.value = newFilter;
}

/** 未选项目时提示并拦截后续弹窗（仅提示一次，避免 pending 等待期间重复弹） */
let warnedNoProjectForPending = false;

function ensureProjectSelected(options?: { silent?: boolean }) {
  if (selectedProject.value) return true;
  if (!options?.silent && !warnedNoProjectForPending) {
    ElMessage.warning(
      $t('dispatchCenter.taskManager.placeholder.selectProject'),
    );
    warnedNoProjectForPending = true;
  }
  return false;
}

/** 打开设备集群详情弹窗（若仍有矩阵 pending，一并带入顶部设备条） */
function openClusterModal() {
  if (!ensureProjectSelected()) return;

  // 手动打开时若还有矩阵带入数据，走统一入口，避免丢 pending
  if (dispatchStore.pendingMatrixCluster?.deviceIds?.length) {
    applyIncomingFromMatrix();
    return;
  }

  const deviceIds = selectedProjectDetail.value?.deviceIds || [];
  selectedDeviceIdsOnOpen.value = [...deviceIds];
  const selectedRows = deviceIds.map((item: string) => ({
    deviceId: item,
  }));
  deviceClusterModalApi
    .setData({
      selectedRows,
      appId: selectedProjectDetail.value?.appId,
      projectId: selectedProjectDetail.value?.projectId,
      eventProjectId: selectedProjectDetail.value?.projectId,
    })
    .open();
}

/** 矩阵「下一步 → 调度中心」：打开集群弹窗，顶部展示 deviceId，由用户手动点选中 */
function applyIncomingFromMatrix() {
  // 新标签页打开时 pinia 是空的，把 sessionStorage 里的交接数据写回 store，
  // 这样「未选项目时保留 pending、选项目后再带入」的原逻辑可以直接复用
  if (!dispatchStore.pendingMatrixCluster?.deviceIds?.length) {
    const handoff = takeMatrixHandoff<{ deviceIds: string[] }>('cluster');
    if (handoff?.deviceIds?.length) {
      dispatchStore.setPendingMatrixCluster(handoff);
    }
  }
  const pending = dispatchStore.pendingMatrixCluster;
  if (!pending?.deviceIds?.length) return;

  // 未选项目：提示「请选择项目」，保留 pending，等选中后再带入弹窗
  if (!ensureProjectSelected()) return;

  const consumed = dispatchStore.consumePendingMatrixCluster();
  if (!consumed?.deviceIds?.length) return;
  warnedNoProjectForPending = false;

  const projectDeviceIds = selectedProjectDetail.value?.deviceIds || [];
  selectedDeviceIdsOnOpen.value = [...projectDeviceIds];

  deviceClusterModalApi
    .setData({
      // 仅保留项目已有选中，不自动勾选矩阵带入设备
      selectedRows: projectDeviceIds.map((deviceId) => ({ deviceId })),
      matrixDevices: consumed.deviceIds.map((deviceId) => ({ deviceId })),
      fromMatrix: true,
      appId: selectedProjectDetail.value?.appId,
      projectId: selectedProjectDetail.value?.projectId,
      eventProjectId: selectedProjectDetail.value?.projectId,
    })
    .open();
}

onMounted(() => {
  applyIncomingFromMatrix();
});

onActivated(() => {
  applyIncomingFromMatrix();
});

watch(
  () => dispatchStore.pendingMatrixCluster,
  (pending) => {
    if (!pending) return;
    void nextTick(() => applyIncomingFromMatrix());
  },
);

// 选中项目且详情就绪后，若仍有矩阵 pending，自动带入并打开弹窗
watch(
  [selectedProject, selectedProjectDetail],
  ([projectId, detail]) => {
    if (
      !projectId ||
      !detail ||
      !dispatchStore.pendingMatrixCluster?.deviceIds?.length
    ) {
      return;
    }
    void nextTick(() => applyIncomingFromMatrix());
  },
);

/** 打开 Scrcpy 投屏抽屉，传入当前筛选后的设备列表 */
function openScrcpyDrawer() {
  const devices = filteredDevices.value;
  if (!devices || devices.length === 0) return;
  // 互斥：关闭大屏浮层（如果打开）
  if (largeScreenDevice.value) {
    dispatchScrcpyStore.clearActivityScrcpyContext();
  }
  scrcpyDrawerRef.value?.open(devices);
}

/**
 * 大屏显示的单台设备（派生自 scrcpyRows）
 */
const largeScreenDevice = computed<Record<string, any> | null>(() =>
  dispatchScrcpyStore.scrcpyRows.length > 0
    ? dispatchScrcpyStore.scrcpyRows[0]
    : null,
);

/**
 * 大屏浮层可见性控制
 * 仅在有大屏设备且 drawer 未激活时为 true，天然实现互斥。
 */
const scrcpyOverlayVisible = computed(
  () =>
    largeScreenDevice.value !== null &&
    !dispatchScrcpyStore.promotionDrawerActive,
);

/**
 * 点击设备 IP → 打开单设备 Scrcpy 大屏
 * 互斥：如果 ScrcpyDrawer 已打开则先关闭。
 */
function handleOpenScrcpy(device: DeviceItem) {
  if (dispatchScrcpyStore.promotionDrawerActive) {
    scrcpyDrawerRef.value?.close();
  }
  dispatchScrcpyStore.scrcpyRows = [{ ...device, check: true }];
  dispatchScrcpyStore.checkDeviceList = [{ ...device, check: true }];
  dispatchScrcpyStore.checkDeviceID = device.deviceId ? [device.deviceId] : [];
  dispatchScrcpyStore.focusedDeviceId = device.deviceId ?? '';
}
// ========== 事件选中时自动切换 Tab ==========
// 单选事件 → event-related；批量选中 → standby
watch(selectedEvent, (event) => {
  if (event) {
    dispatchStore.setDevicePoolTab('event-related');
  }
});

watch(batchSelectedEvents, (events) => {
  if (events && events.length > 0) {
    dispatchStore.setDevicePoolTab('standby');
  }
});

const filterOptions = [
  'SCREENSHOT_TO_ALBUM',
  'SCREENSHOT_TO_COMPUTER',
  'LONG_SCREENSHOT',
  'ROTATE',
];
</script>

<template>
  <div class="h-full p-2.5 pl-0">
    <div class="device-pool-card flex h-full flex-col">
      <div class="pool-header flex-shrink-0">
        <el-tabs
          :model-value="devicePoolTab"
          class="pool-tabs"
          @tab-change="handleTabChange"
        >
          <el-tab-pane
            :label="$t('dispatchCenter.devicePool.tabStandby')"
            name="standby"
          />
          <el-tab-pane
            :label="$t('dispatchCenter.devicePool.tabEventRelated')"
            name="event-related"
          />
        </el-tabs>

        <div class="flex items-center gap-4">
          <img
            :src="scrcpySvg"
            alt="more"
            class="cluster-icon h-[18px] w-[18px] cursor-pointer"
            @click="openScrcpyDrawer"
          />

          <img
            :src="moreSvg"
            alt="more"
            class="cluster-icon h-[18px] w-[18px] cursor-pointer"
            @click="openClusterModal"
          />
          <!-- <i class="iconfont icon-fangda1" @click="openScrcpyDrawer"></i> -->
          <!-- <el-icon class="cluster-icon" @click="openClusterModal">
            <Grid />
          </el-icon> -->
        </div>
      </div>

      <!-- 设备总数 -->
      <div class="pool-summary flex-shrink-0">
        {{ $t('dispatchCenter.devicePool.standbyCount') }}：<span
          class="summary-count"
          >{{ sourceDevicesTotal }}
        </span>
        {{ $t('dispatchCenter.devicePool.unit') }}
      </div>

      <!-- 状态筛选 chips -->
      <div class="filter-chips flex-shrink-0">
        <!-- <span
          v-for="chip in chips"
          :key="chip.key"
          class="chip"
          :class="{ active: activeFilter === chip.key }"
          :style="{
            '--chip-color': chip.color,
            '--chip-bg': chip.color + '18',
          }"
          @click="toggleFilter(chip.key)"
        >
          {{ chip.label }}
          <span class="chip-count">{{ chip.count }}</span>
        </span> -->

        <el-button
          class="chip"
          size="small"
          v-for="chip in chips"
          :key="chip.key"
          :type="chip.type"
          :plain="activeFilter !== chip.key"
          @click="toggleFilter(chip.key)"
          >{{ chip.label }}
          <span class="chip-count">{{ chip.count }}</span>
        </el-button>
      </div>

      <!-- 标签筛选 + 空闲优先 -->
      <div class="tag-filter-bar flex flex-shrink-0 items-center gap-2">
        <el-select
          v-model="activeTags"
          multiple
          clearable
          filterable
          collapse-tags
          collapse-tags-tooltip
          size="small"
          class="tag-filter-select"
          :placeholder="$t('dispatchCenter.devicePool.tagFilterPlaceholder')"
        >
          <el-option
            v-for="tag in tagOptions"
            :key="tag"
            :label="tag"
            :value="tag"
          />
        </el-select>
        <el-checkbox v-model="idleFirst" size="small">
          {{ $t('dispatchCenter.devicePool.idleFirst') }}
        </el-checkbox>
      </div>

      <!-- 设备列表（无限滚动组件） -->
      <DeviceList
        class="flex-1 overflow-hidden overflow-y-auto"
        :devices="filteredDevices"
        @open-scrcpy="handleOpenScrcpy"
      />

      <!-- 单设备 Scrcpy 大屏浮层 -->
      <LiteScreen
        v-if="scrcpyOverlayVisible && largeScreenDevice && resolveViewerKind(largeScreenDevice as any) !== 'vmaos'"
        :key="largeScreenDevice.deviceId"
        :device="largeScreenDevice"
        start-large
        @large-close="dispatchScrcpyStore.clearActivityScrcpyContext()"
      />
      <div v-else-if="scrcpyOverlayVisible" class="scrcpy-overlay">
        <ScrcpyAll
          :device="largeScreenDevice"
          :show-checkbox="false"
          :width-large="390"
          :showAppList="false"
          :show-live-manage="false"
          :showFileManager="false"
          :show-refresh-code="!!largeScreenDevice?.twiceCheck"
          :show-operation-tab="true"
          :show-operating-placeholder="false"
          :is-dispatch-center="true"
          :filter-options="filterOptions"
          embedded-modal-mode
          teleport-to=".device-pool-card"
        />
      </div>

      <DeviceClusterModalComp :showProjectFilter="true" />
      <ScrcpyDrawer ref="scrcpyDrawerRef" />
    </div>
  </div>
</template>

<style lang="scss" scoped>
.tag-filter-bar {
  padding: 0 12px 4px;

  .tag-filter-select {
    flex: 1;
    min-width: 0;
  }
}

.device-pool-card {
  // margin: 10px 10px 10px 0px;
  margin: 0;
  background: var(--el-fill-color-blank);
  padding: 10px;
  border-radius: var(--el-border-radius-base);
  :deep(.el-card__body) {
    padding: 16px;
  }
}

// ====== 头部：tabs + icon（左右布局） ======
.pool-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;

  .pool-tabs {
    flex: 1;

    :deep(.el-tabs__header) {
      margin: 0;
    }

    :deep(.el-tabs__nav-wrap::after) {
      display: none;
    }

    :deep(.el-tabs__item) {
      padding: 0;
      & + .el-tabs__item {
        margin-left: 12px;
      }
    }
  }

  .cluster-icon {
    cursor: pointer;
    transition:
      transform 0.25s ease,
      color 0.25s ease;

    &:hover {
      transform: scale(1.15);
    }
  }
}

// ====== 设备总数 ======
.pool-summary {
  margin-top: 12px;
  font-size: 13px;
  color: var(--el-text-color-secondary);

  .summary-count {
    font-weight: 600;
    font-size: 14px;
    color: var(--el-color-primary);
  }
}

// ====== 状态筛选 chips ======
.filter-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;

  .chip-count {
    font-size: 11px;
    opacity: 0.7;
    display: inline-block;
    min-width: 14px;
  }
  .el-button + .el-button {
    margin: 0;
  }
}

// ====== 设备列表 ======
.device-list {
  margin-top: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.device-row {
  display: grid;
  grid-template-columns: auto 1fr auto 24px;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  transition: background-color 0.15s;

  &:hover {
    background-color: var(--el-fill-color-light);
  }
}

// 列1: 状态圆点
.col-status {
  display: flex;
  justify-content: center;

  .status-dot {
    display: inline-block;
    width: 8px;
    height: 8px;
    border-radius: var(--el-border-radius-circle);
  }
}

// 列2: 设备名称 + 核心号（上下布局）
.col-device {
  display: flex;
  flex-direction: column;
  min-width: 0;

  .device-name {
    font-size: 13px;
    font-weight: 500;
    color: var(--el-text-color-primary);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .device-core {
    font-size: 11px;
    color: var(--el-text-color-secondary);
    margin-top: 1px;
  }
}

// 列3: 设备任务状态
.col-task {
  display: flex;
  justify-content: center;
}

// 列4: 运行次数
.col-runs {
  font-size: 13px;
  font-weight: 600;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

// ====== Scrcpy 大屏浮层 ======
.scrcpy-overlay {
  position: fixed;
  top: -999px;
  right: -999px;
  z-index: 1000;
  padding: 10px;
}
</style>
