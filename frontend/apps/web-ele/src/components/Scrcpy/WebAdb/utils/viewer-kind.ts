/**
 * Scrcpy WebAdb — 播放器通道判定
 *
 * 真机走 ADB（components/WebAdb），云机走 VMAOS（components/Vmaos）。
 * 判定集中在此，避免 UI 层散落 chipCode === 'CLOUD_PHONE' 之类的裸判断。
 */

import {
  VMAOS_CHIP_CODE,
  VMAOS_DEVICE_TYPE,
} from '#/components/Vmaos/constants';

/** 播放器通道类型 */
export type ViewerKind = 'adb' | 'vmaos';

/** 归一化字段取值：去空白 + 转大写，便于宽松比对 */
function normalizeField(value: unknown): string {
  return String(value ?? '')
    .trim()
    .toUpperCase();
}

/**
 * 解析设备应使用的播放器通道。
 *
 * 判定依据（任一命中即为云机）：
 * 1. `chipCode === 'CLOUD_PHONE'` —— 当前接口真实可用的依据；
 * 2. `deviceType === 'CLOUD'` —— 后端后续补充的字段，先做兼容。
 *
 * 未设置 / 未知取值一律回退 `'adb'`，保证真机行为不因新增字段改变。
 *
 * @param device 设备数据（列表行或合并后的设备对象）
 * @returns 'vmaos' 表示云机，'adb' 表示真机/未知
 */
export function resolveViewerKind(
  device?: Record<string, any> | null,
): ViewerKind {
  if (!device) return 'adb';

  if (normalizeField(device.chipCode) === VMAOS_CHIP_CODE) return 'vmaos';
  if (normalizeField(device.deviceType) === VMAOS_DEVICE_TYPE) return 'vmaos';

  return 'adb';
}

/**
 * 设备列表中是否包含任意云机设备。
 *
 * 用于小屏群控前置校验：只要列表里有一台云机就返回 true，调用方据此拦截。
 * 非数组 / 空列表统一返回 false，避免异常数据把真机场景一并拦掉。
 *
 * @param list 投屏设备列表（列表行或合并后的设备对象数组）
 */
export function hasCloudDevice(list?: null | readonly any[]): boolean {
  if (!Array.isArray(list)) return false;
  return list.some((item) => resolveViewerKind(item) === 'vmaos');
}
