/**
 * 设备池数据 WebSocket 连接 Composable
 *
 * 通过 WebSocket 实时获取项目设备和事件关联设备的运行数据，
 * 包括 operationNum、accountStatus 等字段，供 deviceList 组件消费。
 *
 * 客户端发送消息格式（JSON）:
 * ```json
 * { "projectId": "57", "eventId": "949", "lang": "en-US" }
 * ```
 *
 * 服务端推送格式（JSON）—— 按 "{projectId}-{eventId}" 为 key，客户端据此匹配最新请求:
 * ```json
 * {
 *   "57-949": {
 *     "projectDevicePool": [{ "deviceId": "...", "deviceIp": "...", "accountId": "...", ... }],
 *     "eventDevicePool":   [{ "deviceId": "...", "deviceIp": "...", "accountId": "...", ... }]
 *   }
 * }
 * ```
 * - 有 eventId 时 key 为 "57-949"，无 eventId 时 key 为 "57"（不带尾部横线）。
 * - 无 projectId 及 eventId 时后端返回空对象 {}。
 * - 客户端仅处理 key 与当前缓存参数匹配的响应，丢弃过期数据。
 * - projectDevicePool / eventDevicePool 为数组，可能为空数组（后端无数据时）。
 * - 客户端在数组为空时保留对应分类的旧数据，不做清空。
 *
 * - 本地开发: ws://test.callfansai.cn/ws/dispatch/devicePool
 * - 非开发环境: {ws|wss}://{host}/ws/dispatch/devicePool，协议跟随页面（Lite 桌面端是同源 http）
 *
 * 支持自动重连（指数退避 + 随机抖动）。
 * 单连接持久化：项目/事件切换时仅发送新参数，不重连。
 * 生命周期由调用方（如 Pinia store）通过 connect/disconnect 显式管理。
 *
 * @module composables/useDevicePoolWebSocket
 */
import { ref } from 'vue';

import { preferences } from '@vben/preferences';

import { wsOrigin } from './ws-origin';

// ======================== 常量 ========================

/** 重连最大延迟（毫秒） */
const MAX_RECONNECT_DELAY = 30_000;

/** 重连基础延迟（毫秒） */
const BASE_RECONNECT_DELAY = 1000;

/** 连接超时（毫秒）—— 超过此时间未收到 onopen 则视为连接失败 */
const CONNECTION_TIMEOUT = 10_000;

// ======================== 类型定义 ========================

/** 单条设备池数据 */
export interface DevicePoolItem {
  deviceId: string;
  deviceIp: string;
  accountId: string;
  accountName: string;
  deviceTagList: string[] | null;
  accountStatus: string;
  accountStatusName: string;
  operationNum: number;
}

/** WebSocket 服务端返回数据格式 */
export interface DevicePoolWsResponse {
  /** 项目设备数据（可能为空数组） */
  project: DevicePoolItem[];
  /** 事件关联设备数据（可能为空数组） */
  event: DevicePoolItem[];
}

// ======================== 工具函数 ========================

/**
 * 构建 WebSocket URL
 *
 * - dev 环境: ws://test.callfansai.cn/ws/dispatch/devicePool
 * - 其他环境: {ws|wss}://{window.location.host}/ws/dispatch/devicePool
 */
function buildWsUrl(): string {
  if (import.meta.env.DEV) {
    return 'ws://test.callfansai.cn/ws/dispatch/devicePool';
  }
  return `${wsOrigin()}/ws/dispatch/devicePool`;
}

/**
 * 计算重连延迟（指数退避 + 随机抖动，避免惊群效应）
 *
 * delay = min(BASE * 2^attempts + random(0, 1000), MAX)
 */
function calcReconnectDelay(attempts: number): number {
  const exponential = BASE_RECONNECT_DELAY * 2 ** attempts;
  const jitter = Math.random() * 1000;
  return Math.min(exponential + jitter, MAX_RECONNECT_DELAY);
}

// ======================== Composable ========================

