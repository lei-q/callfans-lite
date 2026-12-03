import type { AllocationPageResult } from './allocation-types';

/** 接口返回 { code, data: { records, total } } 时取出分页结果 */
export function pageOf(res: any): AllocationPageResult {
  const data = res?.data ?? res ?? {};
  return {
    records: Array.isArray(data.records) ? data.records : [],
    total: Number(data.total ?? 0),
  };
}

/** 接口返回 { code, data: [...] } 或 { data: { records } } 时取出列表 */
export function listOf(res: any): any[] {
  const data = res?.data ?? res;
  if (Array.isArray(data)) return data;
  return Array.isArray(data?.records) ? data.records : [];
}

/** 资源的所有者姓名：优先 userInfos（用户名），否则 owner 字符串按逗号拆开 */
export function ownerNames(row: any): string[] {
  const infos = Array.isArray(row?.userInfos) ? row.userInfos : [];
  const names = infos
    .map((u: any) => String(u?.userName ?? '').trim())
    .filter(Boolean);
  if (names.length > 0) return names;
  return String(row?.owner ?? '')
    .split(/[,、，]/)
    .map((s) => s.trim())
    .filter(Boolean);
}

export function ownerText(row: any): string {
  return ownerNames(row).join('、');
}

export function joinText(value: any): string {
  return Array.isArray(value)
    ? value.filter(Boolean).join(', ')
    : String(value ?? '');
}
