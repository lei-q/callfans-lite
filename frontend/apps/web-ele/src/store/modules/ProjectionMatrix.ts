import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';
import { defineStore } from 'pinia';

import { takeMatrixHandoff } from '#/store/modules/AccountPromotionScrcpy';

import {
  deleteProjectionCacheClearApi,
  getProjectionCacheQueryApi,
  patchProjectionDeviceUpdate,
  postProjectionDeviceOpenAppApi,
  refreshProjectionDevices,
} from '#/api';
import { getWorkstationMatrixPageApi } from '#/api/core/workstation';
import {
  mapMatrixChips,
  MATRIX_PAGE_SIZE,
} from '#/views/WorkStation/MatrixView/data';
import type { Chip } from '#/views/WorkStation/MatrixView/data';

import { useAccountPromotionScrcpyStore } from './AccountPromotionScrcpy';

type ProjectionDeviceRow = Record<string, any> & {
  check?: boolean;
  deviceId?: number | string;
  deviceIp?: string;
};

function createRandomNumber() {
  return Number(`${Date.now()}${Math.floor(Math.random() * 100000)}`);
}

function getSwitchCheckInfo() {
  const raw = sessionStorage.getItem('switchCheckInfo');
  if (!raw) {
    return {
      DEVICE_ID: true,
      IP: true,
      rotateNum: 0,
    };
  }
  try {
    return JSON.parse(raw);
  } catch {
    return {
      DEVICE_ID: true,
      IP: true,
      rotateNum: 0,
    };
  }
}

