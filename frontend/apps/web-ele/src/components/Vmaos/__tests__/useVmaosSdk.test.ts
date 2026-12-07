import { describe, expect, it, vi } from 'vitest';

const { FakeSdk, instances } = vi.hoisted(() => {
  const created: any[] = [];

  class Fake {
    static EVENTS = {
      CONNECTED: 'connected',
      ERROR: 'error',
      LOADED_SUCCESS: 'loadedSuccess',
      RESIZE: 'resize',
      STOP_CONNECT: 'stopConnect',
    } as const;

    closeIMEKeyboard = vi.fn();

    destroy = vi.fn();

    disableAudio = vi.fn();

    enableAudio = vi.fn();

    goBack = vi.fn();

    goHome = vi.fn();

    goTask = vi.fn();

    handlers = new Map<string, ((...args: any[]) => void)[]>();

    init = vi.fn();

    openIMEKeyboard = vi.fn();

    options: any;

    constructor(options: any) {
      this.options = options;
      created.push(this);
    }

    emit(event: string, ...args: any[]) {
      for (const handler of this.handlers.get(event) ?? []) handler(...args);
    }

    on(event: string, handler: (...args: any[]) => void) {
      const list = this.handlers.get(event) ?? [];
      list.push(handler);
      this.handlers.set(event, list);
      return this;
    }
  }

  return { FakeSdk: Fake, instances: created };
});

vi.mock('@vmaos/webrtc-sdk', () => ({
  EmitType: { cloudClipData: 'cloudClipData' },
  WebRtcClient: class {
    off() {
      return this;
    }

    on() {
      return this;
    }
  },
  WebRtcSdk: FakeSdk,
}));

const { postTicketMock } = vi.hoisted(() => ({ postTicketMock: vi.fn() }));

vi.mock('#/api/core/cloud', () => ({
  postDeviceCloudConnectionTicketApi: postTicketMock,
}));

const { ref } = await import('vue');
const { useVmaosSdk } = await import('../useVmaosSdk');

const TICKET = {
  signalServerUrl: 'wss://signal.example.com/ws',
  roomId: 'room-1',
  token: 'token-1',
  turnServerUris: ['turn:turn.example.com:3478'],
  expiresAt: new Date(Date.now() + 60_000).toISOString(),
};

interface SetupOptions {
  readonly?: boolean;
  withTicket?: boolean;
}

function setup(options: SetupOptions = {}) {
  const containerRef = ref<HTMLElement | null | undefined>(
    document.createElement('div'),
  );
  const readonlyRef = ref(options.readonly ?? true);
  const onStateChange = vi.fn();
  const onAspectRatioChange = vi.fn();
  const onError = vi.fn();

  const api = useVmaosSdk({
    containerRef,
    device: () => ({ deviceId: '2117450746055131138', deviceType: 'CLOUD' }),
    manualTicket: () => (options.withTicket === false ? undefined : TICKET),
    readonly: () => readonlyRef.value,
    onStateChange,
    onAspectRatioChange,
    onError,
  });

  return {
    api,
    containerRef,
    onAspectRatioChange,
    onError,
    onStateChange,
    readonlyRef,
  };
}

function reset() {
  instances.length = 0;
  postTicketMock.mockReset();
}

