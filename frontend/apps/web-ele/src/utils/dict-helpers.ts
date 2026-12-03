import type { DictOption } from '#/components/Scrcpy/WebAdb/constants';

export function dictItemKey(item: DictOption) {
  const r = item as Record<string, unknown>;
  const v = r.name ?? r.value;
  if (v == null || v === '') return '';
  return `${v}`;
}

export function dictItemLabel(item: DictOption) {
  return item.content ?? item.name ?? '';
}
