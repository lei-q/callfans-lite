/**
 * 协议守卫：所有跨端数据都必须经过这里解析，禁止裸 JSON.parse。
 */

import {
  CLOSE_CODES,
  CLOSE_CODE_POLICY,
  DEVICE_PHASE,
  ERROR_SCOPE,
  MAX_CLOSE_REASON_BYTES,
  MESSAGE_TYPES,
  RECOVERABLE_ERROR_CODES,
  RECOVERABLE_ERROR_PREFIX,
  STREAM_END_TYPE,
} from './constants';
import type {
  CloseKind,
  CloseReasonPayload,
  DeviceStatusResponse,
  ErrorMessagePayload,
  ParsedCloseEvent,
  ScreenshotFrame,
  StateMessagePayload,
  StreamEndPayload,
} from './types';

const textDecoder = new TextDecoder();
const textEncoder = new TextEncoder();

/** 安全的 JSON 解析：失败返回 null，永不抛错 */
export function safeParseJson<T = unknown>(
  text: null | string | undefined,
): T | null {
  if (typeof text !== 'string' || text.length === 0) {
    return null;
  }
  try {
    return JSON.parse(text) as T;
  } catch {
    return null;
  }
}

/** 按 UTF-8 字节数截断，避免截出半个字符 */
export function truncateUtf8(
  value: string,
  maxBytes = MAX_CLOSE_REASON_BYTES,
): string {
  if (textEncoder.encode(value).length <= maxBytes) {
    return value;
  }
  let result = '';
  let used = 0;
  for (const char of value) {
    const size = textEncoder.encode(char).length;
    if (used + size > maxBytes) {
      break;
    }
    result += char;
    used += size;
  }
  return result;
}

/**
 * 安全解析关闭帧 reason。
 *
 * R4：服务端 reason 可能是空串、纯文本或超长 JSON，
 * 旧实现直接 JSON.parse 会抛异常，导致状态机卡死。
 */
export function safeParseCloseReason(reason: unknown): CloseReasonPayload {
  if (typeof reason !== 'string' || reason.length === 0) {
    return {};
  }
  const parsed = safeParseJson<CloseReasonPayload>(reason);
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return { message: truncateUtf8(reason, 120) };
  }
  return parsed;
}

function resolveKind(code: number, reconnect: boolean): CloseKind {
  switch (code) {
    case CLOSE_CODES.NORMAL: {
      return 'normal';
    }
    case CLOSE_CODES.AUDIO_END: {
      return 'audio_end';
    }
    case CLOSE_CODES.KICKED: {
      return 'kicked';
    }
    case CLOSE_CODES.IDLE_TIMEOUT: {
      return 'timeout';
    }
    case CLOSE_CODES.OCCUPIED: {
      return 'occupied';
    }
    case CLOSE_CODES.PROTOCOL_ERROR: {
      return 'error';
    }
    default: {
      return reconnect ? 'reconnect' : 'error';
    }
  }
}

/**
 * 关闭帧归一化。所有关闭处理都必须走这里，不要在组件里散落 code 判断。
 */
export function classifyCloseEvent(
  code: number,
  reason?: unknown,
): ParsedCloseEvent {
  // 1005 表示浏览器没有收到 code，按异常断开处理
  const normalizedCode = code === 1005 ? CLOSE_CODES.ABNORMAL : code;
  const payload = safeParseCloseReason(reason);
  // Phase 0.2②：未知关闭码按可重试处理（计入重连上限），不静默停住。
  // 具体的退避/上限由重连调度器负责（Phase 2.5）。
  const policy = CLOSE_CODE_POLICY[normalizedCode] ?? {
    action: payload.action || 'unknown',
    reconnect: true,
    description: `未知关闭码 ${normalizedCode}`,
  };

  const isAudioEnded =
    normalizedCode === CLOSE_CODES.AUDIO_END ||
    payload.action === 'audio_end' ||
    payload.type === STREAM_END_TYPE.AUDIO_ENDED;

  // v3：服务端自动重试已耗尽，明确告知用户必须手动刷新，禁止自动重连
  const exhausted = payload.exhausted === true;

  const reconnect = exhausted ? false : isAudioEnded ? false : policy.reconnect;
  const kind = isAudioEnded
    ? 'audio_end'
    : exhausted
      ? 'error'
      : resolveKind(normalizedCode, policy.reconnect);

  return {
    rawCode: code,
    code: normalizedCode,
    payload,
    kind,
    action: payload.action || policy.action,
    description: policy.description,
    reconnect,
    fatal: kind === 'error',
    isAudioEnded,
  };
}

