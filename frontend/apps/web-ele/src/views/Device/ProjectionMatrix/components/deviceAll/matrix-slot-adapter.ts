import type { DeviceSlot } from '#/views/WorkStation/MatrixView/data';

import {
  getDeviceRuntime,
  hasDevicePermission,
  RUNTIME_STATUS,
} from '#/views/WorkStation/MatrixView/data';

/** 设备唯一 key：接口 device.id。
 * 注意不能用 slotNumber：接口未返回 slotNumber 时会回退为 device.conIdx，
 * 而 conIdx 可能重复（如 aibox-57 有两个 "50"），会导致框选 key 冲突。 */
export function deviceKey(d: DeviceSlot): string {
  return d.id;
}

/** 设备是否可选：有真实设备、有权限且未被锁定（isLock 由接口直接返回） */
export function isDeviceSelectable(d: DeviceSlot): boolean {
  return !!d.id && hasDevicePermission(d) && d.isLock !== true;
}

/** DeviceSlot → checkDeviceList 期望的行格式（向后兼容 BtnOptions/ScrcpyList） */
export function slotToLegacyRow(slot: DeviceSlot): Record<string, any> {
  const runtime =
    getDeviceRuntime(slot) || slot.effectiveStatus || RUNTIME_STATUS.OFFLINE;
  return {
    deviceId: slot.id,
    deviceIp: slot.deviceIp ?? '',
    deviceStatus: runtime,
    isLock: slot.isLock === true,
    deviceNum: Number(slot.slotNumber) || 0,
    deviceIdx: String(slot.slotNumber ?? ''),
    conIdx: slot.conIdx ?? '',
    shared: slot.shared === true,
    sharedOwnerNodeId: slot.sharedOwnerNodeId,
    sharedOwnerNodeName: slot.sharedOwnerNodeName,
    sharedOwnerOnline: slot.sharedOwnerOnline,
    chipId: slot.chipId,
    chipName: slot.chipName ?? '',
    chipCode: slot.chipCode ?? '',
    deviceType: (slot as any).deviceType ?? '',
    nodeIp: slot.nodeIp ?? '',
    check: false,
    _slot: slot,
  };
}
