/**
 * 遥控器 WebSocket 连接 Composable
 *
 * 通过 WebSocket 与后端 RemoteControlWebSocketHandler 全双工通信。
 *
 * ### 端点
 * - 本地开发: ws://test.callfansai.cn/ws/remote-control/{locale}/{projectId}
 * - 非开发环境: wss://{host}/ws/remote-control/{locale}/{projectId}
 *
 * ### 客户端 → 服务端
 * - `{type:"remote_issue", requestId, payload:{action, deviceCount, content, contentVars}}` 发遥控器指令
 * - 裸字符串 `refresh` 刷新项目概览
 *
 * ### 服务端 → 客户端
 * - `{type:"project_overview", ...}` 项目概览（建连自动推 / 30s 定时推 / refresh 触发）
 * - `{type:"remote_issue_ack", ...}` 指令受理确认（同步返回）
 * - `{type:"remote_result", ...}` 指令执行结果（异步推送，点对点）
 * - `{"error":"..."}` 错误帧
 *
 * 支持自动重连（指数退避）。
 * 生命周期由调用方通过 connect/disconnect 显式管理。
 *
 * @module composables/useRemoteControlWebSocket
 */
import { ref } from 'vue';

import { calcBackoffDelay } from './wsBackoff';
import { wsOrigin } from './ws-origin';


/** 服务端推送到客户端的消息类型 */
export type RemoteControlWsType =
  | 'project_overview'
  | 'remote_issue_ack'
  | 'remote_result';

/** 项目概览 — projectInfo 分组 */
export interface ProjectOverviewInfo {
  projectId: number;
  projectName: string;
  projectStatus: string;
  projectStatusName: string;
  targetWaterLevel: number;
}

/** 项目概览 — devices 分组 */
export interface ProjectOverviewDevices {
  onlineCount: number;
  totalCount: number;
  idleCount: number;
  activeCount: number;
}

/** 单条任务进度（taskProgress 的 value） */
export interface TaskProgressItem {
  action: RemoteAction;
  name?: string;
  total: number;
  completed: number;
}

/** 项目概览 — rt 分组 */
export interface ProjectOverviewRt {
  liveRoomStatus: 'LIVE' | 'OVER' | 'UNKNOWN';
  liveRoomIsOver: boolean;
  updateTime: string;
  taskProgress?: Record<string, TaskProgressItem>;
}

/** 项目概览（服务端推送，v3.1 三组嵌套结构） */
export interface ProjectOverview {
  type: 'project_overview';
  projectInfo: ProjectOverviewInfo;
  devices: ProjectOverviewDevices;
  rt: ProjectOverviewRt;
}

/** 指令受理确认（同步返回） */
export interface RemoteIssueAck {
  type: 'remote_issue_ack';
  requestId: string;
  accepted: boolean;
  message: string;
  jobTaskIds: number[];
  deviceResults: RemoteDeviceResult[];
}

/** 单台设备受理结果 */
export interface RemoteDeviceResult {
  deviceId: string;
  status: 'SENT' | 'NO_IDLE' | string;
  jobTaskId?: number;
  reason?: string;
}

/** 指令执行结果（异步推送） */
export interface RemoteResult {
  type: 'remote_result';
  requestId: string;
  jobTaskId: number;
  status: 'SUCCESSFUL' | 'FAILED' | string;
  deviceId: string;
  finishTime: string;
  message: string;
}

/** 遥控器动作（与后端 EventTypeEnum 对齐） */
export type RemoteAction =
  | 'LIKE'
  | 'COMMENT'
  | 'FOLLOW'
  | 'FORWARD'
  | 'COLLECT'
  | 'YH';

/** 遥控器指令 payload */
export interface RemoteIssuePayload {
  action: RemoteAction;
  /** 指令数量（LIKE 等为点赞总次数；COMMENT 等不需要） */
  deviceCount?: number;
  /** 评论/内容类型指令的文本 */
  content?: string;
  /** 可变内容参数（如 target_url / key_word） */
  contentVars?: Record<string, string>;
}

