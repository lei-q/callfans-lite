<script lang="ts" setup>
import { computed, onBeforeUnmount, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import UploadApk from '#/components/upload/apk/index.vue';
import { useDispatchTaskScrcpyStore } from '#/store/modules/dispatchTaskScrcpy';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';

const emit = defineEmits<{
  (event: 'close-promotion'): void;
}>();

const dispatchScrcpyStore = useDispatchTaskScrcpyStore();
const visible = ref(false);
/** loading 层展示：打开瞬间显示，短时后自动消失 */
const showLoading = ref(false);
const deviceList = ref<any[]>([]);
const widthSmall = ref(140);
const widthLarge = ref(390);
const scrcpyRefs = ref<Record<string, any>>({});

const sliderList = computed(() => [
  { key: 'attr1', label: $t('netWorkConfig.adjustSize'), min: 120, max: 234 },
]);

function sliderChangeFn(value: number, item: { key: string }) {
  if (item.key === 'attr1') widthSmall.value = value;
  if (item.key === 'attr2') widthLarge.value = value;
}

function handleSliderInput(value: number | string, item: { key: string }) {
  sliderChangeFn(Number(value), item);
}

function registerScrcpyRef(deviceId: number | string, el: any) {
  if (!el) return;
  scrcpyRefs.value[String(deviceId)] = el;
}

/** 每帧批量挂载的设备数，避免同步创建过多组件阻塞主线程 */
const DEVICE_BATCH_SIZE = 5;

/** 分批挂载的代次与 rAF 句柄：关闭/重新打开时使旧批次作废 */
let mountToken = 0;
let mountRaf = 0;

function open(list: any[]) {
  const devices = list || [];
  const token = ++mountToken;
  if (mountRaf) cancelAnimationFrame(mountRaf);

  // ① store 纯数据立即可用（内存操作，极快）
  dispatchScrcpyStore.promotionDrawerActive = true;
  dispatchScrcpyStore.scrcpyRows = [];
  dispatchScrcpyStore.checkDeviceList = devices;
  dispatchScrcpyStore.checkDeviceID = devices.map((item) => item.deviceId);

  // ② 抽屉壳子 + loading 立即展示
  deviceList.value = [];
  visible.value = true;
  showLoading.value = true;

  // ③ 分批挂载设备组件：每帧 DEVICE_BATCH_SIZE 台，避免主线程卡死
  let cursor = 0;
  function mountBatch() {
    mountRaf = 0;
    // 中途被关闭 / 重新打开：停止继续塞设备
    if (token !== mountToken || !visible.value) {
      if (token === mountToken) showLoading.value = false;
      return;
    }
    const batch = devices.slice(cursor, cursor + DEVICE_BATCH_SIZE);
    if (batch.length === 0) {
      showLoading.value = false;
      return;
    }
    deviceList.value.push(...batch);
    cursor += DEVICE_BATCH_SIZE;
    mountRaf = requestAnimationFrame(mountBatch);
  }
  mountRaf = requestAnimationFrame(mountBatch);
}

onBeforeUnmount(() => {
  mountToken++;
  if (mountRaf) cancelAnimationFrame(mountRaf);
});

function close() {
  mountToken++;
  if (mountRaf) {
    cancelAnimationFrame(mountRaf);
    mountRaf = 0;
  }
  visible.value = false;
  showLoading.value = false;
  deviceList.value = [];
  scrcpyRefs.value = {};
  dispatchScrcpyStore.scrcpyRows = [];
  dispatchScrcpyStore.visibleAPK = false;
  dispatchScrcpyStore.visibleResolutionRatio = false;
  dispatchScrcpyStore.visibleLocationForm = false;
  dispatchScrcpyStore.clearActivityScrcpyContext();
  emit('close-promotion');
}

function isBatchChecked(item: any) {
  return item.check || dispatchScrcpyStore.largeDeviceIds.has(item.deviceId);
}

async function setScropt(params: Record<string, any>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各设备投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = dispatchScrcpyStore.checkDeviceList
      .filter((item) => isBatchChecked(item))
      .map((item: any) => ({
        deviceId: item.deviceId,
        name: String(item.deviceName ?? item.deviceNum ?? item.deviceId),
      }));
    const result = await captureGroupScreenshots(
      targets,
      (deviceId) => scrcpyRefs.value[String(deviceId)],
    );
    if (!result.downloaded) {
      ElMessage.warning($t('scrcpy.screenshotFailed'));
    } else if (result.failed.length > 0) {
      ElMessage.warning(
        $t('scrcpy.groupScreenshotFailed', {
          count: result.failed.length,
          names: `${result.failed.slice(0, 3).join(', ')}${result.failed.length > 3 ? '...' : ''}`,
        }),
      );
    }
    return;
  }

  dispatchScrcpyStore.checkDeviceList.forEach((item) => {
    if (
      item.check ||
      (item.deviceId != null &&
        dispatchScrcpyStore.largeDeviceIds.has(item.deviceId))
    ) {
      const ref = scrcpyRefs.value[String(item.deviceId)];
      ref?.scrcpyCustomizeFn?.(params.operation, params);
    }
  });
}

