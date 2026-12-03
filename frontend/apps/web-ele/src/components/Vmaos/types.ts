/**
 * VMAOS 低层云机组件 — 类型契约
 *
 * 本文件只包含类型声明，不引入任何运行时依赖（Vue / SDK / Element Plus），
 * 以便被 Scrcpy、Demo、测试等多处安全引用且不产生循环依赖。
 */

/** 云机连接状态 */
export type VmaosConnectionState =
  | 'error'
  | 'idle'
  | 'loading'
  | 'ready'
  | 'reconnecting';

/**
 * 云机设备的最轻量描述。
 *
 * 注意：deviceId 在云机场景是 19 位雪花 ID，超过 JS 安全整数范围，
 * 必须用 string 传递；number 仅为兼容旧调用方保留。
 */
export interface VmaosDevice {
  /** 芯片类型：`CLOUD_PHONE` 表示云机 */
  chipCode?: string;
  deviceId?: number | string;
  deviceStatus?: string;
  deviceType?: string;
  [key: string]: any;
}

/**
 * 组件对外的 imperative 接口（与 components/WebAdb 的 defineExpose 命名对齐）。
 *
 * ADB 专属能力（截图、文件管理、应用安装、ADB shell）在云机侧不存在，
 * 因此这里不声明，也不允许在实现中伪造。
 */
export interface VmaosViewerExposed {
  /** 重新连接（重新取票 + 重建 SDK 实例） */
  reconnect: () => Promise<void>;
  /** 销毁实例并复位状态 */
  destroy: () => void;
  /** 与 WebAdb 对齐的别名，销毁连接 */
  destroyClient: () => Promise<void>;
  /** 返回键 */
  goBack: () => void;
  /** 主页键 */
  goHome: () => void;
  /** 任务键 */
  goTask: () => void;
  /** 开启音频 */
  enableAudio: () => void;
  /** 关闭音频 */
  disableAudio: () => void;
  /** 当前连接状态（getter，与旧 VmaosViewer 保持一致） */
  readonly connectionState: VmaosConnectionState;
}
