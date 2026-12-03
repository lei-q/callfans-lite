<script lang="ts" setup>
import { computed, nextTick, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import UploadApk from '#/components/upload/apk/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import {
  batchRunCloudAction,
  resolveCloudDeviceId,
} from '#/utils/cloud-script';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';

const emit = defineEmits<{
  (event: 'close-promotion'): void;
}>();

const promotionStore = useAccountPromotionScrcpyStore();
const visible = ref(false);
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

function open(list: any[]) {
  // 对齐老项目：仅渲染设备列表，打开时不写入批量勾选状态
  deviceList.value = list || [];
  promotionStore.checkDeviceList = list;
  promotionStore.checkDeviceID = list.map((item) => item.deviceId);
  promotionStore.scrcpyRows = [];
  visible.value = true;
}

async function close() {
  // 先清除 scrcpyRows 触发 Teleport 撤出，再关闭 drawer，避免 destroy-on-close 销毁 DOM 后 Teleport 报错
  promotionStore.scrcpyRows = [];
  promotionStore.visibleAPK = false;
  promotionStore.visibleResolutionRatio = false;
  promotionStore.visibleLocationForm = false;
  promotionStore.checkDeviceList = [];
  await nextTick();
  visible.value = false;
  deviceList.value = [];
  scrcpyRefs.value = {};
  emit('close-promotion');
}

/**
 * 群控统一入口：云机走 batchRunCloudAction（内部按 op 路由截图/script），
 * 真机逐个 WebSocket 下发，两者 Promise.all 并行执行。
 */
async function setScropt(params: Record<string, any>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各设备投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = promotionStore.checkDeviceList
      .filter(
        (item: any) =>
          item.check || promotionStore.largeDeviceIds.has(item.deviceId),
      )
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

  const cloudDevIds: string[] = [];
  const realDevices: typeof promotionStore.checkDeviceList = [];
  const failedNames: string[] = [];

  // ① 分拣：云机 vs 真机
  for (const item of promotionStore.checkDeviceList) {
    const checked =
      item.check ||
      (item.deviceId != null &&
        promotionStore.largeDeviceIds.has(item.deviceId));
    if (!checked) continue;

    const viewer = resolveViewerKind(item as any);
    if (viewer === 'vmaos') {
      const id = resolveCloudDeviceId(item as any);
      if (id) cloudDevIds.push(id);
      else failedNames.push((item as any).deviceName || String(item.deviceId));
    } else {
      realDevices.push(item);
    }
  }

  // ② 云机 / 真机 并行执行，互不等待
  const cloudPromise =
    cloudDevIds.length > 0
      ? batchRunCloudAction(cloudDevIds, op, params).catch((err) => {
          console.error(`[网络推广群控] 云机批量请求异常 (${op}):`, err);
          return null;
        })
      : Promise.resolve(null);

  const realPromise =
    realDevices.length > 0
      ? (async () => {
          for (const item of realDevices) {
            const ref = scrcpyRefs.value[String(item.deviceId)];
            if (ref && typeof ref.scrcpyCustomizeFn === 'function') {
              try {
                await ref.scrcpyCustomizeFn(op, params);
              } catch (err) {
                failedNames.push((item as any).deviceName || String(item.deviceId));
                console.error(`[网络推广群控] 真机 ${item.deviceId} 操作失败:`, err);
              }
            }
          }
        })()
      : Promise.resolve();

  const [cloudResult] = await Promise.all([cloudPromise, realPromise]);

  // ③ 云机失败汇总
  if (cloudDevIds.length > 0) {
    if (!cloudResult) {
      failedNames.push(
        ...cloudDevIds.map((id) => {
          const d = promotionStore.checkDeviceList.find(
            (x) => resolveCloudDeviceId(x as any) === id,
          );
          return String((d as any)?.deviceName ?? id);
        }),
      );
    } else if (cloudResult.successCount === 0 && cloudDevIds.length > 0) {
      console.warn(`[网络推广群控] 操作 ${op} 无云机实现，跳过 ${cloudDevIds.length} 台云机`);
    } else {
      for (const r of cloudResult.deviceResults) {
        if (r.success === false || r.status === -1 || r.status === -2 || r.status === -3) {
          const name =
            promotionStore.checkDeviceList.find(
              (d) => resolveCloudDeviceId(d as any) === r.deviceId,
            )?.deviceName || String(r.deviceId);
          failedNames.push(name);
        }
      }
    }
  }

  // ④ 汇总
  if (failedNames.length > 0) {
    ElMessage.warning(
      $t('scrcpy.groupOperationFailed', {
        count: failedNames.length,
        names: `${failedNames.slice(0, 3).join(', ')}${failedNames.length > 3 ? '...' : ''}`,
      }),
    );
  }
}

function batchRefreshSuccess(params: Record<string, any>) {
  promotionStore.checkDeviceList.forEach((item) => {
    if (
      item.check ||
      (item.deviceId != null &&
        promotionStore.largeDeviceIds.has(item.deviceId))
    ) {
      const ref = scrcpyRefs.value[String(item.deviceId)];
      ref?.handleHoverRefreshSuccess();
    }
  });
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    class="network-test-drawer"
    size="80%"
    :title="$t('netWorkConfig.networkTest')"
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
    <div class="network-test-wrap">
      <template v-for="item in deviceList" :key="item.deviceId">
      <!-- Lite：真机/ARM 设备走本机 adb 的 LiteScreen（与投屏矩阵同一套），云机仍用原播放器 -->
      <LiteScreen
        v-if="resolveViewerKind(item as any) !== 'vmaos'"
        :device="item"
        auto-url="https://ping0.cc/"
        :width-small="widthSmall"
        :width-large="widthLarge"
      />
      <ScrcpyAll
        v-else
        :ref="(el) => registerScrcpyRef(item.deviceId, el)"
        class="scrcpy-item"
        :device="item"
        :show-checkbox="false"
        :auto-go-url="true"
        :show-operation-tab="true"
        :width-small="widthSmall"
        :width-large="widthLarge"
        @set-scropt="setScropt"
        :batch-scrcpy-refresh="batchRefreshSuccess"
        teleport-to=".network-test-wrap"
      />
      </template>
    </div>

    <UploadApk
      :visible="promotionStore.visibleAPK"
      page-type="accountScrcpy"
      @close="promotionStore.closeModal('visibleAPK')"
    />
    <ResolutionRatio
      :visible="promotionStore.visibleResolutionRatio"
      page-type="accountScrcpy"
      @close="promotionStore.closeModal('visibleResolutionRatio')"
      @set-scropt="setScropt"
    />
    <LocationForm
      :visible="promotionStore.visibleLocationForm"
      page-type="accountScrcpy"
      @close="promotionStore.closeModal('visibleLocationForm')"
    />
  </el-drawer>
</template>
<style></style>

<style scoped lang="scss">
.network-test-drawer {
  :deep(.el-drawer__body) {
   margin-bottom: 15px;
  }
}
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
  border-radius: 4px;
}
</style>
