/**
 * 云机（WebRTC）与 ADB 设备之间的输入指令互转。
 *
 * 两边底层协议不同：
 * - 云机：sendChannelData(ChannelDataType, data)，坐标是「相对画面的 0~1 比例」；
 * - ADB：本项目自定义 WS 帧（0x10 触摸 / 0x11 滚轮 / 0x12 按键 / 0x13 粘贴），坐标是「视频像素」。
 *
 * 本文件只做纯数据转换，不发包、不依赖组件状态，便于单测。
 */

import type { ActionType } from '@vmaos/webrtc-sdk';

import {
  ChannelDataType,
  KeyEventData,
  TouchData,
  WheelData,
} from '@vmaos/webrtc-sdk';
import {
  AndroidKeyEventAction,
  AndroidMotionEventAction,
  AndroidMotionEventButton,
  ScrcpyPointerId,
} from '@yume-chan/scrcpy';

/** ADB 侧 WS 消息号（与 components/WebAdb 内保持一致） */
export const ADB_MESSAGE_TYPE = {
  Touch: 0x10,
  Wheel: 0x11,
  Key: 0x12,
  Paste: 0x13,
  Shell: 0x14,
} as const;

export interface AdbMessage {
  params: Record<string, unknown>;
  type: number;
}

export interface AdbVideoSize {
  height: number;
  width: number;
}

export type CloudToAdbResult =
  | { kind: 'ignore'; reason: string }
  | { kind: 'messages'; messages: AdbMessage[] }
  | { kind: 'unsupported'; reason: string };

export type AdbToCloudResult =
  | { data: unknown; kind: 'cloud'; type: ChannelDataType }
  | { kind: 'ignore'; reason: string }
  | { kind: 'unsupported'; reason: string };

const DEFAULT_POINT = { x: 0.5, y: 0.5 };

/** 最近一次触摸按下时间，用于 ADB → 云机的 offsetTime（长按判定依赖它） */
let touchDownAt = 0;

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value));
}

/** data 可能是类实例，也可能被序列化成普通对象 */
function readNumber(source: unknown, key: string): number | undefined {
  if (!source || typeof source !== 'object') return undefined;
  const value = (source as Record<string, unknown>)[key];
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    if (Number.isFinite(parsed)) return parsed;
  }
  return undefined;
}

function readString(source: unknown, key: string): string | undefined {
  if (!source || typeof source !== 'object') return undefined;
  const value = (source as Record<string, unknown>)[key];
  return typeof value === 'string' ? value : undefined;
}

/** 云机触摸动作（0 按下 / 1 抬起 / 2 移动）→ ADB 触摸帧 */
function translateCloudTouch(
  data: unknown,
  size: AdbVideoSize,
): CloudToAdbResult {
  const action = readNumber(data, 'action');
  if (action === undefined)
    return { kind: 'ignore', reason: '触摸缺少 action' };
  if (
    action !== AndroidMotionEventAction.Down &&
    action !== AndroidMotionEventAction.Up &&
    action !== AndroidMotionEventAction.Move
  ) {
    return { kind: 'unsupported', reason: `触摸动作 ${action}` };
  }

  const ratioX = clamp(readNumber(data, 'x') ?? 0, 0, 1);
  const ratioY = clamp(readNumber(data, 'y') ?? 0, 0, 1);
  const isUp = action === AndroidMotionEventAction.Up;

  return {
    kind: 'messages',
    messages: [
      {
        params: {
          action,
          actionButton: AndroidMotionEventButton.Primary,
          buttons: isUp ? 0 : 1,
          pointerId: ScrcpyPointerId.Finger,
          pointerX: Math.round(ratioX * size.width),
          pointerY: Math.round(ratioY * size.height),
          pressure: isUp ? 0 : 1,
          videoHeight: size.height,
          videoWidth: size.width,
        },
        type: ADB_MESSAGE_TYPE.Touch,
      },
    ],
  };
}

/** 云机滚轮只有 axis（±1），没有坐标，用最近一次触摸点（缺省居中）落点 */
function translateCloudWheel(
  data: unknown,
  size: AdbVideoSize,
  point?: { x: number; y: number },
): CloudToAdbResult {
  const axis = readNumber(data, 'axis');
  if (axis === undefined) return { kind: 'ignore', reason: '滚轮缺少 axis' };
  if (axis === 0) return { kind: 'ignore', reason: '滚轮增量为 0' };

  const { x, y } = point ?? DEFAULT_POINT;
  return {
    kind: 'messages',
    messages: [
      {
        params: {
          buttons: 0,
          pointerX: Math.round(clamp(x, 0, 1) * size.width),
          pointerY: Math.round(clamp(y, 0, 1) * size.height),
          scrollX: 0,
          scrollY: axis,
          videoHeight: size.height,
          videoWidth: size.width,
        },
        type: ADB_MESSAGE_TYPE.Wheel,
      },
    ],
  };
}

