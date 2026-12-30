import type {
  Chip,
  DeviceSlot,
  FilterState,
  GlobalStats,
  MatrixDeviceProxy,
  MatrixDeviceSelector,
  MatrixDeviceSelectorChip,
  MatrixDeviceSelectorSlot,
  MatrixDeviceTaskSummary,
  Project,
} from './types';

import { emptyGlobalStats } from './stats';

/** 展示「地区 IP」：取详情 data.proxy */
export function formatProxyLocationIp(
  proxy?: MatrixDeviceProxy | null,
): string {
  if (!proxy) return '';
  return [proxy.proxyArea, proxy.proxyIp].filter(Boolean).join(' ');
}

/** RUNTIME_STATUS：ONLINE | OFFLINE | ERROR | STARTING */
export const RUNTIME_STATUS = {
  ONLINE: 'ONLINE',
  OFFLINE: 'OFFLINE',
  ERROR: 'ERROR',
  STARTING: 'STARTING',
} as const;

export type RuntimeStatus =
  (typeof RUNTIME_STATUS)[keyof typeof RUNTIME_STATUS];

/** CURRENT_TASK_STATUS：IDLE | PENDING | RUNNING | COMPLETED | FATAL */
export const CURRENT_TASK_STATUS = {
  IDLE: 'IDLE',
  PENDING: 'PENDING',
  RUNNING: 'RUNNING',
  COMPLETED: 'COMPLETED',
  FATAL: 'FATAL',
} as const;

export type CurrentTaskStatus =
  (typeof CURRENT_TASK_STATUS)[keyof typeof CURRENT_TASK_STATUS];

function emptySlot(
  chipId: string,
  slotNumber: number | string,
  chip: any,
): DeviceSlot {
  return {
    chipId,
    slotNumber,
    projectIds: [],
    chipName: chip.chipName,
    chipCode: chip.chipCode,
    nodeIp: chip.nodeIp,
    id: '',
    conIdx: '',
    deviceIp: '',
    androidVersion: '',
    runtime: RUNTIME_STATUS.OFFLINE,
    effectiveStatus: RUNTIME_STATUS.OFFLINE,
    hasPermission: true,
    availability: { status: 'UNAVAILABLE' },
    accounts: [],
  };
}

/** 是否可用：availability.status === AVAILABLE */
export function isDeviceAvailable(device: DeviceSlot): boolean {
  return device.availability?.status === 'AVAILABLE';
}

/** 接口 runtime 为对象时取 runtime.runtime；映射后槽位上已是字符串 */
function unwrapRuntime(runtime: unknown): string {
  if (runtime && typeof runtime === 'object') {
    return (runtime as { runtime?: string }).runtime ?? '';
  }
  return (runtime as string) ?? '';
}

/** 运行态 */
export function getDeviceRuntime(device: DeviceSlot): string {
  return device.runtime ?? '';
}

/**
 * 运行态「异常」判定：接口 taskSummary.badge 用 FATAL，
 * runtime / effectiveStatus 用 ERROR，两套枚举都要认。
 */
export function isDeviceRuntimeError(device: DeviceSlot): boolean {
  const runtime = getDeviceRuntime(device);
  if (runtime === RUNTIME_STATUS.ERROR) return true;
  return device.taskSummary?.badge === CURRENT_TASK_STATUS.FATAL;
}

/** 是否有查看权限 */
export function hasDevicePermission(device: DeviceSlot): boolean {
  return device.hasPermission === true;
}

/** 返回 taskSummary.badge（CURRENT_TASK_STATUS） */
export function resolveTaskFooterKind(
  summary?: MatrixDeviceTaskSummary | null,
): CurrentTaskStatus | null {
  const badge = summary?.badge;
  if (!badge || !(badge in CURRENT_TASK_STATUS)) return null;
  return badge as CurrentTaskStatus;
}

/** 槽位：device 字段展开，任务态只取 taskSummary（不再透传 tasks） */
function toDeviceSlot(slot: any, chip: any, index: number): DeviceSlot {
  const chipId = slot.chipId ?? chip.id ?? '';
  if (!slot.device) {
    return emptySlot(chipId, slot.slotNumber ?? index, chip);
  }
  const device = slot.device;
  const { tasks: _omitTasks, ...deviceRest } = device;
  const runtime = unwrapRuntime(device.runtime);
  return {
    ...deviceRest,
    chipId,
    slotNumber:
      slot.slotNumber ??
      (device.conIdx !== null && device.conIdx !== undefined && device.conIdx !== ''
        ? device.conIdx
        : index),
    projectIds: [],
    chipName: chip.chipName,
    chipCode: chip.chipCode,
    nodeIp: chip.nodeIp,
    accounts: device.accounts ?? [],
    runtime,
    effectiveStatus: runtime,
    hasPermission: device.hasPermission,
    availability: device.availability,
    taskSummary: device.taskSummary,
    // 右上角提示原因与 taskSummary 同级（device 内层）
    cornerHintText: device.cornerHintText,
  };
}

/** 芯片行：record 原样，slots 转成扁平 DeviceSlot */
export function mapMatrixChips(records: any[] = []): Chip[] {
  return records.map((chip) => ({
    ...chip,
    id: chip.id ?? '',
    slots: (chip.slots ?? []).map((slot: any, index: number) =>
      toDeviceSlot(slot, chip, index + 1),
    ),
  }));
}

export function mapMatrixProjects(projectList: any[] = []): Project[] {
  return projectList.map(mapMatrixProjectNode);
}

function mapMatrixProjectNode(item: any): Project {
  const children = (item.children ?? [])
    .filter(Boolean)
    .map(mapMatrixProjectNode);
  return {
    ...item,
    id: item.id ?? '',
    // 侧栏数量直接取接口 slotCount，不做前端重算
    slotCount: Number(item.slotCount) || 0,
    slotMap: {},
    children: children.length > 0 ? children : undefined,
  };
}

