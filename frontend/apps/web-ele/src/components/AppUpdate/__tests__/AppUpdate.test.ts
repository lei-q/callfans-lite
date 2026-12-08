import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import AppUpdateCard from '../../../views/Platform/pages/system/AppUpdateCard.vue';

vi.mock('@vben/locales', () => ({
  $t: (k: string, p?: any) => (p ? `${k}:${JSON.stringify(p)}` : k),
}));

const base = {
  current: '1.0.33',
  error: '',
  lastCheck: 0,
  latest: '',
  notes: '',
  progress: 0,
  releaseUrl: '',
  status: 'idle',
  supported: true,
  waitingForIdle: false,
};

function bridge(state: any) {
  let cb: ((s: any) => void) | null = null;
  const b = {
    checkUpdate: vi.fn().mockResolvedValue({ ...state }),
    downloadUpdate: vi
      .fn()
      .mockResolvedValue({ ...state, status: 'downloading' }),
    getUpdateState: vi.fn().mockResolvedValue(state),
    installUpdateNow: vi.fn().mockResolvedValue({ ok: false, reason: 'busy' }),
    onUpdateState: vi.fn((f) => {
      cb = f;
      return () => {};
    }),
    skipUpdate: vi.fn(),
  };
  (globalThis as any).callfansDesktop = b;
  return { b, push: (s: any) => cb?.(s) };
}

describe('appUpdateCard', () => {
  beforeEach(() => vi.clearAllMocks());
  afterEach(() => {
    delete (globalThis as any).callfansDesktop;
  });

  it('浏览器里（没有桌面外壳）不显示', async () => {
    const w = mount(AppUpdateCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(w.find('[data-testid="app-update-card"]').exists()).toBe(false);
  });

  it('显示当前版本；有新版本时出现「下载更新」，点击调用下载', async () => {
    const { b } = bridge({
      ...base,
      latest: '1.0.34',
      notes: 'fix',
      status: 'available',
    });
    const w = mount(AppUpdateCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(w.text()).toContain('1.0.33');
    await w.find('[data-testid="au-download"]').trigger('click');
    expect(b.downloadUpdate).toHaveBeenCalled();
  });

  it('已下载：显示「等空闲安装」；立即安装遇到有任务在执行会提示', async () => {
    const { b } = bridge({
      ...base,
      latest: '1.0.34',
      status: 'downloaded',
      waitingForIdle: true,
    });
    const w = mount(AppUpdateCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(w.text()).toContain('appUpdate.downloadedWaiting');
    await w.find('[data-testid="au-install"]').trigger('click');
    await flushPromises();
    expect(b.installUpdateNow).toHaveBeenCalled();
  });

  it('手动检查更新', async () => {
    const { b } = bridge({ ...base });
    const w = mount(AppUpdateCard, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="au-check"]').trigger('click');
    expect(b.checkUpdate).toHaveBeenCalled();
  });
});
