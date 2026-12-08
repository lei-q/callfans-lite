import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { describe, expect, it, vi } from 'vitest';

import AiBotFloat from '../AiBotFloat.vue';

vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));
vi.mock('vue-router', () => ({
  useRouter: () => ({ push: vi.fn().mockResolvedValue(undefined) }),
}));
vi.mock('../AiBotChat.vue', () => ({
  default: { template: '<div data-testid="chat-stub" />' },
}));

const mountIt = () =>
  mount(AiBotFloat, {
    attachTo: document.body,
    global: { plugins: [ElementPlus] },
  });

describe('aiBotFloat', () => {
  it('点击悬浮球展开悬浮窗口，再点收起', async () => {
    const w = mountIt();
    await flushPromises();
    const ball = document.querySelector(
      '[data-testid="ai-float-ball"]',
    ) as HTMLElement;
    expect(ball).toBeTruthy();
    expect(document.querySelector('[data-testid="ai-float-panel"]')).toBeNull();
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
    expect(document.querySelector('[data-testid="ai-float-panel"]')).toBeNull();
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
    expect(document.querySelector('[data-testid="ai-float-panel"]')).toBeNull();
    expect(localStorage.getItem('callfans.aibot.pos')).toBeTruthy();
    w.unmount();
  });
});
