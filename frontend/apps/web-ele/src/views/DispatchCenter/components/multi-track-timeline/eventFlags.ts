/**
 * 事件级实时标记（纯函数）：后端事件列表 / 事件 WS 每个事件携带的
 * screenDominance / screenDominanceTopicId / deviceShortage。
 */
export interface EventFlags {
  /** 到事件结束仍凑不够计划设备数 */
  deviceShortage?: boolean;
  /** 该事件当前是否处于霸屏中 */
  screenDominance?: boolean;
  /** 正在霸屏的话题 id；null 表示取不到（事件级霸屏） */
  screenDominanceTopicId?: null | string;
}

const FLAG_KEYS = [
  'screenDominance',
  'screenDominanceTopicId',
  'deviceShortage',
] as const;

/** 从 WS 事件对象中提取标记字段；一个都没有返回 undefined */
export function extractEventFlags(
  data: null | Record<string, any> | undefined,
): EventFlags | undefined {
  if (!data) return undefined;
  const out: Record<string, any> = {};
  let has = false;
  for (const k of FLAG_KEYS) {
    if (data[k] !== undefined) {
      out[k] = data[k];
      has = true;
    }
  }
  return has ? (out as EventFlags) : undefined;
}

/** 把 WS 标记写入事件列表（原地修改）；有任何变化返回 true */
export function applyEventFlags(
  events: Array<Record<string, any>>,
  flags: Map<string, EventFlags>,
): boolean {
  let changed = false;
  for (const ev of events) {
    const f = flags.get(ev.eventId);
    if (!f) continue;
    for (const k of FLAG_KEYS) {
      if (f[k] !== undefined && ev[k] !== f[k]) {
        ev[k] = f[k];
        changed = true;
      }
    }
  }
  return changed;
}

/**
 * 某事件的霸屏状态：WS 标记优先，回退事件列表字段（queryEventList）。
 * 未霸屏时 topicId 恒为 null（忽略残留值）。
 */
export function resolveScreenDominance(
  flags: Map<string, EventFlags> | null | undefined,
  events: Array<{ eventId?: string } & Record<string, any>> | null | undefined,
  eventId: string | undefined,
): { active: boolean; topicId: null | string } {
  if (!eventId) return { active: false, topicId: null };
  const ws = flags?.get(eventId);
  const ev = (events ?? []).find((e) => e.eventId === eventId);
  const active = (ws?.screenDominance ?? ev?.screenDominance) === true;
  if (!active) return { active: false, topicId: null };
  const topicId =
    ws?.screenDominance === undefined
      ? (ev?.screenDominanceTopicId ?? null)
      : (ws.screenDominanceTopicId ?? null);
  return { active: true, topicId };
}

/**
 * 取消霸屏按钮：后端 screenDominance 为准；冷却中（刚触发、WS 尚未推送）作为辅助也显示。
 * topic 为 null 表示事件级取消（topicId 为 null / 不在话题列表）。
 */
export function resolveCancelDominanceTarget<T extends { id: string }>(
  dom: { active: boolean; topicId: null | string },
  coolingTopicId: null | string | undefined,
  topics: readonly T[],
): { topic: null | T; visible: boolean } {
  if (dom.active) {
    const topic = dom.topicId
      ? (topics.find((t) => t.id === dom.topicId) ?? null)
      : null;
    return { visible: true, topic };
  }
  if (coolingTopicId) {
    return {
      visible: true,
      topic: topics.find((t) => t.id === coolingTopicId) ?? null,
    };
  }
  return { visible: false, topic: null };
}
