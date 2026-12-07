/**
 * VMAOS SDK 生命周期组合式函数
 *
 * 职责：封装 @vmaos/webrtc-sdk 的构造、事件绑定、只读切换与销毁。
 * 不注册 Vue 生命周期钩子（由 Vmaos/index.vue 负责），不弹 ElMessage（错误通过 onError 上交）。
 *
 * 关键设计：
 * - SDK 的 KeyboardControl.disabled 是只读构造项，且 init() 非幂等、票据一次性，
 *   因此只读切换走 openIMEKeyboard/closeIMEKeyboard + 音频开关，绝不重建实例或重取票据。
 * - 连接使用递增序号取消过期请求，避免快速切换设备时旧票据回填到新设备。
 */

import type { DragOptions, SwipeOptions } from '@vmaos/webrtc-sdk';

import type { Ref } from 'vue';

import type { VmaosConnectionState, VmaosDevice } from './types';

import type { RawVmaosTicket } from '#/api/core/vmaos-ticket';

import { markRaw, ref, shallowRef } from 'vue';

import {
  ChannelDataType,
  EmitType,
  getKeyEventData,
  KeyEventData,
  WebRtcClient,
  WebRtcSdk,
} from '@vmaos/webrtc-sdk';

import { DEFAULT_CLOUD_DEVICE_SIZE, VMAOS_KEYBOARD_CLASS } from './constants';
import { resolveVmaosConnectConfig } from './useVmaosTicket';

/** RESIZE / LOADED_SUCCESS 的尺寸载荷 */
interface VmaosSize {
  height: number;
  width: number;
}

/** 快照模式等待首帧的上限，超时按连接失败处理，避免长时间挂在 loading */
const SNAPSHOT_FRAME_TIMEOUT_MS = 15_000;
/** 首帧轮询间隔：video 就绪时间不稳定，用短间隔轮询比监听事件更可靠 */
const SNAPSHOT_FRAME_POLL_MS = 100;
/** 快照最长边像素：小屏卡片用不到原始分辨率，降采样可显著降低内存占用 */
const SNAPSHOT_MAX_EDGE = 720;

export interface UseVmaosSdkOptions {
  /** SDK 挂载容器 */
  containerRef: Ref<HTMLElement | null | undefined>;
  /** 当前设备（响应式取值函数） */
  device: () => undefined | VmaosDevice;
  /** 手动票据（响应式取值函数），优先级高于后端取票 */
  manualTicket: () => RawVmaosTicket | undefined;
  /** 是否只读（响应式取值函数） */
  readonly: () => boolean;
  /** 连接状态变化 */
  onStateChange?: (state: VmaosConnectionState) => void;
  /** 设备宽高比变化（width / height） */
  onAspectRatioChange?: (ratio: number) => void;
  /** 连接或初始化失败 */
  onError?: (error: Error) => void;
  /** 云机复制文字回传（EmitType.cloudClipData） */
  onCloudClipboard?: (text: string) => void;
  /**
   * 是否实时投屏（响应式取值函数），省略视为 true。
   *
   * false 时进入「快照模式」：连接建立并拿到首帧后立刻断开 RTC，
   * 仅保留一帧静态画面，避免只为展示而长期占用连接资源。
   */
  realTime?: () => boolean;
  /** 群控主控：把发往云机的输入同步给从控（用取值函数，角色可能晚于实例就绪） */
  groupForward?: () =>
    | ((type: ChannelDataType, data: unknown) => void)
    | undefined;
}

/**
 * 把 SDK 回传的错误对象归一化为 Error。
 */
function toError(raw: unknown, fallback: string): Error {
  if (raw instanceof Error) return raw;
  if (raw && typeof raw === 'object' && 'message' in raw) {
    const message = (raw as { message?: unknown }).message;
    if (typeof message === 'string' && message.trim())
      return new Error(message);
  }
  return new Error(fallback);
}

