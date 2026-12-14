/**
 * 统一通知 WebSocket（运营前台）
 *
 * - 本地开发: wss://test.callfansai.cn/ws/notify/{lang}
 * - 非开发环境: wss://{host}/ws/notify/{lang}
 * 协议：auth → auth_ok；业务帧 ack；read / read_all / clear；ping → pong
 */
import { ref } from 'vue';

import { preferences } from '@vben/preferences';
import { useAccessStore } from '@vben/stores';

import { wsOrigin } from './ws-origin';

const MAX_RECONNECT_DELAY = 30_000;
const BASE_RECONNECT_DELAY = 1000;
const KEEPALIVE_MS = 30_000;

type WsHandler = (data: unknown) => void;

type ControlFrame = {
  type?: string;
  reason?: string;
  error?: string;
  msgId?: string;
  success?: boolean;
  count?: number;
};

function buildNotifyWsUrl(): string {
  const lang = preferences.app.locale?.trim() || 'zh-CN';
  const explicitBase = import.meta.env.VITE_WS_BASE?.replace(/\/$/, '');
  if (explicitBase) {
    return `${explicitBase}/ws/notify/${encodeURIComponent(lang)}`;
  }
  return `${wsOrigin()}/ws/notify/${encodeURIComponent(lang)}`;
}

function clearTimer(timer: ReturnType<typeof setTimeout> | null) {
  if (timer) clearTimeout(timer);
  return null;
}

function clearIntervalTimer(timer: ReturnType<typeof setInterval> | null) {
  if (timer) clearInterval(timer);
  return null;
}

export function useNotifyWebSocket() {
  let ws: WebSocket | null = null;
  let generation = 0;
  let intentionalClose = false;
  let authFailed = false;
  let reconnectAttempts = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let keepaliveTimer: ReturnType<typeof setInterval> | null = null;
  let onMessage: WsHandler | null = null;
  let authenticated = false;

  const isConnected = ref(false);
  const isAuthenticated = ref(false);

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

  function sendAuth(socket: WebSocket) {
    const token = useAccessStore().accessToken;
    if (!token) {
      console.warn('[NotifyWS] 无 accessToken，跳过鉴权');
      return;
    }
    sendJson(socket, { type: 'auth', token });
  }

  function sendAck(msgId: string) {
    if (!msgId || !ws || !authenticated) return;
    sendJson(ws, { type: 'ack', msgId });
  }

  /** 单条已读：msgId 传后端 notifyId */
  function sendRead(msgId: string) {
    if (!msgId || !ws || !authenticated) return;
    sendJson(ws, { type: 'read', msgId });
  }

  /** 全部已读 */
  function sendReadAll() {
    if (!ws || !authenticated) return;
    sendJson(ws, { type: 'read_all' });
  }

  /** 全部清除 */
  function sendClear(count: number) {
    if (!ws || !authenticated) return;
    sendJson(ws, { type: 'clear', count });
  }

  function startKeepalive(socket: WebSocket) {
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);
    keepaliveTimer = setInterval(() => {
      if (socket !== ws || !authenticated) return;
      sendJson(socket, { type: 'ping' });
    }, KEEPALIVE_MS);
  }

  function scheduleReconnect() {
    if (intentionalClose || authFailed || !onMessage) return;
    reconnectTimer = clearTimer(reconnectTimer);
    const delay = Math.min(
      BASE_RECONNECT_DELAY * 2 ** reconnectAttempts,
      MAX_RECONNECT_DELAY,
    );
    reconnectAttempts += 1;
    reconnectTimer = setTimeout(() => {
      if (intentionalClose || authFailed || !onMessage || isLive()) return;
      connect(onMessage);
    }, delay);
  }

  function connect(handler: WsHandler) {
    onMessage = handler;
    if (isLive()) return;

    const token = useAccessStore().accessToken;
    if (!token) {
      console.warn('[NotifyWS] 未登录，不建立连接');
      return;
    }

    intentionalClose = false;
    authFailed = false;
    resetAuthState();
    reconnectTimer = clearTimer(reconnectTimer);
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);

    const gen = ++generation;
    let socket: WebSocket;
    try {
      socket = new WebSocket(buildNotifyWsUrl());
    } catch (error) {
      console.error('[NotifyWS] URL 非法:', error);
      scheduleReconnect();
      return;
    }
    ws = socket;

    socket.onopen = () => {
      if (gen !== generation || ws !== socket) return;
      isConnected.value = true;
      reconnectAttempts = 0;
      sendAuth(socket);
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
        onMessage?.(data);
        return;
      }

      const frame = data as ControlFrame;
      switch (frame.type) {
        case 'auth_ok': {
          authenticated = true;
          isAuthenticated.value = true;
          startKeepalive(socket);
          return;
        }
        case 'auth_fail': {
          console.warn('[NotifyWS] 鉴权失败:', frame.reason);
          resetAuthState();
          authFailed = true;
          keepaliveTimer = clearIntervalTimer(keepaliveTimer);
          socket.close();
          return;
        }
        case 'pong':
          return;
        case 'read_ok':
        case 'read_all_ok':
        case 'clear_ok':
          onMessage?.(data);
          return;
        case 'error': {
          console.warn('[NotifyWS] 服务端错误:', frame.error ?? frame.reason);
          return;
        }
        default: {
          if (frame.error) {
            console.warn('[NotifyWS] 服务端错误:', frame.error);
            return;
          }
          onMessage?.(data);
        }
      }
    };

    socket.onerror = () => {
      if (gen !== generation || ws !== socket) return;
      console.error('[NotifyWS] 连接错误');
    };

    socket.onclose = () => {
      if (gen !== generation || ws !== socket) return;
      ws = null;
      isConnected.value = false;
      resetAuthState();
      keepaliveTimer = clearIntervalTimer(keepaliveTimer);
      if (!intentionalClose && !authFailed) scheduleReconnect();
    };
  }

  function disconnect() {
    intentionalClose = true;
    authFailed = false;
    generation += 1;
    reconnectTimer = clearTimer(reconnectTimer);
    keepaliveTimer = clearIntervalTimer(keepaliveTimer);
    const socket = ws;
    ws = null;
    socket?.close();
    isConnected.value = false;
    resetAuthState();
  }

  return {
    isConnected,
    isAuthenticated,
    connect,
    disconnect,
    sendAck,
    sendRead,
    sendReadAll,
    sendClear,
  };
}
