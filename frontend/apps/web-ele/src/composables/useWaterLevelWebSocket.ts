/**
 * 调度中心统一数据 WebSocket 连接 Composable
 *
 * 替代原有的 useDashboardWebSocket + useWaterLevelWebSocket 两个独立连接，
 * 统一通过单一端点获取水位图时序数据 + 仪表盘卡片数值。
 *
 * - 本地开发: ws://test.callfansai.cn/ws/dispatch/waterLevel/{projectId}
 * - 非开发环境: wss://{host}/ws/dispatch/waterLevel/{projectId}
 *
 * 服务端推送格式（全量历史数组，每个元素同时包含水位图字段和仪表盘字段）:
 * ```json
 * [
 *   {
 *     "time": "2026-07-10 00:00",
 *     "currentLevel": 0,
 *     "entryCount": 0,
 *     "naturalFlow": 0,
 *     "action_fail_rate": "84.21",
 *     "clue_convert": "0.21",
 *     "target_water_level": "8",
 *     "complete_interact": "0",
 *     "action_throughput": "0",
 *     "active_device": "0"
 *   }
 * ]
 * ```
 *
 * 支持自动重连（指数退避）。
 * 生命周期由调用方（Pinia store）通过 connect/disconnect 显式管理。
 *
 * @module composables/useWaterLevelWebSocket
 */
import { ref } from 'vue';

import { calcBackoffDelay } from './wsBackoff';
import { wsOrigin } from './ws-origin';

import type { WaterLevelDataPoint } from '#/views/DispatchCenter/device-pool/types';


function buildWsUrl(projectId: string): string {
  if (import.meta.env.DEV) {
    return `ws://test.callfansai.cn/ws/dispatch/waterLevel/${projectId}`;
  }
  return `${wsOrigin()}/ws/dispatch/waterLevel/${projectId}`;
}

export function useWaterLevelWebSocket() {
  let ws: WebSocket | null = null;
  let intentionalClose = false;
  let reconnectAttempts = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  const connectedProjectId = ref<string | null>(null);
  const isConnected = ref(false);
  let onDataCallback: ((data: WaterLevelDataPoint[]) => void) | null = null;

  function connect(pid: string, onData: (data: WaterLevelDataPoint[]) => void) {
    disconnect();
    onDataCallback = onData;
    const url = buildWsUrl(pid);
    intentionalClose = false;

    try {
      ws = new WebSocket(url);
      ws.onopen = () => {
        isConnected.value = true;
        connectedProjectId.value = pid;
        reconnectAttempts = 0;
      };
      ws.onmessage = (event) => {
        try {
          const parsed: WaterLevelDataPoint[] = JSON.parse(event.data);
          if (Array.isArray(parsed)) {
            onDataCallback?.(parsed);
          } else {
            console.warn('[WaterLevelWS] 未知消息格式:', parsed);
          }
        } catch (err) {
          console.error('[WaterLevelWS] 消息解析失败:', err);
        }
      };
      ws.onerror = (err) => {
        console.error('[WaterLevelWS] 连接错误:', err);
      };
      ws.onclose = (_event) => {
        isConnected.value = false;

        if (!intentionalClose) scheduleReconnect(pid);
      };
    } catch (err) {
      console.error('[WaterLevelWS] 创建连接失败:', err);
      if (!intentionalClose) scheduleReconnect(pid);
    }
  }

  function scheduleReconnect(pid: string) {
    if (reconnectTimer) clearTimeout(reconnectTimer);
    const delay = calcBackoffDelay(reconnectAttempts);
    reconnectAttempts++;
    reconnectTimer = setTimeout(() => {
      if (!intentionalClose && onDataCallback) {
        const attempts = reconnectAttempts;
        connect(pid, onDataCallback);
        reconnectAttempts = attempts; // 重连路径不清零，仅 onopen 清零
      }
    }, delay);
  }

  function disconnect() {
    intentionalClose = true;
    if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null; }
    if (ws) { ws.onclose = null; ws.onmessage = null; ws.close(); ws = null; }
    isConnected.value = false;
    connectedProjectId.value = null;
    reconnectAttempts = 0;
  }

  return { isConnected, connectedProjectId, connect, disconnect };
}
