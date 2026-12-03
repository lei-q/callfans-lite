import {
  AndroidKeyCode,
  AndroidKeyEventAction,
  AndroidMotionEventButton,
} from '@yume-chan/scrcpy';

import { computed, type MaybeRefOrGetter, toValue } from 'vue';

import { useScrcpyStore } from '#/store/scrcpy';

// writeUInt32BE 统一从 helpers.js 导入（去重 index.vue 中的重复实现）
import { writeUInt32BE } from './utils/helpers.js';

export const MOUSE_EVENT_BUTTON_TO_ANDROID_BUTTON = [
  AndroidMotionEventButton.Primary,
  AndroidMotionEventButton.Tertiary,
  AndroidMotionEventButton.Secondary,
  AndroidMotionEventButton.Back,
  AndroidMotionEventButton.Forward,
];

type DeviceLike = { serial?: string; deviceIp?: string };

export type ScrcpyEmitFn = (event: string, ...args: unknown[]) => void;

export function useScrcpyDevice(
  deviceRef: MaybeRefOrGetter<DeviceLike | undefined>,
  emit?: ScrcpyEmitFn,
  options?: {
    getDeviceClient?: () => any;
    getDeviceSocket?: () => WebSocket | null;
    /** 通过 WebAdb 自己的按键通道（WS 0x12）注入 HOME，兼容无 scrcpy controller 的场景 */
    injectHomeKey?: () => void;
  },
) {
  const deviceSerial = computed(() => {
    const d = toValue(deviceRef);
    return d?.serial || d?.deviceIp || '';
  });

  const deviceInfo = computed({
    get(): Record<string, unknown> {
      const store = useScrcpyStore();
      const serial = deviceSerial.value;
      return (serial && store.deviceInfos[serial]) || {};
    },
    set(val: Record<string, unknown>) {
      const d = toValue(deviceRef);
      if (d) useScrcpyStore().setDeviceInfos(d, val);
    },
  });

  const deviceSocket = computed({
    get(): WebSocket | null {
      const store = useScrcpyStore();
      const serial = deviceSerial.value;
      return (serial && store.deviceSockets[serial]) || null;
    },
    set(val: WebSocket | null) {
      const d = toValue(deviceRef);
      if (d) useScrcpyStore().setDeviceSocket(d, val);
    },
  });

  function getDeviceStore(): WebSocket | null {
    const direct = options?.getDeviceSocket?.();
    if (direct) return direct;
    const serial = deviceSerial.value;
    if (!serial) return null;
    return useScrcpyStore().deviceSockets[serial] ?? null;
  }

  async function spawnWaitText(argString: string): Promise<string | null> {
    try {
      const sock = getDeviceStore();
      if (!sock || sock.readyState !== WebSocket.OPEN) {
        return null;
      }

      const args = argString.split(' ') || [];
      const params = { args };

      const paramsJson = JSON.stringify(params);
      const paramsBytes = new TextEncoder().encode(paramsJson);
      const buffer = new Uint8Array(5 + paramsBytes.length);

      buffer[0] = 0x14;
      writeUInt32BE(buffer, 1, paramsBytes.length);

      for (let i = 0; i < paramsBytes.length; i++) {
        buffer[5 + i] = paramsBytes[i]!;
      }

      if (argString !== 'goUrl') {
        emit?.('messageSent', { type: argString, buffer });
      }
      sock.send(buffer);
      return null;
    } catch (error) {
      console.error('❌ 操作执行失败:', error);
      return null;
    }
  }

  function screenshotToAlbum() {
    const timestamp = Date.now();
    const randomNum = Math.floor(Math.random() * 100000);
    void spawnWaitText(`screencap -p /sdcard/${timestamp}-${randomNum}.png`);
  }

  function longScreenshot() {
    // KEYCODE_SYSRQ(120) 唤起系统截图 UI，由用户手动决定截取多长
    void spawnWaitText('input keyevent 120');
  }

  function volumeFn(type: number) {
    void spawnWaitText(`input keyevent ${type}`);
  }

  function rotateFn() {
    const message = new Uint8Array([0x16]);
    const sock = getDeviceStore();
    sock?.send(message);
  }

  function setSizeFn(size: string) {
    const sizes = size.split('x');
    void spawnWaitText(`wm size ${sizes[0]}x${sizes[1]}`);
  }

  function restoreResolution() {
    void spawnWaitText('wm size reset');
  }

  async function clearTasks() {
    try {
      // 杀掉所有后台进程。
      // WebAdb 的 shell 通道只下发命令、不返回输出，无法像桌面端那样解析
      // taskAffinity 后逐包 force-stop，因此统一用 am kill-all。
      await spawnWaitText('am kill-all');

      // 回到桌面：优先走 WebAdb 的按键通道（WS 0x12），scrcpy 控制器兜底
      if (options?.injectHomeKey) {
        options.injectHomeKey();
        return;
      }

      const deviceClient = options?.getDeviceClient?.();
      await deviceClient?.controller?.injectKeyCode({
        action: AndroidKeyEventAction.Up,
        keyCode: AndroidKeyCode.AndroidHome,
        repeat: 0,
        metaState: 0,
      });
    } catch (error) {
      console.log('清除任务失败:', error);
    }
  }

  function openSetting() {
    void spawnWaitText('am start -a android.settings.SETTINGS');
  }

  function openApp(e: { activityName: string; packageName: string }) {
    const path = `am start -n ${e.packageName}/${e.activityName}`;
    void spawnWaitText(path);
  }

  function goUrl(url: string) {
    const path = `am start -a android.intent.action.VIEW -d ${url}`;
    void spawnWaitText(path);
  }

  return {
    MOUSE_EVENT_BUTTON_TO_ANDROID_BUTTON,
    deviceInfo,
    deviceSocket,
    getDeviceStore,
    spawnWaitText,
    writeUInt32BE,
    screenshotToAlbum,
    longScreenshot,
    volumeFn,
    rotateFn,
    setSizeFn,
    restoreResolution,
    clearTasks,
    openSetting,
    openApp,
    goUrl,
  };
}
