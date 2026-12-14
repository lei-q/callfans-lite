import { computed, ref } from 'vue';

import { defineStore } from 'pinia';

// WS 连接已移至 NoticeCenter.vue 单独管理，避免重复连接
// import { useNotifyWebSocket } from '#/composables/useNotifyWebSocket';

/** UI Tab（无 Reports；后端 report 域归入 alerts） */
export type NotifyCategory = 'alerts' | 'devices' | 'tasks';

/** 与后端 NotifyBusinessDomain.code 一致 */
export type NotifyBusinessDomain = 'device' | 'report' | 'task';

/**
 * 统一通知推送帧（SystemNotify 序列化，camelCase）
 * @see callfans-standard-统一通知WebSocket设计方案 §3.3
 */
export interface NotifyPushFrame {
  msgId?: string;
  notifyId?: number | string;
  messageTitle?: string;
  messageDesc?: string;
  messageContent?: string;
  messageState?: string;
  pushTime?: string;
  sceneCode?: string;
  businessDomain?: NotifyBusinessDomain | string;
  payloadJson?: string | Record<string, unknown>;
  /** 调试广播 / 控制回执 */
  type?: string;
  content?: string;
  time?: string;
  success?: boolean;
  count?: number;
}

export interface AppNotification {
  /** 列表唯一 id：优先 msgId，其次 notifyId */
  id: string;
  /** 后端通知主键，已读协议 msgId 字段传此值 */
  notifyId?: string;
  category: NotifyCategory;
  businessDomain?: NotifyBusinessDomain;
  sceneCode?: string;
  title: string;
  description: string;
  time: number;
  isRead: boolean;
  payload?: Record<string, unknown>;
}

const MAX_ITEMS = 200;
const MAX_DEDUP = 100;

const DOMAIN_TO_CATEGORY: Record<NotifyBusinessDomain, NotifyCategory> = {
  task: 'tasks',
  device: 'devices',
  report: 'alerts',
};

let localSeq = 0;

function nextLocalId(prefix: string) {
  localSeq += 1;
  return `${prefix}-${Date.now()}-${localSeq}`;
}

function isServerId(id: string) {
  return !id.startsWith('broadcast-') && !id.startsWith('local-');
}

function parsePushTime(pushTime?: string, fallback?: string): number {
  const raw = pushTime || fallback;
  if (!raw) return Date.now();
  const ms = Date.parse(raw.includes('T') ? raw : raw.replace(' ', 'T'));
  return Number.isFinite(ms) ? ms : Date.now();
}

function parsePayload(
  payloadJson?: string | Record<string, unknown>,
): Record<string, unknown> | undefined {
  if (!payloadJson) return undefined;
  if (typeof payloadJson === 'object') return payloadJson;
  try {
    return JSON.parse(payloadJson) as Record<string, unknown>;
  } catch {
    return undefined;
  }
}

function toDomain(value?: string): NotifyBusinessDomain | undefined {
  if (value === 'task' || value === 'device' || value === 'report') return value;
  return undefined;
}

function toCategory(
  domain?: NotifyBusinessDomain,
  sceneCode?: string,
): NotifyCategory {
  if (domain) return DOMAIN_TO_CATEGORY[domain];
  const scene = sceneCode ?? '';
  if (scene.includes('task') || scene.includes('aigc')) return 'tasks';
  if (scene.includes('device') || scene.includes('apk')) return 'devices';
  return 'alerts';
}

/** 将推送帧转为列表项；控制帧返回 null */
function toNotification(raw: unknown): AppNotification | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const frame = raw as NotifyPushFrame;

  if (frame.type === 'broadcast') {
    if (!frame.content) return null;
    return {
      id: nextLocalId('broadcast'),
      category: 'alerts',
      businessDomain: 'report',
      sceneCode: 'broadcast',
      title: '系统广播',
      description: frame.content,
      time: parsePushTime(frame.time),
      isRead: false,
    };
  }

  // 无业务字段则忽略（auth/ping 等已在 WS 层消化）
  const msgId = frame.msgId != null ? String(frame.msgId) : '';
  const notifyId =
    frame.notifyId != null && frame.notifyId !== ''
      ? String(frame.notifyId)
      : undefined;
  const title = frame.messageTitle?.trim() || '';
  const description =
    frame.messageDesc?.trim() || frame.messageContent?.trim() || '';
  if (!msgId && !notifyId && !title && !description) return null;

  const domain = toDomain(frame.businessDomain);
  const sceneCode = frame.sceneCode || undefined;

  return {
    id: msgId || notifyId || nextLocalId('local'),
    notifyId,
    category: toCategory(domain, sceneCode),
    businessDomain: domain,
    sceneCode,
    title: title || '系统通知',
    description: description || title,
    time: parsePushTime(frame.pushTime),
    isRead: frame.messageState === 'READ',
    payload: parsePayload(frame.payloadJson),
  };
}