/** 解析 0x05 流结束通知（入参为含类型字节的完整帧） */
export function parseStreamEnd(buffer: Uint8Array): StreamEndPayload {
  if (buffer.length <= 1) {
    return {};
  }
  return (
    safeParseJson<StreamEndPayload>(textDecoder.decode(buffer.subarray(1))) ??
    {}
  );
}

/** 0x05 是否为“音频结束” */
export function isAudioStreamEnd(buffer: Uint8Array): boolean {
  return parseStreamEnd(buffer).type === STREAM_END_TYPE.AUDIO_ENDED;
}

/** 0x05 是否为“视频流结束”（设备链路中断信号） */
export function isVideoStreamEnd(buffer: Uint8Array): boolean {
  return parseStreamEnd(buffer).type === STREAM_END_TYPE.VIDEO_ENDED;
}

/** 解析 0x07 错误消息（入参为含类型字节的完整帧） */
export function parseErrorMessage(buffer: Uint8Array): ErrorMessagePayload {
  if (buffer.length <= 1) {
    return {};
  }
  return (
    safeParseJson<ErrorMessagePayload>(
      textDecoder.decode(buffer.subarray(1)),
    ) ?? {}
  );
}

/**
 * 判断 0x07 是否可恢复（不应关闭/重连）。
 *
 * 判定顺序：
 * 1. 明确 scope=request → 可恢复；
 * 2. 明确 scope=session → 不可恢复；
 * 3. 错误码在可恢复集合内 → 可恢复；
 * 4. 旧服务端用 `[RECOVERABLE]` 前缀标记 → 可恢复；
 * 5. 其余保持旧行为（不可恢复）。
 */
export function isRecoverableError(payload: ErrorMessagePayload): boolean {
  if (payload.scope === ERROR_SCOPE.REQUEST) {
    return true;
  }
  if (payload.scope === ERROR_SCOPE.SESSION) {
    return false;
  }
  if (payload.code && RECOVERABLE_ERROR_CODES.has(payload.code)) {
    return true;
  }
  return String(payload.error || '').includes(RECOVERABLE_ERROR_PREFIX);
}

/**
 * ADB 链路建立失败的文本特征。
 * 后端 0x07 目前未下发 code，只能靠 error 文本兜底识别（如
 * `连接设备失败: connect ECONNREFUSED 172.25.60.1:5555`）。
 */
const ADB_CONNECT_FAILURE_PATTERN =
  /ECONNREFUSED|ECONNRESET|ADB_CONNECT_FAILED|连接设备失败/i;

/**
 * 判断 0x07 是否为「ADB 链路无法建立」（如 ECONNREFUSED）。
 *
 * 这类错误重连不会自愈：调用方应展示失败文案并停止自动重试，
 * 而不是按普通会话错误关闭连接后无限重建。
 */
export function isAdbConnectFailure(payload: ErrorMessagePayload): boolean {
  if (payload.code === 'ADB_CONNECT_FAILED') {
    return true;
  }
  return ADB_CONNECT_FAILURE_PATTERN.test(String(payload.error || ''));
}

/**
 * 解析 0x15 二进制截图帧。
 *
 * 帧格式：[0x15][u32 width][u32 height][RGBA...]
 * 若不是二进制格式（旧服务端 JSON，第二字节为 `{`），返回 null，由旧逻辑处理。
 */
export function parseScreenshotFrame(
  buffer: Uint8Array,
): ScreenshotFrame | null {
  if (buffer.length < 9) {
    return null;
  }
  if (buffer[0] !== MESSAGE_TYPES.SCREENSHOT) {
    return null;
  }
  // 0x7B 是 `{`，说明是旧版 JSON 响应
  if (buffer[1] === 0x7b) {
    return null;
  }

  const view = new DataView(
    buffer.buffer as ArrayBuffer,
    buffer.byteOffset,
    buffer.byteLength,
  );
  const width = view.getUint32(1);
  const height = view.getUint32(5);
  const expectedLength = width * height * 4;

  if (width <= 0 || height <= 0 || buffer.length < 9 + expectedLength) {
    return null;
  }

  return {
    width,
    height,
    data: buffer.subarray(9, 9 + expectedLength),
  };
}

