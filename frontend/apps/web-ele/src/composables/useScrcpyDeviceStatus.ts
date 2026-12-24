import type { ComputedRef } from 'vue';

import type { DeviceUpdateRequestConfig } from '#/api/core/device';

import { patchProjectionDeviceUpdate } from '#/api/projection-matrix';
import { isDeviceUpdateRowOk } from '#/utils/device-update-response';
import {
  applyDeviceStatusAfterPowerOp,
  isDevicePowerOp,
} from '#/utils/sync-device-power-status';

type DeviceRow = Record<string, any>;

export interface UseScrcpyDeviceStatusOptions {
  /** 是否处于投屏矩阵场景 */
  isProjectionMatrix: ComputedRef<boolean>;
  /** 投屏矩阵场景：resolveDeviceIdsForUpdate 属性值 */
  resolveDeviceIdsForUpdate?: () => unknown[];
  /** 投屏矩阵 store */
  projectionMatrixStore: {
    scrcpyRows: Array<Record<string, any>>;
    largeDeviceIds: Set<number | string>;
    checkDeviceList: Array<Record<string, any>>;
    treeDeviceList: Array<Record<string, any>>;
    toggleMode: boolean;
  };
  /** 社媒推广 store */
  promotionStore: {
    scrcpyRows: Array<Record<string, any>>;
    largeDeviceIds: Set<number | string>;
    checkDeviceList: Array<Record<string, any>>;
    resolveCheckedDeviceIds: () => Array<number | string>;
    /** 用于自定义弹窗状态 */
    [key: string]: any;
  };
  /** 当前设备 */
  device: ComputedRef<DeviceRow>;
  /** 父组件注入的 updateDetailStatus 回调 */
  updateDetailStatus?: (params: Record<string, any>, res: unknown) => void;
}

export function useScrcpyDeviceStatus(options: UseScrcpyDeviceStatusOptions) {
  const {
    isProjectionMatrix,
    resolveDeviceIdsForUpdate,
    projectionMatrixStore,
    promotionStore,
    device,
    updateDetailStatus,
  } = options;

  async function patchDeviceUpdate(
    data: Record<string, any>,
    config?: DeviceUpdateRequestConfig,
  ) {
    const deviceIds = resolveDeviceIdsForUpdate
      ? resolveDeviceIdsForUpdate()
      : promotionStore.resolveCheckedDeviceIds();
    return patchProjectionDeviceUpdate(
      deviceIds as (number | string)[],
      data,
      config,
    );
  }

  function patchProjectionSuiteRowFromWebAdb(
    ele: DeviceRow,
    operation: string,
  ) {
    let row: any = null;
    projectionMatrixStore.treeDeviceList.some((suite: any) => {
      if (ele.suiteName?.includes?.(suite.suiteName)) {
        row = suite.deviceList?.find((d: any) => d.deviceId === ele.deviceId);
        return !!row;
      }
      return false;
    });
    if (row?.deviceId) {
      row.deviceStatus = operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
    }
  }

  function updateProjectionCheckedStatus(
    operation: string,
    updateRes: unknown,
  ) {
    if (!isProjectionMatrix.value) return;
    const nextStatus = operation === 'SHUTDOWN' ? 'OFFLINE' : 'ONLINE';
    projectionMatrixStore.checkDeviceList.forEach((el: any) => {
      const touched =
        el.check || (el.deviceId != null && projectionMatrixStore.largeDeviceIds.has(el.deviceId));
      if (!touched) return;
      if (!isDeviceUpdateRowOk(updateRes, el.deviceId)) return;
      el.deviceStatus = nextStatus;
      if (projectionMatrixStore.toggleMode) {
        patchProjectionSuiteRowFromWebAdb(el, operation);
      }
    });
  }

  /** 账号/数据中心/网络检测：同步 promotion store 与当前投屏 device（对齐旧 inject updateDetailStatus） */
  function updatePromotionDeviceStatus(operation: string, updateRes: unknown) {
    if (isProjectionMatrix.value || !isDevicePowerOp(operation)) return;

    const deviceIds = promotionStore.resolveCheckedDeviceIds();
    const rows: Array<Record<string, any>> = [
      ...promotionStore.checkDeviceList,
      ...promotionStore.scrcpyRows.filter((r) => r?.deviceId),
    ];
    if (device.value?.deviceId) {
      rows.push(device.value as Record<string, any>);
    }

    applyDeviceStatusAfterPowerOp(rows, operation, updateRes, {
      deviceIds,
      shouldUpdate: (row) => {
        if (!row?.deviceId) return false;
        return (
          !!row.check || promotionStore.largeDeviceIds.has(row.deviceId) ||
          row.deviceId == device.value?.deviceId
        );
      },
    });

    updateDetailStatus?.(
      {
        operation,
        deviceIds,
      },
      updateRes,
    );
  }

  return {
    patchDeviceUpdate,
    patchProjectionSuiteRowFromWebAdb,
    updateProjectionCheckedStatus,
    updatePromotionDeviceStatus,
  };
}
