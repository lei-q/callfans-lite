/**
 * 调度任务执行记录 WebSocket 连接 Composable
 *
 * 通过 WebSocket 实时获取项目下的调度任务执行记录，
 * 包括 taskStatus、triggerType、deviceId 等字段。
 *
 * - 本地开发: ws://test.callfansai.cn/ws/dispatch/jobTask/{projectId}
 * - 非开发环境: wss://{host}/ws/dispatch/jobTask/{projectId}
 *
 * 服务端推送格式（任务数组）:
 * ```json
 * [
 *   {
 *     "id": 44,
 *     "projectId": 18,
 *     "eventId": 48,
 *     "strategyId": 127,
 *     "jobId": 10020,
 *     "deviceId": 40020,
 *     "deviceIp": "192.168.1.120",
 *     "triggerType": "WATER_LEVEL",
 *     "taskStatus": "BE_EXECUTED",
 *     "triggerTime": "2026-07-10 20:00:00",
 *     "finishTime": null,
 *     "rpaJobId": "RPA20260710020",
 *     "creatorId": "user03",
 *     "createTime": "2026-07-10 10:57:02"
 *   }
 * ]
 * ```
 *
 * 支持自动重连（指数退避）。
 * 生命周期由调用方（如 Pinia store）通过 connect/disconnect 显式管理。
 *
 * @module composables/useJobTaskWebSocket
 */
import { ref } from 'vue';

import { preferences } from '@vben/preferences';

import { calcBackoffDelay } from './wsBackoff';
import { wsOrigin } from './ws-origin';

import type { JobTaskItem } from '#/views/DispatchCenter/device-pool/types';


/**
 * 构建 WebSocket URL
 */
function buildWsUrl(projectId: string): string {
  if (import.meta.env.DEV) {
    return `ws://test.callfansai.cn/ws/dispatch/jobTask/${preferences.app.locale}/${projectId}`;
  }
  return `${wsOrigin()}/ws/dispatch/jobTask/${preferences.app.locale}/${projectId}`;
}

export function useJobTaskWebSocket() {
  /** WebSocket 实例 */
  let ws: WebSocket | null = null;

  /** 是否用户主动关闭 */
  let intentionalClose = false;

  /** 重连尝试次数 */
  let reconnectAttempts = 0;

  /** 重连定时器 */
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;

  /** 当前连接的 projectId */
  const connectedProjectId = ref<string | null>(null);

  /** 连接状态 */
  const isConnected = ref(false);

  /** 数据回调（闭包捕获） */
  let onDataCallback: ((data: JobTaskItem[]) => void) | null = null;

  /** 连接并设置消息处理 */
  function connect(pid: string, onData: (data: JobTaskItem[]) => void) {
    // 关闭旧连接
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
          const parsed = JSON.parse(event.data);

          if (Array.isArray(parsed)) {
            onDataCallback?.(parsed as JobTaskItem[]);
          } else {
            console.warn('[JobTaskWS] 未知消息格式:', parsed);
          }
        } catch (err) {
          console.error('[JobTaskWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (err) => {
        console.error('[JobTaskWS] 连接错误:', err);
      };

      ws.onclose = (event) => {
        isConnected.value = false;

        if (!intentionalClose) {
          scheduleReconnect(pid);
        }
      };
    } catch (err) {
      console.error('[JobTaskWS] 创建连接失败:', err);
      if (!intentionalClose) {
        scheduleReconnect(pid);
      }
    }
  }

  /** 指数退避重连 */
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

  /** 断开连接 */
  function disconnect() {
    intentionalClose = true;
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (ws) {
      ws.onclose = null;
      ws.onmessage = null;
      ws.close();
      ws = null;
    }
    isConnected.value = false;
    connectedProjectId.value = null;
    reconnectAttempts = 0;
  }

  return {
    isConnected,
    connectedProjectId,
    connect,
    disconnect,
  };
}
