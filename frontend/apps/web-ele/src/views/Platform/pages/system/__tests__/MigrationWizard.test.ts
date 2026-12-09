import { flushPromises, mount } from '@vue/test-utils';

import ElementPlus from 'element-plus';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import MigrationWizard from '../MigrationWizard.vue';

const api = vi.hoisted(() => ({
  getMigrationStateApi: vi.fn(),
  startMigrationApi: vi.fn(),
}));
vi.mock('#/api/core/lite-switch', () => api);
vi.mock('@vben/locales', () => ({ $t: (k: string) => k }));

const base = {
  effectiveDb: 'sqlite',
  effectiveStorage: 'local',
  gateOn: false,
  hasBackup: false,
  job: null,
};
const job = (over: Record<string, unknown>) => ({
  id: 'x',
  kind: 'trial',
  log: [],
  message: '',
  millis: 1200,
  restartRequired: false,
  startedAt: 0,
  status: 'ok',
  steps: [{ detail: '', millis: 20, name: '建表', status: 'ok' }],
  summary: { rowsMigrated: 44_565 },
  ...over,
});

function mountIt(props = { dbHost: '127.0.0.1' }) {
  return mount(MigrationWizard, { global: { plugins: [ElementPlus] }, props });
}

describe('migrationWizard', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.getMigrationStateApi.mockResolvedValue(base);
    api.startMigrationApi.mockResolvedValue(job({ status: 'running' }));
  });

  it('standard mode lists 4 steps; final switch stays disabled until a trial passed', async () => {
    const w = mountIt();
    await flushPromises();
    expect(w.findAll('.mw-step')).toHaveLength(4);
    const btns = w.findAll('.mw-step button');
    expect(btns[3]!.attributes('disabled')).toBeDefined();
    expect(btns[0]!.attributes('disabled')).toBeUndefined();
    await btns[0]!.trigger('click');
    expect(api.startMigrationApi).toHaveBeenCalledWith('precheck');
  });

  it('enables the final switch after a successful trial and shows its steps and summary', async () => {
    api.getMigrationStateApi.mockResolvedValue({ ...base, job: job({}) });
    const w = mountIt();
    await flushPromises();
    expect(
      w.findAll('.mw-step button')[3]!.attributes('disabled'),
    ).toBeUndefined();
    expect(w.text()).toContain('建表');
    expect(w.text()).toContain('44565');
  });

  it('everything is disabled without saved MySQL connection info', async () => {
    const w = mountIt({ dbHost: '' });
    await flushPromises();
    w.findAll('.mw-step button').forEach((b) =>
      expect(b.attributes('disabled')).toBeDefined(),
    );
    expect(w.text()).toContain('highPerformance.migration.needSave');
  });

  it('high-performance mode only offers rollback, which needs a backup', async () => {
    api.getMigrationStateApi.mockResolvedValue({
      ...base,
      effectiveDb: 'mysql',
      hasBackup: true,
    });
    const w = mountIt();
    await flushPromises();
    expect(w.findAll('.mw-step')).toHaveLength(0);
    const b = w.find('.mw-rollback button');
    expect(b.exists()).toBe(true);
    expect(b.attributes('disabled')).toBeUndefined();
  });

  it('offers a restart button after a successful cutover', async () => {
    api.getMigrationStateApi.mockResolvedValue({
      ...base,
      gateOn: true,
      job: job({ kind: 'cutover', restartRequired: true }),
    });
    const w = mountIt();
    await flushPromises();
    const btn = w.find('.mw-restart button');
    expect(btn.exists()).toBe(true);
    await btn.trigger('click');
    expect(w.emitted('restart')).toHaveLength(1);
  });
});
