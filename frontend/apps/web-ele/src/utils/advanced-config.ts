/**
 * 动态表单项是否属于「高级设置」。
 * 兼容后端可能返回的布尔值、数字与字符串形式；字段缺失时按 false 处理。
 */
export function isAdvancedConfigItem(
  item: null | Record<string, any> | undefined,
): boolean {
  const value = item?.isAdvancedConfig;
  if (value === true || value === 1) return true;
  if (typeof value === 'string') {
    const normalized = value.trim().toLowerCase();
    return normalized === 'true' || normalized === '1';
  }
  return false;
}
