/**
 * REQ-002 v1.3 设备通知提醒（纯 WebSocket）
 *
 * 建连对齐铃铛 useNotifyWebSocket（鉴权 / 心跳同一套 BaseNotifyCapable）：
 * - 本地: wss://test.callfansai.cn/ws/notify-alert/{lang}
 * - 非开发: wss://{host}/ws/notify-alert/{lang}
 * - onopen 只发首帧 auth；auth_ok 后再 sub(appId + deviceIds) + 25s ping
 * - sub 后：snapshot（角标）→ messages（明细，整表覆盖）
 * - 新消息：插到对应 deviceId 列表最前；已读用 message_ack
 *
 * 挂载键：平台 deviceId；角标行键：(deviceId|appPackage)；明细键：eventId
 */
import { computed, ref, shallowRef } from 'vue';

import { preferences } from '@vben/preferences';
import { useAccessStore } from '@vben/stores';

import { wsOrigin } from './ws-origin';

import type {
  NotifyAlertAckResultFrame,
  NotifyAlertApp,
  NotifyAlertDevice,
  NotifyAlertErrorFrame,
  NotifyAlertMessageAckResultFrame,
  NotifyAlertMessageItem,
  NotifyAlertMessagesFrame,
  NotifyAlertSnapshotFrame,
  NotifyAlertWsAckedFrame,
  NotifyAlertWsAlertFrame,
} from '#/api/core/notify-alert';

const MAX_RECONNECT_DELAY = 30_000;
const BASE_RECONNECT_DELAY = 1000;
/** 与文档一致 25s；消息通知是 30s，本端点按 REQ-002 */
const KEEPALIVE_MS = 25_000;
/** 服务端 10s 未鉴权会踢；提前重连 */
const AUTH_TIMEOUT_MS = 8_000;
const ACK_TIMEOUT_MS = 8_000;
const MESSAGES_LIMIT = 100;
const MAX_MESSAGES = 200;

export interface NotifyAlertRow extends NotifyAlertApp {
  deviceKey: string;
  deviceId?: string | null;
  ingestDeviceId?: string | null;
  bound: boolean;
  deviceIp?: string;
  deviceName?: string;
}

export interface NotifyAlertPreview {
  deviceKey: string;
  deviceId?: string | null;
  appPackage: string;
  appName?: string;
  lastSummary?: string | null;
  unreadCount: number;
}

/** 列表展示用（对齐顶部消息通知 isRead） */
export interface NotifyAlertMessageView extends NotifyAlertMessageItem {
  deviceKey: string;
  isRead: boolean;
}

type ControlFrame = {
  type?: string;
  reason?: string;
  error?: string;
};

function resolveDeviceKey(
  deviceId?: string | null,
  ingestDeviceId?: string | null,
): string {
  const id = (deviceId ?? '').trim();
  if (id) return id;
  return (ingestDeviceId ?? '').trim();
}

function alertKey(deviceKey: string, appPackage: string) {
  return `${deviceKey}|${appPackage}`;
}

function buildWsUrl(): string {
  const lang = preferences.app.locale?.trim() || 'zh-CN';
  if (import.meta.env.DEV) {
    return `wss://test.callfansai.cn/ws/notify-alert/${encodeURIComponent(lang)}`;
  }
  return `${wsOrigin()}/ws/notify-alert/${encodeURIComponent(lang)}`;
}

function clearTimer(timer: ReturnType<typeof setTimeout> | null) {
  if (timer) clearTimeout(timer);
  return null;
}

function clearIntervalTimer(timer: ReturnType<typeof setInterval> | null) {
  if (timer) clearInterval(timer);
  return null;
}

function rowsFromDevices(devices: NotifyAlertDevice[] = []): NotifyAlertRow[] {
  const rows: NotifyAlertRow[] = [];
  for (const d of devices) {
    const deviceKey = resolveDeviceKey(d.deviceId, d.ingestDeviceId);
    if (!deviceKey) continue;
    for (const app of d.apps ?? []) {
      if (!app?.appPackage) continue;
      rows.push({
        ...app,
        deviceKey,
        deviceId: d.deviceId ?? null,
        ingestDeviceId: d.ingestDeviceId ?? null,
        bound: d.bound !== false && !!(d.deviceId ?? '').trim(),
        deviceIp: d.deviceIp,
        deviceName: d.deviceName,
        unreadCount: Number(app.unreadCount) || 0,
        revision: Number(app.revision) || 0,
      });
    }
  }
  return rows;
}

