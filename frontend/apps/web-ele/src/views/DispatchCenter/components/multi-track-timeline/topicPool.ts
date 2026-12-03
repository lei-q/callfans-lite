/**
 * 话题池相关纯函数（可单测）
 *
 * - 重复率估算 / 提示判定
 * - 标签匹配预览（预计匹配台数及占比）
 * - 话题关键字过滤
 * - 话题池模板（localStorage，按项目隔离；仅本机存储）
 */
import type { TopicItem } from './types/event-form';

// ==================== 重复率 ====================

/** 重复率提示阈值：任一单行占比 ≥ 80% 提示补充 */
export const DUPLICATE_WARN_THRESHOLD = 0.8;

/**
 * 估算话题池内容的重复率（有效行 > 1 时才有意义）
 *
 * 口径与原拦截逻辑一致：出现次数最多的一行占全部有效行的比例（0~1）。
 * 有效行 ≤ 1 返回 null。
 */
export function calcDuplicateRate(content: string): null | number {
  const lines = (content ?? '').split('\n').filter((l) => l.trim() !== '');
  if (lines.length <= 1) return null;
  const counts = new Map<string, number>();
  let max = 0;
  for (const line of lines) {
    const c = (counts.get(line) ?? 0) + 1;
    counts.set(line, c);
    if (c > max) max = c;
  }
  return max / lines.length;
}

/** 需要提示时返回百分比整数（0~100），否则 null */
export function duplicateWarnPercent(content: string): null | number {
  const rate = calcDuplicateRate(content);
  if (rate === null || rate < DUPLICATE_WARN_THRESHOLD) return null;
  return Math.round(rate * 100);
}

// ==================== 标签匹配预览 ====================

export interface TagMatchResult {
  matched: number;
  /** 0~100，保留 1 位小数 */
  percent: number;
  total: number;
}

/**
 * 计算「按标签匹配」的预计设备数
 *
 * @param devices   设备池设备（含 deviceId / deviceTagList（标签名））
 * @param tagNames  选中的标签名
 * @param scopeIds  限定范围的设备 ID（如事件已选设备）；为空则以 devices 全体为范围
 * @returns 数据不足（无标签 / 范围内无设备）时返回 null，界面显示「—」
 */
export function calcTagMatch(
  devices: ReadonlyArray<{ deviceId?: string; deviceTagList?: string[] }>,
  tagNames: readonly string[],
  scopeIds?: null | readonly string[],
): null | TagMatchResult {
  if (!tagNames.length) return null;
  const scope = scopeIds?.length ? new Set(scopeIds.map(String)) : null;
  const inScope = scope
    ? devices.filter((d) => d.deviceId && scope.has(String(d.deviceId)))
    : devices;
  if (inScope.length === 0) return null;
  const want = new Set(tagNames);
  const matched = inScope.filter((d) =>
    (d.deviceTagList ?? []).some((t) => want.has(t)),
  ).length;
  return {
    matched,
    percent: Math.round((matched / inScope.length) * 1000) / 10,
    total: inScope.length,
  };
}

// ==================== 关键字过滤 ====================

/** 话题名 / 话题池内容 命中关键字（不区分大小写；空关键字全部命中） */
export function topicMatchesKeyword(
  topic: Pick<TopicItem, 'name' | 'presetTopicPoolContent'>,
  keyword: string,
): boolean {
  const kw = keyword.trim().toLowerCase();
  if (!kw) return true;
  return (
    (topic.name ?? '').toLowerCase().includes(kw) ||
    (topic.presetTopicPoolContent ?? '').toLowerCase().includes(kw)
  );
}

// ==================== 话题池模板（localStorage，本机） ====================

export const TOPIC_TEMPLATE_STORAGE_PREFIX = 'dispatch-topic-pool-templates:';
/** 单项目最多保存的模板数 */
export const MAX_TEMPLATES_PER_PROJECT = 20;

export interface TopicPoolTemplate {
  id: string;
  name: string;
  savedAt: number;
  topics: TopicItem[];
}

export type StorageLike = Pick<Storage, 'getItem' | 'setItem'>;

function keyOf(projectId: string): string {
  return `${TOPIC_TEMPLATE_STORAGE_PREFIX}${projectId}`;
}

export function loadTopicTemplates(
  storage: StorageLike | undefined,
  projectId: null | string | undefined,
): TopicPoolTemplate[] {
  if (!storage || !projectId) return [];
  try {
    const raw = storage.getItem(keyOf(projectId));
    if (!raw) return [];
    const list = JSON.parse(raw);
    return Array.isArray(list)
      ? list.filter((x) => x && typeof x.name === 'string' && Array.isArray(x.topics))
      : [];
  } catch {
    return [];
  }
}

/** 保存模板（同名覆盖）；存储不可用 / 配额满 时返回 false */
export function saveTopicTemplate(
  storage: StorageLike | undefined,
  projectId: null | string | undefined,
  name: string,
  topics: TopicItem[],
  now: number = Date.now(),
): boolean {
  const trimmed = name.trim();
  if (!storage || !projectId || !trimmed || topics.length === 0) return false;
  const list = loadTopicTemplates(storage, projectId).filter(
    (t) => t.name !== trimmed,
  );
  // 模板只存配置，不存执行进度；深拷贝避免引用响应式对象
  const snapshot = (JSON.parse(JSON.stringify(topics)) as TopicItem[]).map((t) => ({
    ...t,
    completed: 0,
  }));
  list.unshift({ id: `tpl-${now}`, name: trimmed, savedAt: now, topics: snapshot });
  try {
    storage.setItem(
      keyOf(projectId),
      JSON.stringify(list.slice(0, MAX_TEMPLATES_PER_PROJECT)),
    );
    return true;
  } catch {
    return false;
  }
}

export function deleteTopicTemplate(
  storage: StorageLike | undefined,
  projectId: null | string | undefined,
  templateId: string,
): void {
  if (!storage || !projectId) return;
  const list = loadTopicTemplates(storage, projectId).filter(
    (t) => t.id !== templateId,
  );
  try {
    storage.setItem(keyOf(projectId), JSON.stringify(list));
  } catch {
    /* ignore */
  }
}

/** 由模板生成可直接写入事件的话题列表：重新生成 id、进度清零 */
export function instantiateTemplate(
  template: TopicPoolTemplate,
  genId: () => string,
): TopicItem[] {
  return template.topics.map((t) => ({
    ...(JSON.parse(JSON.stringify(t)) as TopicItem),
    completed: 0,
    id: genId(),
  }));
}
