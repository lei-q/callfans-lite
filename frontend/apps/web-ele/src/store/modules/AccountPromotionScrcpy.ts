import { defineStore } from 'pinia';

import { updateDeviceApi } from '#/api';

/**
 * 矩阵总览「下一步操作」改成新标签页打开后，pinia 在目标页是空的。
 * window.open 会复制当前页的 sessionStorage，所以跳转前把 payload 写进去，
 * 这里读一次即删（只消费一次）。
 */
export function writeMatrixHandoff(key: string, payload: unknown) {
  try {
    sessionStorage.setItem(`matrix-next-step:${key}`, JSON.stringify(payload));
  } catch {
    // sessionStorage 不可用时忽略，退化成同页跳转的表现
  }
}

export function takeMatrixHandoff<T = any>(key: string): null | T {
  try {
    const raw = sessionStorage.getItem(`matrix-next-step:${key}`);
    if (!raw) return null;
    sessionStorage.removeItem(`matrix-next-step:${key}`);
    return JSON.parse(raw) as T;
  } catch {
    return null;
  }
}

/**
 * 清掉交接数据。
 * 目标页是 window.open 打开的，sessionStorage 在打开瞬间已复制过去，
 * 原页签清掉不影响目标页；不清的话，回到原页签会再触发一次带入逻辑。
 */
export function clearMatrixHandoff(key: string) {
  try {
    sessionStorage.removeItem(`matrix-next-step:${key}`);
  } catch {
    // 忽略
  }
}

export type PromotionCheckDeviceRow = Record<string, any> & {
  check?: boolean;
  deviceId?: number | string;
  deviceIp?: string;
};

export type PendingMatrixSchedule = {
  deviceIp: string;
  /** 矩阵侧已解析到的账号 id（优先于仅按 IP 回查） */
  accountIds?: Array<number | string>;
  /** 关闭日程抽屉后回到的矩阵路径 */
  returnPath: string;
};

export type PendingMatrixTask = {
  devices: Array<{ deviceId: string; deviceIp?: string }>;
  /** 矩阵异常任务跳转：任务 id，默认选中并以 taskIds 搜索 */
  taskId?: string | number;
  /** 展示用任务名称（查询仍用 taskId） */
  taskName?: string;
};

/** 矩阵账号跳转社媒中心：带账号 id 查询并勾选 */
export type PendingMatrixAccount = {
  accountId: number | string;
};

/**
 * 日程 Promotion 抽屉内投屏 / 上传 APK / 分辨率 / 定位弹窗共用状态（对齐旧 Vuex `store/modules/AccountPromotionScrcpy.js`）。
 */
