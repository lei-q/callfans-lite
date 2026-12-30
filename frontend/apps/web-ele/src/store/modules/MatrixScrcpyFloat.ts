import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';
import { defineStore } from 'pinia';

import { patchProjectionDeviceUpdate } from '#/api';

type MatrixFloatRow = Record<string, any> & {
  check?: boolean;
  deviceId?: number | string;
  deviceIp?: string;
};

/**
 * 矩阵总览（/WorkStation/MatrixView）浮窗投屏状态。
 *
 * 浮窗以大屏形态复用 ScrcpyAll，但状态必须与投屏矩阵（ProjectionMatrix）隔离：
 * 之前浮窗直接写 projectionMatrixStore.scrcpyRows / checkDeviceList，
 * 会导致矩阵总览切页时把投屏矩阵已选设备清空，而左侧 Chip 仍按 checkDeviceID 高亮。
 */
export const useMatrixScrcpyFloatStore = defineStore('MatrixScrcpyFloat', {
  state: () => ({
    visibleAPK: false,
    visibleResolutionRatio: false,
    visibleLocationForm: false,
    checkDeviceList: [] as MatrixFloatRow[],
    scrcpyRows: [] as MatrixFloatRow[],
    focusedDeviceId: '' as number | string,
    treeDeviceList: [] as Array<Record<string, any>>,
    toggleMode: false,
    isSmallControl: false,
    switchCheckInfo: {
      DEVICE_ID: true,
      IP: true,
      rotateNum: 0,
    } as Record<string, any>,
    /** 大屏拖拽位置缓存（按 scrcpyRows 索引） */
    dragPositions: [] as Array<{ left: string; top: string }>,
  }),
  getters: {
    /** 大屏设备 id 集合：同时收录原始值与字符串值，兼容接口 number / string 差异 */
    largeDeviceIds(state): Set<number | string> {
      const ids = new Set<number | string>();
      for (const row of state.scrcpyRows) {
        const { deviceId } = row;
        if (deviceId === undefined || deviceId === null || deviceId === '') {
          continue;
        }
        ids.add(deviceId);
        ids.add(String(deviceId));
      }
      return ids;
    },
  },
  actions: {
    resolveCheckedRows() {
      return this.checkDeviceList.filter(
        (el) => el.check || this.largeDeviceIds.has(String(el.deviceId)),
      );
    },
    /** 浮窗批量下发（定位等） */
    async getDeviceUpdate(params: { data: Record<string, any> }) {
      const checkedRows = this.resolveCheckedRows();
      if (checkedRows.some((el: any) => el.shared)) {
        ElMessage.warning($t('matrixView.message.sharedDeviceOpNotAllowed'));
        return Promise.resolve(null as any);
      }
      const deviceIds = checkedRows
        .map((el) => el.deviceId)
        .filter((id) => id !== undefined && id !== null);
      return patchProjectionDeviceUpdate(deviceIds, params?.data || {});
    },
    resetState() {
      this.visibleAPK = false;
      this.visibleResolutionRatio = false;
      this.visibleLocationForm = false;
      this.checkDeviceList = [];
      this.scrcpyRows = [];
      this.focusedDeviceId = '';
      this.treeDeviceList = [];
      this.toggleMode = false;
      this.isSmallControl = false;
      this.dragPositions = [];
    },
    /** 保存/更新指定索引的大屏拖拽位置 */
    setDragPosition(index: number, left: string, top: string) {
      this.dragPositions[index] = { left, top };
    },
    getDragPosition(index: number) {
      return this.dragPositions[index] ?? null;
    },
    removeDragPosition(index: number) {
      this.dragPositions.splice(index, 1);
    },
  },
});