export function useDevicePoolWebSocket() {
  // ======================== 状态 ========================

  /** WebSocket 实例 */
  let ws: WebSocket | null = null;

  /** 是否用户主动关闭 */
  let intentionalClose = false;

  /** 重连尝试次数 */
  let reconnectAttempts = 0;

  /** 重连定时器 */
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;

  /** 连接超时定时器 */
  let connectionTimeoutTimer: ReturnType<typeof setTimeout> | null = null;

  /** 当前连接的 projectId */
  const connectedProjectId = ref<string | null>(null);

  /** 连接状态 */
  const isConnected = ref(false);

  /** 数据回调（闭包捕获） */
  let onDataCallback: ((data: DevicePoolWsResponse) => void) | null = null;

  /** 当前缓存的 projectId（用于重连时重新发送） */
  let cachedProjectId: string | null = null;

  /** 当前缓存的 eventId（用于重连时重新发送） */
  let cachedEventId: string | null = null;

  // ======================== 清理 ========================

  /** 清除所有定时器 */
  function clearTimers() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (connectionTimeoutTimer) {
      clearTimeout(connectionTimeoutTimer);
      connectionTimeoutTimer = null;
    }
  }

  /** 安全关闭 WebSocket 连接（不清除缓存参数） */
  function closeSocket() {
    if (ws) {
      // 移除事件处理器，防止 onclose 触发意外重连
      ws.onopen = null;
      ws.onmessage = null;
      ws.onerror = null;
      ws.onclose = null;
      // 仅在非 CLOSED/CLOSING 状态下调用 close
      if (
        ws.readyState !== WebSocket.CLOSED &&
        ws.readyState !== WebSocket.CLOSING
      ) {
        ws.close(1000, 'Client disconnect');
      }
      ws = null;
    }
  }

  // ======================== 消息发送 ========================

  /** 向服务器发送当前缓存的参数（lang 始终取 preferences.app.locale 最新值） */
  function sendCurrentParams() {
    if (ws && ws.readyState === WebSocket.OPEN) {
      const payload: Record<string, string | null> = {
        lang: preferences.app.locale,
        projectId: cachedProjectId,
        eventId: cachedEventId,
      };
      ws.send(JSON.stringify(payload));
    }
  }

  // ======================== 重连 ========================

  /** 指数退避重连（lang 动态取 preferences.app.locale 最新值） */
  function scheduleReconnect() {
    if (!onDataCallback) return;

    clearTimers();

    const delay = calcReconnectDelay(reconnectAttempts);
    reconnectAttempts++;

    reconnectTimer = setTimeout(() => {
      if (!intentionalClose && onDataCallback) {
        // connect() 会把计数清零；重连路径需保留，仅 onopen 清零
        const attempts = reconnectAttempts;
        connect(cachedProjectId, cachedEventId, onDataCallback);
        reconnectAttempts = attempts;
      }
    }, delay);
  }

  // ======================== 核心: 连接管理 ========================

  /**
   * 建立 WebSocket 连接（幂等）
   *
   * 核心原则：
   * - lang 始终从 preferences.app.locale 动态读取，无需外部传入。
   * - WS 连接只建立一次，项目/事件切换时只发送不同消息，不重连。
   * - projectId / eventId 可为 null（空值）—— 后端正常返回空数组。
   * - 需断开时调用方显式调用 disconnect()。
   * - 网络断开时自动重连（指数退避 + 随机抖动）。
   *
   * @param projectId - 项目 ID（可选，null 表示无项目选中）
   * @param eventId   - 事件 ID（可选，null 表示无事件选中）
   * @param onData    - 数据回调，接收解析后的 { project, event } 结构
   */
  function connect(
    projectId: string | null,
    eventId: string | null,
    onData: (data: DevicePoolWsResponse) => void,
  ) {
    // 始终更新缓存参数为最新值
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
    intentionalClose = false;
    clearTimers();
    reconnectAttempts = 0;
    const url = buildWsUrl();

    try {
      ws = new WebSocket(url);

      // 连接超时处理
      connectionTimeoutTimer = setTimeout(() => {
        if (ws && ws.readyState === WebSocket.CONNECTING) {
          console.warn('[DevicePoolWS] 连接超时，强制关闭');
          // 手动关闭触发 onclose → 进入重连
          ws.close();
        }
      }, CONNECTION_TIMEOUT);

      ws.onopen = () => {
        // 清除超时定时器
        if (connectionTimeoutTimer) {
          clearTimeout(connectionTimeoutTimer);
          connectionTimeoutTimer = null;
        }
        isConnected.value = true;
        connectedProjectId.value = cachedProjectId;
        reconnectAttempts = 0;
        // 发送最新参数（可能与 connect 调用时的参数不同）
        sendCurrentParams();
      };

      ws.onmessage = (event: MessageEvent) => {
        try {
          const raw = JSON.parse(event.data);

          // 基本校验
          if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
            return;
          }

          const keys = Object.keys(raw);
          // 空对象 {} —— 无 projectId 和 eventId 时的后端返回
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
          if (!payload || typeof payload !== 'object') return;

          // 构建安全的返回结果
          const result: DevicePoolWsResponse = {
            project: Array.isArray(payload.projectDevicePool)
              ? payload.projectDevicePool
              : [],
            event: Array.isArray(payload.eventDevicePool)
              ? payload.eventDevicePool
              : [],
          };

          onDataCallback?.(result);
        } catch (err) {
          console.error('[DevicePoolWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (_err: Event) => {
        // 注意：浏览器 WebSocket onerror 不提供具体错误信息，
        // 详细的关闭原因在 onclose 的 CloseEvent.code 中
        console.error(
          '[DevicePoolWS] WebSocket 连接错误',
          ws?.readyState !== undefined
            ? `readyState=${ws.readyState}`
            : 'ws 实例已释放',
        );
      };

      ws.onclose = (event: CloseEvent) => {
        // 清除超时定时器（防止超时定时器和 onclose 竞争）
        if (connectionTimeoutTimer) {
          clearTimeout(connectionTimeoutTimer);
          connectionTimeoutTimer = null;
        }

        isConnected.value = false;

        // 非正常关闭码记录详情
        if (event.code !== 1000 && event.code !== 1005) {
          console.warn(
            `[DevicePoolWS] 连接关闭: code=${event.code}, reason="${event.reason}", wasClean=${event.wasClean}`,
          );
        }

        if (!intentionalClose) {
          scheduleReconnect();
        }
      };
    } catch (err) {
      console.error('[DevicePoolWS] 创建 WebSocket 连接失败:', err);
      clearTimers();
      isConnected.value = false;
      if (!intentionalClose) {
        scheduleReconnect();
      }
    }
  }

  // ======================== 断开连接 ========================

  /** 断开连接并释放所有资源 */
  function disconnect() {
    intentionalClose = true;
    clearTimers();
    closeSocket();
    isConnected.value = false;
    connectedProjectId.value = null;
    reconnectAttempts = 0;
    cachedProjectId = null;
    cachedEventId = null;
    onDataCallback = null;
  }

  return {
    isConnected,
    connectedProjectId,
    connect,
    disconnect,
  };
}
