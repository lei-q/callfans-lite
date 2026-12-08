import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import EnvCheckPanel from '../EnvCheckPanel.vue';

const api = vi.hoisted(() => ({
  checkEnv: vi.fn(),
  envInstallStatus: vi.fn(),
  installEnv: vi.fn(),
}));
vi.mock('#/api/core/env-check', () => api);
vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

const items = [
  {
    canInstall: true,
    detail: 'x',
    guide: 'g-adb',
    installed: false,
    key: 'adb',
    name: 'adb',
    required: true,
    url: 'https://a',
    version: '',
  },
  {
    canInstall: false,
    detail: '',
    guide: 'g-node',
    installed: false,
    key: 'node',
    name: 'Node.js',
    required: false,
    url: 'https://n',
    version: '',
  },
  {
    canInstall: false,
    detail: '',
    guide: '',
    installed: true,
    key: 'python',
    name: 'Python',
    required: true,
    url: 'https://p',
    version: '3.12',
  },
];

describe('envCheckPanel', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.checkEnv.mockResolvedValue({ items, missingRequired: ['adb'] });
  });

  it('缺的显示指引和「下载安装」，已就绪的不显示操作', async () => {
    const w = mount(EnvCheckPanel, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    expect(w.find('[data-testid="env-adb"]').text()).toContain('g-adb');
    expect(
      w.find('[data-testid="env-adb"] [data-testid="env-install"]').exists(),
    ).toBe(true);
    expect(
      w.find('[data-testid="env-node"] [data-testid="env-install"]').exists(),
    ).toBe(false); // node 只给指引
    expect(
      w.find('[data-testid="env-python"] [data-testid="env-open"]').exists(),
    ).toBe(false);
  });

  it('点下载安装：启动任务、轮询到完成后重新检测', async () => {
    vi.useFakeTimers();
    api.installEnv.mockResolvedValue({
      log: [],
      message: '',
      state: 'running',
    });
    api.envInstallStatus.mockResolvedValue({
      log: ['done'],
      message: '安装完成',
      state: 'done',
    });
    const w = mount(EnvCheckPanel, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="env-install"]').trigger('click');
    await flushPromises();
    expect(api.installEnv).toHaveBeenCalledWith('adb');
    api.checkEnv.mockResolvedValue({
      items: items.map((i) => ({ ...i, installed: true })),
      missingRequired: [],
    });
    await vi.advanceTimersByTimeAsync(1600);
    await flushPromises();
    expect(api.checkEnv).toHaveBeenCalledTimes(2);
    expect(w.find('[data-testid="env-install"]').exists()).toBe(false);
    vi.useRealTimers();
  });
});