function batchRefreshSuccess(params: Record<string, any>) {
  dispatchScrcpyStore.checkDeviceList.forEach((item) => {
    if (
      item.check ||
      (item.deviceId != null &&
        dispatchScrcpyStore.largeDeviceIds.has(item.deviceId))
    ) {
      const ref = scrcpyRefs.value[String(item.deviceId)];
      ref?.handleHoverRefreshSuccess();
    }
  });
}

defineExpose({ open, close });
</script>

<template>
  <el-drawer
    v-model="visible"
    class="network-test-drawer"
    size="80%"
    :title="$t('dispatchCenter.ScrcpyDrawer.title')"
    destroy-on-close
    @close="close"
  >
    <div class="slider-list">
      <div v-for="item in sliderList" :key="item.key" class="slider-item">
        <div class="label">{{ item.label }}</div>
        <el-slider
          :min="item.min"
          :max="item.max"
          :model-value="item.key === 'attr1' ? widthSmall : widthLarge"
          @input="handleSliderInput($event, item)"
        />
      </div>
    </div>

    <!-- 设备内容区 -->
    <div class="network-test-wrap">
      <template v-for="item in deviceList" :key="item.deviceId">
      <LiteScreen
        v-if="resolveViewerKind(item as any) !== 'vmaos'"
        :device="item"
        :width-small="widthSmall"
        :width-large="widthLarge"
      />
      <ScrcpyAll
        v-else
        :ref="(el) => registerScrcpyRef(item.deviceId, el)"
        class="scrcpy-item"
        :device="item"
        :show-checkbox="false"
        :show-operation-tab="true"
        :width-small="widthSmall"
        :width-large="widthLarge"
        :is-dispatch-center="true"
        @set-scropt="setScropt"
        :batch-scrcpy-refresh="batchRefreshSuccess"
        teleport-to=".network-test-wrap"
      />
      </template>
    </div>

    <!-- 打开瞬间 loading 遮罩（短暂过渡后自动消失） -->
    <div v-if="showLoading" class="drawer-loading-mask">
      <div class="drawer-loading-content">
        <div class="drawer-loading-spinner"></div>
        <div class="drawer-loading-text">
          {{ $t('dispatchCenter.ScrcpyDrawer.loading') }}
        </div>
      </div>
    </div>

    <UploadApk
      :visible="dispatchScrcpyStore.visibleAPK"
      page-type="dispatchScrcpyStore"
      @close="dispatchScrcpyStore.closeModal('visibleAPK')"
    />
    <ResolutionRatio
      :visible="dispatchScrcpyStore.visibleResolutionRatio"
      page-type="accountScrcpy"
      @close="dispatchScrcpyStore.closeModal('visibleResolutionRatio')"
      @set-scropt="setScropt"
    />
    <LocationForm
      :visible="dispatchScrcpyStore.visibleLocationForm"
      page-type="accountScrcpy"
      @close="dispatchScrcpyStore.closeModal('visibleLocationForm')"
    />
  </el-drawer>
</template>
<style scoped lang="scss">
.slider-list {
  display: flex;
  align-items: center;
  padding: 0 12px 12px;
  border-bottom: 1px solid var(--el-border-color-light);
}

.slider-item {
  display: flex;
  flex: 1;
  align-items: center;
  max-width: 330px;
}

.label {
  margin-right: 12px;
  white-space: nowrap;
}

.network-test-wrap {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  gap: 20px 15px;
  max-height: calc(100% - 64px);
  padding: 20px;
  overflow-y: auto;
 :deep(.screen_casting) {
    top: 0 !important;
  }
}

.scrcpy-item {
  border-radius: var(--el-border-radius-base);
}

.drawer-loading-mask {
  position: absolute;
  inset: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-bg-color);
}

.drawer-loading-content {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
}

.drawer-loading-spinner {
  width: 40px;
  height: 40px;
  border: 3px solid var(--el-border-color-light);
  border-top-color: var(--el-color-primary);
  border-radius: 50%;
  animation: drawer-spin 0.8s linear infinite;
}

@keyframes drawer-spin {
  to {
    transform: rotate(360deg);
  }
}

.drawer-loading-text {
  font-size: 14px;
  color: var(--el-text-color-secondary);
}
</style>

<style lang="scss">
.network-test-drawer .el-drawer__header{
  padding: var(--el-drawer-padding-primary);
  margin: 0;
}
/* el-drawer 使用 Teleport 渲染到 body，scoped 选择器无法穿透，必须用全局样式 */
.network-test-drawer .el-drawer__body {
  padding-top: 0;
}
</style>
