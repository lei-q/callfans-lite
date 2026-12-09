/**
 * 调度设备状态数量 WebSocket 连接 Composable
 *
 * 通过 WebSocket 实时获取项目设备和事件关联设备的各状态数量，
 * 替代原有的 getDispatchDeviceStatusNumApi HTTP 请求。
 *
 * 客户端发送消息格式（JSON）:
 * ```json
 * { "projectId": "111", "eventId": "123456" }
 * ```
 *
 * 服务端推送格式（JSON）—— 按 {projectId}-{eventId} 为 key，客户端据此匹配最新请求:
 * ```json
 * {
 *   "42-416": {
 *     "projectDeviceStatusNum": { "activeNum": 0, "idleNum": 1, "exceptionNum": 10, "queueNum": 0, "disabledNum": 0 },
 *     "eventDeviceStatusNum": { "activeNum": 0, "idleNum": 0, "exceptionNum": 0, "queueNum": 0, "disabledNum": 0 }
 *   }
 * }
 * ```
 * - 有 eventId 时 key 为 `"42-416"`，无 eventId 时 key 为 `"42"`（不带尾部横线）。
 * - 客户端仅处理 key 与当前缓存参数匹配的响应，丢弃过期数据，避免快速切换时数据错乱。
 *
 * - 本地开发: ws://test.callfansai.cn/ws/dispatch/deviceStatusNum
 * - 非开发环境: wss://{host}/ws/dispatch/deviceStatusNum
 *
 * 支持自动重连（指数退避）。
 * 生命周期由调用方（如 Pinia store）通过 connect/disconnect 显式管理。
 *
 * @module composables/useDispatchDeviceStatusWebSocket
 */
import { ref } from 'vue';

import { wsOrigin } from './ws-origin';

/** 重连最大延迟（毫秒） */
const MAX_RECONNECT_DELAY = 30_000;

/** 重连基础延迟（毫秒） */
const BASE_RECONNECT_DELAY = 1000;

/**
 * 构建 WebSocket URL
 *
 * - dev 环境: ws://test.callfansai.cn/ws/dispatch/deviceStatusNum
 * - 其他环境: wss://{window.location.host}/ws/dispatch/deviceStatusNum
 */
function buildWsUrl(): string {
  if (import.meta.env.DEV) {
    return 'ws://test.callfansai.cn/ws/dispatch/deviceStatusNum';
  }
  return `${wsOrigin()}/ws/dispatch/deviceStatusNum`;
}

/** WebSocket 服务端返回数据格式 */
export interface DeviceStatusNumResponse {
  projectDeviceStatusNum: Record<string, number>;
  eventDeviceStatusNum: Record<string, number> | null;
}

export function useDispatchDeviceStatusWebSocket() {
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
  let onDataCallback: ((data: DeviceStatusNumResponse) => void) | null = null;

  /** 当前缓存的 projectId（用于重连时重新发送） */
  let cachedProjectId: string | null = null;

  /** 当前缓存的 eventId（用于重连时重新发送） */
  let cachedEventId: string | null = null;

  /** 向服务器发送当前缓存的参数 */
  function sendCurrentParams() {
    if (
      ws &&
      ws.readyState === WebSocket.OPEN &&
      cachedProjectId
    ) {
      ws.send(
        JSON.stringify({
          projectId: cachedProjectId,
          eventId: cachedEventId,
        }),
      );
    }
  }

  /**
   * 建立 WebSocket 连接（幂等）
   *
   * 核心原则：
   * - WS 连接只建立一次，项目/事件切换时只发送不同消息，不重连。
   * - 仅当 projectId 为 null 时才断开连接。
   * - 支持自动重连（指数退避）。
   */
  function connect(
    projectId: string | null,
    eventId: string | null,
    onData: (data: DeviceStatusNumResponse) => void,
  ) {
    // projectId 不存在 → 断开连接，清空数据
    if (!projectId) {
      disconnect();
      return;
    }

    // 始终更新缓存参数为最新值（确保任何时机发送的都是最新消息）
    cachedProjectId = projectId;
    cachedEventId = eventId;
    onDataCallback = onData;

    // WS 已打开 → 只需发送新参数，无需重连
    if (ws && ws.readyState === WebSocket.OPEN) {
      connectedProjectId.value = projectId;
      sendCurrentParams();
      return;
    }

    // WS 正在连接中 → 缓存参数已更新，onopen 时会自动发送最新值
    if (ws && ws.readyState === WebSocket.CONNECTING) {
      return;
    }

    // WS 不存在（首次）或已关闭 → 建立新连接
    // 注意：不清除 onDataCallback，因为已在上面赋值
    intentionalClose = false;
    const url = buildWsUrl();

    try {
      ws = new WebSocket(url);

      ws.onopen = () => {
        isConnected.value = true;
        connectedProjectId.value = cachedProjectId;
        reconnectAttempts = 0;
        // 发送最新参数（可能与 connect 调用时的参数不同）
        sendCurrentParams();
      };

      ws.onmessage = (event) => {
        try {
          const raw = JSON.parse(event.data);
          const keys = Object.keys(raw);
          if (keys.length === 0) return;

          // 服务端按 "{projectId}-{eventId}" 格式返回 key，
          // 无 eventId 时仅为 "{projectId}"（不带尾部横线）
          const responseKey = keys[0];
          const expectedKey = cachedEventId
            ? `${cachedProjectId}-${cachedEventId}`
            : `${cachedProjectId}`;

          // 丢弃与最新请求参数不匹配的过期响应
          if (responseKey !== expectedKey) return;

          const payload = raw[responseKey];
          const result: DeviceStatusNumResponse = {
            projectDeviceStatusNum: payload.projectDeviceStatusNum ?? {
              activeNum: 0,
              disabledNum: 0,
              exceptionNum: 0,
              idleNum: 0,
              queueNum: 0,
            },
            // eventDeviceStatusNum 可能为 null/undefined/空对象，统一兜底为 null
            eventDeviceStatusNum:
              payload.eventDeviceStatusNum &&
              typeof payload.eventDeviceStatusNum === 'object' &&
              Object.keys(payload.eventDeviceStatusNum).length > 0
                ? payload.eventDeviceStatusNum
                : null,
          };
          onDataCallback?.(result);
        } catch (err) {
          console.error('[DeviceStatusWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (err) => {
        console.error('[DeviceStatusWS] 连接错误:', err);
      };

      ws.onclose = (_event) => {
        isConnected.value = false;
        if (!intentionalClose) {
          scheduleReconnect();
        }
      };
    } catch (err) {
      console.error('[DeviceStatusWS] 创建连接失败:', err);
      if (!intentionalClose) {
        scheduleReconnect();
      }
    }
  }

  /** 指数退避重连 */
  function scheduleReconnect() {
    if (reconnectTimer) clearTimeout(reconnectTimer);
    if (!cachedProjectId || !onDataCallback) return;

    const delay = Math.min(
      BASE_RECONNECT_DELAY * 2 ** reconnectAttempts,
      MAX_RECONNECT_DELAY,
    );
    reconnectAttempts++;

    reconnectTimer = setTimeout(() => {
      if (!intentionalClose && onDataCallback) {
        connect(cachedProjectId, cachedEventId, onDataCallback);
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
      ws.onclose = null; // 阻止触发重连
      ws.close();
      ws = null;
    }
    isConnected.value = false;
    connectedProjectId.value = null;
    reconnectAttempts = 0;
    cachedProjectId = null;
    cachedEventId = null;
  }

  return {
    isConnected,
    connectedProjectId,
    connect,
    disconnect,
  };
}
