<script lang="ts" setup>
import { nextTick } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import {
  patchProjectionDeviceUpdate,
  refreshProjectionDevices,
} from '#/api/projection-matrix';
import AppIcon from '#/components/AppIcon/index.vue';
import {
  useAiboxPowerBatchStore,
  useProjectionMatrixStore,
} from '#/store';
import { isDeviceUpdateRowOk } from '#/utils/device-update-response';

const props = defineProps<{
  device: Record<string, any>;
  /** 开机/重启过渡中：置灰并禁用关机/开机/重启，刷新仍可用 */
  powering?: boolean;
}>();

const emit = defineEmits([
  'refresh-success',
  'option-after-device-status',
  'powerTransition',
]);

const projectionStore = useProjectionMatrixStore();
const powerBatchStore = useAiboxPowerBatchStore();

const menuItems = [
  { key: 'SHUTDOWN', title: 'scrcpy.shutdown', icon: 'icon-guanjioff' },
  { key: 'POWER_ON', title: 'scrcpy.powerOn', icon: 'icon-guanjion' },
  { key: 'RESTART', title: 'scrcpy.restart', icon: 'icon-zhongqi' },
  { key: 'REFRESH', title: 'scrcpy.refresh', icon: 'icon-shuaxin' },
];

function updateDeviceStatus(deviceId: number | string, operation: string) {
  projectionStore.checkDeviceList.forEach((el: any) => {
    if (el.deviceId === deviceId) {
      el.deviceStatus = operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
    }
  });
}

function patchSuiteRow(operation: string) {
  let row: any = null;
  projectionStore.treeDeviceList.some((suite: any) => {
    if (props.device?.suiteName?.includes?.(suite.suiteName)) {
      row = suite.deviceList?.find(
        (ele: any) => ele.deviceId === props.device?.deviceId,
      );
      return row !== undefined;
    }
    return false;
  });
  if (row?.deviceId) {
    row.deviceStatus = operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
  }
}

function isActionDisabled(key: string) {
  return props.powering === true && key !== 'REFRESH';
}

async function oneClick(operation: string) {
  if (isActionDisabled(operation)) return;
  const deviceId = props.device?.deviceId;
  if (deviceId === undefined || deviceId === null) return;
  if (operation === 'POWER_ON' && powerBatchStore.isLocked) {
    ElMessage.warning($t('powerBatch.operationInProgress'));
    return;
  }

  if (operation === 'REFRESH') {
    try {
      await refreshProjectionDevices([deviceId]);
      emit('refresh-success');
      ElMessage.success($t('common.operationSuccess'));
    } catch {
      // 错误提示由请求拦截器处理
    }
    return;
  }

  // 开机/重启：接口耗时长，先通知父级展示过渡态（关机保持原逻辑）
  const isPowerCycle = operation === 'POWER_ON' || operation === 'RESTART';
  if (isPowerCycle) emit('powerTransition', operation);

  try {
    const isPowerOn = operation === 'POWER_ON';
    const res: any = await patchProjectionDeviceUpdate(
      [deviceId],
      { operation },
      isPowerOn ? { acceptWarn: true } : undefined,
    );
    if (isPowerOn && res?.data?.batchId) {
      if (res?.code !== 200 && res?.msg) {
        ElMessage.warning(res.msg);
      }
      powerBatchStore.startBatch(
        {
          batchId: String(res.data.batchId),
          total: Number(res.data.total) || 1,
          deviceIds: Array.isArray(res.data.deviceIds)
            ? res.data.deviceIds.map(String)
            : [String(deviceId)],
        },
        { rows: [props.device] },
      );
      return;
    }
    if (res?.code === 601) {
      ElMessage.error(res?.msg || $t('common.operationFailed'));
      return;
    }
    if (!isDeviceUpdateRowOk(res, deviceId)) {
      return;
    }
    ElMessage.success($t('common.operationSuccess'));
    updateDeviceStatus(deviceId, operation);
    await nextTick();
    if (projectionStore.toggleMode) {
      patchSuiteRow(operation);
    } else if (operation === 'SHUTDOWN') {
      // 开机/重启会 emit refresh-success，由外层 refreshSuccess 统一刷新矩阵列表
      // （/workstation/matrix/page 只请求一次）；关机没有后续事件，需自行刷新。
      await projectionStore.getMatrixChipList({ silent: true });
    }
    // 开机/重启后刷新画面；关机不触发（避免误重连）
    if (operation === 'POWER_ON' || operation === 'RESTART') {
      emit('refresh-success');
    }

    if (['SHUTDOWN', 'POWER_ON', 'RESTART'].includes(operation)) {
      emit(
        'option-after-device-status',
        operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE',
      );
    }
  } catch {
    // 错误提示由请求拦截器处理
  } finally {
    if (isPowerCycle) emit('powerTransition', '');
  }
}
</script>

<template>
  <ul class="hover-header">
    <li v-for="item in menuItems" :key="item.key">
      <el-tooltip placement="top" :show-after="120" :content="$t(item.title)">
        <AppIcon
          class="icon iconfont"
          :class="{ 'is-disabled': isActionDisabled(item.key) }"
          :name="item.icon"
          @click.stop="oneClick(item.key)"
        />
      </el-tooltip>
    </li>
  </ul>
</template>

<style lang="less" scoped>
.hover-header {
  align-items: center;
  display: none;
  left: 0;
  position: absolute;
  top: 0;
  width: 100%;
  z-index: 99;
  padding-top: 4px;

  li {
    display: flex;
    flex: 1;
    justify-content: center;
  }

  .iconfont {
    cursor: pointer;
  }

  .iconfont.is-disabled {
    color: #c0c4cc !important;
    cursor: not-allowed;
    opacity: 0.55;
    pointer-events: none;
  }

  .iconfont:hover {
    color: #40a9ff;
  }

  .icon-guanjioff {
    color: rgb(155, 155, 155);
  }

  .icon-guanjion {
    color: rgb(123, 181, 128);
  }

  .icon-zhongqi {
    color: rgb(85, 156, 195);
  }

  .icon-shuaxin {
    color: rgb(112, 151, 220);
  }
}
</style>