function isControlReceipt(raw: unknown): raw is NotifyPushFrame {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return false;
  const type = (raw as NotifyPushFrame).type;
  return (
    type === 'read_ok' || type === 'read_all_ok' || type === 'clear_ok'
  );
}

export const useNotifyStore = defineStore('app-notify', () => {
  const items = ref<AppNotification[]>([]);
  const activeTab = ref<'all' | NotifyCategory>('all');
  const seenIds = new Set<string>();
  const seenQueue: string[] = [];
  // WS 实例已移至 NoticeCenter.vue；这里保留 noop 避免旧铃铛引用报错
  const ws = {
    connect(_handler: (data: unknown) => void) {},
    disconnect() {},
    sendAck(_msgId: string) {},
    sendRead(_msgId: string) {},
    sendReadAll() {},
    sendClear(_count?: number) {},
    isConnected: ref(false),
    isAuthenticated: ref(false),
  };

  const unreadCount = computed(
    () => items.value.filter((item) => !item.isRead).length,
  );

  const counts = computed(() => {
    const next = { all: items.value.length, alerts: 0, tasks: 0, devices: 0 };
    for (const item of items.value) next[item.category] += 1;
    return next;
  });

  const filteredItems = computed(() =>
    activeTab.value === 'all'
      ? items.value
      : items.value.filter((item) => item.category === activeTab.value),
  );

  function remember(id: string) {
    if (seenIds.has(id)) return false;
    seenIds.add(id);
    seenQueue.push(id);
    if (seenQueue.length > MAX_DEDUP) {
      const old = seenQueue.shift();
      if (old) seenIds.delete(old);
    }
    return true;
  }

  function pushItem(item: AppNotification) {
    if (!remember(item.id)) return;
    items.value = [item, ...items.value].slice(0, MAX_ITEMS);
    // 仅后端 msgId 需要 ACK（本地生成的 broadcast/local 前缀不回）
    if (isServerId(item.id)) {
      ws.sendAck(item.id);
    }
  }

  function applyReadOk(frame: NotifyPushFrame) {
    if (frame.success === false) return;
    const key = frame.msgId != null ? String(frame.msgId) : '';
    if (!key) return;
    for (const item of items.value) {
      if (item.id === key || item.notifyId === key) {
        item.isRead = true;
      }
    }
  }

  function applyReadAllOk(_frame: NotifyPushFrame) {
    for (const item of items.value) item.isRead = true;
  }

  function onWsData(data: unknown) {
    if (isControlReceipt(data)) {
      if (data.type === 'read_ok') applyReadOk(data);
      if (data.type === 'read_all_ok') applyReadAllOk(data);
      if (data.type === 'clear_ok') clearAllLocal();
      return;
    }
    if (Array.isArray(data)) {
      for (const row of data) {
        const item = toNotification(row);
        if (item) pushItem(item);
      }
      return;
    }
    const item = toNotification(data);
    if (item) pushItem(item);
  }

  function start() {
    ws.connect(onWsData);
  }

  function stop() {
    ws.disconnect();
  }

  /** 已读协议：msgId 字段传 notifyId */
  function resolveReadMsgId(item: AppNotification) {
    return item.notifyId || (isServerId(item.id) ? item.id : '');
  }

  function markRead(id: string) {
    const target = items.value.find((item) => item.id === id);
    if (!target || target.isRead) return;
    target.isRead = true;
    const msgId = resolveReadMsgId(target);
    if (msgId) ws.sendRead(msgId);
  }

  function markAllRead() {
    const hasUnread = items.value.some((item) => !item.isRead);
    if (!hasUnread) return;
    for (const item of items.value) item.isRead = true;
    ws.sendReadAll();
  }

  function clearAllLocal() {
    items.value = [];
    seenIds.clear();
    seenQueue.length = 0;
  }

  function clearAll() {
    const count = items.value.length;
    if (count <= 0) return;
    clearAllLocal();
    ws.sendClear(count);
  }

  function setActiveTab(tab: 'all' | NotifyCategory) {
    activeTab.value = tab;
  }

  function $reset() {
    clearAllLocal();
    activeTab.value = 'all';
  }

  return {
    $reset,
    items,
    activeTab,
    unreadCount,
    counts,
    filteredItems,
    isConnected: ws.isConnected,
    isAuthenticated: ws.isAuthenticated,
    start,
    stop,
    markRead,
    markAllRead,
    clearAll,
    setActiveTab,
  };
});
