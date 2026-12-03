/**
 * 话题占比调整（纯函数）
 *
 * 由 TopicManager.vue 抽出，算法保持不变。
 *
 * @module multi-track-timeline/topicPercentage
 */

import type { TopicItem } from './types/event-form';

/**
 * 确保所有话题百分比总和不超过 100%
 *
 * 策略：
 * - 新合计（othersSum + newPercentage）≤ 100 → 仅更新操作话题的百分比，其他不变
 * - 新合计 > 100 → 同比缩放其他话题使合计恰好 = 100
 *
 * @param exceptId - 排除的话题 ID（正在编辑/新增的话题，null 表示新增模式）
 * @param newPercentage - 正在编辑/新增的话题的新百分比
 * @returns 调整后的话题列表
 */
export function adjustPercentages(
  source: TopicItem[],
  exceptId: null | string,
  newPercentage: number,
): TopicItem[] {
  const others = source.filter((t) => t.id !== exceptId);
  const othersSum = others.reduce((s, t) => s + (t.percentage ?? 0), 0);
  const newTotal = othersSum + newPercentage;

  // 新合计已在范围内，无需调整其他话题
  if (newTotal <= 100) {
    return source.map((t) =>
      t.id === exceptId
        ? (t.percentage === newPercentage
          ? t
          : { ...t, percentage: newPercentage })
        : t,
    );
  }

  // 新合计超过 100%，同比缩放其他话题使合计恰好 = 100
  const remaining = 100 - newPercentage;

  if (remaining <= 0 || othersSum <= 0) {
    return source.map((t) => {
      if (t.id === exceptId) return { ...t, percentage: newPercentage };
      if (t.percentage === 0) return t;
      return { ...t, percentage: 0 };
    });
  }

  // 按比例缩放其他话题
  let allocated = 0;
  const adjusted = others.map((t, i) => {
    const rawPct = ((t.percentage ?? 0) * remaining) / othersSum;
    if (i === others.length - 1) {
      const pct = Math.max(0, remaining - allocated);
      return t.percentage === pct ? t : { ...t, percentage: pct };
    }
    const pct = Math.max(0, Math.floor(rawPct));
    allocated += pct;
    return t.percentage === pct ? t : { ...t, percentage: pct };
  });

  const adjustedMap = new Map(adjusted.map((t) => [t.id, t]));
  return source.map((t) => {
    if (t.id === exceptId) return { ...t, percentage: newPercentage };
    return adjustedMap.get(t.id) ?? t;
  });
}

/**
 * 把话题占比整数归一到恰好 100%（增删话题后调用）
 *
 * - 空列表 → 原样返回；只有一个话题 → 100
 * - pinnedId：该话题保持用户设定的占比不变（如刚新增的话题，上限 100），其余话题按比例分摊 100 - pinned
 * - 按比例向下取整分配，余数（< 话题数）依次补给「占比最大」的话题（并列取靠前者）
 * - 其余话题合计为 0 而需要分配时，均分（余数给靠前者）
 * 总和恒等于 100（有话题时），且每项为非负整数。
 */
export function normalizeTo100(
  source: TopicItem[],
  pinnedId: null | string = null,
): TopicItem[] {
  if (source.length === 0) return source;
  if (source.length === 1) {
    return source[0]!.percentage === 100
      ? source
      : [{ ...source[0]!, percentage: 100 }];
  }

  const pinned = pinnedId ? source.find((t) => t.id === pinnedId) : undefined;
  const pinnedPct = pinned
    ? Math.min(100, Math.max(0, Math.round(pinned.percentage ?? 0)))
    : 0;
  const targetTotal = 100 - pinnedPct;
  const movable = source.filter((t) => t.id !== pinned?.id);
  const raw = movable.map((t) => Math.max(0, t.percentage ?? 0));
  const rawSum = raw.reduce((s, v) => s + v, 0);

  let alloc: number[];
  if (rawSum <= 0) {
    // 无参照比例：均分
    const base = Math.floor(targetTotal / movable.length);
    alloc = movable.map(() => base);
  } else {
    alloc = raw.map((v) => Math.floor((v * targetTotal) / rawSum));
  }
  let remainder = targetTotal - alloc.reduce((s, v) => s + v, 0);
  // 余数给最大项（并列取靠前者）；多余数时按占比从大到小依次补
  const order = alloc
    .map((v, i) => ({ i, v: rawSum > 0 ? raw[i]! : v }))
    .sort((a, b) => b.v - a.v || a.i - b.i)
    .map((x) => x.i);
  for (let k = 0; remainder > 0; k = (k + 1) % order.length) {
    alloc[order[k]!]! += 1;
    remainder -= 1;
  }

  const allocMap = new Map(movable.map((t, i) => [t.id, alloc[i]!]));
  return source.map((t) => {
    const pct = t.id === pinned?.id ? pinnedPct : allocMap.get(t.id)!;
    return t.percentage === pct ? t : { ...t, percentage: pct };
  });
}
