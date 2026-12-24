import type { AiboxPowerBatchDevice, AiboxPowerBatchView } from '#/api';
import type { DeviceUpdateRequestConfig } from '#/api/core/device';

import { defineStore } from 'pinia';

import { getDevicePowerBatchApi, patchProjectionDeviceUpdate } from '#/api';

/** 单台设备的本地展示信息（名称 / phoneSN / IP） */
export interface PowerBatchDeviceMeta {
  name?: string;
  phoneSN?: string;
  ip?: string;
}

/** PATCH /device/update 的异步批次返回体 */
export interface PowerBatchCreatePayload {
  batchId: string;
  total: number;
  deviceIds: string[];
}

export type PowerBatchPhase =
  | 'expired'
  | 'finished'
  | 'idle'
  | 'running'
  | 'timeout';

export type PowerBatchRetryResult =
  | { code?: number; legacy?: boolean; msg?: string; ok: false; error?: unknown }
  | { code?: number; msg?: string; ok: true };

type PowerBatchRow = Record<string, unknown>;

interface PersistedPowerBatch {
  batchId: string;
  deviceIds: string[];
  deviceMeta: Record<string, PowerBatchDeviceMeta>;
  startedAt: number;
  total: number;
}

interface UpdateResponseShape {
  code?: number;
  data?: null | {
    batchId?: string;
    deviceIds?: Array<number | string>;
    total?: number;
  };
  msg?: string;
}

const STORAGE_KEY = 'projectionMatrix.aiboxPowerBatch';
const POLL_INTERVAL_MS = 1000;
const POLL_MAX_MS = 6 * 60 * 1000;
const BATCH_TTL_MS = 60 * 60 * 1000;

let pollTimer: null | number = null;
let pollInFlight = false;
let pollToken = 0;

function clearPollTimer() {
  if (pollTimer !== null) {
    window.clearTimeout(pollTimer);
    pollTimer = null;
  }
}

function readText(value: unknown): string {
  if (value === null || value === undefined) return '';
  return String(value).trim();
}

function normalizeDeviceIds(ids: unknown): string[] {
  if (!Array.isArray(ids)) return [];
  const result: string[] = [];
  const seen = new Set<string>();
  for (const id of ids) {
    const text = readText(id);
    if (!text || seen.has(text)) continue;
    seen.add(text);
    result.push(text);
  }
  return result;
}

function toUpdateResponse(value: unknown): UpdateResponseShape {
  if (!value || typeof value !== 'object') return {};
  const record = value as Record<string, unknown>;
  const rawData = record.data;
  let data: UpdateResponseShape['data'] = null;
  if (rawData && typeof rawData === 'object') {
    const dataRecord = rawData as Record<string, unknown>;
    data = {
      batchId:
        typeof dataRecord.batchId === 'string' ? dataRecord.batchId : undefined,
      deviceIds: Array.isArray(dataRecord.deviceIds)
        ? (dataRecord.deviceIds as Array<number | string>)
        : undefined,
      total:
        typeof dataRecord.total === 'number' ? dataRecord.total : undefined,
    };
  }
  return {
    code: typeof record.code === 'number' ? record.code : undefined,
    data,
    msg: typeof record.msg === 'string' ? record.msg : undefined,
  };
}

/** 把列表行映射成 deviceId → 展示信息（devices 顺序不稳定，需用 deviceId 关联） */
export function buildPowerBatchMeta(
  rows: PowerBatchRow[] = [],
): Record<string, PowerBatchDeviceMeta> {
  const meta: Record<string, PowerBatchDeviceMeta> = {};
  for (const row of rows || []) {
    if (!row) continue;
    const id = readText(row.deviceId ?? row.id);
    if (!id) continue;
    const fallbackName = [readText(row.chipName), readText(row.conIdx || row.deviceIdx || row.slotNumber)]
      .filter(Boolean)
      .join('-');
    meta[id] = {
      name:
        readText(row.deviceName) ||
        readText(row.deviceAliases) ||
        fallbackName ||
        id,
      phoneSN:
        readText(row.phoneSN) ||
        readText(row.phoneSn) ||
        readText(row.serialNumber),
      ip: readText(row.deviceIp) || readText(row.ip),
    };
  }
  return meta;
}

