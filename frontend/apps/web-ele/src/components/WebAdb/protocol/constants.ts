/**
 * ADB 设备 ↔ adb-tcp-video 服务交互协议常量（前端）。
 *
 * 必须与后端 `utils/protocol.js` 保持同步。
 * 硬约束（R1）：一个关闭码只对应一种重试策略，业务错误不得复用 4008。
 */

/** 关闭码 */
export const CLOSE_CODES = {
  NORMAL: 1000,
  ABNORMAL: 1006,
  INTERNAL_ERROR: 1011,
  TRY_AGAIN_LATER: 1013,
  KICKED: 4000,
  IDLE_TIMEOUT: 4001,
  OCCUPIED: 4002,
  VIDEO_END: 4003,
  AUDIO_END: 4004,
  ADB_CONNECT_FAILED: 4005,
  SCRCPY_START_FAILED: 4006,
  SERVER_OVERLOAD: 4007,
  CONNECT_BUSY: 4008,
  DEVICE_OFFLINE: 4009,
  VIDEO_WAIT_TIMEOUT: 4010,
  VIDEO_STREAM_FAILED: 4011,
  PROTOCOL_ERROR: 4012,
} as const;

export type CloseCode = (typeof CLOSE_CODES)[keyof typeof CLOSE_CODES];

/**
 * 关闭码 → 重试策略（唯一事实来源）。
 * - reconnect=true  ：可自动重连；
 * - reconnect=false ：终止态或需要用户显式操作。
 */
export const CLOSE_CODE_POLICY: Record<
  number,
  { action: string; reconnect: boolean; description: string }
> = {
  [CLOSE_CODES.NORMAL]: {
    action: 'normal',
    reconnect: false,
    description: '正常结束（快照完成/服务端主动关闭）',
  },
  [CLOSE_CODES.ABNORMAL]: {
    action: 'abnormal',
    reconnect: true,
    description: '网络异常断开',
  },
  [CLOSE_CODES.INTERNAL_ERROR]: {
    action: 'internal_error',
    reconnect: true,
    description: '服务端内部错误（含心跳超时）',
  },
  [CLOSE_CODES.TRY_AGAIN_LATER]: {
    action: 'try_again_later',
    reconnect: true,
    description: '服务端过载/连接数已满',
  },
  [CLOSE_CODES.KICKED]: {
    action: 'kick',
    reconnect: false,
    description: '被踢出（他人接管或主动断开）',
  },
  [CLOSE_CODES.IDLE_TIMEOUT]: {
    action: 'timeout',
    reconnect: false,
    description: '空闲超时',
  },
  [CLOSE_CODES.OCCUPIED]: {
    action: 'occupied',
    reconnect: false,
    description: '设备被他人占用',
  },
  [CLOSE_CODES.VIDEO_END]: {
    action: 'video_end',
    reconnect: true,
    description: '视频流结束',
  },
  [CLOSE_CODES.AUDIO_END]: {
    action: 'audio_end',
    reconnect: false,
    description: '音频流结束（视频会话继续）',
  },
  [CLOSE_CODES.ADB_CONNECT_FAILED]: {
    action: 'adb_connect_failed',
    reconnect: true,
    description: 'ADB 连接失败',
  },
  [CLOSE_CODES.SCRCPY_START_FAILED]: {
    action: 'scrcpy_start_failed',
    reconnect: true,
    description: 'scrcpy 启动失败',
  },
  [CLOSE_CODES.SERVER_OVERLOAD]: {
    action: 'server_overload',
    reconnect: true,
    description: '服务端过载',
  },
  [CLOSE_CODES.CONNECT_BUSY]: {
    action: 'connect_busy',
    reconnect: true,
    description: '设备正在建立其它连接（等锁超时）',
  },
  [CLOSE_CODES.DEVICE_OFFLINE]: {
    action: 'device_offline',
    reconnect: true,
    description: '设备离线',
  },
  [CLOSE_CODES.VIDEO_WAIT_TIMEOUT]: {
    action: 'video_wait_timeout',
    reconnect: true,
    description: '等待首帧超时',
  },
  [CLOSE_CODES.VIDEO_STREAM_FAILED]: {
    action: 'video_stream_failed',
    reconnect: true,
    description: '视频流失败',
  },
  [CLOSE_CODES.PROTOCOL_ERROR]: {
    action: 'protocol_error',
    reconnect: false,
    description: '协议/参数错误（不应自动重试）',
  },
};

/** WebSocket close reason 的 UTF-8 上限 */
export const MAX_CLOSE_REASON_BYTES = 123;

/** 消息类型（§12.1） */
export const MESSAGE_TYPES = {
  CONNECT_DEVICE: 0x01,
  DEVICE_INFO: 0x02,
  VIDEO: 0x03,
  AUDIO: 0x04,
  STREAM_END: 0x05,
  ERROR: 0x07,
  /** 0x0A phase 状态推送（v2 协议新增，仅 protocolVersion>=2 客户端收） */
  STATE: 0x0a,
  TOUCH: 0x10,
  SCROLL: 0x11,
  KEYCODE: 0x12,
  CLIPBOARD_SET: 0x13,
  SHELL: 0x14,
  SCREENSHOT: 0x15,
  ROTATE: 0x16,
  HEARTBEAT: 0x17,
  CLIPBOARD_GET: 0x18,
  OCCUPANCY: 0x19,
  /** 0x1A 取消正在进行的设备建连（会话保持存活） */
  CANCEL_CONNECT: 0x1a,
} as const;

