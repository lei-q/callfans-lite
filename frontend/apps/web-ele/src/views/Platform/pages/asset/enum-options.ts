import { getAssetEnumsApi } from '#/api/core/platform-asset';

export interface EnumOption {
  label: string;
  value: string;
}

/** 把平台字典接口（/asset/enums）返回的枚举组转成下拉选项。 */
export function enumOptionsFrom(enums: any, key: string): EnumOption[] {
  const list = enums?.[key]?.children;
  if (!Array.isArray(list)) return [];
  return list
    .map((item: any) => ({
      label: String(item?.content ?? ''),
      value: String(item?.name ?? ''),
    }))
    .filter((item: EnumOption) => item.label && item.value);
}

/** 读取平台枚举组并转成下拉选项；接口不可用时返回兜底选项。 */
export async function fetchEnumOptions(
  key: string,
  fallback: EnumOption[] = [],
): Promise<EnumOption[]> {
  try {
    const res: any = await getAssetEnumsApi();
    const options = enumOptionsFrom(res?.data ?? {}, key);
    return options.length > 0 ? options : fallback;
  } catch {
    return fallback;
  }
}
