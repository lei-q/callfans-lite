/**
 * VMAOS 低层云机组件 — 常量
 *
 * 纯常量声明，不引入任何运行时依赖。
 */

/** 云机设备类型标识（后端 deviceType 字段取值） */
export const VMAOS_DEVICE_TYPE = 'CLOUD';

/**
 * 云机芯片标识（chipCode 字段取值）。
 * 这是当前接口真实可用的云机判定依据，优先级高于 deviceType。
 */
export const VMAOS_CHIP_CODE = 'CLOUD_PHONE';

/** 真机设备类型标识（后端 deviceType 字段取值） */
export const ADB_DEVICE_TYPE = 'REAL';

/**
 * SDK 初始化前的兜底云机尺寸（竖屏 720x1280）。
 * 真实尺寸由 SDK 的 RESIZE 事件回填，此处仅用于首帧排版。
 */
export const DEFAULT_CLOUD_DEVICE_SIZE = { height: 1280, width: 720 } as const;

/** SDK 内部键盘容器类名（用于只读切换时摘除其 document 键盘监听） */
export const VMAOS_KEYBOARD_CLASS = 'webrtc-keyboard';
