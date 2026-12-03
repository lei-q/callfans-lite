import { flushPromises, mount } from '@vue/test-utils';

import { describe, expect, it, vi } from 'vitest';

// vue-i18n 的 useI18n 依赖插件注入，这里直接 stub
vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => {
      if (key === 'scrcpy.connectingDevice') return '正在连接设备...';
      if (key === 'scrcpy.loadFailed') return '加载失败，请手动重试';
      return key;
    },
  }),
}));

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

    constructor() {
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

vi.mock('@vmaos/webrtc-sdk', () => ({ WebRtcSdk: FakeSdk }));

vi.mock('#/api/core/cloud', () => ({
  postDeviceCloudConnectionTicketApi: vi.fn(),
}));

const { default: Vmaos } = await import('../index.vue');

const TICKET = {
  signalServerUrl: 'wss://signal.example.com/ws',
  roomId: 'room-1',
  token: 'token-1',
  turnServerUris: ['turn:turn.example.com:3478'],
  expiresAt: new Date(Date.now() + 60_000).toISOString(),
};

const globalOptions = {
  stubs: { transition: false },
};

function reset() {
  instances.length = 0;
}

describe('vmaos 组件', () => {
  it('只读时渲染遮罩，切到可交互后遮罩消失', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: true },
      global: globalOptions,
    });
    await flushPromises();

    expect(wrapper.find('.vmaos-viewer__mask').exists()).toBe(true);

    await wrapper.setProps({ readonly: false });

    expect(wrapper.find('.vmaos-viewer__mask').exists()).toBe(false);
  });

  it('发出 connection-state 并最终进入 ready', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: false },
      global: globalOptions,
    });
    await flushPromises();

    // CONNECTED → 仍在 loading；LOADED_SUCCESS 才是真的「有画面」→ ready
    instances[0].emit('connected');
    instances[0].emit('loadedSuccess');
    await flushPromises();

    const states = wrapper
      .emitted('connection-state')!
      .map((args) => args[0] as string);
    expect(states).toContain('loading');
    expect(states).toContain('ready');
  });

  it('rESIZE 时上报宽高比', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: false },
      global: globalOptions,
    });
    await flushPromises();

    instances[0].emit('resize', { height: 1920, width: 1080 });

    expect(wrapper.emitted('aspect-ratio-change')![0]![0]).toBe(0.5625);
  });

  it('卸载时销毁 SDK', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: false },
      global: globalOptions,
    });
    await flushPromises();

    const sdk = instances[0];
    wrapper.unmount();

    expect(sdk.destroy).toHaveBeenCalledTimes(1);
  });

  it('暴露导航与音频方法', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: false },
      global: globalOptions,
    });
    await flushPromises();

    const vm = wrapper.vm as any;
    const sdk = instances[0];

    vm.goBack();
    vm.goHome();
    vm.goTask();
    vm.disableAudio();

    expect(sdk.goBack).toHaveBeenCalledTimes(1);
    expect(sdk.goHome).toHaveBeenCalledTimes(1);
    expect(sdk.goTask).toHaveBeenCalledTimes(1);
    expect(sdk.disableAudio).toHaveBeenCalledTimes(1);
  });

  it('autoConnect=false 时不自动连接', async () => {
    reset();

    mount(Vmaos, {
      props: { autoConnect: false, manualTicket: TICKET },
      global: globalOptions,
    });
    await flushPromises();

    expect(instances).toHaveLength(0);
  });

  it('error 事件触发重连态（不再弹 ElMessage，改走 10s 自动重连）', async () => {
    reset();

    const wrapper = mount(Vmaos, {
      props: { manualTicket: TICKET, readonly: false },
      global: globalOptions,
    });
    await flushPromises();

    instances[0].emit('error', { message: 'connect failed' });
    await flushPromises();

    // SDK 运行期 ERROR 不再置 error，而是进入 reconnecting
    expect(wrapper.vm.connectionState).toBe('reconnecting');
    // 复用 ADB 的 loading-container + loading-spinner + loading-text 结构
    expect(wrapper.find('.loading-container').exists()).toBe(true);
    expect(wrapper.find('.loading-spinner').exists()).toBe(true);
    expect(wrapper.find('.loading-text').text()).toContain('正在连接设备');
  });
});