function readPersisted(): null | PersistedPowerBatch {
  if (typeof sessionStorage === 'undefined') return null;
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedPowerBatch>;
    const batchId = readText(parsed.batchId);
    const deviceIds = normalizeDeviceIds(parsed.deviceIds);
    const startedAt = Number(parsed.startedAt) || 0;
    if (!batchId || !deviceIds.length || !startedAt) return null;
    return {
      batchId,
      deviceIds,
      deviceMeta:
        parsed.deviceMeta && typeof parsed.deviceMeta === 'object'
          ? parsed.deviceMeta
          : {},
      startedAt,
      total: Number(parsed.total) || deviceIds.length,
    };
  } catch {
    return null;
  }
}

function writePersisted(payload: PersistedPowerBatch) {
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(payload));
  } catch {
    // 隐私模式 / 配额满：进度持久化失败不影响轮询
  }
}

function removePersisted() {
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.removeItem(STORAGE_KEY);
  } catch {
    // ignore
  }
}

function createPendingView(
  batchId: string,
  total: number,
  deviceIds: string[],
): AiboxPowerBatchView {
  const now = Date.now();
  const devices: AiboxPowerBatchDevice[] = deviceIds.map((deviceId) => ({
    deviceId,
    state: 'pending',
    reason: null,
    boxMsg: null,
    vmSN: null,
    deviceIp: null,
    updatedAt: now,
  }));
  return {
    batchId,
    total,
    success: 0,
    failed: 0,
    running: 0,
    pending: total,
    status: 'running',
    devices,
  };
}