/** 遥控器指令消息（客户端发送） */
export interface RemoteIssueMessage {
  type: 'remote_issue';
  requestId: string;
  payload: RemoteIssuePayload;
}

/** 服务端推送的统一消息（按 type 判别） */
export type RemoteControlServerMessage = ProjectOverview | RemoteIssueAck | RemoteResult;

/**
 * 构建 WebSocket URL（与后端 RemoteControlWebSocketHandler 端点一致）
 *
 * URL 格式：/ws/remote-control/{locale}/{projectId}
 * locale 缺失时默认 'zh-CN'（简体中文）。
 */
function buildWsUrl(locale: string, projectId: string): string {
  const safeLocale = locale || 'zh-CN';
  if (import.meta.env.DEV) {
    return `ws://192.168.9.43:13200/ws/remote-control/${safeLocale}/${projectId}`;
  }
  return `${wsOrigin()}/ws/remote-control/${safeLocale}/${projectId}`;
}

/** 是否为错误帧（未携带 type） */
function isErrorFrame(data: any): boolean {
  return (
    data &&
    typeof data === 'object' &&
    !data.type &&
    typeof data.error === 'string'
  );
}

export function useRemoteControlWebSocket() {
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
  let onDataCallback:
    | ((data: RemoteControlServerMessage) => void)
    | null = null;

  /** 错误帧回调（服务端推送 {"error":"..."}） */
  let onErrorCallback: ((message: string) => void) | null = null;

  /** 当前 locale（用于重连） */
  let currentLocale = 'zh-CN';

  /** 连接并设置消息处理 */
  function connect(
    pid: string,
    locale: string,
    onData: (data: RemoteControlServerMessage) => void,
    onError?: (message: string) => void,
  ) {
    // 关闭旧连接
    disconnect();

    onDataCallback = onData;
    onErrorCallback = onError || null;
    currentLocale = locale;
    const url = buildWsUrl(locale, pid);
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
          // 错误帧处理
          if (isErrorFrame(parsed)) {
            onErrorCallback?.(parsed.error);
            return;
          }
          onDataCallback?.(parsed as RemoteControlServerMessage);
        } catch (err) {
          console.error('[RemoteControlWS] 消息解析失败:', err);
        }
      };

      ws.onerror = (err) => {
        console.error('[RemoteControlWS] 连接错误:', err);
      };

      ws.onclose = () => {
        isConnected.value = false;

        if (!intentionalClose) {
          scheduleReconnect(pid, currentLocale);
        }
      };
    } catch (err) {
      console.error('[RemoteControlWS] 创建连接失败:', err);
      if (!intentionalClose) {
        scheduleReconnect(pid, currentLocale);
      }
    }
  }

  /** 指数退避重连 */
  function scheduleReconnect(pid: string, locale: string) {
    if (reconnectTimer) clearTimeout(reconnectTimer);

    const delay = calcBackoffDelay(reconnectAttempts);
    reconnectAttempts++;

    reconnectTimer = setTimeout(() => {
      if (!intentionalClose && onDataCallback) {
        const attempts = reconnectAttempts;
        connect(pid, locale, onDataCallback, onErrorCallback || undefined);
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
      ws.close();
      ws = null;
    }
    isConnected.value = false;
    connectedProjectId.value = null;
    reconnectAttempts = 0;
  }

  /** 发送遥控器指令（remote_issue） */
  function sendRemoteIssue(message: RemoteIssueMessage): boolean {
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      console.warn('[RemoteControlWS] 连接未就绪，无法发送指令');
      return false;
    }
    ws.send(JSON.stringify(message));
    return true;
  }

  /** 刷新项目概览（发送裸字符串 refresh） */
  function refresh() {
    if (!ws || ws.readyState !== WebSocket.OPEN) {
      console.warn('[RemoteControlWS] 连接未就绪，无法发送 refresh');
      return false;
    }
    ws.send('refresh');
    return true;
  }

  return {
    isConnected,
    connectedProjectId,
    connect,
    disconnect,
    refresh,
    sendRemoteIssue,
  };
}
