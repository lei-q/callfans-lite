/**
 * 工作台矩阵「网络质量」代理测速 WebSocket
 *
 * 服务端按设备逐条推送代理延迟与地区，前端按 deviceId 匹配矩阵槽位更新。
 *
 * 推送格式（单条 JSON）:
 * ```json
 * {
 *   "deviceId": "2077602031437783043",
 *   "proxyIp": "165.254.37.200",
 *   "proxyPort": 35452,
 *   "speed": "1198ms",
 *   "region": "湖北1"
 * }
 * ```
 *
 * - 本地开发: wss://test.callfansai.cn/ws/workstation/proxy-speed?token=...
 * - 非开发环境: wss://{host}/ws/workstation/proxy-speed?token=...
 *
 * 支持自动重连（指数退避）。生命周期由调用方 connect/disconnect 管理。
 *
 * @module composables/useProxySpeedWebSocket
 */
import { ref } from 'vue';

import { useAccessStore } from '@vben/stores';

import { wsOrigin } from './ws-origin';

/** 重连最大延迟（毫秒） */
const MAX_RECONNECT_DELAY = 30000;

/** 重连基础延迟（毫秒） */
const BASE_RECONNECT_DELAY = 1000;

export interface ProxySpeedMessage {
  deviceId: string;
  proxyIp?: string;
  proxyPort?: number;
  /** 如 "1198ms" / "timeout" */
  speed?: string;
  region?: string;
}

function buildWsUrl(): string {
  const token = useAccessStore().accessToken;
  const base = import.meta.env.DEV
    ? 'wss://test.callfansai.cn/ws/workstation/proxy-speed'
    : `${wsOrigin()}/ws/workstation/proxy-speed`;
  return token ? `${base}?token=${encodeURIComponent(token)}` : base;
}

export function useProxySpeedWebSocket() {
  let ws: WebSocket | null = null;
  let intentionalClose = false;
  let reconnectAttempts = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let onDataCallback: ((data: ProxySpeedMessage) => void) | null = null;

  const isConnected = ref(false);

  function connect(onData: (data: ProxySpeedMessage) => void) {
    onDataCallback = onData;

    if (ws && ws.readyState === WebSocket.OPEN) {
      return;
    }
    if (ws && ws.readyState === WebSocket.CONNECTING) {
      return;
    }

    intentionalClose = false;
    const url = buildWsUrl();

    try {
      ws = new WebSocket(url);

      ws.onopen = () => {
        isConnected.value = true;
        reconnectAttempts = 0;
      };

      ws.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data) as ProxySpeedMessage;
          if (!data?.deviceId) return;
          onDataCallback?.(data);
        } catch (err) {
          console.error('[ProxySpeedWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (err) => {
        console.error('[ProxySpeedWS] 连接错误:', err);
      };

      ws.onclose = () => {
        isConnected.value = false;
        if (!intentionalClose) {
          scheduleReconnect();
        }
      };
    } catch (err) {
      console.error('[ProxySpeedWS] 创建连接失败:', err);
      if (!intentionalClose) {
        scheduleReconnect();
      }
    }
  }

  function scheduleReconnect() {
    if (reconnectTimer) clearTimeout(reconnectTimer);
    if (!onDataCallback) return;

    const delay = Math.min(
      BASE_RECONNECT_DELAY * 2 ** reconnectAttempts,
      MAX_RECONNECT_DELAY,
    );
    reconnectAttempts++;

    reconnectTimer = setTimeout(() => {
      if (!intentionalClose && onDataCallback) {
        connect(onDataCallback);
      }
    }, delay);
  }

  function disconnect() {
    intentionalClose = true;
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (ws) {
      ws.onclose = null;
      ws.close();
      ws = null;
    }
    isConnected.value = false;
    reconnectAttempts = 0;
    onDataCallback = null;
  }

  return {
    isConnected,
    connect,
    disconnect,
  };
}
