/**
 * 设备池筛选 / 排序 / 跨页全选的纯函数（便于单测）
 */

/** 「空闲优先」排序权重：空闲 → 队列中 → 活动中 → 异常 → 禁用（其余垫底） */
export const IDLE_FIRST_ORDER: readonly string[] = [
  'IDLE',
  'QUEUE',
  'ACTIVE',
  'EXCEPTION',
  'DISABLED',
];

function rank(status: string | undefined): number {
  const idx = IDLE_FIRST_ORDER.indexOf((status || '').toUpperCase());
  return idx === -1 ? IDLE_FIRST_ORDER.length : idx;
}

/** 按「空闲优先」排序（稳定排序，不修改入参） */
export function sortIdleFirst<T extends { accountStatus?: string }>(
  list: readonly T[],
): T[] {
  return list
    .map((item, index) => ({ index, item }))
    .sort(
      (a, b) =>
        rank(a.item.accountStatus) - rank(b.item.accountStatus) ||
        a.index - b.index,
    )
    .map((x) => x.item);
}

/** 汇总设备列表里出现过的标签（去重、保持首次出现顺序） */
export function collectTags(
  list: ReadonlyArray<{ deviceTagList?: string[] }>,
): string[] {
  const seen = new Set<string>();
  for (const d of list) {
    for (const t of d.deviceTagList ?? []) {
      if (t) seen.add(t);
    }
  }
  return [...seen];
}

/** 按标签筛选（多个标签取并集；空数组不筛选） */
export function filterByTags<T extends { deviceTagList?: string[] }>(
  list: readonly T[],
  tags: readonly string[],
): T[] {
  if (!tags.length) return [...list];
  const set = new Set(tags);
  return list.filter((d) => (d.deviceTagList ?? []).some((t) => set.has(t)));
}

export interface CollectAllResult<T> {
  /** 取到的行（最多 max 条） */
  items: T[];
  /** 后端报告的符合条件总数 */
  total: number;
  /** 是否因上限被截断 */
  truncated: boolean;
}

/**
 * 分批拉取全部筛选结果（跨页全选）。
 * @param fetchPage 用与当前列表相同的筛选条件请求第 page 页
 * @param options.pageSize 每批条数；options.max 上限保护（默认 2000）
 */
export async function collectAllFiltered<T>(
  fetchPage: (page: number, size: number) => Promise<{ items: T[]; total: number }>,
  options: { max?: number; pageSize?: number } = {},
): Promise<CollectAllResult<T>> {
  const max = options.max ?? 2000;
  const pageSize = options.pageSize ?? 100;
  const items: T[] = [];
  let total = 0;
  for (let page = 1; ; page++) {
    const res = await fetchPage(page, pageSize);
    total = res.total ?? 0;
    items.push(...(res.items ?? []));
    if (items.length >= max) break;
    if (!res.items?.length || items.length >= total) break;
  }
  const truncated = total > max || items.length > max;
  return { items: items.slice(0, max), total, truncated };
}

/**
 * 设备状态标签：状态为「活动中」且 activeReason === 'STANDBY_IN_ROOM'（已入场待命）时
 * 显示为「待命（在直播间）」并带提示；EXECUTING / NONE / 缺省保持后端状态名。
 * 仅影响展示文案，不影响筛选与排序（仍按 accountStatus）。
 */
export function resolveStatusLabel(
  device: { accountStatus?: string; accountStatusName?: string; activeReason?: string },
  texts: { standby: string; tip: string },
): { text: string; tip?: string } {
  if (
    (device.accountStatus || '').toUpperCase() === 'ACTIVE' &&
    device.activeReason === 'STANDBY_IN_ROOM'
  ) {
    return { text: texts.standby, tip: texts.tip };
  }
  return { text: device.accountStatusName ?? '' };
}
