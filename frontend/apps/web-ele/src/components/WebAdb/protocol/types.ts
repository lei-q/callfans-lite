/**
 * 协议类型定义（前端）。
 */

import type { CloseCode } from './constants';

/** 关闭帧 reason 解析后的结构（字段均可缺失，禁止假定存在） */
export interface CloseReasonPayload {
  action?: string;
  code?: string;
  userName?: string;
  serial?: string;
  connectTime?: string | null;
  message?: string;
  reason?: string;
  retryable?: boolean;
  retryAfterMs?: number;
  [key: string]: unknown;
}

/** 关闭事件分类 */
export type CloseKind =
  | 'audio_end'
  | 'error'
  | 'kicked'
  | 'normal'
  | 'occupied'
  | 'reconnect'
  | 'timeout';

/** 归一化后的关闭事件 */
export interface ParsedCloseEvent {
  /** WebSocket 原始 code（1005 表示“没有 code”） */
  rawCode: number;
  /** 归一化后的 code（1005 会被归一为 1006） */
  code: CloseCode | number;
  payload: CloseReasonPayload;
  kind: CloseKind;
  action: string;
  description: string;
  /** 是否应自动重连 */
  reconnect: boolean;
  /** 终止态错误：需要展示错误且不自动重连 */
  fatal: boolean;
  /** 是否为“音频流结束”通知（视频会话应继续） */
  isAudioEnded: boolean;
}

/** 0x05 流结束通知 */
export interface StreamEndPayload {
  type?: string;
  serial?: string;
  error?: string;
}

/** 0x07 错误消息 */
export interface ErrorMessagePayload {
  error?: string;
  code?: string;
  /** device：设备链路问题，会话（WS）仍可继续，不得据此关闭连接 */
  scope?: 'device' | 'request' | 'session';
  retryable?: boolean;
  stage?: string;
  requestId?: string;
  retryAfterMs?: number;
  serial?: string;
  traceId?: string;
}

/** /adb/device/status 归一化结果（R3：三字段） */
export interface DeviceStatusResponse {
  connected: boolean;
  connecting: boolean;
  phase: string;
  userName: string | null;
  connectTime: string | null;
  adbConnected: boolean;
  viewers: { normal: number; ghost: number };
  snapshot: boolean;
  stale: boolean;
  /** 当前建连尝试次数（Phase 1.8） */
  attempt?: number;
  /** 失败后的下次可重试时间（Phase 1.8） */
  nextRetryAt?: null | string;
}

/** 0x02 设备信息 */
export interface DeviceInfoPayload {
  width?: number;
  height?: number;
  codec?: string;
  audioCodec?: string | null;
  occupiedBy?: string;
  clarity?: string;
  maxFps?: number;
  phase?: string;
  viewers?: { normal: number; ghost: number };
  protocolVersion?: number;
}

/** 0x15 二进制截图帧 */
export interface ScreenshotFrame {
  width: number;
  height: number;
  data: Uint8Array;
}

/**
 * 0x0A phase 状态推送（§3.1.4）。
 *
 * 示例：{ phase: "CONNECTING", attempt: 1, detail: "TCP dialing...", retryAt: 0, traceId: "abc" }
 */
export interface StateMessagePayload {
  phase?: string;
  attempt?: number;
  detail?: string;
  retryAt?: number;
  traceId?: string;
  serial?: string;
  /** 失败时的错误码（§3.2 表） */
  code?: string;
  /** 本轮总尝试次数（v3：服务端驱动重连） */
  maxAttempts?: number;
  /** 当前是第几轮（服务端自动再试一轮） */
  round?: number;
  /** 距离下次尝试的毫秒数（RETRY_WAIT 阶段） */
  retryInMs?: number;
  /** 稳定原因码，前端据此做 i18n（ADB_CONNECT_FAILED / ADB_CONNECT_TIMEOUT / LINK_LOST ...） */
  reasonCode?: string;
  /** 谁能把链路救回来：auto=服务端在试，user=需要用户操作，none=不可恢复 */
  recoverableBy?: 'auto' | 'none' | 'user';
  /** 递增序号，用于丢弃乱序的旧消息 */
  seq?: number;
  /** 服务端补发的快照帧（新观众加入时） */
  snapshot?: boolean;
  ts?: number;
}
