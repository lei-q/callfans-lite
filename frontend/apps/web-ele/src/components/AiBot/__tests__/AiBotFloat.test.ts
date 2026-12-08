import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { describe, expect, it, vi } from 'vitest';

import AiBotFloat from '../AiBotFloat.vue';

vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));
vi.mock('#/views/Platform/pages/system/AiModelCard.vue', () => ({
  default: { template: '<div data-testid="model-card-stub" />' },
}));
vi.mock('../AiBotChat.vue', () => ({
  default: {
    emits: ['openSettings'],
    methods: { loadModels() {} },
    template:
      '<button data-testid="chat-stub" @click="$emit(\'openSettings\')" />',
  },
}));

const mountIt = () =>
  mount(AiBotFloat, {
    attachTo: document.body,
    global: {
      plugins: [ElementPlus],
      stubs: {
        ElDialog: {
          props: ['modelValue'],
          template:
            '<div v-if="modelValue" data-testid="dialog-stub"><slot /></div>',
        },
      },
    },
  });

const isHidden = () => {
  const el = document.querySelector(
    '[data-testid="ai-float-panel"]',
  ) as HTMLElement | null;
  return !el || el.style.display === 'none';
};

describe('aiBotFloat', () => {
  it('点击悬浮球展开悬浮窗口，再点收起', async () => {
    const w = mountIt();
    await flushPromises();
    const ball = document.querySelector(
      '[data-testid="ai-float-ball"]',
    ) as HTMLElement;
    expect(ball).toBeTruthy();
    expect(isHidden()).toBe(true);
    ball.dispatchEvent(
      new MouseEvent('pointerdown', {
        bubbles: true,
        clientX: 10,
        clientY: 10,
      }),
    );
    ball.dispatchEvent(
      new MouseEvent('pointerup', { bubbles: true, clientX: 10, clientY: 10 }),
    );
    await flushPromises();
    expect(
      document.querySelector('[data-testid="ai-float-panel"]'),
    ).toBeTruthy();
    ball.dispatchEvent(
      new MouseEvent('pointerdown', {
        bubbles: true,
        clientX: 10,
        clientY: 10,
      }),
    );
    ball.dispatchEvent(
      new MouseEvent('pointerup', { bubbles: true, clientX: 10, clientY: 10 }),
    );
    await flushPromises();
    expect(isHidden()).toBe(true);
    w.unmount();
  });

  it('聊天里点「先配置模型」直接弹出模型配置，不跳转页面', async () => {
    const w = mountIt();
    await flushPromises();
    const ball = document.querySelector(
      '[data-testid="ai-float-ball"]',
    ) as HTMLElement;
    ball.dispatchEvent(
      new MouseEvent('pointerdown', { bubbles: true, clientX: 1, clientY: 1 }),
    );
    ball.dispatchEvent(
      new MouseEvent('pointerup', { bubbles: true, clientX: 1, clientY: 1 }),
    );
    await flushPromises();
    (
      document.querySelector('[data-testid="chat-stub"]') as HTMLElement
    ).click();
    await flushPromises();
    expect(
      document.querySelector('[data-testid="model-card-stub"]'),
    ).toBeTruthy();
    w.unmount();
  });

  it('拖动不会触发展开，并记住位置', async () => {
    const w = mountIt();
    await flushPromises();
    const ball = document.querySelector(
      '[data-testid="ai-float-ball"]',
    ) as HTMLElement;
    ball.dispatchEvent(
      new MouseEvent('pointerdown', {
        bubbles: true,
        clientX: 100,
        clientY: 100,
      }),
    );
    ball.dispatchEvent(
      new MouseEvent('pointermove', {
        bubbles: true,
        clientX: 160,
        clientY: 140,
      }),
    );
    ball.dispatchEvent(
      new MouseEvent('pointerup', {
        bubbles: true,
        clientX: 160,
        clientY: 140,
      }),
    );
    await flushPromises();
    expect(isHidden()).toBe(true);
    expect(localStorage.getItem('callfans.aibot.pos')).toBeTruthy();
    w.unmount();
  });
});
