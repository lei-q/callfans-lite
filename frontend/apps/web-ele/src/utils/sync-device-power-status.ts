import { isDeviceUpdateRowOk } from '#/utils/device-update-response';

const POWER_OPS = ['POWER_ON', 'RESTART', 'SHUTDOWN'] as const;

export type DevicePowerOp = (typeof POWER_OPS)[number];

export function powerOpToDeviceStatus(
  operation: string,
): 'OFFLINE' | 'ONLINE' | null {
  if (operation === 'SHUTDOWN') return 'OFFLINE';
  if (operation === 'POWER_ON' || operation === 'RESTART') return 'ONLINE';
  return null;
}

export function isDevicePowerOp(operation: string): operation is DevicePowerOp {
  return (POWER_OPS as readonly string[]).includes(operation);
}

/** 对齐旧项目 provide `updateDetailStatus`：按接口结果刷新列表/投屏行 deviceStatus */
export function applyDeviceStatusAfterPowerOp(
  rows: Array<Record<string, any>>,
  operation: string,
  res: unknown,
  options?: {
    deviceIds?: Array<number | string>;
    shouldUpdate?: (row: Record<string, any>) => boolean;
  },
) {
  const nextStatus = powerOpToDeviceStatus(operation);
  if (!nextStatus || !isDevicePowerOp(operation)) return;

  const idSet =
    options?.deviceIds && options.deviceIds.length > 0
      ? new Set(options.deviceIds.map((id) => String(id)))
      : null;

  rows.forEach((row) => {
    if (!row) return;
    const id = row.deviceId;
    if (id === undefined || id === null) return;
    if (options?.shouldUpdate && !options.shouldUpdate(row)) return;
    if (idSet && !idSet.has(String(id))) return;
    if (!isDeviceUpdateRowOk(res, id)) return;
    row.deviceStatus = nextStatus;
  });
}