export const useAccountPromotionScrcpyStore = defineStore('accountPromotionScrcpy', {
  state: () => ({
    visibleAPK: false,
    visibleResolutionRatio: false,
    visibleLocationForm: false,
    /** 嵌入大屏（Account 页浮层）场景：与 LegacyPromotion 抽屉隔离 */
    embeddedVisibleAPK: false,
    embeddedVisibleResolutionRatio: false,
    embeddedVisibleLocationForm: false,
    checkDeviceList: [] as PromotionCheckDeviceRow[],
    checkDeviceID: [] as Array<number | string>,
    scrcpyRows: [] as PromotionCheckDeviceRow[],
    focusedDeviceId: '' as number | string,
    /** LegacyPromotion 抽屉激活时置 true，防止 Account 页面内嵌投屏浮层误触发 */
    promotionDrawerActive: false,
    /** 矩阵「下一步 → 日程看板」待打开参数（跨 KeepAlive 传递，避免 query 丢失） */
    pendingMatrixSchedule: null as null | PendingMatrixSchedule,
    /** 矩阵「下一步 → 任务管理」带入的设备（用户点「选中」后再按 deviceIds 搜索） */
    pendingMatrixTask: null as null | PendingMatrixTask,
    /** 矩阵「下一步 → 数据中心」带入的设备（各 tab 点「选中」后按 deviceIds 搜索） */
    pendingMatrixDataCenter: null as null | PendingMatrixTask,
    /** 矩阵点击账号跳转社媒中心：按账号 id 查询并勾选 */
    pendingMatrixAccount: null as null | PendingMatrixAccount,
    /** 大屏拖拽位置缓存（按 scrcpyRows 索引），替代 sessionStorage，页面刷新即重置 */
    dragPositions: [] as Array<{ left: string; top: string }>,
    /** 小屏操控开关 */
    isSmallControl: false,
    /** 实时投屏开关 */
    realTimeScrcpy: false,
  }),
  getters: {
    largeDeviceIds(state): Set<number | string> {
      return new Set(state.scrcpyRows.map((r) => r.deviceId).filter(Boolean));
    },
  },
  actions: {
    setPendingMatrixSchedule(payload: PendingMatrixSchedule | null) {
      this.pendingMatrixSchedule = payload;
    },

    consumePendingMatrixSchedule() {
      const payload = this.pendingMatrixSchedule ?? takeMatrixHandoff('schedule');
      this.pendingMatrixSchedule = null;
      return payload;
    },

    setPendingMatrixTask(payload: PendingMatrixTask | null) {
      this.pendingMatrixTask = payload;
    },

    consumePendingMatrixTask() {
      const payload = this.pendingMatrixTask ?? takeMatrixHandoff('task');
      this.pendingMatrixTask = null;
      return payload;
    },

    setPendingMatrixDataCenter(payload: PendingMatrixTask | null) {
      this.pendingMatrixDataCenter = payload;
    },

    consumePendingMatrixDataCenter() {
      const payload =
        this.pendingMatrixDataCenter ?? takeMatrixHandoff('dataCenter');
      this.pendingMatrixDataCenter = null;
      return payload;
    },

    setPendingMatrixAccount(payload: PendingMatrixAccount | null) {
      this.pendingMatrixAccount = payload;
    },

    consumePendingMatrixAccount() {
      const payload = this.pendingMatrixAccount ?? takeMatrixHandoff('account');
      this.pendingMatrixAccount = null;
      return payload;
    },

    syncFromAccountInfo(accountInfo: Record<string, any>, accountId?: number | string) {
      const resolvedDeviceIp = accountInfo.deviceIp || accountInfo.connIp;
      const row: PromotionCheckDeviceRow = {
        ...accountInfo,
        deviceId: accountInfo.deviceId,
        deviceIp: resolvedDeviceIp,
        check: true,
        id: accountInfo.id ?? accountInfo.accountId ?? accountId,
      };
      this.checkDeviceList =
        row.deviceId || (row.deviceIp && row.deviceIp !== '-') ? [row] : [];
      this.scrcpyRows = [];
      this.focusedDeviceId = '';
    },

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
      this.isSmallControl = false;
      this.realTimeScrcpy = false;
    },

    setPromotionDrawerActive(val: boolean) {
      this.promotionDrawerActive = val;
    },

    /**
     * 路由离开或 KeepAlive 切走时调用：投屏浮层依赖全局 store，组件 deactivated 时不会 unmount，
     * 若不清理则 fixed 层会叠到其它菜单页上。
     */
    dismissRouteEmbeddedScrcpy() {
      this.clearActivityScrcpyContext();
      this.visibleAPK = false;
      this.visibleResolutionRatio = false;
      this.visibleLocationForm = false;
      this.embeddedVisibleAPK = false;
      this.embeddedVisibleResolutionRatio = false;
      this.embeddedVisibleLocationForm = false;
    },

    /** 仅清矩阵内嵌大屏，不影响账号页日程抽屉 */
    dismissMatrixEmbeddedScrcpy() {
      this.scrcpyRows = [];
      this.embeddedVisibleAPK = false;
      this.embeddedVisibleResolutionRatio = false;
      this.embeddedVisibleLocationForm = false;
    },

    resolveCheckedDeviceIds(): Array<number | string> {
      const rawIds = this.checkDeviceList
        .filter(
          (el) =>
            el?.check ||
            this.largeDeviceIds.has(el?.deviceId),
        )
        .map((el) => el.deviceId)
        .filter((id) => id !== undefined && id !== null);
      const ids = [...new Set(rawIds)];
      if (ids.length === 0 && this.scrcpyRows.length > 0) {
        return this.scrcpyRows.map((r) => r.deviceId).filter((id) => id != null && id !== '') as Array<number | string>;
      }
      return ids;
    },

    async getDeviceUpdate(
      payload: { data: Record<string, unknown> },
      config?: { acceptWarn?: boolean },
    ) {
      const deviceIds = this.resolveCheckedDeviceIds();
      const raw = (payload.data || {}) as Record<string, any>;
      const body: Record<string, any> = {
        operation: raw.operation ?? raw.name,
        deviceIds,
      };
      if (raw.ratioValue !== undefined) body.ratioValue = raw.ratioValue;
      if (raw.locationReqVo !== undefined) body.locationReqVo = raw.locationReqVo;
      return updateDeviceApi(body as never, config);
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
