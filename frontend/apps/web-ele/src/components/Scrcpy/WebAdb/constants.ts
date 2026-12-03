import type { AndroidKeyCode } from '@yume-chan/scrcpy';

// ============================================================
// 组件域类型
// ============================================================
export type DeviceRow = Record<string, any>;
export type DictOption = { content?: string; logo?: string; name?: string };
export type AppShortcutRow = {
  activityName: string;
  apkName?: string;
  logo?: string;
  packageName: string;
};

// ============================================================
// 操作常量
// ============================================================
export const CUSTOM_MODAL_MAP: Record<
  string,
  'visibleAPK' | 'visibleLocationForm' | 'visibleResolutionRatio'
> = {
  LOCATION: 'visibleLocationForm',
  RESOLUTION_RATIO: 'visibleResolutionRatio',
  UPLOAD_APK: 'visibleAPK',
  APK: 'visibleAPK',
  INSTALL_APK: 'visibleAPK',
  INSTALL_SOFTWARE: 'visibleAPK',
  SOFTWARE_INSTALL: 'visibleAPK',
};

export const OPERATION_ALIAS_MAP: Record<string, string> = {
  SET_APK_MODAL: 'UPLOAD_APK',
  SET_LOCATION_MODAL: 'LOCATION',
  SET_RESOLUTION_RATIO_MODAL: 'RESOLUTION_RATIO',
  // 后端字典原始枚举为 SetUp，统一归一化到 SETUP
  SetUp: 'SETUP',
  SET_UP: 'SETUP',
  // 兼容历史 camelCase 操作名
  VolumeDown: 'VOLUME_DOWN',
  VolumeUp: 'VOLUME_UP',
  GoUrl: 'GO_URL',
};

export const ADB_KEY_MAP: Record<string, keyof typeof AndroidKeyCode> = {
  APP_SWITCH: 'AndroidAppSwitch',
  BACK: 'AndroidBack',
  HOME: 'AndroidHome',
  POWER: 'Power',
  VOLUME_DOWN: 'VolumeDown',
  VOLUME_UP: 'VolumeUp',
};

/** 这些操作后需刷新芯片网格数据（getMatrixChipList → /workstation/matrix/page） */
export const DEVICE_PAGE_REFRESH_OPS = [
  'SHUTDOWN',
  'POWER_ON',
  'RESTART',
] as const;

// ============================================================
// 头部提示常量
// ============================================================
/** 投屏矩阵列表字段 deviceNum；日程/任务详情字段 deviceNo（与接口一致） */
export const HEADER_TOOLTIP_COLUMN_BASE = [
  { labelKey: 'scrcpy.chipIndex', prop: 'chipIndex' },
  { labelKey: 'scrcpy.alias', prop: 'deviceAliases' },
  { labelKey: 'scrcpy.ip', prop: 'deviceIp' },
  { labelKey: 'scrcpy.imei', prop: 'imei' },
  { labelKey: 'scrcpy.deviceModel', prop: 'deviceCategory' },
  { labelKey: 'scrcpy.deviceSystem', prop: 'systemVersion' },
] as const;

/** 日程/账号投屏侧隐藏字段（旧项目 AccountPromotionScrcpy） */
export const PROMOTION_HIDDEN_TOOLTIP_PROPS = new Set([
  'deviceCategory',
  'imei',
  'systemVersion',
]);

// ============================================================
// 工具函数
// ============================================================
/** 获取设备显示名称（别名 > 编号 > 空） */
export function deviceAliasLabel(device?: DeviceRow) {
  const alias = device?.deviceAliases;
  if (alias && alias !== '-') return alias;
  const idx =
    device?.chipName && device?.conIdx
          ? `${device?.chipName}-${device?.conIdx}`
      : device?.deviceIdx;
  return idx && idx !== '-' ? idx : '';
}