export const useAiboxPowerBatchStore = defineStore('AiboxPowerBatch', {
  state: () => ({
    visible: false,
    batchId: '',
    total: 0,
    deviceIds: [] as string[],
    deviceMeta: {} as Record<string, PowerBatchDeviceMeta>,
    view: null as AiboxPowerBatchView | null,
    phase: 'idle' as PowerBatchPhase,
    startedAt: 0,
    lastError: '',
    retrying: false,
    finishedTick: 0,
  }),
  getters: {
    /** 进度弹窗未结束前禁用开机按钮 */
    isLocked(state): boolean {
      return state.visible && state.phase === 'running';
    },
    /** 已回填 IP、可投屏的设备数（不能用 success，waitingIp 也计入 success） */
    onlineCount(state): number {
      return (state.view?.devices ?? []).filter(
        (device) => device.state === 'online',
      ).length;
    },
    /** 按请求 deviceIds 顺序稳定展示，并附带本地设备名/phoneSN */
    orderedDevices(
      state,
    ): Array<AiboxPowerBatchDevice & { meta: PowerBatchDeviceMeta }> {
      const list = state.view?.devices ?? [];
      const byId = new Map(list.map((device) => [String(device.deviceId), device]));
      const ordered: Array<
        AiboxPowerBatchDevice & { meta: PowerBatchDeviceMeta }
      > = [];
      const seen = new Set<string>();
      for (const id of state.deviceIds) {
        const device = byId.get(id);
        if (!device) continue;
        seen.add(id);
        ordered.push({ ...device, meta: state.deviceMeta[id] ?? {} });
      }
      for (const device of list) {
        const id = String(device.deviceId);
        if (seen.has(id)) continue;
        ordered.push({ ...device, meta: state.deviceMeta[id] ?? {} });
      }
      return ordered;
    },
  },
  actions: {
    startBatch(
      payload: PowerBatchCreatePayload,
      options?: {
        meta?: Record<string, PowerBatchDeviceMeta>;
        rows?: PowerBatchRow[];
      },
    ) {
      const batchId = readText(payload.batchId);
      if (!batchId) return;
      const deviceIds = normalizeDeviceIds(payload.deviceIds);
      const total = Number(payload.total) || deviceIds.length;
      const meta = options?.meta
        ? { ...options.meta }
        : buildPowerBatchMeta(options?.rows ?? []);

      clearPollTimer();
      pollInFlight = false;
      pollToken += 1;

      this.batchId = batchId;
      this.total = total;
      this.deviceIds = deviceIds;
      this.deviceMeta = meta;
      this.view = createPendingView(batchId, total, deviceIds);
      this.phase = 'running';
      this.startedAt = Date.now();
      this.lastError = '';
      this.retrying = false;
      this.visible = true;

      writePersisted({
        batchId,
        deviceIds,
        deviceMeta: meta,
        startedAt: this.startedAt,
        total,
      });

      void this.poll();
    },

    async poll() {
      if (!this.batchId || this.phase !== 'running' || pollInFlight) return;
      pollInFlight = true;
      const token = ++pollToken;
      const batchId = this.batchId;
      const startedAt = this.startedAt;

      try {
        const res = await getDevicePowerBatchApi(batchId);
        if (token !== pollToken || this.batchId !== batchId) return;
        const data = res?.data;
        if (!data || data.status === 'unknown') {
          this.phase = 'expired';
          this.lastError = '';
          removePersisted();
          this.finishPolling();
          return;
        }
        this.view = data;
        this.lastError = '';
        if (data.status !== 'running') {
          this.phase = 'finished';
          removePersisted();
          this.finishPolling();
          return;
        }
        if (Date.now() - startedAt >= POLL_MAX_MS) {
          this.phase = 'timeout';
          removePersisted();
          this.finishPolling();
          return;
        }
        this.scheduleNextPoll(token);
      } catch (error: unknown) {
        if (token !== pollToken || this.batchId !== batchId) return;
        this.lastError =
          error instanceof Error ? error.message : 'power batch poll failed';
        if (Date.now() - startedAt >= POLL_MAX_MS) {
          this.phase = 'timeout';
          removePersisted();
          this.finishPolling();
          return;
        }
        this.scheduleNextPoll(token);
      } finally {
        if (token === pollToken) pollInFlight = false;
      }
    },

    scheduleNextPoll(token: number) {
      clearPollTimer();
      pollTimer = window.setTimeout(() => {
        pollTimer = null;
        if (token !== pollToken || this.phase !== 'running') return;
        void this.poll();
      }, POLL_INTERVAL_MS);
    },

    finishPolling() {
      clearPollTimer();
      this.finishedTick += 1;
    },

    /** 弹窗关闭 / 路由离开：停止定时器，但保留 sessionStorage 供重新进入恢复 */
    stopPolling() {
      pollToken += 1;
      pollInFlight = false;
      clearPollTimer();
    },

    /** 用户主动关闭弹窗：停止轮询并清空进度与持久化 */
    close() {
      this.stopPolling();
      removePersisted();
      this.visible = false;
      this.batchId = '';
      this.total = 0;
      this.deviceIds = [];
      this.deviceMeta = {};
      this.view = null;
      this.phase = 'idle';
      this.startedAt = 0;
      this.lastError = '';
      this.retrying = false;
    },

    /** 重新进入页面时恢复未结束的批次（后端批次 TTL 1 小时） */
    restore() {
      if (this.batchId && this.visible && this.phase === 'running') {
        if (!pollTimer && !pollInFlight) void this.poll();
        return;
      }
      const saved = readPersisted();
      if (!saved) return;
      if (Date.now() - saved.startedAt > BATCH_TTL_MS) {
        removePersisted();
        return;
      }
      this.batchId = saved.batchId;
      this.total = saved.total;
      this.deviceIds = saved.deviceIds;
      this.deviceMeta = saved.deviceMeta;
      this.startedAt = saved.startedAt;
      this.phase = 'running';
      this.visible = true;
      this.lastError = '';
      this.view = createPendingView(
        saved.batchId,
        saved.total,
        saved.deviceIds,
      );
      void this.poll();
    },

    /** 对 queued / failed / ipTimeout 设备重新发起 POWER_ON，拿到新 batchId */
    async retryDevices(
      deviceIds: Array<number | string>,
    ): Promise<PowerBatchRetryResult> {
      const ids = normalizeDeviceIds(deviceIds);
      if (!ids.length || this.retrying) {
        return { ok: false };
      }
      this.retrying = true;
      try {
        const config: DeviceUpdateRequestConfig = { acceptWarn: true };
        const res = toUpdateResponse(
          await patchProjectionDeviceUpdate(
            ids,
            { operation: 'POWER_ON' },
            config,
          ),
        );
        const batchId = readText(res.data?.batchId);
        if (batchId) {
          const nextIds =
            normalizeDeviceIds(res.data?.deviceIds).length > 0
              ? normalizeDeviceIds(res.data?.deviceIds)
              : ids;
          const meta: Record<string, PowerBatchDeviceMeta> = {};
          for (const id of nextIds) {
            if (this.deviceMeta[id]) meta[id] = this.deviceMeta[id];
          }
          this.startBatch(
            {
              batchId,
              total: Number(res.data?.total) || nextIds.length,
              deviceIds: nextIds,
            },
            { meta },
          );
          return { ok: true, code: res.code, msg: res.msg };
        }
        return {
          ok: false,
          legacy: true,
          code: res.code,
          msg: res.msg,
        };
      } catch (error: unknown) {
        return { ok: false, error };
      } finally {
        this.retrying = false;
      }
    },
  },
});
