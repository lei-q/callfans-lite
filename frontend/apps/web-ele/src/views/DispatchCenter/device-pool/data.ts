import type { DeviceItem, DeviceStatus } from './types';

// ============================================================
// TODO: 后端接口就绪后，替换为实际的 API 导入
// import {
//   getDevicePoolStandbyApi,
//   getDevicePoolEventRelatedApi,
//   getDeviceClusterPageApi,
//   getDeviceRunCountApi,
// } from '#/api';
// ============================================================

// 状态配置常量已迁移至 #/dic-data，导入路径:
// import { DeviceStatusOptions, DeviceTaskStatusOptions } from '#/dic-data';

// ======================== 工具函数 ========================

/**
 * 按状态筛选设备列表
 * @param list - 设备列表
 * @param statusKey - 要筛选的状态，'all' 或 null 返回全部
 */
export function filterDevicesByStatus(
  list: DeviceItem[],
  statusKey: string | null,
): DeviceItem[] {
  if (!statusKey || statusKey === 'all') return list;
  return list.filter((d) => d.status === statusKey);
}

/**
 * 统计设备列表中各状态的数量
 * @returns Record<DeviceStatus, number>
 */
export function getDeviceStatusCounts(
  list: DeviceItem[],
): Record<DeviceStatus, number> {
  const counts: Record<DeviceStatus, number> = { ONLINE: 0, OFFLINE: 0 };
  for (const device of list) {
    if (device.status in counts) {
      counts[device.status]++;
    }
  }
  return counts;
}
