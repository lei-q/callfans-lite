/**
 * 群控主控 SDK 适配器
 *
 * 参考官方 webrtc-sdk-group-samples/public/control.js：
 * - 关闭 SDK 内置输入（disabled + enabledIMEKeyboard=false），由本适配器统一处理指针/键盘；
 * - 通过 clientFactory 拦截 sendChannelData，把 ClickData / ActionInput / ActionChinese
 *   同时下发给从控 ControlGroupClient；
 * - 保证一次手势只发送一次 down/move/up。
 */

import type { ConnectConfig } from '#/api/core/vmaos-ticket';

import {
  ChannelDataType,
  EmitType,
  getKeyEventData,
  InputData,
  KeyEventData,
  TouchData,
  WebRtcClient,
  WebRtcSdk,
} from '@vmaos/webrtc-sdk';

/** WebRtcSdk 运行时提供 cancelInput，但公开 d.ts 未声明 */
export type ControlledSdk = WebRtcSdk & { cancelInput: () => void };

export interface ControlledSdkOptions {
  cloudDeviceSize?: { height: number; width: number };
  connectConfig: ConnectConfig;
  mountedElement: HTMLElement;
  /** 云机复制文字回传（EmitType.cloudClipData），仅监听主控 */
  onCloudClipboard?: (text: string) => void;
}

export type GroupActionHandler = (type: ChannelDataType, data: unknown) => void;

interface Gesture {
  id: number;
  started: number;
  video: HTMLVideoElement;
  x: number;
  y: number;
}

/** 需要同步给从控的数据类型 */
const SYNC_TYPES = new Set<ChannelDataType>([
  ChannelDataType.ActionChinese,
  ChannelDataType.ActionInput,
  ChannelDataType.ClickData,
]);