export const useProjectionMatrixStore = defineStore('ProjectionMatrix', {
  state: () => ({
    searchForm: {} as Record<string, any>,
    spinning: false,
    visibleAPK: false,
    visibleResolutionRatio: false,
    visibleLocationForm: false,
    downImg: {} as Record<string, any>,
    currentOperationId: '' as number | string,
    checkDeviceID: [] as Array<number | string>,
    checkDeviceList: [] as ProjectionDeviceRow[],
    checkDeviceListAccount: [] as ProjectionDeviceRow[],
    switchCheckInfo: getSwitchCheckInfo() as Record<string, any>,
    scrcpyRows: [] as ProjectionDeviceRow[],
    focusedDeviceId: '' as number | string,
    /** 最近一次云机群控主控：长时间离开被释放后重连时优先恢复，避免回落到第一台 */
    lastPrimaryDeviceId: '',
    scrcpyCurrentRow: {} as ProjectionDeviceRow,
    taskLogs: [] as Array<Record<string, any>>,
    treeDeviceList: [] as Array<Record<string, any>>,
    toggleMode: false,
    isSmallControl: false,
    realTimeScrcpy: false,
    /** 大屏拖拽位置缓存（按 scrcpyRows 索引），替代 sessionStorage，页面刷新即重置 */
    dragPositions: [] as Array<{ left: string; top: string }>,
    /** 矩阵跳转待消费：deviceIds */
    pendingMatrixDevices: null as null | { deviceIds: string[] },
    /** 矩阵带入展示的设备（点选中后再按 deviceIds 搜索） */
    matrixIncomingDevices: [] as Array<{ deviceId: string }>,
    /** 是否已按矩阵 deviceIds 筛选 */
    matrixFilterActive: false,
    /** 芯片网格数据（/workstation/matrix/page） */
    matrixChips: [] as Chip[],
    /** 芯片网格分页 */
    matrixChipPagination: {
      pageNum: 1,
      pageSize: MATRIX_PAGE_SIZE,
      total: 0,
    },
  }),
  getters: {
    /**
     * 大屏设备 id 集合。
     *
     * 同一设备在不同接口里可能是 number 或 string，这里同时收录原始值与字符串值，
     * 保证 `has(el.deviceId)` 两种类型都能命中，避免大屏判定/关闭失效。
     */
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
    setPendingMatrixDevices(payload: { deviceIds: string[] } | null) {
      this.pendingMatrixDevices = payload;
    },

    consumePendingMatrixDevices() {
      // 新标签页打开时 pinia 是空的，从 sessionStorage 交接数据兜底
      const payload = this.pendingMatrixDevices ?? takeMatrixHandoff('devices');
      this.pendingMatrixDevices = null;
      return payload;
    },

    setSearchForm(payload: Record<string, any>) {
      this.searchForm = payload || {};
    },
    setToggleMode(toggleMode: boolean) {
      this.toggleMode = !!toggleMode;
    },
    /** 大屏由 promotionStore / projectionStore.scrcpyRows 驱动；左侧把设备移出入选列表后须双端清空，否则再选回仍是大屏 */
    pruneLargeScreenIfNotSelected() {
      const promo = useAccountPromotionScrcpyStore();
      const selected = new Set(
        (this.checkDeviceID || []).map((id) => String(id)),
      );
      this.scrcpyRows = this.scrcpyRows.filter((r) =>
        selected.has(String(r.deviceId)),
      );
      promo.scrcpyRows = promo.scrcpyRows.filter((r) =>
        selected.has(String(r.deviceId)),
      );
    },
    setSwitchCheckInfo(payload: Record<string, any>) {
      this.switchCheckInfo = payload || {};
      sessionStorage.setItem(
        'switchCheckInfo',
        JSON.stringify(this.switchCheckInfo),
      );
    },
    resolveCheckedRows(pageType: 'account' | 'default' = 'default') {
      const list =
        pageType === 'account'
          ? this.checkDeviceListAccount
          : this.checkDeviceList;
      return list.filter((el) => {
        return el.check || this.largeDeviceIds.has(String(el.deviceId));
      });
    },
    async getDeviceUpdate(
      params: {
        data: Record<string, any>;
        pageType?: 'account' | 'default';
      },
      config?: { acceptWarn?: boolean },
    ) {
      const pageType = params?.pageType || 'default';
      const raw = params?.data || {};
      const checkedRows = this.resolveCheckedRows(pageType);
      if (checkedRows.some((el) => el.shared)) {
        ElMessage.warning($t('matrixView.message.sharedDeviceOpNotAllowed'));
        return Promise.resolve(null as any);
      }
      const deviceIds = checkedRows
        .map((el) => el.deviceId)
        .filter((id) => id !== undefined && id !== null);
      return patchProjectionDeviceUpdate(deviceIds, raw, config);
    },
    async openApp(params: {
      data: Record<string, any>;
      pageType?: 'account' | 'default';
    }) {
      const pageType = params?.pageType || 'default';
      const data = params?.data || {};
      const checkedRows = this.resolveCheckedRows(pageType);
      if (checkedRows.some((el) => el.shared)) {
        ElMessage.warning($t('matrixView.message.sharedDeviceOpNotAllowed'));
        return Promise.resolve(null as any);
      }
      const deviceNames = checkedRows.map((el) => el.deviceIp).filter(Boolean);
      return postProjectionDeviceOpenAppApi({
        ...data,
        deviceNames,
      });
    },
    /** 芯片网格数据拉取：POST /workstation/matrix/page */
    async getMatrixChipList(params: Record<string, any> = {}) {
      const silent = !!params.silent;
      if (!silent) {
        this.spinning = true;
      }
      const pagination = JSON.parse(JSON.stringify(this.matrixChipPagination));
      const searchForm = JSON.parse(JSON.stringify(this.searchForm || {}));
      try {
        if (searchForm.deviceStatuses) {
          searchForm.deviceStatuses = searchForm.deviceStatuses.toString();
        }
        const body: Record<string, any> = {
          ...searchForm,
          ...params,
          current: pagination.pageNum,
          size: pagination.pageSize,
        };
        delete body.type;
        delete body.silent;
        if (this.matrixFilterActive && this.matrixIncomingDevices.length) {
          body.deviceIds = this.matrixIncomingDevices.map((d) => d.deviceId);
          // .join(',');
        }
        const res: any = await getWorkstationMatrixPageApi(body);
        const records = res?.data?.records || [];
        this.matrixChips = mapMatrixChips(records);
        pagination.total = res?.data?.total ?? 0;
        this.matrixChipPagination = pagination;
      } catch {
        this.matrixChips = [];
        this.matrixChipPagination = {
          pageNum: 1,
          pageSize: MATRIX_PAGE_SIZE,
          total: 0,
        };
      } finally {
        if (!silent) {
          this.spinning = false;
        }
      }
    },
    async refreshDevice() {
      const deviceIds = this.resolveCheckedRows('default')
        .map((el) => el.deviceId)
        .filter((id) => id !== undefined && id !== null);
      return refreshProjectionDevices(deviceIds);
    },
    async getCacheQuery() {
      try {
        const res: any = await getProjectionCacheQueryApi();
        const list = (res?.data ?? []).map((el: Record<string, any>) => ({
          ...el,
          randomId: createRandomNumber(),
        }));
        this.taskLogs = list;
      } catch {
        this.taskLogs = [];
      }
    },
    async delCacheQuery() {
      await deleteProjectionCacheClearApi();
      this.taskLogs = [];
    },
    /** 关闭 Tab / 新会话进入时重置，勿在 KeepAlive 切换时调用 */
    resetSession() {
      this.setSearchForm({});
      this.spinning = false;
      this.visibleAPK = false;
      this.visibleResolutionRatio = false;
      this.visibleLocationForm = false;
      this.currentOperationId = '';
      this.checkDeviceID = [];
      this.checkDeviceList = [];
      this.checkDeviceListAccount = [];
      this.scrcpyRows = [];
      this.focusedDeviceId = '';
      this.lastPrimaryDeviceId = '';
      this.scrcpyCurrentRow = {};
      this.taskLogs = [];
      this.treeDeviceList = [];
      this.toggleMode = false;
      this.isSmallControl = false;
      this.realTimeScrcpy = false;
      // 保留 pendingMatrixDevices：矩阵跳转可能在 remount 前写入，由 consume 负责清空
      this.matrixIncomingDevices = [];
      this.matrixFilterActive = false;
      this.matrixChips = [];
      this.matrixChipPagination = {
        pageNum: 1,
        pageSize: MATRIX_PAGE_SIZE,
        total: 0,
      };

      this.downImg = {};
      sessionStorage.removeItem('switchCheckInfo');
      this.switchCheckInfo = {
        DEVICE_ID: true,
        IP: true,
        rotateNum: 0,
      };
    },

    /** 保存/更新指定索引的大屏拖拽位置 */
    setDragPosition(index: number, left: string, top: string) {
      if (!this.dragPositions[index]) {
        this.dragPositions[index] = { left, top };
      } else {
        this.dragPositions[index] = { left, top };
      }
    },
    /** 读取指定索引的大屏位置，不存在返回 null */
    getDragPosition(index: number) {
      return this.dragPositions[index] ?? null;
    },
    /** 移除指定索引的位置（删除后收缩数组） */
    removeDragPosition(index: number) {
      this.dragPositions.splice(index, 1);
    },
    /** 追加位置到末尾 */
    pushDragPosition(left: string, top: string) {
      this.dragPositions.push({ left, top });
    },
  },
});
