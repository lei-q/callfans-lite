import { defineStore } from 'pinia';

import { updateDeviceApi } from '#/api';

export type DispatchCheckDeviceRow = Record<string, any> & {
  check?: boolean;
  deviceId?: number | string;
  deviceIp?: string;
};

/**
 * 调度中心投屏 / 上传 APK / 分辨率 / 定位弹窗共用状态
 *
 * 对齐 AccountPromotionScrcpy 模式，但排除 Account 特有的
 * syncFromAccountInfo / dismissRouteEmbeddedScrcpy / setPromotionDrawerActive。
 */
export const useDispatchTaskScrcpyStore = defineStore('dispatchTaskScrcpy', {
  state: () => ({
    visibleAPK: false,
    visibleResolutionRatio: false,
    visibleLocationForm: false,
    /** 嵌入大屏场景：与 ScrcpyDrawer 隔离 */
    embeddedVisibleAPK: false,
    embeddedVisibleResolutionRatio: false,
    embeddedVisibleLocationForm: false,
    checkDeviceList: [] as DispatchCheckDeviceRow[],
    checkDeviceID: [] as Array<number | string>,
    scrcpyRows: [] as DispatchCheckDeviceRow[],
    focusedDeviceId: '' as number | string,
    /** ScrcpyDrawer 激活时为 true，防止大屏浮层误触发 */
    promotionDrawerActive: false,
    /** 大屏拖拽位置缓存（按 scrcpyRows 索引），页面刷新即重置 */
    dragPositions: [] as Array<{ left: string; top: string }>,
  }),
  getters: {
    largeDeviceIds(state): Set<number | string> {
      return new Set(
        state.scrcpyRows
          .map((r) => r.deviceId)
          .filter((id): id is number | string => id != null && id !== ''),
      );
    },
  },
  actions: {
    closeModal(key: 'visibleAPK' | 'visibleResolutionRatio' | 'visibleLocationForm') {
      this[key] = false;
    },

    closeEmbeddedModal(
      key:
        | 'embeddedVisibleAPK'
        | 'embeddedVisibleResolutionRatio'
        | 'embeddedVisibleLocationForm',
    ) {
      this[key] = false;
    },

    clearActivityScrcpyContext() {
      this.checkDeviceList = [];
      this.checkDeviceID = [];
      this.scrcpyRows = [];
      this.focusedDeviceId = '';
      this.promotionDrawerActive = false;
    },

    resolveCheckedDeviceIds(): Array<number | string> {
      const rawIds = this.checkDeviceList
        .filter(
          (el) =>
            el?.check ||
            (el?.deviceId != null &&
              this.largeDeviceIds.has(el.deviceId as number | string)),
        )
        .map((el) => el.deviceId)
        .filter((id): id is number | string => id != null && id !== '');
      const ids = [...new Set(rawIds)];
      if (ids.length === 0 && this.scrcpyRows.length > 0) {
        return this.scrcpyRows
          .map((r) => r.deviceId)
          .filter((id): id is number | string => id != null && id !== '');
      }
      return ids;
    },

    async getDeviceUpdate(payload: { data: Record<string, unknown> }) {
      const deviceIds = this.resolveCheckedDeviceIds();
      const raw = (payload.data || {}) as Record<string, any>;
      const body: Record<string, any> = {
        operation: raw.operation ?? raw.name,
        deviceIds,
      };
      if (raw.ratioValue !== undefined) body.ratioValue = raw.ratioValue;
      if (raw.locationReqVo !== undefined) body.locationReqVo = raw.locationReqVo;
      return updateDeviceApi(body as never);
    },

    setDragPosition(index: number, left: string, top: string) {
      this.dragPositions[index] = { left, top };
    },
    getDragPosition(index: number) {
      return this.dragPositions[index] ?? null;
    },
    removeDragPosition(index: number) {
      this.dragPositions.splice(index, 1);
    },
    pushDragPosition(left: string, top: string) {
      this.dragPositions.push({ left, top });
    },
  },
});