export type MessageType = (typeof MESSAGE_TYPES)[keyof typeof MESSAGE_TYPES];

/** 协议版本：0x01 中上报，服务端据此启用二进制截图等 v2 能力 */
export const PROTOCOL_VERSION = 2;

/**
 * 设备状态机（9 个 phase，与服务端 §3.3 一致）。
 * 唯一真源：所有 phase 判断都必须走这里，禁止散落地字符串比较。
 */
export const DEVICE_PHASE = {
  IDLE: 'IDLE',
  CONNECTING: 'CONNECTING',
  /** 两次尝试之间的等待（服务端自动重试，非用户操作） */
  RETRY_WAIT: 'RETRY_WAIT',
  AUTHENTICATING: 'AUTHENTICATING',
  PUSHING: 'PUSHING',
  WAITING_VIDEO: 'WAITING_VIDEO',
  STREAMING: 'STREAMING',
  SNAPSHOT: 'SNAPSHOT',
  DEGRADED: 'DEGRADED',
  FAILED: 'FAILED',
  /** 用户主动取消建连（0x1A），WS 仍存活，可再次重试 */
  CANCELLED: 'CANCELLED',
} as const;

export type DevicePhase = (typeof DEVICE_PHASE)[keyof typeof DEVICE_PHASE];

/** 可自动重连的 phase（非终态） */
export const RETRYABLE_PHASES = new Set<string>([
  DEVICE_PHASE.CONNECTING,
  DEVICE_PHASE.RETRY_WAIT,
  DEVICE_PHASE.WAITING_VIDEO,
  DEVICE_PHASE.AUTHENTICATING,
  DEVICE_PHASE.PUSHING,
  DEVICE_PHASE.DEGRADED,
]);

/** 0x05 流结束通知的子类型 */
export const STREAM_END_TYPE = {
  AUDIO_ENDED: 'audio-ended',
  VIDEO_ENDED: 'video-ended',
} as const;

/** 0x07 错误作用域 */
export const ERROR_SCOPE = {
  REQUEST: 'request',
  SESSION: 'session',
} as const;

/** 旧服务端用该前缀标记“可恢复错误” */
export const RECOVERABLE_ERROR_PREFIX = '[RECOVERABLE]';

/** 可恢复错误码（即使 scope 缺失也不应触发重连） */
export const RECOVERABLE_ERROR_CODES = new Set([
  'SCREENSHOT_FAILED',
  'SHELL_FAILED',
  'CLIPBOARD_FAILED',
  'TOUCH_FAILED',
  'AUTH_REQUIRED',
]);

/**
 * 重连策略配置（§3.6）。
 * 退避序列 1s → 2s → 4s → 8s → 16s → 30s（上限），±20% 抖动。
 * 连续 maxAttempts 次失败后停止自动重连，需用户手动重试。
 */
export const RECONNECT_CONFIG = {
  /** 退避序列（毫秒），最后一个值是上限 */
  backoffSequence: [1_000, 2_000, 4_000, 8_000, 16_000, 30_000],
  /** 抖动比例（±20%） */
  jitterRatio: 0.2,
  /** 连续失败多少次后停止自动重连 */
  maxAttempts: 8,
  /** 稳定播放多少毫秒后重置重连计数 */
  stablePlayResetMs: 30_000,
  /** 全局同时进行中的重连上限（避免矩阵页风暴） */
  globalConcurrencyLimit: 2,
  /** 重连前随机错峰上限（毫秒） */
  staggerMaxMs: 5_000,
  /** 前端首帧等待软提示阈值（毫秒） */
  firstFrameSoftTimeoutMs: 15_000,
  /** 前端首帧等待硬超时（毫秒，= 后端预算 45s + 5s 余量） */
  firstFrameHardTimeoutMs: 50_000,
} as const;

/**
 * 关闭码 → 是否按服务端 retryAfterMs 重连（§3.2）。
 * 为 true 时退避策略优先遵循服务端建议值。
 */
export const RESPECT_RETRY_AFTER_CODES = new Set<number>([
  CLOSE_CODES.VIDEO_END,
  CLOSE_CODES.SERVER_OVERLOAD,
  CLOSE_CODES.DEVICE_OFFLINE,
  CLOSE_CODES.VIDEO_WAIT_TIMEOUT,
  CLOSE_CODES.VIDEO_STREAM_FAILED,
  CLOSE_CODES.TRY_AGAIN_LATER,
]);

/** 协议开关（§6.2）：前端据此启用/禁用 v2 能力 */
export const FEATURE_FLAGS = {
  /** 是否启用 v2 重连策略（退避 + 抖动 + 并发控制） */
  V2_RECONNECT: true,
  /** 是否启用 0x0A phase 状态展示 */
  PHASE_DISPLAY: true,
  /**
   * 会话保活（v3）：设备 ADB 链路失败/掉线时，WS 不关闭，
   * 由服务端重试并按 0x0A 推送阶段进度；关闭后回退旧行为。
   */
  V2_SESSION_KEEPALIVE: true,
  /** 是否启用降级模式 UI（后端 ENABLE_DEGRADED_MODE 开启后生效） */
  DEGRADED_UI: false,
} as const;