/** 云机按键只有「一次按下」，ADB 需要 down + up 才能构成一次点击 */
function translateCloudKey(data: unknown): CloudToAdbResult {
  const keyCode = readNumber(data, 'keyCode');
  if (keyCode === undefined || keyCode < 0) {
    return { kind: 'ignore', reason: '按键缺少 keyCode' };
  }
  const metaState = readNumber(data, 'meta') ?? 0;
  return {
    kind: 'messages',
    messages: [
      {
        params: {
          action: AndroidKeyEventAction.Down,
          keyCode,
          metaState,
          repeat: 0,
        },
        type: ADB_MESSAGE_TYPE.Key,
      },
      {
        params: {
          action: AndroidKeyEventAction.Up,
          keyCode,
          metaState,
          repeat: 0,
        },
        type: ADB_MESSAGE_TYPE.Key,
      },
    ],
  };
}

/** 云机中文输入 → ADB 粘贴帧 */
function translateCloudText(data: unknown): CloudToAdbResult {
  const text = readString(data, 'text');
  if (!text) return { kind: 'ignore', reason: '文本为空' };
  return {
    kind: 'messages',
    messages: [
      {
        params: { content: text, paste: true, sequence: '1' },
        type: ADB_MESSAGE_TYPE.Paste,
      },
    ],
  };
}

/**
 * 云机主控输入 → ADB 指令。
 *
 * @param type ChannelDataType
 * @param data 云机 SDK 的输入数据（TouchData / WheelData / KeyEventData / InputData）
 * @param size 目标 ADB 设备的视频像素尺寸（用于把比例还原成像素）
 * @param point 最近一次云机触摸点（0~1），滚轮没有坐标时用它落点
 * @param point.x 横向比例
 * @param point.y 纵向比例
 */
export function translateCloudToAdb(
  type: ChannelDataType,
  data: unknown,
  size: AdbVideoSize,
  point?: { x: number; y: number },
): CloudToAdbResult {
  const safeSize: AdbVideoSize = {
    height: Math.max(1, Math.round(size?.height || 0)),
    width: Math.max(1, Math.round(size?.width || 0)),
  };

  switch (type) {
    case ChannelDataType.ActionChinese: {
      return translateCloudText(data);
    }
    case ChannelDataType.ActionInput: {
      return translateCloudKey(data);
    }
    case ChannelDataType.ActionWheel: {
      return translateCloudWheel(data, safeSize, point);
    }
    case ChannelDataType.ClickData: {
      return translateCloudTouch(data, safeSize);
    }
    default: {
      return { kind: 'unsupported', reason: String(type) };
    }
  }
}

/** ADB 触摸帧 → 云机 TouchData（坐标还原成 0~1 比例） */
function translateAdbTouch(params: unknown): AdbToCloudResult {
  const action = readNumber(params, 'action');
  if (action === AndroidMotionEventAction.HoverMove) {
    return { kind: 'ignore', reason: '悬停移动不注入云机' };
  }
  if (
    action !== AndroidMotionEventAction.Down &&
    action !== AndroidMotionEventAction.Up &&
    action !== AndroidMotionEventAction.Move
  ) {
    return { kind: 'unsupported', reason: `触摸动作 ${action}` };
  }

  const width = readNumber(params, 'videoWidth') ?? 0;
  const height = readNumber(params, 'videoHeight') ?? 0;
  if (width <= 0 || height <= 0) {
    return { kind: 'ignore', reason: '视频尺寸未知' };
  }

  const x = clamp((readNumber(params, 'pointerX') ?? 0) / width, 0, 1);
  const y = clamp((readNumber(params, 'pointerY') ?? 0) / height, 0, 1);

  let offsetTime = 0;
  if (action === AndroidMotionEventAction.Down) {
    touchDownAt = Date.now();
  } else if (touchDownAt > 0) {
    offsetTime = Date.now() - touchDownAt;
  }
  if (action === AndroidMotionEventAction.Up) touchDownAt = 0;

  return {
    data: new TouchData(
      action as ActionType,
      1,
      x,
      y,
      offsetTime,
      'web',
      -1,
      -1,
    ),
    kind: 'cloud',
    type: ChannelDataType.ClickData,
  };
}