export function useVmaosSdk(options: UseVmaosSdkOptions) {
  const { containerRef, device, manualTicket, readonly } = options;

  const sdkRef = shallowRef<null | WebRtcSdk>(null);
  const connectionState = ref<VmaosConnectionState>('idle');
  const deviceSize = ref<{ height: number; width: number }>({
    ...DEFAULT_CLOUD_DEVICE_SIZE,
  });

  /** 连接序号：每次 connect / destroy 递增，用于取消已被取代的异步结果 */
  let connectionSeq = 0;
  /** 只读态下用于抵消 SDK 内部「document click 自动解除静音」的监听器 */
  let silenceListenerAttached = false;
  /** 云机剪贴板事件绑定的底层客户端 */
  let channelClient: undefined | WebRtcClient;
  let clipboardHandler: ((payload: unknown) => void) | undefined;
  /** 组合键（Ctrl/Cmd/Alt + 键）转发监听是否已挂载 */
  let shortcutListenerAttached = false;

  /** 快照模式下的静态首帧（dataURL）；为空表示当前不是快照展示 */
  const snapshotSrc = ref('');
  /** 首帧轮询定时器 */
  let snapshotTimer: ReturnType<typeof setTimeout> | undefined;
  /** 首帧等待截止时间戳 */
  let snapshotDeadline = 0;
  /**
   * 已消费的一次性手动票据。
   *
   * 群控主控票据只能用一次：快照模式主动断开 RTC 后，打开大屏等场景会再次 connect，
   * 若继续复用同一张票必然握手失败，因此快照断开时把它标记为已消费，后续回退到后端取新票。
   */
  let consumedManualTicket: RawVmaosTicket | undefined;
  /** 当前连接实际使用的手动票据，供快照断开时标记消费 */
  let activeManualTicket: RawVmaosTicket | undefined;

  /** 云机异常断开后的自动重连定时器；与 ADB WebSocket 的 10s 重连策略对齐 */
  let reconnectTimer: ReturnType<typeof setTimeout> | undefined;
  /** 自动重连基础延迟（ms），与 WebAdb scheduleWsReconnect 保持一致 */
  const RECONNECT_DELAY_MS = 10_000;
  /** 重连延迟上限：云机真关机时不能每 10 秒无限刷票据接口（平台有 429 限流，票据还是一次性的） */
  const RECONNECT_MAX_DELAY_MS = 120_000;
  /** 连续失败次数，退避用；连上画面（LOADED_SUCCESS）后清零 */
  let reconnectAttempt = 0;
  /** 正在执行自动重连的序号，防止 SDK 的 ERROR + STOP_CONNECT 连续触发时重复调度 */
  let reconnectSeq = 0;

  function clearReconnectTimer() {
    if (reconnectTimer !== undefined) {
      clearTimeout(reconnectTimer);
      reconnectTimer = undefined;
    }
  }

  /**
   * 云机异常断开后的自动重连调度。
   *
   * 与 ADB 设备的 scheduleWsReconnect 对齐：
   * - 快照模式下不自动重连（首帧已取到，画面定格展示）
   * - 手动 destroy / 重连请求会先 clearReconnectTimer，故不会叠加
   * - SDK 连续触发 ERROR + STOP_CONNECT 时靠 reconnectSeq 防重复调度
   */
  function scheduleReconnect() {
    // 快照模式（仅取首帧）：不自动重连，画面定格即可
    if (isSnapshotMode()) return;

    const seq = ++reconnectSeq;
    clearReconnectTimer();
    setState('reconnecting');

    // 当前已处于手动销毁中（connectionSeq 已被 destroy() 递增），不再重连
    const currentSeq = connectionSeq;

    // 指数退避：10s → 20s → 40s → 80s → 120s（封顶）
    const delay = Math.min(RECONNECT_MAX_DELAY_MS, RECONNECT_DELAY_MS * 2 ** Math.min(reconnectAttempt, 4));
    reconnectAttempt += 1;

    reconnectTimer = setTimeout(async () => {
      reconnectTimer = undefined;
      // 重连定时器执行前若又有新的 destroy / connect，seq 会被推翻
      if (seq !== reconnectSeq) return;
      // 组件已被标记为销毁（connectionSeq 不匹配当前值）
      if (currentSeq !== connectionSeq) return;

      console.warn(`[Vmaos] ${Math.round(delay / 1000)}s 重连定时器触发，尝试重新连接...`);
      await connect();
    }, delay);
  }

  function setState(state: VmaosConnectionState) {
    connectionState.value = state;
    options.onStateChange?.(state);
  }

  function reportError(error: Error) {
    options.onError?.(error);
  }

  function updateAspect(width: number, height: number) {
    if (width > 0 && height > 0) {
      options.onAspectRatioChange?.(width / height);
    }
  }

  function getVideo() {
    return containerRef.value?.querySelector('video') ?? null;
  }

  /** 当前是否处于快照模式（仅需首帧） */
  function isSnapshotMode() {
    return options.realTime ? !options.realTime() : false;
  }

  function stopSnapshotTimer() {
    if (snapshotTimer === undefined) return;
    clearTimeout(snapshotTimer);
    snapshotTimer = undefined;
  }

  function clearSnapshot() {
    snapshotSrc.value = '';
  }

  /**
   * 把当前视频帧画到 canvas 并保存为 dataURL。
   *
   * @param seq 连接序号，用于丢弃已被取代的连接产出的帧
   * @returns 是否成功取到一帧
   */
  function captureFrame(seq: number): boolean {
    if (seq !== connectionSeq) return false;
    const video = getVideo();
    if (!video) return false;
    // readyState < 2 表示尚无可用帧，此时 drawImage 会画出空白
    if (video.readyState < 2 || !video.videoWidth || !video.videoHeight) {
      return false;
    }
    try {
      const canvas = document.createElement('canvas');
      // 小屏卡片展示宽度有限，按最长边 720 降采样，避免为一张缩略图保留整屏 JPEG
      const scale = Math.min(
        1,
        SNAPSHOT_MAX_EDGE / Math.max(video.videoWidth, video.videoHeight),
      );
      canvas.width = Math.max(1, Math.round(video.videoWidth * scale));
      canvas.height = Math.max(1, Math.round(video.videoHeight * scale));
      const ctx = canvas.getContext('2d');
      if (!ctx) return false;
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
      snapshotSrc.value = canvas.toDataURL('image/jpeg', 0.92);
      // canvas 不进入 DOM，取完即被回收；只保留 dataURL 一份引用
      updateAspect(video.videoWidth, video.videoHeight);
      return true;
    } catch (error) {
      console.warn('[Vmaos] 首帧截取失败：', error);
      return false;
    }
  }

  /**
   * 截取当前云机画面为 PNG Blob（纯前端，不走云机截图接口）。
   *
   * 优先取实时视频帧（原始分辨率）；快照模式/已断开时回退到静态首帧。
   */
  async function captureScreenshot(): Promise<Blob | null> {
    const video = getVideo();
    if (
      video &&
      video.readyState >= 2 &&
      video.videoWidth &&
      video.videoHeight
    ) {
      const canvas = document.createElement('canvas');
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        try {
          ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
          const blob = await new Promise<Blob | null>((resolve) => {
            canvas.toBlob((item) => resolve(item), 'image/png');
          });
          if (blob) return blob;
        } catch (error) {
          console.warn('[Vmaos] 实时帧截图失败，回退快照：', error);
        }
      }
    }

    if (!snapshotSrc.value) return null;
    try {
      const image = new Image();
      await new Promise<void>((resolve, reject) => {
        image.addEventListener('load', () => resolve(), { once: true });
        image.addEventListener(
          'error',
          () => reject(new Error('快照加载失败')),
          { once: true },
        );
        image.src = snapshotSrc.value;
      });
      const canvas = document.createElement('canvas');
      canvas.width = image.naturalWidth;
      canvas.height = image.naturalHeight;
      const ctx = canvas.getContext('2d');
      if (!ctx) return null;
      ctx.drawImage(image, 0, 0);
      return await new Promise<Blob | null>((resolve) => {
        canvas.toBlob((item) => resolve(item), 'image/png');
      });
    } catch (error) {
      console.warn('[Vmaos] 快照截取失败：', error);
      return null;
    }
  }

  /**
   * 把当前连接使用的手动票据标记为已消费。
   *
   * 仅用于快照主动断开 RTC 的场景：此时票据已在握手时用掉，
   * 后续重连必须回退到后端取新票，不能复用。
   */
  function consumeActiveManualTicket() {
    consumedManualTicket = activeManualTicket;
    activeManualTicket = undefined;
  }

  /**
   * 首帧到位后的收尾：断开 RTC，只保留静态画面。
   *
   * 用 disposeSdk(false) 而不是 destroy()，避免把状态复位成 idle 让卡片显示成未连接。
   */
  function finishSnapshot() {
    stopSnapshotTimer();
    consumeActiveManualTicket();
    disposeSdk(false);
    setState('ready');
  }

  /**
   * 轮询等待首帧，取到即断连；超时按连接失败处理。
   *
   * @param seq 连接序号
   */
  function pollSnapshotFrame(seq: number) {
    snapshotTimer = undefined;
    if (seq !== connectionSeq || !isSnapshotMode() || !sdkRef.value) return;

    if (captureFrame(seq)) {
      finishSnapshot();
      return;
    }
    if (Date.now() >= snapshotDeadline) {
      consumeActiveManualTicket();
      disposeSdk(false);
      const error = new Error('云机首帧获取超时，请重试');
      console.warn('[Vmaos] 首帧获取超时，已断开连接');
      setState('error');
      reportError(error);
      return;
    }
    snapshotTimer = setTimeout(
      () => pollSnapshotFrame(seq),
      SNAPSHOT_FRAME_POLL_MS,
    );
  }

  /**
   * 启动首帧轮询（幂等）。
   *
   * @param seq 连接序号
   */
  function startSnapshotCapture(seq: number) {
    if (!isSnapshotMode() || snapshotTimer !== undefined) return;
    snapshotDeadline = Date.now() + SNAPSHOT_FRAME_TIMEOUT_MS;
    snapshotTimer = setTimeout(
      () => pollSnapshotFrame(seq),
      SNAPSHOT_FRAME_POLL_MS,
    );
  }

  /**
   * 运行时切换实时 / 快照模式。
   *
   * 关掉实时：当前画面能立刻取到就取，取不到则等首帧；
   * 打开实时：快照态需要重新建立 RTC。
   *
   * @param next 目标模式，true 为实时投屏
   */
  async function setRealTime(next: boolean) {
    if (!next) {
      if (!sdkRef.value) return;
      if (captureFrame(connectionSeq)) {
        finishSnapshot();
      } else {
        startSnapshotCapture(connectionSeq);
      }
      return;
    }
    // 切回实时：先停掉首帧轮询，避免晚到的帧把刚建立的实时连接又断掉
    stopSnapshotTimer();
    if (!snapshotSrc.value) return;
    await connect();
  }

  /**
   * 强制本地视频静音。
   *
   * SDK 的 RemoteVideoController 会注册 document click 并在任意点击时
   * 无条件把 video.muted 置为 false（浏览器自动播放策略的常规做法），
   * 云机只读态必须把它压回去，否则点一下页面就会出声。
   */
  function silenceVideo() {
    const video = getVideo();
    if (video && !video.muted) video.muted = true;
  }

  function detachSilenceListener() {
    if (!silenceListenerAttached) return;
    document.removeEventListener('click', silenceVideo);
    silenceListenerAttached = false;
  }

  /**
   * 注册静音兜底监听。
   *
   * 必须以「先移除再添加」的方式保证自己的监听排在 SDK 内部监听之后，
   * 同相位同目标按注册顺序触发，才能覆盖 SDK 的 unmute。
   */
  function attachSilenceListener() {
    if (typeof document === 'undefined') return;
    document.removeEventListener('click', silenceVideo);
    document.addEventListener('click', silenceVideo);
    silenceListenerAttached = true;
  }

  /**
   * 摘除 SDK 内部可能残留的 document keydown 监听。
   *
   * KeyboardControl 在 pointerenter 时挂 document keydown、在 pointerleave 时摘除；
   * 只读态由遮罩挡住 pointerenter，但若切换瞬间鼠标正悬停则会残留，
   * 这里主动派发一次 pointerleave 让它自行清理。
   */
  function releaseKeyboard() {
    const keyboard = containerRef.value?.querySelector(
      `.${VMAOS_KEYBOARD_CLASS}`,
    );
    keyboard?.dispatchEvent(new Event('pointerleave'));
  }

  /**
   * 键盘焦点是否在云机播放器内（SDK 的 IME textarea 被聚焦）。
   */
  function isViewerFocused() {
    const container = containerRef.value;
    const active = document.activeElement;
    return !!container && !!active && container.contains(active);
  }

  /**
   * 补发 Ctrl/Cmd/Alt 组合键。
   *
   * SDK 开启 IME 键盘后只转发「无修饰键的功能键」（isPureFunctionKey），
   * Ctrl+A/C/Z 这类组合键会被丢弃；这里在捕获阶段补发 KeyEventData，
   * 与官方单控/群控 control.js 的输入适配器保持一致。
   */
  function handleShortcutKeyDown(event: KeyboardEvent) {
    if (!channelClient || readonly()) return;
    if (event.isComposing || event.keyCode === 229) return;
    if (!event.ctrlKey && !event.metaKey && !event.altKey) return;
    // AltGr 用于输入字符，交给 IME
    if (event.getModifierState('AltGraph')) return;
    if (['AltGraph', 'Dead', 'Process'].includes(event.key)) return;
    // 粘贴交给 paste 事件发送文本
    if (event.code === 'KeyV' && (event.ctrlKey || event.metaKey)) return;
    if (!isViewerFocused()) return;

    const active = document.activeElement;
    if (
      active instanceof HTMLElement &&
      active.classList.contains('vmaos-viewer__clipboard-text')
    ) {
      return;
    }

    const { keyCode, meta } = getKeyEventData(event);
    if (keyCode === -1) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    channelClient.sendChannelData(
      ChannelDataType.ActionInput,
      new KeyEventData(keyCode, meta),
    );
  }

  function attachShortcutListener() {
    if (shortcutListenerAttached || typeof document === 'undefined') return;
    document.addEventListener('keydown', handleShortcutKeyDown, true);
    shortcutListenerAttached = true;
  }

  function detachShortcutListener() {
    if (!shortcutListenerAttached) return;
    document.removeEventListener('keydown', handleShortcutKeyDown, true);
    shortcutListenerAttached = false;
  }

  /**
   * 应用只读状态。
   *
   * @param next 是否只读；省略时取 options.readonly()
   */
  function applyReadonly(next = readonly()) {
    const sdk = sdkRef.value;
    if (!sdk) return;

    if (next) {
      try {
        sdk.closeIMEKeyboard();
      } catch {
        /* SDK 内部异常不应阻断只读切换 */
      }
      try {
        sdk.disableAudio();
      } catch {
        /* 同上 */
      }
      releaseKeyboard();
      silenceVideo();
      attachSilenceListener();
      return;
    }

    detachSilenceListener();
    try {
      sdk.openIMEKeyboard();
    } catch {
      /* 同上 */
    }
    try {
      sdk.enableAudio();
    } catch {
      /* 同上 */
    }
  }

  /**
   * 销毁 SDK 实例。
   *
   * @param resetState 是否把状态复位为 idle（true 用于对外 destroy，false 用于错误路径保留 error）
   */
  function disposeSdk(resetState: boolean) {
    detachSilenceListener();
    detachShortcutListener();
    stopSnapshotTimer();
    // 鼠标若正悬停在画面上，SDK 的 KeyboardControl 会残留 document keydown 监听，
    // 销毁前补一次 pointerleave 让它自行摘除，避免监听器泄漏
    releaseKeyboard();

    if (channelClient && clipboardHandler) {
      channelClient.off(EmitType.cloudClipData, clipboardHandler);
    }
    channelClient = undefined;
    clipboardHandler = undefined;

    const sdk = sdkRef.value;
    sdkRef.value = null;
    activeManualTicket = undefined;
    if (sdk) {
      try {
        // destroy() 内部会 removeAllListeners 并移除自身容器
        sdk.destroy();
      } catch (error) {
        console.warn('[Vmaos] SDK destroy 失败：', error);
      }
    }
    if (resetState) setState('idle');
  }

  /**
   * 建立连接：取票 → 构造 SDK → 绑定事件 → init。
   */
  async function connect() {
    const seq = ++connectionSeq;
    // 手动 / 外部驱动的 connect：优先取消待执行的自动重连
    clearReconnectTimer();

    if (!containerRef.value) {
      disposeSdk(false);
      const error = new Error('云机容器尚未就绪');
      setState('error');
      reportError(error);
      return;
    }

    // init() 非幂等，先清理旧实例；seq 已递增，旧实例的迟到事件会被忽略
    disposeSdk(false);
    clearSnapshot();
    setState('loading');

    try {
      const ticket = manualTicket();
      // 快照断开时已标记消费的票据不再复用，回退到后端取新票
      const usableTicket =
        ticket && ticket !== consumedManualTicket ? ticket : undefined;
      const connectConfig = await resolveVmaosConnectConfig(
        device()?.deviceId,
        usableTicket,
      );

      if (seq !== connectionSeq) return;

      // 记录本次连接使用的票据，快照断开时据此标记消费
      activeManualTicket = usableTicket;

      const target = containerRef.value;
      if (!target) {
        setState('error');
        reportError(new Error('云机容器已卸载'));
        return;
      }

      const sdk = new WebRtcSdk(
        {
          mountedElement: target,
          connectConfig,
          // 只读由遮罩 + IME/音频开关控制；disabled 固定 false，
          // 否则切回可交互后无法通过 openIMEKeyboard 恢复输入。
          disabled: false,
          enabledIMEKeyboard: !readonly(),
          enabledDebug: false,
          cloudDeviceSize: { ...deviceSize.value },
        },
        {
          clientFactory(config) {
            const client = new WebRtcClient(config);
            channelClient = client;
            if (options.groupForward) {
              const originalSend = client.sendChannelData.bind(client);
              client.sendChannelData = (type, data) => {
                const sent = originalSend(type, data);
                if (sent) options.groupForward?.()?.(type, data);
                return sent;
              };
            }
            if (options.onCloudClipboard) {
              clipboardHandler = (payload: unknown) => {
                const text =
                  typeof payload === 'string'
                    ? payload
                    : (payload as null | { text?: unknown })?.text;
                if (typeof text === 'string' && text) {
                  options.onCloudClipboard?.(text);
                }
              };
              client.on(EmitType.cloudClipData, clipboardHandler);
            }
            return client;
          },
        },
      );

      sdk.on(WebRtcSdk.EVENTS.CONNECTED, () => {
        if (seq !== connectionSeq) return;
        // 连接成功后 SDK 可能已自动解除静音 / 重建键盘容器，需重新落一次只读态
        applyReadonly(readonly());
        // 注意：不在 CONNECTED 里 setState('ready') —— 此时 WebRTC peer 刚握手，
        // 视频首帧还没渲染出来，容器是黑底；要等 LOADED_SUCCESS 才是真正的「有画面」
        // 快照模式：连上后只等首帧，取到立刻断开
        startSnapshotCapture(seq);
      });

      sdk.on(WebRtcSdk.EVENTS.ERROR, (raw: unknown) => {
        if (seq !== connectionSeq) return;
        // SDK 运行期错误（ICE 断开、信令异常等）：
        // 不再弹 ElMessage 打扰，交给 scheduleReconnect 走 UI 内友好提示（10s 倒计时）
        console.warn('[Vmaos] SDK ERROR（将触发 10s 自动重连）：', raw);
        scheduleReconnect();
      });

      sdk.on(WebRtcSdk.EVENTS.STOP_CONNECT, () => {
        if (seq !== connectionSeq) return;
        console.warn('[Vmaos] STOP_CONNECT —— 云端断开，将触发 10s 自动重连');
        // 云端主动断开 → 与 ERROR 合并走同一套 reconnecting UI
        scheduleReconnect();
      });

      sdk.on(WebRtcSdk.EVENTS.RESIZE, (size: VmaosSize) => {
        if (seq !== connectionSeq) return;
        if (!size?.width || !size?.height) return;
        deviceSize.value = { height: size.height, width: size.width };
        updateAspect(size.width, size.height);
      });

      sdk.on(WebRtcSdk.EVENTS.LOADED_SUCCESS, () => {
        if (seq !== connectionSeq) return;
        // 视频首帧已渲染，此时才真正可以关 loading 蒙层
        reconnectAttempt = 0;
        setState('ready');
        const video = getVideo();
        if (video?.videoWidth && video.videoHeight) {
          updateAspect(video.videoWidth, video.videoHeight);
        }
        startSnapshotCapture(seq);
      });

      sdk.init();
      attachShortcutListener();
      sdkRef.value = markRaw(sdk);
    } catch (error) {
      if (seq !== connectionSeq) return;
      disposeSdk(false);
      const normalized = toError(error, '云机初始化失败');
      console.error('[Vmaos] init failed：', error);
      setState('error');
      reportError(normalized);
    }
  }

  /** 重新连接（重新取票 + 重建实例） */
  async function reconnect() {
    await connect();
  }

  /** 销毁并复位 */
  function destroy() {
    connectionSeq += 1;
    // 用户主动销毁：取消待执行的自动重连，避免刚手动关了又被自动拉起
    clearReconnectTimer();
    reconnectAttempt = 0;
    disposeSdk(true);
    clearSnapshot();
  }

  /** 与 WebAdb 对齐的别名 */
  async function destroyClient() {
    destroy();
  }

  function goBack() {
    sdkRef.value?.goBack();
  }

  function goHome() {
    sdkRef.value?.goHome();
  }

  function goTask() {
    sdkRef.value?.goTask();
  }

  /**
   * 群控：向当前云机注入一条输入。
   * 走的是被 groupForward 包裹过的底层 client，因此会同时同步给从控。
   */
  function sendInput(type: ChannelDataType, data: unknown) {
    if (!channelClient) return false;
    try {
      return channelClient.sendChannelData(type, data);
    } catch (error) {
      console.warn('[Vmaos] 群控输入注入失败：', error);
      return false;
    }
  }

  function enableAudio() {
    sdkRef.value?.enableAudio();
  }

  function disableAudio() {
    sdkRef.value?.disableAudio();
  }

  /**
   * 程序化手势统一兜底。
   *
   * SDK 在同一时刻只允许一个手势，重复调用会 reject，这里只告警不抛出，
   * 避免群控批量注入时产生未捕获的 Promise 拒绝。
   *
   * @param name 日志用的方法名
   * @param run 实际触发手势的调用
   */
  async function runGesture(
    name: string,
    run: () => Promise<void> | undefined,
  ) {
    try {
      await run();
    } catch (error) {
      console.warn(`[Vmaos] ${name} 失败：`, error);
    }
  }

  /**
   * 程序化点击。
   *
   * @param x 归一化横坐标（0~1）
   * @param y 归一化纵坐标（0~1）
   */
  async function click(x: number, y: number) {
    await runGesture('click', () => sdkRef.value?.click(x, y));
  }

  /**
   * 程序化滑动（无长按保持）。
   *
   * @param x 起始归一化横坐标（0~1）
   * @param y 起始归一化纵坐标（0~1）
   * @param toX 终点归一化横坐标（0~1）
   * @param toY 终点归一化纵坐标（0~1）
   * @param gestureOptions 手势参数（durationMs 默认 300）
   */
  async function swipe(
    x: number,
    y: number,
    toX: number,
    toY: number,
    gestureOptions?: SwipeOptions,
  ) {
    await runGesture('swipe', () =>
      sdkRef.value?.swipe(x, y, toX, toY, gestureOptions),
    );
  }

  /**
   * 程序化拖动（先长按再用时长拖到终点）。
   *
   * @param x 起始归一化横坐标（0~1）
   * @param y 起始归一化纵坐标（0~1）
   * @param toX 终点归一化横坐标（0~1）
   * @param toY 终点归一化纵坐标（0~1）
   * @param gestureOptions 手势参数（durationMs 默认 500、holdMs 默认 500）
   */
  async function drag(
    x: number,
    y: number,
    toX: number,
    toY: number,
    gestureOptions?: DragOptions,
  ) {
    await runGesture('drag', () =>
      sdkRef.value?.drag(x, y, toX, toY, gestureOptions),
    );
  }

  /**
   * 程序化滚轮。
   *
   * SDK 只取符号，一次等效滚动一格，不含滚动量。
   *
   * @param deltaY 纵向滚动量，正数向下、负数向上
   * @returns 是否成功发送
   */
  function scroll(deltaY: number) {
    return sdkRef.value?.scroll(deltaY) ?? false;
  }

  /** 音量 +1（Android keycode 24），需 ICE 已连接，否则返回 false */
  function volumeUp() {
    return sdkRef.value?.volumeUp() ?? false;
  }

  /** 音量 -1（Android keycode 25），需 ICE 已连接，否则返回 false */
  function volumeDown() {
    return sdkRef.value?.volumeDown() ?? false;
  }

  return {
    /** SDK 实例（shallowRef，只读使用） */
    sdk: sdkRef,
    connectionState,
    deviceSize,
    /** 快照模式下的静态首帧（dataURL），为空表示无快照 */
    snapshotSrc,
    setRealTime,
    connect,
    reconnect,
    destroy,
    destroyClient,
    applyReadonly,
    captureScreenshot,
    goBack,
    goHome,
    goTask,
    sendInput,
    click,
    swipe,
    drag,
    scroll,
    volumeUp,
    volumeDown,
    enableAudio,
    disableAudio,
  };
}