describe('useVmaosSdk', () => {
  it('构造参数固定 disabled=false，enabledIMEKeyboard 跟随 readonly', async () => {
    reset();

    const readonlyCase = setup({ readonly: true });
    await readonlyCase.api.connect();

    const writableCase = setup({ readonly: false });
    await writableCase.api.connect();

    expect(instances).toHaveLength(2);
    expect(instances[0].options.disabled).toBe(false);
    expect(instances[0].options.enabledIMEKeyboard).toBe(false);
    expect(instances[1].options.disabled).toBe(false);
    expect(instances[1].options.enabledIMEKeyboard).toBe(true);
    expect(instances[0].init).toHaveBeenCalledTimes(1);
  });

  it('连接成功后状态为 ready，并重新落一次只读态', async () => {
    reset();

    const { api } = setup({ readonly: true });
    await api.connect();

    const sdk = instances[0];
    expect(api.connectionState.value).toBe('loading');

    // CONNECTED：WebRTC peer 握手成功，但视频首帧还没出来，状态仍 loading
    sdk.emit('connected');
    expect(api.connectionState.value).toBe('loading');
    expect(sdk.closeIMEKeyboard).toHaveBeenCalledTimes(1);
    expect(sdk.disableAudio).toHaveBeenCalledTimes(1);
    expect(sdk.openIMEKeyboard).not.toHaveBeenCalled();
    expect(sdk.enableAudio).not.toHaveBeenCalled();

    // LOADED_SUCCESS：视频首帧渲染，此时才 ready
    sdk.emit('loadedSuccess');
    expect(api.connectionState.value).toBe('ready');
  });

  it('只读切换只操作 IME/音频，不重建 SDK', async () => {
    reset();

    const { api, readonlyRef } = setup({ readonly: false });
    await api.connect();
    const sdk = instances[0];
    sdk.emit('connected');
    sdk.openIMEKeyboard.mockClear();
    sdk.enableAudio.mockClear();

    readonlyRef.value = true;
    api.applyReadonly(true);

    expect(sdk.closeIMEKeyboard).toHaveBeenCalledTimes(1);
    expect(sdk.disableAudio).toHaveBeenCalledTimes(1);
    expect(sdk.openIMEKeyboard).not.toHaveBeenCalled();

    api.applyReadonly(false);

    expect(sdk.openIMEKeyboard).toHaveBeenCalledTimes(1);
    expect(sdk.enableAudio).toHaveBeenCalledTimes(1);
    // 关键断言：只读切换不应触发重建或重新取票
    expect(instances).toHaveLength(1);
    expect(FakeSdk).toBeDefined();
  });

  it('eRROR 事件进入 reconnecting 态并启动自动重连（不再弹 ElMessage）', async () => {
    reset();

    const { api, onError } = setup();
    await api.connect();

    instances[0].emit('error', { message: 'ice failed' });

    // SDK 运行期 ERROR → 走 reconnecting + 10s 自动重连，而非 error 状态
    expect(api.connectionState.value).toBe('reconnecting');
    // 不再触发 onError 回调（ElMessage 只留给不可恢复场景）
    expect(onError).not.toHaveBeenCalled();
  });

  it('自动重连指数退避：10s → 20s，不会每 10 秒无限刷票据接口', async () => {
    vi.useFakeTimers();
    try {
      reset();
      const { api } = setup();
      await api.connect();
      expect(instances).toHaveLength(1);

      instances[0].emit('error', { message: 'ice failed' });
      await vi.advanceTimersByTimeAsync(10_000);
      expect(instances).toHaveLength(2); // 第一次重连：10s

      instances[1].emit('error', { message: 'ice failed' });
      await vi.advanceTimersByTimeAsync(10_000);
      expect(instances).toHaveLength(2); // 第二次要等 20s，10s 时还没到
      await vi.advanceTimersByTimeAsync(10_000);
      expect(instances).toHaveLength(3);

      // 连上画面后计数清零，再断开又从 10s 开始
      instances[2].emit('loadedSuccess');
      instances[2].emit('error', { message: 'again' });
      await vi.advanceTimersByTimeAsync(10_000);
      expect(instances).toHaveLength(4);
    } finally {
      vi.useRealTimers();
    }
  });

  it('sTOP_CONNECT 进入 reconnecting 态并启动自动重连', async () => {
    reset();

    const { api } = setup();
    await api.connect();
    instances[0].emit('stopConnect');

    expect(api.connectionState.value).toBe('reconnecting');
  });

  it('rESIZE 上报宽高比并更新 deviceSize', async () => {
    reset();

    const { api, onAspectRatioChange } = setup();
    await api.connect();
    instances[0].emit('resize', { height: 1920, width: 1080 });

    expect(onAspectRatioChange).toHaveBeenCalledWith(1080 / 1920);
    expect(api.deviceSize.value).toEqual({ height: 1920, width: 1080 });
  });

  it('reconnect 先销毁旧实例再创建新实例', async () => {
    reset();

    const { api } = setup();
    await api.connect();
    const first = instances[0];

    await api.reconnect();

    expect(instances).toHaveLength(2);
    expect(first.destroy).toHaveBeenCalledTimes(1);
  });

  it('destroy 复位 idle 并销毁实例', async () => {
    reset();

    const { api } = setup();
    await api.connect();
    const sdk = instances[0];

    api.destroy();

    expect(sdk.destroy).toHaveBeenCalledTimes(1);
    expect(api.connectionState.value).toBe('idle');
  });

  it('容器未就绪时报错且不创建实例', async () => {
    reset();

    const { api, containerRef, onError } = setup();
    containerRef.value = null;

    await api.connect();

    expect(instances).toHaveLength(0);
    expect(api.connectionState.value).toBe('error');
    expect(onError).toHaveBeenCalledTimes(1);
  });

  it('取票失败时报错且不创建实例', async () => {
    reset();

    const { api, onError } = setup({ withTicket: false });
    postTicketMock.mockRejectedValue(new Error('ticket 接口挂了'));

    await api.connect();

    expect(instances).toHaveLength(0);
    expect(api.connectionState.value).toBe('error');
    expect(onError.mock.calls[0]?.[0]?.message).toBe('ticket 接口挂了');
  });

  it('被取代的连接请求不会创建实例', async () => {
    reset();

    const { api } = setup();
    await Promise.all([api.connect(), api.connect()]);

    // 两次并发连接里只有最后一次生效
    expect(instances).toHaveLength(1);
  });

  it('导航键与音频方法转发到 SDK', async () => {
    reset();

    const { api } = setup({ readonly: false });
    await api.connect();
    const sdk = instances[0];

    api.goBack();
    api.goHome();
    api.goTask();
    api.enableAudio();
    api.disableAudio();

    expect(sdk.goBack).toHaveBeenCalledTimes(1);
    expect(sdk.goHome).toHaveBeenCalledTimes(1);
    expect(sdk.goTask).toHaveBeenCalledTimes(1);
    expect(sdk.enableAudio).toHaveBeenCalledTimes(1);
    expect(sdk.disableAudio).toHaveBeenCalledTimes(1);
  });
});
