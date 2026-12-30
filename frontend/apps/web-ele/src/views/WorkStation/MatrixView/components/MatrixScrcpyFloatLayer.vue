<script setup lang="ts">
import type { MatrixViewContext } from '../composables/useMatrixView';

import { computed, inject, onBeforeUnmount, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import { useMatrixScrcpyFloatStore } from '#/store';
import {
  batchRunCloudAction,
  resolveCloudDeviceId,
} from '#/utils/cloud-script';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';

const ctx = inject<MatrixViewContext>('matrixView')!;
const { scrcpyFloats, closeScrcpyFloat } = ctx;

const floatStore = useMatrixScrcpyFloatStore();

const floats = computed(() => scrcpyFloats.value);

/** 已写入过初始位置的设备，避免后续新增浮窗时重排索引、覆盖老浮窗位置 */
const seeded = new Set<string>();

/** 浮窗 Scrcpy 实例（对齐投屏矩阵大屏 ScrcpyList.scrcpyRefs） */
const scrcpyRefs = ref<Record<string, InstanceType<typeof ScrcpyAll> | null>>(
  {},
);

function setScrcpyRef(
  deviceId: string | number,
  el: Element | InstanceType<typeof ScrcpyAll> | null,
) {
  const key = String(deviceId);
  if (el) scrcpyRefs.value[key] = el as InstanceType<typeof ScrcpyAll>;
  else delete scrcpyRefs.value[key];
}

/**
 * 分辨率等：浮窗批量下发（云机走 batchRunCloudAction 一次覆盖全部，真机逐个 WebSocket，两者并行）
 */
async function setScropt(params: Record<string, any>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各浮窗投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = floats.value.map((f: any) => ({
      deviceId: f.deviceId,
      name: String(f.deviceName ?? f.deviceNum ?? f.deviceId),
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
  const realDevices = [] as typeof floats.value;
  const failedNames: string[] = [];

  // ① 分拣：云机 vs 真机
  for (const f of floats.value) {
    const viewer = resolveViewerKind(f as any);
    if (viewer === 'vmaos') {
      const id = resolveCloudDeviceId(f as any);
      if (id) cloudDevIds.push(id);
      else failedNames.push(String((f as any).deviceName ?? f.deviceNum ?? f.deviceId));
    } else {
      realDevices.push(f);
    }
  }

  // ② 云机 / 真机 并行执行，互不等待
  const cloudPromise =
    cloudDevIds.length > 0
      ? batchRunCloudAction(cloudDevIds, op, params).catch((err) => {
          console.error(`[群控浮窗] 云机批量请求异常 (${op}):`, err);
          return null;
        })
      : Promise.resolve(null);

  const realPromise =
    realDevices.length > 0
      ? (async () => {
          for (const f of realDevices) {
            const scrcpy = scrcpyRefs.value[String(f.deviceId)];
            if (scrcpy && typeof scrcpy.scrcpyCustomizeFn === 'function') {
              try {
                await scrcpy.scrcpyCustomizeFn(op, params);
              } catch (err) {
                failedNames.push(String(f.deviceNum ?? f.deviceId));
                console.error(`[群控浮窗] 真机 ${f.deviceId} 操作失败:`, err);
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
          const f = floats.value.find(
            (x) => resolveCloudDeviceId(x as any) === id,
          );
          return String(f?.deviceNum ?? id);
        }),
      );
    } else if (cloudResult.successCount === 0 && cloudDevIds.length > 0) {
      console.warn(`[群控浮窗] 操作 ${op} 无云机实现，跳过 ${cloudDevIds.length} 台云机`);
    } else {
      for (const item of cloudResult.deviceResults) {
        if (item.success === false || item.status === -1 || item.status === -2 || item.status === -3) {
          const name = String(
            floats.value.find(
              (f) => resolveCloudDeviceId(f as any) === item.deviceId,
            )?.deviceNum ?? item.deviceId,
          );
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

defineExpose({ setScropt });

/**
 * 浮窗以大屏形态渲染，状态写入独立的 matrixScrcpyFloatStore（不再复用 projectionMatrixStore）。
 * 同步 floats → store.scrcpyRows；仅给「新出现」的设备写初始位置，老浮窗保持不动。
 */
watch(
  floats,
  (list) => {
    const rows = list.map((f) => ({
      deviceId: f.deviceId,
      chipCode: f.chipCode,
      deviceType: f.deviceType,
      deviceIp: f.deviceIp,
      deviceNum: f.deviceNum,
      connIp: f.connIp,
      deviceStatus: f.deviceStatus,
      shared: f.shared === true,
      sharedOwnerNodeName: f.sharedOwnerNodeName,
      readonly: f.readonly === true,
      check: true,
    }));
    // 与投屏矩阵大屏一致：scrcpyRows + checkDeviceList，供安装/位置等走浮窗自己的 store
    floatStore.scrcpyRows = rows as any;
    // checkDeviceList 与 scrcpyRows 必须是独立数组；且原地 splice 以保持数组引用不变
    // （WebAdb 在 setup 时按引用捕获，重新赋值会让状态更新失效）
    floatStore.checkDeviceList.splice(
      0,
      floatStore.checkDeviceList.length,
      ...rows.map((row) => ({ ...row })),
    );

    list.forEach((f, i) => {
      const key = String(f.deviceId);
      if (seeded.has(key)) return;
      seeded.add(key);
      floatStore.setDragPosition(i, f.left, f.top);
    });
    for (const key of [...seeded]) {
      if (!list.some((f) => String(f.deviceId) === key)) seeded.delete(key);
    }
  },
  { immediate: true, deep: true },
);

/**
 * 组件自带关闭按钮走 closeLarge（改 scrcpyRows）。
 * 浮窗侧反向监听：若某设备已不在 store.scrcpyRows，则同步关闭页面浮窗。
 */
watch(
  () => floatStore.scrcpyRows.map((r) => r.deviceId).join(','),
  () => {
    const alive = new Set(floatStore.scrcpyRows.map((r) => String(r.deviceId)));
    floats.value
      .filter((f) => !alive.has(String(f.deviceId)))
      .forEach((f) => closeScrcpyFloat(f.deviceId));
  },
);

onBeforeUnmount(() => {
  floatStore.resetState();
  scrcpyRefs.value = {};
});

function resolveDeviceIds() {
  return floats.value.map((f) => f.deviceId);
}

const floatDevices = computed(() =>
  floats.value.map((f) => ({
    deviceId: f.deviceId,
    chipCode: f.chipCode,
    deviceType: f.deviceType,
    deviceIp: f.deviceIp,
    deviceNum: f.deviceNum,
    connIp: f.connIp,
    deviceStatus: f.deviceStatus,
    shared: f.shared === true,
    sharedOwnerNodeName: f.sharedOwnerNodeName,
    readonly: f.readonly === true,
    check: true,
  })),
);
</script>

<template>
  <div class="matrix-scrcpy-float-layer">
    <template v-for="item in floatDevices" :key="`${item.deviceId}-float`">
    <LiteScreen
      v-if="resolveViewerKind(item as any) !== 'vmaos'"
      :device="item"
      start-large
      @large-close="closeScrcpyFloat(item.deviceId)"
    />
    <ScrcpyAll
      v-else
      :ref="(el) => setScrcpyRef(item.deviceId, el as any)"
      :device="item"
      :resolve-device-ids-for-update="resolveDeviceIds"
      matrix-float-mode
      :is-header-btn="false"
      :show-checkbox="false"
      :show-operation-tab="true"
      :show-operating-placeholder="false"
      :width-large="390"
      :show-live-manage="true"
      :max-large-screens="2"
      teleport-to="body"
    />
    </template>
  </div>
</template>

<style lang="scss" scoped>
.matrix-scrcpy-float-layer {
  position: fixed;
  inset: 0;
  z-index: 3000;
  pointer-events: none;
}
</style>