/**
 * 归一化 /adb/device/status 响应。
 * R3：旧服务端只有 connected 字段，这里补齐 connecting/phase 的默认值。
 */
export function normalizeDeviceStatus(raw: unknown): DeviceStatusResponse {
  const data = (raw && typeof raw === 'object' ? raw : {}) as Record<
    string,
    unknown
  >;
  const connected = Boolean(data.connected);
  const phase =
    typeof data.phase === 'string'
      ? data.phase
      : connected
        ? DEVICE_PHASE.STREAMING
        : DEVICE_PHASE.IDLE;
  const connecting =
    !connected &&
    (Boolean(data.connecting) || phase === DEVICE_PHASE.CONNECTING);

  const viewersRaw = (data.viewers ?? {}) as Record<string, unknown>;

  return {
    connected,
    connecting,
    phase,
    userName:
      typeof data.userName === 'string' && data.userName ? data.userName : null,
    connectTime: typeof data.connectTime === 'string' ? data.connectTime : null,
    adbConnected: Boolean(data.adbConnected),
    viewers: {
      normal: Number(viewersRaw.normal) || 0,
      ghost: Number(viewersRaw.ghost) || 0,
    },
    snapshot: Boolean(data.snapshot),
    stale: Boolean(data.stale),
  };
}

/**
 * R3：CONNECTING 超过阈值视为僵尸状态，前端不应据此显示占用遮罩。
 */
export function isStaleConnecting(
  status: DeviceStatusResponse,
  thresholdMs = 20_000,
  now = Date.now(),
): boolean {
  if (status.stale) {
    return true;
  }
  if (!status.connecting || !status.connectTime) {
    return false;
  }
  const timestamp = Date.parse(status.connectTime);
  return Number.isFinite(timestamp) && now - timestamp > thresholdMs;
}

/**
 * 校验 phase 是否在合法 phase 集合内（§3.3 状态机）。
 * 服务端可能发未知 phase（灰度期），此时回落到最近的合理默认值。
 */
const ALL_PHASES = new Set<string>(Object.values(DEVICE_PHASE));

export function validatePhase(phase: string | undefined): string {
  if (typeof phase === 'string' && ALL_PHASES.has(phase)) {
    return phase;
  }
  return DEVICE_PHASE.IDLE;
}

/**
 * 解析 0x0A phase 状态推送（§3.1.4）。
 * 入参为完整帧（含 0x0A 类型字节），帧体为 JSON。
 */
export function parseStateMessage(buffer: Uint8Array): StateMessagePayload {
  if (buffer.length <= 1) {
    return {};
  }
  const parsed = safeParseJson<StateMessagePayload>(
    textDecoder.decode(buffer.subarray(1)),
  );
  if (!parsed || typeof parsed !== 'object') {
    return {};
  }
  return {
    phase: validatePhase(parsed.phase),
    attempt:
      typeof parsed.attempt === 'number' && parsed.attempt >= 0
        ? parsed.attempt
        : undefined,
    detail: typeof parsed.detail === 'string' ? parsed.detail : undefined,
    retryAt:
      typeof parsed.retryAt === 'number' && parsed.retryAt >= 0
        ? parsed.retryAt
        : undefined,
    traceId: typeof parsed.traceId === 'string' ? parsed.traceId : undefined,
    serial: typeof parsed.serial === 'string' ? parsed.serial : undefined,
    code: typeof parsed.code === 'string' ? parsed.code : undefined,
    maxAttempts:
      typeof parsed.maxAttempts === 'number' && parsed.maxAttempts > 0
        ? parsed.maxAttempts
        : undefined,
    round:
      typeof parsed.round === 'number' && parsed.round > 0
        ? parsed.round
        : undefined,
    retryInMs:
      typeof parsed.retryInMs === 'number' && parsed.retryInMs > 0
        ? parsed.retryInMs
        : undefined,
    reasonCode:
      typeof parsed.reasonCode === 'string'
        ? parsed.reasonCode
        : typeof parsed.code === 'string'
          ? parsed.code
          : undefined,
    seq: typeof parsed.seq === 'number' ? parsed.seq : undefined,
    recoverableBy:
      parsed.recoverableBy === 'auto' ||
      parsed.recoverableBy === 'user' ||
      parsed.recoverableBy === 'none'
        ? parsed.recoverableBy
        : undefined,
    snapshot: parsed.snapshot === true,
    ts: typeof parsed.ts === 'number' ? parsed.ts : undefined,
  };
}
