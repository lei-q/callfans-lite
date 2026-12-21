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

  it('安装完成后提示重启应用', async () => {
    vi.useFakeTimers();
    api.installEnv.mockResolvedValue({
      log: [],
      message: '',
      restartRequired: false,
      state: 'running',
    });
    api.envInstallStatus.mockResolvedValue({
      log: ['done'],
      message: '安装完成，已自动配置环境变量，请重启应用后生效',
      restartRequired: true,
      state: 'done',
    });
    const w = mount(EnvCheckPanel, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    await w.find('[data-testid="env-install"]').trigger('click');
    await flushPromises();
    await vi.advanceTimersByTimeAsync(1600);
    await flushPromises();
    expect(
      w.find('[data-testid="env-restart-required"]').exists(),
    ).toBe(true);
    vi.useRealTimers();
  });

  it('Python 环境可一键安装，默认国内镜像，可切换官方源', async () => {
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
    const isoTests = [
      ...items.slice(0, 2),
      {
        canInstall: true,
        detail: 'Python 运行环境没有安装',
        guide: 'g-python',
        installed: false,
        key: 'python',
        name: 'Python',
        required: true,
        url: 'https://p',
        version: '',
      },
    ];
    api.checkEnv.mockResolvedValue({ items: isoTests, missingRequired: ['python'] });
    const w = mount(EnvCheckPanel, { global: { plugins: [ElementPlus] } });
    await flushPromises();
    const py = w.find('[data-testid="env-python"]');
    expect(py.find('[data-testid="env-source"]').exists()).toBe(true);
    expect(py.find('[data-testid="env-install"]').exists()).toBe(true);
    // 默认国内镜像
    await py.find('[data-testid="env-install"]').trigger('click');
    await flushPromises();
    expect(api.installEnv).toHaveBeenCalledWith('python', 'mirror');
    // 等这次安装结束（按钮才能再次点击），然后切换到官方源
    await vi.advanceTimersByTimeAsync(1600);
    await flushPromises();
    api.installEnv.mockClear();
    await w
      .find('[data-testid="env-python"] .el-radio-button:nth-child(2) input')
      .setValue(true);
    await flushPromises();
    await w.find('[data-testid="env-python"] [data-testid="env-install"]').trigger('click');
    await flushPromises();
    expect(api.installEnv).toHaveBeenCalledWith('python', 'official');
    vi.useRealTimers();
  });
});
