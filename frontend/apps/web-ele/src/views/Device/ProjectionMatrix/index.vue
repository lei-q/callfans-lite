<script setup lang="ts">
import type { AiboxPowerBatchView } from '#/api';

import { computed, onBeforeMount, onMounted, onUnmounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { DArrowLeft, DArrowRight } from '#/components/AppIcon/element-plus';

import LocationForm from '#/components/LocationForm/index.vue';
import PowerBatchProgress from '#/components/PowerBatchProgress/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import UploadApk from '#/components/upload/apk/index.vue';
import { useProjectionMatrixStore } from '#/store';

import BtnOptions from './components/BtnOptions/index.vue';
import DeviceAll from './components/deviceAll/index.vue';
import ScrcpyList from './components/ScrcpyList/indexAll.vue';
import TaskForm from './components/TaskForm/index.vue';

defineOptions({ name: 'ProjectionMatrix' });

const projectionStore = useProjectionMatrixStore();

const leftPanelCollapsed = ref(false);

const widthSmall = ref(134);
const widthLarge = ref(390);

const taskFormRef = ref<any>(null);
const scrcpyListRef = ref<any>(null);

const spinning = computed(() => projectionStore.spinning);
const visibleAPK = computed(() => projectionStore.visibleAPK);
const visibleResolutionRatio = computed(
  () => projectionStore.visibleResolutionRatio,
);
const visibleLocationForm = computed(() => projectionStore.visibleLocationForm);
const checkDeviceList = computed(() => projectionStore.checkDeviceList);
const checkedIds = computed(() =>
  checkDeviceList.value
    .filter(
      (el: any) =>
        el.check ||
        (el.deviceId != null &&
          projectionStore.largeDeviceIds.has(el.deviceId)),
    )
    .map((el: any) => el.deviceId),
);
const checkedList = computed(() =>
  checkDeviceList.value.filter(
    (el: any) =>
      el.check ||
      (el.deviceId != null && projectionStore.largeDeviceIds.has(el.deviceId)),
  ),
);
const toggleMode = computed(() => projectionStore.toggleMode);
const suiteList = computed(() => projectionStore.treeDeviceList);

onBeforeMount(() => {
  closeModals();
});

/**
 * 组件重新挂载时校正大屏集合：
 * 只保留仍在本页入选列表中的设备，避免历史残留的大屏让「刚加入列表」的设备直接以大屏渲染。
 * KeepAlive 切换不触发 mounted，因此不会影响用户停留在本页时的大屏状态。
 */
onMounted(() => {
  const ids = new Set(
    checkDeviceList.value.map((el: any) => String(el.deviceId)),
  );
  const kept = projectionStore.scrcpyRows.filter((row: any) =>
    ids.has(String(row.deviceId)),
  );
  if (kept.length !== projectionStore.scrcpyRows.length) {
    projectionStore.scrcpyRows = kept;
  }
});

/** 关闭投屏 Tab 或路由销毁时清空业务状态（KeepAlive 切换不会触发） */
onUnmounted(() => {
  projectionStore.resetSession();
});

function closeModals() {
  projectionStore.visibleAPK = false;
  projectionStore.visibleResolutionRatio = false;
  projectionStore.visibleLocationForm = false;
  projectionStore.currentOperationId = '';
}

function openTask() {
  taskFormRef.value?.open?.();
}

function sliderAfterChangeFn(row: Record<string, any>) {
  const { val } = row;
  projectionStore.getDeviceUpdate({
    data: {
      operation: 'RESOLUTION_RATIO',
      ratioValue: val,
    },
    pageType: 'default',
  });
}

function sliderChange(row: Record<string, any>) {
  const { key, val } = row;
  if (key == 'attr1') {
    widthSmall.value = val;
  } else if (key == 'attr2') {
    widthLarge.value = val;
  }
}

function closeVisible(type: 'APK' | 'LOCATION' | 'RESOLUTION') {
  if (type === 'APK') projectionStore.visibleAPK = false;
  if (type === 'LOCATION') projectionStore.visibleLocationForm = false;
  if (type === 'RESOLUTION') projectionStore.visibleResolutionRatio = false;
}

async function resetScrcpy() {
  await scrcpyListRef.value?.batchRefreshSuccess?.();
}

function rotateAllScreens() {
  scrcpyListRef.value?.batchRotateScreen?.();
}

async function setScropt(params: Record<string, any>) {
  if (params.operation == 'OpenApp') {
    await bathOpenAppFn(params.operation, params);
    return;
  }
  await scrcpyCustomizeFn(params.operation as string, params);
}

async function bathOpenAppFn(type: string, data: Record<string, any> = {}) {
  for (const el of checkDeviceList.value) {
    if (checkedIds.value.includes(el.deviceId)) {
      await scrcpyListRef.value?.setScropt?.({
        ...data,
        operation: type,
      });
    }
    await new Promise((resolve) => setTimeout(resolve, 300));
  }
}

async function scrcpyCustomizeFn(type: string, data: Record<string, any> = {}) {
  await scrcpyListRef.value?.setScropt?.({
    ...data,
    operation: type,
  });
}

/** 批量开机进度快照：仅 online 才回写 ONLINE（waitingIp 仍不可投屏） */
function handlePowerBatchSnapshot(view: AiboxPowerBatchView) {
  const onlineIds = new Set(
    (view?.devices ?? [])
      .filter((device) => device.state === 'online')
      .map((device) => String(device.deviceId)),
  );
  if (onlineIds.size === 0) return;
  checkDeviceList.value.forEach((el) => {
    if (!onlineIds.has(String(el.deviceId))) return;
    el.deviceStatus = 'ONLINE';
    if (toggleMode.value) {
      suiteList.value.some((suite) => {
        const row = suite.deviceList?.find(
          (item: Record<string, unknown>) =>
            String(item.deviceId) === String(el.deviceId),
        );
        if (row) row.deviceStatus = 'ONLINE';
        return !!row;
      });
    }
  });
  projectionStore.scrcpyRows.forEach((row) => {
    if (onlineIds.has(String(row.deviceId))) row.deviceStatus = 'ONLINE';
  });
}

/** 批次结束 / 手动刷新：刷新列表与投屏连接 */
async function handlePowerBatchRefresh() {
  await resetScrcpy();
  if (!toggleMode.value) {
    await projectionStore.getMatrixChipList({ silent: true });
  }
}

function updateDetailStatus(params: Record<string, any>, res: any) {
  const deviceStatus = params.operation == 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
  const op = params?.operation;
  if (!op || !['POWER_ON', 'RESTART', 'SHUTDOWN'].includes(op)) {
    return;
  }
  checkDeviceList.value.forEach((el: any) => {
    if (checkedIds.value.includes(el.deviceId)) {
      el.deviceStatus = deviceStatus;
    }
  });
  if (toggleMode.value) {
    checkedList.value.forEach((info: any) => {
      let row = null;
      suiteList.value.some((el: any) => {
        if (info.suiteName?.includes?.(el.suiteName)) {
          row = el.deviceList.find((ele: any) => ele.deviceId == info.deviceId);
          return row !== undefined;
        }
        return false;
      });
      if (row) {
        row.deviceStatus = deviceStatus;
      }
    });
  } else {
    projectionStore.getMatrixChipList({ silent: true });
  }
}

defineExpose({
  updateDetailStatus,
});
</script>

<template>
  <div class="ProjectionMatrix_wrap">
    <div class="body">
      <div
        class="left-panel"
        :class="{ 'left-panel--collapsed': leftPanelCollapsed }"
      >
        <div class="left-panel__inner">
          <DeviceAll ref="deviceAllRef" />
          <TaskForm ref="taskFormRef" />
        </div>
      </div>

      <el-tooltip
        class="left-panel-tooltip"
        :content="
          leftPanelCollapsed
            ? $t('projectionMatrix.sidebar.expand')
            : $t('projectionMatrix.sidebar.collapse')
        "
        placement="right"
      >
        <button
          type="button"
          class="left-panel__toggle"
          :aria-expanded="!leftPanelCollapsed"
          :aria-label="
            leftPanelCollapsed
              ? $t('projectionMatrix.sidebar.expand')
              : $t('projectionMatrix.sidebar.collapse')
          "
          @click="leftPanelCollapsed = !leftPanelCollapsed"
          @mousedown.prevent
        >
          <span class="left-panel__toggle-icon">
            <el-icon :size="12">
              <DArrowLeft v-if="!leftPanelCollapsed" />
              <DArrowRight v-else />
            </el-icon>
          </span>
        </button>
      </el-tooltip>

      <div class="right">
        <div class="spin_box">
          <BtnOptions
            ref="btnOptionsRef"
            @open-task="openTask"
            @reset-scrcpy="resetScrcpy"
            @set-scropt="setScropt"
            @rotate-screen="rotateAllScreens"
            @slider-after-change-fn="sliderAfterChangeFn"
            @slider-change="sliderChange"
          />

          <div
            class="scrcpy_loading_wrap"
            element-loading-background="var(--el-mask-color-extra-light)"
          >
            <ScrcpyList
              ref="scrcpyListRef"
              :width-small="widthSmall"
              :width-large="widthLarge"
            />
          </div>
        </div>
      </div>
    </div>

    <PowerBatchProgress
      @refresh="handlePowerBatchRefresh"
      @snapshot="handlePowerBatchSnapshot"
    />

    <UploadApk
      :visible="visibleAPK"
      page-type="ProjectionMatrix"
      @close="closeVisible('APK')"
    />
    <ResolutionRatio
      :visible="visibleResolutionRatio"
      page-type="ProjectionMatrix"
      @close="closeVisible('RESOLUTION')"
      @set-scropt="setScropt"
    />
    <LocationForm
      :visible="visibleLocationForm"
      page-type="ProjectionMatrix"
      @close="closeVisible('LOCATION')"
    />
  </div>
</template>

<style lang="less" scoped>
.ProjectionMatrix_wrap {
  user-select: none;
  background: var(--el-bg-color-page);
  /* 与布局主区衔接：占满内容高度，子项才能 flex + min-height:0 出现滚动条 */
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  .body {
    padding: 15px;
    display: flex;
    align-items: stretch;
    flex: 1 1 auto;
    min-height: 0;
  }

  .left-panel {
    flex-shrink: 0;
    width: 430px;
    overflow: hidden;
    border-right: 1px solid var(--el-border-color);
    transition:
      width 0.22s ease,
      border-color 0.22s ease;

    &--collapsed {
      width: 0;
      border-right-color: transparent;
    }
  }

  .left-panel__inner {
    box-sizing: border-box;
    width: 430px;
    height: calc(100vh - 164px);
    padding: 0 15px 0 0;
    overflow-y: auto;
    display: flex;
    flex-direction: column;
  }

  .left-panel-tooltip {
    flex-shrink: 0;
    width: 32px;
    min-width: 32px;
    height: calc(100vh - 164px);
    display: flex;
    align-items: center;
    justify-content: center;
    overflow: visible;
  }

  .left-panel-tooltip :deep(.el-tooltip__trigger) {
    display: inline-flex !important;
    align-items: center;
    justify-content: center;
    overflow: visible;
  }

  .left-panel__toggle {
    position: relative;
    flex-shrink: 0;
    box-sizing: border-box;
    width: 20px;
    height: 20px;
    margin: 0;
    padding: 0;
    border: 1px solid var(--el-border-color);
    border-radius: 50%;
    background: var(--el-fill-color);
    color: var(--el-text-color-regular);
    cursor: pointer;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    appearance: none;
    outline: none !important;
    box-shadow: none !important;
    -webkit-tap-highlight-color: transparent;
    transition:
      color 0.15s,
      border-color 0.15s,
      background 0.15s;

    &:hover {
      color: var(--el-text-color-primary);
      background: var(--el-color-primary-light-7);
      border-color: var(--el-color-primary-light-5);
    }

    &:focus,
    &:focus-visible,
    &:active {
      outline: none !important;
      box-shadow: none !important;
    }
  }

  .left-panel__toggle-icon {
    position: relative;
    z-index: 1;
    display: inline-flex;
    align-items: center;
    justify-content: center;
  }

  .right {
    flex: 1 1 auto;
    position: relative;
    padding: 0;
    min-width: 0;
    min-height: 0;
    display: flex;
    flex-direction: column;
    overflow: hidden;
    background: var(--el-bg-color-page);
    border-radius: var(--el-border-radius-base);
    border: 1px solid var(--el-border-color-lighter);

    .spin_box {
      flex: 1 1 auto;
      min-height: 0;
      /* 优先吃满右侧可用高度，避免仅靠 100vh 在嵌套布局里算大/算小 */
      height: 100%;
      max-height: calc(100vh - 164px);
      display: flex;
      flex-direction: column;
      background: var(--el-bg-color-page);
    }

    .scrcpy_loading_wrap {
      flex: 1 1 auto;
      min-height: 0;
      position: relative;
      display: flex;
      flex-direction: column;
      overflow: hidden;
      background: var(--el-bg-color-page);
    }

    /* ScrcpyList 根节点 .scrcpy_list：在固定高度容器内滚动，避免整块被 .right overflow 裁掉 */
    .scrcpy_loading_wrap :deep(.scrcpy_list) {
      // flex: 1 1 auto;
      min-height: 0;
      overflow-x: hidden;
      overflow-y: auto;
      -webkit-overflow-scrolling: touch;
    }
  }
}
</style>