/** ADB 滚轮帧 → 云机 WheelData（云机只有单轴 ±1） */
function translateAdbWheel(params: unknown): AdbToCloudResult {
  const scrollY = readNumber(params, 'scrollY') ?? 0;
  const scrollX = readNumber(params, 'scrollX') ?? 0;
  const axis = Math.sign(scrollY) || Math.sign(scrollX);
  if (axis === 0) return { kind: 'ignore', reason: '滚轮增量为 0' };
  return {
    data: new WheelData(axis),
    kind: 'cloud',
    type: ChannelDataType.ActionWheel,
  };
}

/** ADB 按键帧 → 云机 KeyEventData（云机按键不分 down/up，只在按下时下发一次） */
function translateAdbKey(params: unknown): AdbToCloudResult {
  const action = readNumber(params, 'action');
  if (action === AndroidKeyEventAction.Up) {
    return { kind: 'ignore', reason: '按键抬起不重复下发' };
  }
  const keyCode = readNumber(params, 'keyCode');
  if (keyCode === undefined || keyCode < 0) {
    return { kind: 'ignore', reason: '按键缺少 keyCode' };
  }
  return {
    data: new KeyEventData(keyCode, readNumber(params, 'metaState') ?? 0),
    kind: 'cloud',
    type: ChannelDataType.ActionInput,
  };
}

/** shell 形式出现的常见键名（`input keyevent KEYCODE_VOLUME_UP`） */
const ANDROID_KEYCODE_NAMES: Record<string, number> = {
  KEYCODE_APP_SWITCH: 187,
  KEYCODE_BACK: 4,
  KEYCODE_HOME: 3,
  KEYCODE_VOLUME_DOWN: 25,
  KEYCODE_VOLUME_UP: 24,
};

/**
 * ADB shell `input keyevent <code>` → 云机 KeyEventData。
 *
 * 音量键在 ADB 侧是 `spawnWaitText('input keyevent 24')`，走 0x14 shell 帧，
 * 参数只有命令字符串，没有结构化 keyCode，需要在这里解析出来。
 */
function translateAdbShellKeyEvent(command: string): AdbToCloudResult {
  const match = /^input\s+keyevent\s+(?:--longpress\s+)?(\S+)$/i.exec(
    command.trim(),
  );
  if (!match) return { kind: 'unsupported', reason: `shell 命令 ${command}` };

  const raw = match[1]!;
  const keyCode = /^\d+$/.test(raw)
    ? Number(raw)
    : ANDROID_KEYCODE_NAMES[raw.toUpperCase()];
  if (keyCode === undefined) {
    return { kind: 'unsupported', reason: `未知键值 ${raw}` };
  }

  return {
    data: new KeyEventData(keyCode, 0),
    kind: 'cloud',
    type: ChannelDataType.ActionInput,
  };
}

/**
 * ADB 输入 → 云机主控输入。
 *
 * @param messageType ADB WS 消息号；也可能是 `input keyevent 24` 这类 shell 命令字符串
 * @param params 序列化前的结构化参数（sendWsMessage 会带出来）
 */
export function translateAdbToCloud(
  messageType: number | string | undefined,
  params: unknown,
): AdbToCloudResult {
  // 按键类 shell 命令（音量等）没有结构化的 keyCode，按命令文本解析
  if (
    typeof messageType === 'string' &&
    /^input\s+keyevent\b/i.test(messageType.trim())
  ) {
    return translateAdbShellKeyEvent(messageType);
  }

  const type = Number(messageType);
  switch (type) {
    case ADB_MESSAGE_TYPE.Key: {
      return translateAdbKey(params);
    }
    case ADB_MESSAGE_TYPE.Paste: {
      return {
        kind: 'unsupported',
        reason: '粘贴（点击时自动触发，避免误注入）',
      };
    }
    case ADB_MESSAGE_TYPE.Shell: {
      return { kind: 'unsupported', reason: 'shell 命令' };
    }
    case ADB_MESSAGE_TYPE.Touch: {
      return translateAdbTouch(params);
    }
    case ADB_MESSAGE_TYPE.Wheel: {
      return translateAdbWheel(params);
    }
    default: {
      return { kind: 'ignore', reason: `消息号 ${type}` };
    }
  }
}