export function buildCreateProjectPayload(params: {
  appId?: string;
  deviceIds: string[];
  parentId?: null | string;
  projectName: string;
}) {
  const body: Record<string, unknown> = {
    projectName: params.projectName,
    deviceIds: params.deviceIds,
  };
  if (params.appId) body.appId = params.appId;
  if (params.parentId != null && params.parentId !== '') {
    body.parentId = params.parentId;
  }
  return body;
}

export function buildUpdateProjectPayload(params: {
  appId?: string;
  deviceIds?: string[];
  id: string;
  parentId?: string;
  projectName?: string;
}) {
  const body: Record<string, unknown> = {
    id: params.id,
  };
  if (params.projectName) body.projectName = params.projectName;
  if (params.deviceIds !== undefined) body.deviceIds = params.deviceIds;
  if (params.appId) body.appId = params.appId;
  if (params.parentId !== undefined) body.parentId = params.parentId;
  return body;
}

/** stats 接口 data 原样使用 */
export function mapMatrixStats(stats?: any): GlobalStats {
  return {
    devices: { ...emptyGlobalStats.devices, ...stats?.devices },
    accounts: { ...emptyGlobalStats.accounts, ...stats?.accounts },
    networks: { ...emptyGlobalStats.networks, ...stats?.networks },
  };
}

/** 矩阵列表默认每页条数（按芯片行分页） */
export const MATRIX_PAGE_SIZE = 20;

export function parseMatrixPageResponse(data?: any) {
  return {
    chips: mapMatrixChips(data?.records ?? []),
    /** 当前筛选符合条件设备数 */
    filteredRunning: data?.filteredRunning ?? 0,
    /** 当前筛选范围最大并发 */
    filteredMaxConcurrency: data?.filteredMaxConcurrency ?? 0,
    /** 分页总数（芯片行） */
    total: data?.total,
    current: data?.current,
    size: data?.size,
  };
}

/**
 * device-selector 偶发缺槽（如 chips[].slots=[]），用本地矩阵已选设备补齐，
 * 保证右侧多选面板与左侧选中一致。
 */
export function patchDeviceSelectorSlots(
  api: MatrixDeviceSelector,
  selected: DeviceSlot[],
  matrixChips: Chip[],
): MatrixDeviceSelector {
  const selectedById = new Map(
    selected.filter((d) => d.id).map((d) => [d.id, d]),
  );
  const localChipMap = new Map(matrixChips.map((c) => [c.id, c]));
  const covered = new Set<string>();

  function slotsFromLocal(
    chipId: string,
    local: Chip | undefined,
  ): MatrixDeviceSelectorSlot[] {
    if (local?.slots?.length) {
      return local.slots.map((s) => ({
        slotNumber: s.slotNumber,
        chipId,
        deviceId: s.id || null,
        selected: !!(s.id && selectedById.has(s.id)),
        dimmed: false,
        addedByFill: false,
      }));
    }
    return selected
      .filter((d) => d.chipId === chipId && d.id)
      .map((d) => ({
        slotNumber: d.slotNumber,
        chipId,
        deviceId: d.id,
        selected: true,
        dimmed: false,
        addedByFill: false,
      }));
  }

  function markCovered(slots: MatrixDeviceSelectorSlot[]) {
    for (const s of slots) {
      if (s.deviceId && s.selected) covered.add(s.deviceId);
    }
  }

  const chips: MatrixDeviceSelectorChip[] = (api.chips ?? []).map((chip) => {
    const local = localChipMap.get(chip.chipId);
    let slots = (chip.slots ?? []).map((s) => ({ ...s }));
    const selectedOnChip = selected.filter((d) => d.chipId === chip.chipId);

    if (slots.length === 0) {
      slots = slotsFromLocal(chip.chipId, local);
    } else {
      for (const d of selectedOnChip) {
        if (!d.id) continue;
        const hit = slots.find(
          (s) => s.deviceId === d.id || s.slotNumber === d.slotNumber,
        );
        if (hit) {
          hit.deviceId = d.id;
          hit.selected = true;
        } else {
          slots.push({
            slotNumber: d.slotNumber,
            chipId: chip.chipId,
            deviceId: d.id,
            selected: true,
            dimmed: false,
            addedByFill: false,
          });
        }
      }
    }

    slots.sort((a, b) => a.slotNumber - b.slotNumber);
    markCovered(slots);
    return {
      ...chip,
      capacity:
        chip.capacity && chip.capacity > 0 ? chip.capacity : slots.length,
      slots,
    };
  });

  const apiChipIds = new Set(chips.map((c) => c.chipId));
  for (const d of selected) {
    if (!d.id || covered.has(d.id) || apiChipIds.has(d.chipId)) continue;
    const local = localChipMap.get(d.chipId);
    const slots = slotsFromLocal(d.chipId, local).sort(
      (a, b) => a.slotNumber - b.slotNumber,
    );
    markCovered(slots);
    chips.push({
      chipId: d.chipId,
      chipName: local?.chipName ?? d.chipName,
      nodeIp: local?.nodeIp ?? d.nodeIp,
      capacity: local?.slots?.length ?? slots.length,
      slots,
    });
    apiChipIds.add(d.chipId);
  }

  return { ...api, chips };
}

/** 筛选字段与矩阵分页接口入参一致，直接透传 */
export function buildMatrixPageParams(
  filters: FilterState,
  displayMode: string,
  page: { current: number; size: number },
) {
  return {
    displayMode,
    current: page.current,
    size: page.size,
    ...filters,
  };
}
