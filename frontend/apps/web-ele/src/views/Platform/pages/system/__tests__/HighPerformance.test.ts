import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import HighPerformance from '../HighPerformance.vue';

const api = vi.hoisted(() => ({
  applyLiteSwitchApi: vi.fn(),
  getCallfansDesktop: vi.fn(),
  getLiteSwitchStatusApi: vi.fn(),
  rollbackLiteSwitchApi: vi.fn(),
  saveLiteSwitchConfigApi: vi.fn(),
  testLiteSwitchApi: vi.fn(),
}));
vi.mock('#/api/core/lite-switch', () => api);
vi.mock('#/api/core/recording-settings', () => ({
  getRecordingSettings: vi.fn().mockResolvedValue({
    bitrate: 2_000_000,
    enabled: true,
    maxParts: 40,
    retentionDays: 7,
    segmentSeconds: 180,
  }),
  saveRecordingSettings: vi.fn(),
}));
vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

const status = {
  capabilities: {},
  configState: 'OK',
  desktopShell: true,
  embeddedRedisRunning: true,
  localDynamicJobs: 0,
  pendingRestart: false,
  effective: {
    cache: 'local',
    db: 'sqlite',
    highPerformance: false,
    job: 'local',
    storage: 'local',
  },
  saved: {
    cache: {
      configured: { password: false },
      database: 2,
      mode: 'local',
      port: 6379,
      ssl: false,
    },
    db: {
      configured: { password: false },
      dbNames: { gateway: 'g', rx: 'r', standard: 's' },
      mode: 'sqlite',
      port: 3306,
    },
    hasPrevious: false,
    job: {
      configured: { accessToken: false, adminPassword: false },
      executorPort: null,
      groupId: null,
      mode: 'local',
    },
    storage: { configured: { secretKey: false }, mode: 'local' },
  },
};

describe('highPerformance 外部模式的地址输入', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.getLiteSwitchStatusApi.mockResolvedValue(status);
    api.getCallfansDesktop.mockReturnValue(undefined);
  });

  it('选「外部 Redis」才出现主机地址；选「XXL-JOB」才出现调度中心地址', async () => {
    const w = mount(HighPerformance, {
      global: {
        plugins: [ElementPlus],
        stubs: {
          AiModelCard: true,
          EnvCheckCard: true,
          AppUpdateCard: true,
          CloudPlatformCard: true,
          MigrationWizard: true,
          RecordingCard: true,
        },
      },
    });
    await flushPromises();
    expect(w.find('input[placeholder="redis.example.com"]').exists()).toBe(
      false,
    );
    expect(w.find('input[placeholder^="http://xxl-job"]').exists()).toBe(false);

    const radios = w.findAll('.el-radio-button__original-radio');
    // 顺序：缓存 local/redis，定时 local/xxl，...
    await radios[1]!.setValue(true);
    await flushPromises();
    expect(w.find('input[placeholder="redis.example.com"]').exists()).toBe(
      true,
    );
    await radios[3]!.setValue(true);
    await flushPromises();
    expect(w.find('input[placeholder^="http://xxl-job"]').exists()).toBe(true);
  });
});
