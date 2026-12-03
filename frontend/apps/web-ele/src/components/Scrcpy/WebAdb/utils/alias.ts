/**
 * Scrcpy WebAdb — 设备别名编辑工具函数
 *
 * 职责：别名校验、本地 store 数据同步。
 * 纯逻辑函数，不依赖 Vue 响应式，所有状态通过参数传入。
 */

/** 别名最大允许长度 */
const ALIAS_MAX_LENGTH = 10;

/**
 * 校验设备别名是否合法。
 *
 * @param alias - 用户输入的别名（已 trim）
 * @returns 错误信息字符串；合法时返回空字符串
 */
export function validateAlias(alias: string): string {
  if (alias.length > ALIAS_MAX_LENGTH) {
    return `别名长度不能超过 ${ALIAS_MAX_LENGTH} 个字符`;
  }
  return '';
}

/**
 * 投屏矩阵 store 引用（用于本地别名同步）。
 */
export interface ProjectionStoreForAlias {
  checkDeviceList: Array<Record<string, any>>;
  treeDeviceList: Array<Record<string, any>>;
  scrcpyRows: Array<Record<string, any>>;
}

/**
 * 在投屏矩阵 store 的多个数据源中同步更新设备别名。
 * 在不依赖接口重拉的情况下，本地刷新 UI 展示。
 *
 * @param store - 投屏矩阵 store（引用，原地修改）
 * @param deviceId - 目标设备 ID
 * @param nextAlias - 新别名
 * @param suiteNameRaw - 设备所属套件名（用于 treeDeviceList 匹配）
 */
export function patchProjectionAliasLocally(
  store: ProjectionStoreForAlias,
  deviceId: number | string,
  nextAlias: string,
  suiteNameRaw: unknown,
): void {
  const matchDeviceId = (id: unknown) => id != null && id == deviceId;
  const matchSuiteName = (suiteName: string) => {
    if (!suiteNameRaw || !suiteName) return false;
    if (Array.isArray(suiteNameRaw)) {
      return suiteNameRaw.some((name) => String(name) === suiteName);
    }
    return String(suiteNameRaw).includes(suiteName);
  };

  store.checkDeviceList.forEach((row: any) => {
    if (matchDeviceId(row?.deviceId)) row.deviceAliases = nextAlias;
  });
  store.treeDeviceList.forEach((suite: any) => {
    const suiteName = suite?.suiteName;
    if (!matchSuiteName(String(suiteName || ''))) return;
    (suite?.deviceList || []).forEach((row: any) => {
      if (matchDeviceId(row?.deviceId)) row.deviceAliases = nextAlias;
    });
  });
  store.scrcpyRows = store.scrcpyRows.map((r) =>
    r.deviceId == deviceId ? { ...r, deviceAliases: nextAlias } : r,
  );
}
