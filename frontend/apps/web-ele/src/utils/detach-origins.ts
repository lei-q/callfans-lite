/**
 * 脱离项「原始期次」本地记录。
 *
 * 背景：后端把「被脱离的期次」记成脱离项**当前**的执行时间，脱离项一移动，
 * 源日程的 detachedOccurrences 也跟着变 → 原期次不再被排除，源日程又把那一期画出来。
 * 后端修之前，前端在这里记住「脱离生成时的原始期次」，渲染源日程时一并排除。
 */
const STORAGE_KEY = 'fullcalendar:detach-origins';

type DetachOrigin = {
  /** 脱离生成时的原始期次（毫秒） */
  occurrenceMs: number;
  /** 源循环日程 id */
  sourceId: string;
};

function readAll(): Record<string, DetachOrigin> {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : {};
  } catch {
    return {};
  }
}

function writeAll(map: Record<string, DetachOrigin>) {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(map));
  } catch {
    // 忽略：存不下就退化成后端行为
  }
}

/** 记录一条脱离项对应的原始期次 */
export function saveDetachOrigin(
  detachedScheduleId: string | number,
  sourceId: string | number,
  occurrenceMs: number,
) {
  if (!detachedScheduleId || !sourceId || !occurrenceMs) return;
  const map = readAll();
  map[String(detachedScheduleId)] = {
    occurrenceMs: Number(occurrenceMs),
    sourceId: String(sourceId),
  };
  writeAll(map);
}

/** 取消脱离 / 删除脱离项时清掉记录 */
export function removeDetachOrigin(detachedScheduleId: string | number) {
  const map = readAll();
  const key = String(detachedScheduleId);
  if (!(key in map)) return;
  delete map[key];
  writeAll(map);
}

/** 某条源循环日程被「本地记住」需要额外排除的期次（毫秒） */
export function pinnedOccurrencesOf(sourceId: string | number): Set<number> {
  const source = String(sourceId);
  const pins = new Set<number>();
  for (const item of Object.values(readAll())) {
    if (item?.sourceId === source && Number.isFinite(item.occurrenceMs)) {
      pins.add(item.occurrenceMs);
    }
  }
  return pins;
}

/**
 * 自愈：列表里已经不存在的脱离项（被删除 / 取消脱离 / 后端清理）对应的本地记录一并清掉，
 * 否则会一直把源日程的那一期藏起来。
 */
export function pruneDetachOrigins(records: Array<Record<string, any>>) {
  const valid = new Set<string>();
  for (const rec of records || []) {
    if (rec?.detached === true && rec?.id !== undefined && rec?.id !== null) {
      valid.add(String(rec.id));
    }
  }
  const map = readAll();
  let changed = false;
  for (const key of Object.keys(map)) {
    if (!valid.has(key)) {
      delete map[key];
      changed = true;
    }
  }
  if (changed) writeAll(map);
}