function normalizeMessage(
  raw: NotifyAlertMessageItem,
  isRead = false,
): NotifyAlertMessageView | null {
  const eventId = `${raw.eventId ?? ''}`.trim();
  if (!eventId) return null;
  const deviceKey = resolveDeviceKey(raw.deviceId, raw.ingestDeviceId);
  if (!deviceKey) return null;
  return {
    ...raw,
    eventId,
    deviceKey,
    appPackage: `${raw.appPackage ?? ''}`.trim(),
    isRead,
  };
}

export function useNotifyAlert() {
  const revisions = new Map<string, number>();
  const rowMap = shallowRef(new Map<string, NotifyAlertRow>());
  /** 未读明细：整表覆盖（messages）；增量插到队头 */
  const messageList = ref<NotifyAlertMessageView[]>([]);
  const activePreview = ref<NotifyAlertPreview | null>(null);
  const lastError = ref<string | null>(null);

  let ws: WebSocket | null = null;
  let generation = 0;
  let intentionalClose = false;
  let authFailed = false;
  let authenticated = false;
  let reconnectAttempts = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let keepaliveTimer: ReturnType<typeof setInterval> | null = null;
  let authTimer: ReturnType<typeof setTimeout> | null = null;
  let subscribedDeviceIds: string[] = [];
  /** 社媒应用类型（平台 appId），sub 必传 */
  let subscribedAppId = '';
  /** 最近一次已发出的 sub 指纹，避免 chips/mode 连续触发重复发 */
  let lastSentSubKey = '';
  /** 是否处于应保持连接的业务态（对齐 notify 的 onMessage 存活语义） */
  let shouldRun = false;
  const pendingQueue: Record<string, unknown>[] = [];
  let ackWaiters: Array<{
    match: (f: NotifyAlertAckResultFrame) => boolean;
    resolve: (ok: boolean) => void;
    timer: ReturnType<typeof setTimeout>;
  }> = [];

  const isConnected = ref(false);
  const isAuthenticated = ref(false);

  /**
   * 挂载索引：优先平台 deviceId；未绑定（bound=false）时用 deviceIp 兜底。
   * 同一行可同时挂在 id / ip 两个键上，便于卡片查找。
   */
  const unreadByMountKey = computed(() => {
    const map = new Map<string, NotifyAlertRow[]>();
    for (const row of rowMap.value.values()) {
      if (row.unreadCount <= 0) continue;
      const keys = new Set<string>();
      const id = (row.deviceId ?? '').trim();
      const ip = (row.deviceIp ?? '').trim();
      if (id) keys.add(id);
      if (ip) keys.add(ip);
      if (!keys.size) continue;
      for (const key of keys) {
        const list = map.get(key) ?? [];
        list.push(row);
        map.set(key, list);
      }
    }
    for (const list of map.values()) {
      list.sort((a, b) => (b.lastEventAt ?? 0) - (a.lastEventAt ?? 0));
    }
    return map;
  });

  /** @deprecated 兼容旧名；请优先用 getUnreadAppsForDevice */
  const unreadByDeviceId = unreadByMountKey;

  function getUnreadAppsByDeviceId(deviceId?: string | null): NotifyAlertRow[] {
    const id = `${deviceId ?? ''}`.trim();
    if (!id) return [];
    return unreadByMountKey.value.get(id) ?? [];
  }

  function matchDeviceRow(
    row: NotifyAlertRow,
    opts: { deviceId?: string | null; deviceIp?: string | null },
  ) {
    const id = `${opts.deviceId ?? ''}`.trim();
    const ip = `${opts.deviceIp ?? ''}`.trim();
    if (id && (row.deviceId ?? '').trim() === id) return true;
    if (ip && (row.deviceIp ?? '').trim() === ip) return true;
    return false;
  }

  /** 平台 id 命中优先，否则用 deviceIp（未绑定快照只有 ip + ingestDeviceId） */
  function getUnreadAppsForDevice(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }): NotifyAlertRow[] {
    const id = `${opts.deviceId ?? ''}`.trim();
    const ip = `${opts.deviceIp ?? ''}`.trim();
    if (id) {
      const byId = unreadByMountKey.value.get(id);
      if (byId?.length) return byId;
    }
    if (ip) return unreadByMountKey.value.get(ip) ?? [];
    return [];
  }

  /** 含已读（unreadCount=0）的全部应用行，供右侧铃铛列表 */
  function getAppsForDevice(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }): NotifyAlertRow[] {
    const list = [...rowMap.value.values()].filter((row) =>
      matchDeviceRow(row, opts),
    );
    list.sort((a, b) => {
      const ur = (b.unreadCount || 0) - (a.unreadCount || 0);
      if (ur !== 0) return ur;
      return (b.lastEventAt ?? 0) - (a.lastEventAt ?? 0);
    });
    return list;
  }

  function getMessagesForDevice(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }): NotifyAlertMessageView[] {
    const id = `${opts.deviceId ?? ''}`.trim();
    const ip = `${opts.deviceIp ?? ''}`.trim();
    return messageList.value.filter((m) => {
      if (id && (m.deviceId ?? '').trim() === id) return true;
      if (id && m.deviceKey === id) return true;
      if (ip && (m.deviceIp ?? '').trim() === ip) return true;
      return false;
    });
  }

  function getMessageUnreadCountForDevice(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }): number {
    return getMessagesForDevice(opts).filter((m) => !m.isRead).length;
  }

  /** messages 帧：整表覆盖本地明细（文档：不要增量合并） */
  function applyMessagesFrame(frame: NotifyAlertMessagesFrame) {
    const next: NotifyAlertMessageView[] = [];
    const seen = new Set<string>();
    for (const raw of frame.messages ?? []) {
      const msg = normalizeMessage(raw, false);
      if (!msg || seen.has(msg.eventId)) continue;
      seen.add(msg.eventId);
      next.push(msg);
    }
    next.sort((a, b) => (b.eventTs ?? 0) - (a.eventTs ?? 0));
    messageList.value = next.slice(0, MAX_MESSAGES);
    console.info('[NotifyAlert] messages 整表覆盖', {
      total: frame.total,
      n: messageList.value.length,
    });
  }

  /** 新消息插到最前（按 deviceId 归入列表展示） */
  function prependMessage(
    raw: NotifyAlertMessageItem,
    opts?: { isRead?: boolean },
  ) {
    const msg = normalizeMessage(raw, opts?.isRead === true);
    if (!msg) return;
    const rest = messageList.value.filter((m) => m.eventId !== msg.eventId);
    messageList.value = [msg, ...rest].slice(0, MAX_MESSAGES);
  }

  function pullMessages() {
    send({ type: 'messages', limit: MESSAGES_LIMIT });
  }

  function markMessagesReadLocal(eventIds: string[]) {
    if (!eventIds.length) return;
    const idSet = new Set(eventIds.map((id) => `${id}`.trim()).filter(Boolean));
    messageList.value = messageList.value.map((m) =>
      idSet.has(m.eventId) ? { ...m, isRead: true } : m,
    );
  }

  function removeMessagesLocal(eventIds?: string[]) {
    if (!eventIds?.length) {
      messageList.value = [];
      return;
    }
    const idSet = new Set(eventIds.map((id) => `${id}`.trim()).filter(Boolean));
    messageList.value = messageList.value.filter((m) => !idSet.has(m.eventId));
  }

  function applyMessageAckResult(frame: NotifyAlertMessageAckResultFrame) {
    const ids = frame.eventIds ?? [];
    if (ids.length) {
      markMessagesReadLocal(ids);
      return;
    }
    // scope=SUB 等：无 eventIds 时把当前列表标已读
    messageList.value = messageList.value.map((m) => ({ ...m, isRead: true }));
  }

  function resetAuthState() {
    authenticated = false;
    isAuthenticated.value = false;
  }

  function isLive() {
    return (
      !!ws &&
      (ws.readyState === WebSocket.OPEN ||
        ws.readyState === WebSocket.CONNECTING)
    );
  }

  function sendJson(socket: WebSocket, payload: Record<string, unknown>) {
    if (socket.readyState !== WebSocket.OPEN) return;
    socket.send(JSON.stringify(payload));
  }

  function send(payload: Record<string, unknown>) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify(payload));
      return;
    }
    pendingQueue.push(payload);
  }

  function flushQueue(socket: WebSocket) {
    while (pendingQueue.length) {
      const frame = pendingQueue.shift();
      if (frame) sendJson(socket, frame);
    }
  }

  function sendAuth(socket: WebSocket) {
    const token = useAccessStore().accessToken;
    if (!token) {
      console.warn('[NotifyAlert] 无 accessToken，跳过鉴权');
      return;
    }
    sendJson(socket, { type: 'auth', token });
  }

  function buildSubKey(appId: string, deviceIds: string[]) {
    return `${appId}|${deviceIds.join(',')}`;
  }

  function sendSub(socket?: WebSocket | null, force = false) {
    const appId = subscribedAppId.trim();
    if (!appId) {
      console.warn('[NotifyAlert] sub 缺少必传 appId，跳过');
      return;
    }
    const key = buildSubKey(appId, subscribedDeviceIds);
    // 相同订阅不重复发（auth_ok / chips / appId watch 容易连打）
    if (!force && key === lastSentSubKey) return;

    const payload = {
      type: 'sub',
      appId,
      deviceIds: subscribedDeviceIds,
    };
    if (socket) {
      sendJson(socket, payload);
      lastSentSubKey = key;
      return;
    }
    send(payload);
    lastSentSubKey = key;
  }

  function startKeepalive(socket: WebSocket) {
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);
    keepaliveTimer = setInterval(() => {
      if (socket !== ws || !authenticated) return;
      // 对齐文档 §7.2：{"type":"ping","ts":...}；铃铛无 ts，本端点必须带
      sendJson(socket, { type: 'ping', ts: Date.now() });
    }, KEEPALIVE_MS);
  }

  function clearAuthTimer() {
    authTimer = clearTimer(authTimer);
  }

  function armAuthTimeout(socket: WebSocket, gen: number) {
    clearAuthTimer();
    authTimer = setTimeout(() => {
      if (gen !== generation || ws !== socket || authenticated) return;
      console.warn('[NotifyAlert] 鉴权超时，重连');
      try {
        socket.close();
      } catch {
        /* ignore */
      }
    }, AUTH_TIMEOUT_MS);
  }

  function replaceAllRows(rows: NotifyAlertRow[]) {
    const next = new Map<string, NotifyAlertRow>();
    revisions.clear();
    for (const row of rows) {
      const key = alertKey(row.deviceKey, row.appPackage);
      next.set(key, row);
      revisions.set(key, row.revision);
    }
    rowMap.value = next;
  }

  function upsertRow(row: NotifyAlertRow) {
    const key = alertKey(row.deviceKey, row.appPackage);
    const existed = revisions.has(key);
    const prevRev = revisions.get(key) ?? 0;
    // 首条必须写入；已存在时才按 revision 丢过期帧（避免 revision=0 永远进不来）
    if (existed && row.revision <= prevRev) return false;
    revisions.set(key, row.revision);
    const next = new Map(rowMap.value);
    next.set(key, row);
    rowMap.value = next;
    return true;
  }

  function applySnapshot(frame: NotifyAlertSnapshotFrame) {
    const devices = frame.devices ?? [];
    const subApp = subscribedAppId.trim();
    const frameApp = `${frame.appId ?? ''}`.trim();

    // auth_ok 后会先推一帧全量 snapshot，sub(appId) 后再推一帧带 appId 的范围帧。
    // 若范围帧 devices=[]（如当前 app 无未读），不能把前面有效未读整表冲掉。
    if (subApp && frameApp) {
      if (frameApp !== subApp) return;
      if (devices.length === 0) {
        console.warn(
          '[NotifyAlert] 忽略空 scoped snapshot，保留现有未读',
          frameApp,
          frame.appPackage,
        );
        return;
      }
    }

    replaceAllRows(rowsFromDevices(devices));
  }

  function applyAlert(frame: NotifyAlertWsAlertFrame) {
    if (!frame.appPackage) {
      console.warn('[NotifyAlert] alert 缺 appPackage，丢弃', frame);
      return;
    }
    const deviceKey = resolveDeviceKey(frame.deviceId, frame.ingestDeviceId);
    if (!deviceKey) {
      console.warn('[NotifyAlert] alert 无 deviceId/ingestDeviceId，丢弃', frame);
      return;
    }
    const ok = upsertRow({
      deviceKey,
      deviceId: frame.deviceId ?? null,
      ingestDeviceId: frame.ingestDeviceId ?? null,
      bound: frame.bound !== false && !!(frame.deviceId ?? '').trim(),
      deviceIp: frame.deviceIp,
      appPackage: frame.appPackage,
      appName: frame.appName,
      appCategory: frame.appCategory,
      unreadCount: Number(frame.unreadCount) || 0,
      totalCount: frame.totalCount,
      lastEventAt: frame.lastEventAt,
      lastSummary: frame.lastSummary,
      revision: Number(frame.revision) || 0,
    });
    if (!ok) {
      console.warn('[NotifyAlert] alert 被 revision 丢弃', {
        deviceKey,
        appPackage: frame.appPackage,
        revision: frame.revision,
      });
      return;
    }
    console.info('[NotifyAlert] alert 已入库', {
      deviceKey,
      deviceIp: frame.deviceIp,
      appPackage: frame.appPackage,
      unreadCount: frame.unreadCount,
    });

    // 新消息明细插到队头（有 eventId 用服务端 id；否则用 revision 合成，待下次 messages 整表覆盖校正）
    const summary =
      `${frame.summary ?? ''}`.trim() ||
      `${frame.lastSummary ?? ''}`.trim() ||
      `${frame.text ?? ''}`.trim();
    const eventId =
      `${frame.eventId ?? ''}`.trim() ||
      `alert:${deviceKey}:${frame.appPackage}:${frame.revision}:${frame.eventTs ?? frame.lastEventAt ?? 0}`;
    prependMessage({
      eventId,
      deviceId: frame.deviceId ?? null,
      ingestDeviceId: frame.ingestDeviceId ?? null,
      bound: frame.bound,
      deviceIp: frame.deviceIp,
      appPackage: frame.appPackage,
      appName: frame.appName,
      title: `${frame.title ?? ''}`.trim() || frame.appName,
      text: frame.text,
      summary: summary || undefined,
      eventTs: frame.eventTs ?? frame.lastEventAt,
    });
  }

  function applyAffected(item: {
    deviceId?: string | null;
    ingestDeviceId?: string | null;
    bound?: boolean;
    appPackage: string;
    unreadCount: number;
    revision: number;
  }) {
    if (!item.appPackage) return;
    const deviceKey = resolveDeviceKey(item.deviceId, item.ingestDeviceId);
    if (!deviceKey) return;
    const key = alertKey(deviceKey, item.appPackage);
    const old = rowMap.value.get(key);
    upsertRow({
      deviceKey,
      deviceId: item.deviceId ?? old?.deviceId ?? null,
      ingestDeviceId: item.ingestDeviceId ?? old?.ingestDeviceId ?? null,
      bound:
        item.bound !== undefined
          ? item.bound
          : !!(item.deviceId ?? old?.deviceId ?? '').toString().trim(),
      deviceIp: old?.deviceIp,
      deviceName: old?.deviceName,
      appPackage: item.appPackage,
      appName: old?.appName,
      appCategory: old?.appCategory,
      unreadCount: Number(item.unreadCount) || 0,
      totalCount: old?.totalCount,
      lastEventAt: old?.lastEventAt,
      lastSummary: old?.lastSummary,
      revision: Number(item.revision) || 0,
    });
  }

  function applyAcked(frame: NotifyAlertWsAckedFrame) {
    const deviceKey = resolveDeviceKey(frame.deviceId, frame.ingestDeviceId);
    if (!deviceKey) return;

    if (frame.appPackage) {
      applyAffected({
        deviceId: frame.deviceId,
        ingestDeviceId: frame.ingestDeviceId,
        bound: frame.bound,
        appPackage: frame.appPackage,
        unreadCount: Number(frame.unreadCount) || 0,
        revision: Number(frame.revision) || 0,
      });
      return;
    }

    for (const old of rowMap.value.values()) {
      if (old.deviceKey !== deviceKey) continue;
      applyAffected({
        deviceId: frame.deviceId ?? old.deviceId,
        ingestDeviceId: frame.ingestDeviceId ?? old.ingestDeviceId,
        bound: frame.bound ?? old.bound,
        appPackage: old.appPackage,
        unreadCount: 0,
        revision: Number(frame.revision) || old.revision + 1,
      });
    }
  }

  function applyAckResult(frame: NotifyAlertAckResultFrame) {
    for (const item of frame.affected ?? []) {
      applyAffected(item);
    }
    const still: typeof ackWaiters = [];
    let resolvedEmpty = false;
    for (const w of ackWaiters) {
      const hitAffected = (frame.affected ?? []).length > 0 && w.match(frame);
      const hitEmpty =
        !resolvedEmpty &&
        frame.cleared === 0 &&
        !(frame.affected ?? []).length;
      if (hitAffected || hitEmpty) {
        if (hitEmpty) resolvedEmpty = true;
        clearTimeout(w.timer);
        w.resolve(true);
      } else {
        still.push(w);
      }
    }
    ackWaiters = still;
  }

  function setActivePreview(row: NotifyAlertRow | null) {
    if (!row) {
      activePreview.value = null;
      return;
    }
    activePreview.value = {
      deviceKey: row.deviceKey,
      deviceId: row.deviceId,
      appPackage: row.appPackage,
      appName: row.appName,
      lastSummary: row.lastSummary,
      unreadCount: row.unreadCount,
    };
  }

  function clearActivePreview() {
    activePreview.value = null;
  }

  function handleBusinessFrame(data: unknown) {
    if (!data || typeof data !== 'object' || Array.isArray(data)) return;
    const frame = data as { type?: string; eventId?: string };
    switch (frame.type) {
      case 'snapshot':
        applySnapshot(data as NotifyAlertSnapshotFrame);
        return;
      case 'messages':
        applyMessagesFrame(data as NotifyAlertMessagesFrame);
        return;
      case 'message':
        // 单条推送：按 deviceId 插到最前
        prependMessage(data as NotifyAlertMessageItem);
        return;
      case 'message_ack_result':
        applyMessageAckResult(data as NotifyAlertMessageAckResultFrame);
        return;
      case 'alert':
        applyAlert(data as NotifyAlertWsAlertFrame);
        return;
      case 'acked':
        applyAcked(data as NotifyAlertWsAckedFrame);
        return;
      case 'ack_result':
        applyAckResult(data as NotifyAlertAckResultFrame);
        return;
      case 'error': {
        const err = data as NotifyAlertErrorFrame;
        lastError.value = err.reason || 'error';
        console.warn('[NotifyAlert] error:', err.reason);
        for (const w of ackWaiters) {
          clearTimeout(w.timer);
          w.resolve(false);
        }
        ackWaiters = [];
        return;
      }
      default: {
        // 无 type 但带 eventId 的明细推送 → 插队
        if (`${frame.eventId ?? ''}`.trim()) {
          prependMessage(data as NotifyAlertMessageItem);
        }
        break;
      }
    }
  }

  function scheduleReconnect() {
    if (intentionalClose || authFailed || !shouldRun) return;
    reconnectTimer = clearTimer(reconnectTimer);
    const delay = Math.min(
      BASE_RECONNECT_DELAY * 2 ** reconnectAttempts,
      MAX_RECONNECT_DELAY,
    );
    reconnectAttempts += 1;
    reconnectTimer = setTimeout(() => {
      if (intentionalClose || authFailed || !shouldRun || isLive()) return;
      connect();
    }, delay);
  }

  /** 对齐 useNotifyWebSocket.connect */
  function connect() {
    if (isLive()) return;

    const token = useAccessStore().accessToken;
    if (!token) {
      console.warn('[NotifyAlert] 未登录，不建立连接');
      return;
    }

    shouldRun = true;
    intentionalClose = false;
    authFailed = false;
    resetAuthState();
    lastSentSubKey = '';
    reconnectTimer = clearTimer(reconnectTimer);
    clearAuthTimer();
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);

    const url = buildWsUrl();
    const gen = ++generation;
    let socket: WebSocket;
    try {
      console.info('[NotifyAlert] connecting', url);
      socket = new WebSocket(url);
    } catch (error) {
      console.error('[NotifyAlert] URL 非法:', error);
      scheduleReconnect();
      return;
    }
    ws = socket;

    socket.onopen = () => {
      if (gen !== generation || ws !== socket) return;
      isConnected.value = true;
      reconnectAttempts = 0;
      // 对齐铃铛：onopen 只发首帧 auth（文档：10s 内首帧必须是 auth）
      sendAuth(socket);
      armAuthTimeout(socket, gen);
    };

    socket.onmessage = (event) => {
      if (gen !== generation || ws !== socket) return;

      let data: unknown;
      try {
        data = JSON.parse(String(event.data));
      } catch {
        return;
      }

      if (!data || typeof data !== 'object' || Array.isArray(data)) {
        return;
      }

      const frame = data as ControlFrame;
      if (frame.type) {
        console.info('[NotifyAlert] ←', frame.type);
      }
      switch (frame.type) {
        case 'auth_ok': {
          // 对齐铃铛：auth_ok 后才开心跳；本端点再补 sub（未鉴权进不了广播）
          authenticated = true;
          isAuthenticated.value = true;
          clearAuthTimer();
          startKeepalive(socket);
          sendSub(socket);
          flushQueue(socket);
          return;
        }
        case 'auth_fail': {
          console.warn('[NotifyAlert] 鉴权失败:', frame.reason);
          clearAuthTimer();
          resetAuthState();
          authFailed = true;
          keepaliveTimer = clearIntervalTimer(keepaliveTimer);
          socket.close();
          return;
        }
        case 'pong':
          return;
        case 'error': {
          handleBusinessFrame(data);
          return;
        }
        default: {
          if (frame.error) {
            console.warn('[NotifyAlert] 服务端错误:', frame.error);
            return;
          }
          // snapshot / alert / acked / ack_result …
          handleBusinessFrame(data);
        }
      }
    };

    socket.onerror = () => {
      if (gen !== generation || ws !== socket) return;
      console.error('[NotifyAlert] 连接错误');
    };

    socket.onclose = () => {
      if (gen !== generation || ws !== socket) return;
      ws = null;
      isConnected.value = false;
      resetAuthState();
      clearAuthTimer();
      keepaliveTimer = clearIntervalTimer(keepaliveTimer);
      if (!intentionalClose && !authFailed) scheduleReconnect();
    };
  }

  function disconnect() {
    shouldRun = false;
    intentionalClose = true;
    authFailed = false;
    generation += 1;
    reconnectTimer = clearTimer(reconnectTimer);
    clearAuthTimer();
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);
    for (const w of ackWaiters) {
      clearTimeout(w.timer);
      w.resolve(false);
    }
    ackWaiters = [];
    pendingQueue.length = 0;
    const socket = ws;
    ws = null;
    socket?.close();
    isConnected.value = false;
    resetAuthState();
    lastSentSubKey = '';
  }

  function refresh() {
    send({ type: 'refresh' });
  }

  /**
   * 矩阵搜索/翻页后：强制用最新 deviceIds 重发 sub，并 refresh 拉最新 snapshot。
   */
  function syncAfterMatrixPage(deviceIds: string[], appId?: string | null) {
    const nextIds = [
      ...new Set(deviceIds.map((id) => `${id}`.trim()).filter(Boolean)),
    ];
    const nextAppId =
      appId != null ? `${appId}`.trim() : subscribedAppId.trim();
    if (!nextAppId) return;

    subscribedDeviceIds = nextIds;
    subscribedAppId = nextAppId;
    if (!(authenticated && ws)) return;
    sendSub(ws, true);
    refresh();
  }

  function updateSubscription(deviceIds: string[], appId?: string | null) {
    const nextIds = [
      ...new Set(deviceIds.map((id) => `${id}`.trim()).filter(Boolean)),
    ];
    const nextAppId =
      appId != null ? `${appId}`.trim() : subscribedAppId.trim();
    if (!nextAppId) {
      console.warn('[NotifyAlert] sub 缺少必传 appId，跳过');
      return;
    }
    const sameIds =
      nextIds.length === subscribedDeviceIds.length &&
      nextIds.every((id, i) => id === subscribedDeviceIds[i]);
    if (sameIds && nextAppId === subscribedAppId.trim()) return;

    subscribedDeviceIds = nextIds;
    subscribedAppId = nextAppId;
    if (authenticated && ws) sendSub(ws);
  }

  function waitAckResult(
    match: (f: NotifyAlertAckResultFrame) => boolean,
  ): Promise<boolean> {
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        ackWaiters = ackWaiters.filter((w) => w.resolve !== resolve);
        resolve(false);
      }, ACK_TIMEOUT_MS);

      ackWaiters.push({
        match,
        resolve: (ok) => {
          clearTimeout(timer);
          resolve(ok);
        },
        timer,
      });
    });
  }

  /** 单条消息已读（message_ack） */
  function markMessageRead(msg: NotifyAlertMessageView): boolean {
    if (msg.isRead) return true;
    lastError.value = null;
    markMessagesReadLocal([msg.eventId]);
    // 合成 id（alert:…）仅本地标记；真实 eventId 才回执服务端
    if (!msg.eventId.startsWith('alert:')) {
      send({ type: 'message_ack', eventIds: [msg.eventId] });
    }
    return true;
  }

  /** 设备下未读消息全部已读 */
  function markDeviceMessagesRead(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }): boolean {
    lastError.value = null;
    const unread = getMessagesForDevice(opts).filter((m) => !m.isRead);
    if (!unread.length) return true;
    const realIds = unread
      .map((m) => m.eventId)
      .filter((id) => id && !id.startsWith('alert:'));
    markMessagesReadLocal(unread.map((m) => m.eventId));
    if (realIds.length) {
      send({ type: 'message_ack', eventIds: realIds });
    }
    return true;
  }

  /** 单应用已读（消除角标未读） */
  function markAppRead(row: NotifyAlertRow): Promise<boolean> {
    setActivePreview(row);
    lastError.value = null;

    const payload: Record<string, unknown> = {
      type: 'alert_ack',
      scope: 'APP',
      appPackage: row.appPackage,
      deviceId: row.deviceId || null,
      ingestDeviceId: row.deviceId ? null : row.ingestDeviceId || null,
    };

    const pending = waitAckResult((f) => {
      const hit = (f.affected ?? []).some((a) => {
        const key = resolveDeviceKey(a.deviceId, a.ingestDeviceId);
        return key === row.deviceKey && a.appPackage === row.appPackage;
      });
      return hit || (f.cleared === 0 && !(f.affected ?? []).length);
    });
    send(payload);
    return pending;
  }

  /** 整台设备角标全部已读 */
  function markDeviceRead(row: {
    deviceKey: string;
    deviceId?: string | null;
    ingestDeviceId?: string | null;
  }): Promise<boolean> {
    lastError.value = null;
    const payload: Record<string, unknown> = {
      type: 'alert_ack',
      scope: 'DEVICE',
      deviceId: row.deviceId || null,
      ingestDeviceId: row.deviceId ? null : row.ingestDeviceId || null,
    };
    const pending = waitAckResult((f) => {
      const hit = (f.affected ?? []).some((a) => {
        const key = resolveDeviceKey(a.deviceId, a.ingestDeviceId);
        return key === row.deviceKey;
      });
      return hit || f.cleared === 0;
    });
    send(payload);
    return pending;
  }

  function removeDeviceRows(deviceKey: string) {
    const key = `${deviceKey ?? ''}`.trim();
    if (!key) return;
    const next = new Map(rowMap.value);
    for (const [k, row] of next) {
      if (row.deviceKey === key) {
        next.delete(k);
        revisions.delete(k);
      }
    }
    rowMap.value = next;
    if (activePreview.value?.deviceKey === key) {
      activePreview.value = null;
    }
  }

  function removeDeviceMessages(opts: {
    deviceId?: string | null;
    deviceIp?: string | null;
  }) {
    const drop = new Set(
      getMessagesForDevice(opts).map((m) => m.eventId),
    );
    if (!drop.size) return;
    messageList.value = messageList.value.filter((m) => !drop.has(m.eventId));
  }

  /**
   * 铃铛「全部已读」：message_ack 明细 + alert_ack 角标
   */
  async function markDeviceNotifyRead(opts: {
    deviceKey: string;
    deviceId?: string | null;
    ingestDeviceId?: string | null;
    deviceIp?: string | null;
  }): Promise<boolean> {
    markDeviceMessagesRead(opts);
    const hasBadge = [...rowMap.value.values()].some(
      (r) => r.deviceKey === opts.deviceKey && r.unreadCount > 0,
    );
    if (!hasBadge) return true;
    return markDeviceRead(opts);
  }

  /** 全部清除：已读 + 本地列表移除 */
  async function clearDevice(row: {
    deviceKey: string;
    deviceId?: string | null;
    ingestDeviceId?: string | null;
    deviceIp?: string | null;
  }): Promise<boolean> {
    const ok = await markDeviceNotifyRead(row);
    if (!ok) return false;
    removeDeviceRows(row.deviceKey);
    removeDeviceMessages(row);
    return true;
  }

  /** @deprecated 用 markAppRead */
  function ackAppAndPreview(row: NotifyAlertRow): Promise<boolean> {
    return markAppRead(row);
  }

  function start(deviceIds: string[] = [], appId?: string | null) {
    const nextIds = [
      ...new Set(deviceIds.map((id) => `${id}`.trim()).filter(Boolean)),
    ];
    const nextAppId = `${appId ?? ''}`.trim();
    if (!nextAppId) {
      console.warn('[NotifyAlert] 缺少必传 appId，不建立连接');
      return;
    }
    subscribedDeviceIds = nextIds;
    subscribedAppId = nextAppId;
    shouldRun = true;
    intentionalClose = false;
    authFailed = false;
    // 已鉴权通畅：仅在订阅变化时重发 sub
    if (isLive() && authenticated) {
      sendSub(ws);
      return;
    }
    // 半开 / 未鉴权：先拆掉再连，避免 isLive() 卡住不建连
    if (ws) {
      const old = ws;
      ws = null;
      generation += 1;
      isConnected.value = false;
      resetAuthState();
      lastSentSubKey = '';
      try {
        old.close();
      } catch {
        /* ignore */
      }
    }
    connect();
  }

  function stop() {
    disconnect();
    revisions.clear();
    rowMap.value = new Map();
    messageList.value = [];
    activePreview.value = null;
    lastError.value = null;
    subscribedDeviceIds = [];
    subscribedAppId = '';
    lastSentSubKey = '';
  }

  return {
    isConnected,
    isAuthenticated,
    activePreview,
    lastError,
    messageList,
    unreadByDeviceId,
    getUnreadAppsByDeviceId,
    getUnreadAppsForDevice,
    getAppsForDevice,
    getMessagesForDevice,
    getMessageUnreadCountForDevice,
    setActivePreview,
    clearActivePreview,
    markMessageRead,
    markDeviceMessagesRead,
    markDeviceNotifyRead,
    markAppRead,
    markDeviceRead,
    clearDevice,
    ackAppAndPreview,
    pullMessages,
    refresh,
    syncAfterMatrixPage,
    updateSubscription,
    start,
    stop,
    connect,
    disconnect,
  };
}
