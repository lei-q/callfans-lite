/**
 * 事件执行数量 WebSocket 连接 Composable
 *
 * 通过 WebSocket 实时获取每个事件的完整数据，
 * 包括 executedDeviceCount（设备已用数量）等字段。
 *
 * - 本地开发: ws://test.callfansai.cn/ws/dispatch/event/{projectId}
 * - 非开发环境: wss://{host}/ws/dispatch/event/{projectId}
 *
 * 服务端推送格式（事件数组）:
 * ```json
 * [
 *   {
 *     "eventId": "48",
 *     "executedDeviceCount": 0,
 *     "totalDevices": 2,
 *     "successCount": 0,
 *     "failureCount": 0,
 *     "failReason": ""
 *   }
 * ]
 * ```
 *
 * 前端转换为键值对象方便快速匹配:
 * ```json
 * { "48": { "eventId": "48", "executedDeviceCount": 0, ... }, "47": { ... } }
 * ```
 *
 * 支持自动重连（指数退避）。
 * 生命周期由调用方（如 Pinia store）通过 connect/disconnect 显式管理。
 *
 * @module composables/useEventWebSocket
 */
import { ref } from 'vue';

import { preferences } from '@vben/preferences';

import { calcBackoffDelay } from './wsBackoff';
import { wsOrigin } from './ws-origin';


/**
 * 构建 WebSocket URL
 */
function buildWsUrl(projectId: string): string {
  if (import.meta.env.DEV) {
    return `ws://test.callfansai.cn/ws/dispatch/event/${preferences.app.locale}/${projectId}`;
  }
  return `${wsOrigin()}/ws/dispatch/event/${preferences.app.locale}/${projectId}`;
}

/**
 * 事件执行统计（WebSocket 实时推送字段）
 *
 * 用于悬浮提示展示事件的成功次数、失败次数与失败原因。
 */
export interface EventExecuteStats {
  /** 失败次数 */
  failureCount?: number;
  /** 失败原因（文本描述） */
  failReason?: string;
  /** 成功次数 */
  successCount?: number;
}

/** 事件级标记（后端新增）：霸屏 / 设备不足 */
export interface EventFlagFields {
  deviceShortage?: boolean;
  screenDominance?: boolean;
  screenDominanceTopicId?: null | string;
}

/** 事件数据（WebSocket 返回的完整事件字段） */
export interface EventWsData extends EventExecuteStats, EventFlagFields {
  eventId: string;
  [key: string]: any;
}

/** 事件数据映射：eventId → 完整事件对象 */
export type EventDataMap = Record<string, EventWsData>;

export function useEventWebSocket() {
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
  let onDataCallback: ((dataMap: EventDataMap) => void) | null = null;

  /** 连接并设置消息处理 */
  function connect(pid: string, onData: (dataMap: EventDataMap) => void) {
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

          // 服务端返回事件数组，转为 { eventId: eventObj } 格式方便快速匹配
          if (Array.isArray(parsed)) {
            const dataMap: EventDataMap = {};
            for (const item of parsed) {
              if (item && item.eventId) {
                dataMap[item.eventId] = item as EventWsData;
              }
            }
            onDataCallback?.(dataMap);
          } else if (parsed && typeof parsed === 'object' && parsed.eventId) {
            // 兼容单条事件对象格式
            const dataMap: EventDataMap = { [parsed.eventId]: parsed as EventWsData };
            onDataCallback?.(dataMap);
          } else {
            console.warn('[EventWS] 未知消息格式:', parsed);
          }
        } catch (err) {
          console.error('[EventWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (err) => {
        console.error('[EventWS] 连接错误:', err);
      };

      ws.onclose = (event) => {
        isConnected.value = false;

        if (!intentionalClose) {
          scheduleReconnect(pid);
        }
      };
    } catch (err) {
      console.error('[EventWS] 创建连接失败:', err);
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
        // connect() 内部的 disconnect() 会把计数清零，重连路径需保留，
        // 仅 onopen（连接成功）才清零，否则退避恒为 1 秒
        const attempts = reconnectAttempts;
        connect(pid, onDataCallback);
        reconnectAttempts = attempts;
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
      ws.onmessage = null; // 避免旧连接的残余消息回写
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
