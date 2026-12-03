/** 与投屏矩阵 BtnOptions 一致：菜单展示用 locale 文案，不用字典长英文 content */
export const PROJECTION_DICT_MENU_LABEL_KEYS: Record<string, string> = {
  ROTATE: 'projectionMatrix.btnOptions.rotateRight',
  APK: 'projectionMatrix.btnOptions.installApk',
  UPLOAD_APK: 'projectionMatrix.btnOptions.installApk',
  INSTALL_APK: 'projectionMatrix.btnOptions.installApk',
  INSTALL_SOFTWARE: 'projectionMatrix.btnOptions.installApk',
  SOFTWARE_INSTALL: 'projectionMatrix.btnOptions.installApk',
  SCREENSHOT_TO_COMPUTER: 'projectionMatrix.btnOptions.screenshotToComputer',
  SCREENSHOT_TO_ALBUM: 'projectionMatrix.btnOptions.screenshotToAlbum',
  LOCATION: 'projectionMatrix.btnOptions.locationInfo',
  RESOLUTION_RATIO: 'projectionMatrix.btnOptions.modifyResolution',
  RESTORE_RESOLUTION: 'projectionMatrix.btnOptions.restoreDefaultResolution',
  RESTART: 'projectionMatrix.btnOptions.restart',
  POWER_ON: 'projectionMatrix.btnOptions.powerOn',
  SHUTDOWN: 'projectionMatrix.btnOptions.shutdown',
  VOLUME_UP: 'projectionMatrix.btnOptions.volumeUp',
  VOLUME_DOWN: 'projectionMatrix.btnOptions.volumeDown',
  IP: 'projectionMatrix.btnOptions.showIp',
  DEVICE_ID: 'projectionMatrix.btnOptions.showDeviceNum',
  attr16: 'projectionMatrix.btnOptions.modifyResolution',
  attr17: 'projectionMatrix.btnOptions.showIp',
  attr18: 'projectionMatrix.btnOptions.showDeviceNum',
  SIMULATE_CAMERA: 'projectionMatrix.btnOptions.simulateCamera',
  SIMULATE_MICROPHONE: 'projectionMatrix.btnOptions.simulateMicrophone',
  REFRESH: 'projectionMatrix.btnOptions.refresh',
  SETUP: 'projectionMatrix.btnOptions.setup',
  SetUp: 'projectionMatrix.btnOptions.setup',
};

export function resolveProjectionDictMenuLabel(
  key: string,
  fallback: string,
  t: (key: string) => string,
): string {
  const normalized = key.trim();
  if (!normalized) return fallback;

  const localeKey =
    PROJECTION_DICT_MENU_LABEL_KEYS[normalized] ||
    PROJECTION_DICT_MENU_LABEL_KEYS[normalized.toUpperCase()];

  return localeKey ? t(localeKey) : fallback;
}