export function createControlledSdk(
  options: ControlledSdkOptions,
  onAction: GroupActionHandler,
): ControlledSdk {
  const host = options.mountedElement;

  let ready = false;
  let focused = false;
  let disposed = false;
  let composing = false;
  let committed: string | undefined;
  let client: undefined | WebRtcClient;
  let clipboardHandler: ((payload: unknown) => void) | undefined;
  let gesture: Gesture | undefined;

  const listeners: Array<() => void> = [];

  const input = document.createElement('textarea');
  input.setAttribute('aria-label', '云机键盘输入');
  input.autocomplete = 'off';
  input.autocapitalize = 'off';
  input.spellcheck = false;
  input.tabIndex = -1;
  Object.assign(input.style, {
    border: '0',
    height: '1px',
    opacity: '0',
    padding: '0',
    pointerEvents: 'none',
    position: 'absolute',
    width: '1px',
  });

  function listen(
    target: EventTarget,
    type: string,
    handler: (event: Event) => void,
    capture = false,
  ) {
    target.addEventListener(type, handler, capture);
    listeners.push(() => target.removeEventListener(type, handler, capture));
  }

  function send(type: ChannelDataType, data: unknown): boolean {
    return ready && !disposed && client?.sendChannelData(type, data) === true;
  }

  function sendText(value: string) {
    if (focused && value) {
      send(ChannelDataType.ActionChinese, new InputData(value));
    }
    input.value = '';
  }

  function finishTouch() {
    if (!gesture) return;
    const previous = gesture;
    gesture = undefined;
    send(
      ChannelDataType.ClickData,
      new TouchData(
        1,
        0,
        previous.x,
        previous.y,
        Math.max(0, Math.round(performance.now() - previous.started)),
      ),
    );
    if (previous.video.hasPointerCapture(previous.id)) {
      previous.video.releasePointerCapture(previous.id);
    }
  }

  function blur() {
    focused = false;
    finishTouch();
    composing = false;
    committed = undefined;
    input.value = '';
    input.blur();
  }

  function focus() {
    if (ready && !disposed && !document.hidden) {
      input.focus({ preventScroll: true });
      focused = document.activeElement === input;
    }
  }

  function point(video: HTMLVideoElement, event: PointerEvent) {
    const box = video.getBoundingClientRect();
    const width = video.videoWidth;
    const height = video.videoHeight;
    if (!box.width || !box.height || !width || !height) return;

    const scale = Math.min(box.width / width, box.height / height);
    const w = width * scale;
    const h = height * scale;
    const x = (event.clientX - box.left - (box.width - w) / 2) / w;
    const y = (event.clientY - box.top - (box.height - h) / 2) / h;
    return x >= 0 && x <= 1 && y >= 0 && y <= 1 ? { x, y } : undefined;
  }

  function pointer(event: Event) {
    const pointerEvent = event as PointerEvent;
    if (!(pointerEvent.target instanceof HTMLVideoElement)) return;
    // 阻止 SDK 内置指针处理，保证每个手势只下发一次
    pointerEvent.preventDefault();
    pointerEvent.stopImmediatePropagation();
    if (!ready || disposed) return;

    const video = pointerEvent.target;
    const position = point(video, pointerEvent);

    if (pointerEvent.type === 'pointerdown') {
      focus();
      if (
        gesture ||
        !position ||
        (pointerEvent.pointerType === 'mouse' && pointerEvent.button !== 0)
      ) {
        return;
      }
      gesture = {
        ...position,
        id: pointerEvent.pointerId,
        started: performance.now(),
        video,
      };
      video.setPointerCapture?.(pointerEvent.pointerId);
      send(
        ChannelDataType.ClickData,
        new TouchData(0, 0, position.x, position.y, 0),
      );
      return;
    }

    if (gesture?.id !== pointerEvent.pointerId) return;
    if (position && ['pointermove', 'pointerup'].includes(pointerEvent.type)) {
      Object.assign(gesture, position);
    }
    if (pointerEvent.type === 'pointermove') {
      send(
        ChannelDataType.ClickData,
        new TouchData(
          2,
          0,
          gesture.x,
          gesture.y,
          Math.max(0, Math.round(performance.now() - gesture.started)),
        ),
      );
    } else {
      finishTouch();
    }
  }

  const sdk = new WebRtcSdk(
    {
      ...options,
      connectConfig: { ...options.connectConfig, isGroup: false },
      disabled: true,
      enabledIMEKeyboard: false,
    },
    {
      clientFactory(config) {
        const next = new WebRtcClient(config);
        const original = next.sendChannelData.bind(next);
        next.sendChannelData = (type, data) => {
          if (!SYNC_TYPES.has(type)) {
            return original(type, data);
          }
          if (!ready || disposed) return false;
          const accepted = original(type, data);
          if (accepted !== false) onAction(type, data);
          return accepted;
        };
        client = next;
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
          next.on(EmitType.cloudClipData, clipboardHandler);
        }
        return next;
      },
    },
  ) as ControlledSdk;

  const connected = () => {
    ready = true;
  };
  const disconnected = () => {
    blur();
    ready = false;
  };
  sdk.on(WebRtcSdk.EVENTS.CONNECTED, connected);
  sdk.on(WebRtcSdk.EVENTS.ERROR, disconnected);
  sdk.on(WebRtcSdk.EVENTS.STOP_CONNECT, disconnected);

  const init = sdk.init.bind(sdk);
  const destroy = sdk.destroy.bind(sdk);

  sdk.init = () => {
    init();
    host.append(input);

    listen(host, 'pointerenter', focus);
    listen(host, 'pointerleave', () => {
      if (!gesture) blur();
    });
    for (const event of [
      'pointerdown',
      'pointermove',
      'pointerup',
      'pointercancel',
      'lostpointercapture',
    ]) {
      listen(host, event, pointer, true);
    }

    listen(input, 'blur', blur);
    listen(window, 'blur', blur);
    listen(document, 'visibilitychange', () => {
      if (document.hidden) blur();
    });

    listen(input, 'compositionstart', () => {
      if (!focused) return;
      composing = true;
      committed = undefined;
    });
    listen(input, 'compositionend', (event) => {
      const composition = event as CompositionEvent;
      composing = false;
      if (!focused) {
        input.value = '';
        return;
      }
      committed = composition.data;
      sendText(composition.data);
    });
    listen(input, 'input', (event) => {
      const inputEvent = event as InputEvent;
      if (composing || inputEvent.isComposing) return;
      const value = input.value || inputEvent.data || '';
      if (committed === value) {
        committed = undefined;
        input.value = '';
        return;
      }
      committed = undefined;
      sendText(value);
    });
    listen(input, 'paste', (event) => {
      const clipboard = event as ClipboardEvent;
      clipboard.preventDefault();
      committed = undefined;
      sendText(clipboard.clipboardData?.getData('text/plain') || '');
    });
    listen(input, 'keydown', (event) => {
      const keyboard = event as KeyboardEvent;
      if (
        !focused ||
        composing ||
        keyboard.isComposing ||
        keyboard.keyCode === 229
      ) {
        return;
      }
      committed = undefined;
      if (['AltGraph', 'Dead', 'Process'].includes(keyboard.key)) return;
      if (keyboard.code === 'KeyV' && (keyboard.ctrlKey || keyboard.metaKey)) {
        return;
      }
      if (
        keyboard.key?.length === 1 &&
        ((!keyboard.ctrlKey && !keyboard.metaKey && !keyboard.altKey) ||
          keyboard.getModifierState('AltGraph'))
      ) {
        return;
      }
      const { keyCode, meta } = getKeyEventData(keyboard);
      if (keyCode !== -1) {
        keyboard.preventDefault();
        send(ChannelDataType.ActionInput, new KeyEventData(keyCode, meta));
      }
    });
  };

  sdk.cancelInput = blur;
  sdk.destroy = () => {
    if (disposed) return;
    blur();
    ready = false;
    disposed = true;
    for (const remove of listeners) remove();
    sdk.off(WebRtcSdk.EVENTS.CONNECTED, connected);
    sdk.off(WebRtcSdk.EVENTS.ERROR, disconnected);
    sdk.off(WebRtcSdk.EVENTS.STOP_CONNECT, disconnected);
    if (client && clipboardHandler) {
      client.off(EmitType.cloudClipData, clipboardHandler);
      clipboardHandler = undefined;
    }
    input.remove();
    destroy();
  };

  return sdk;
}
