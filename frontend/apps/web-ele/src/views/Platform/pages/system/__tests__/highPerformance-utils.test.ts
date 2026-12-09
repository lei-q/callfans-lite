import type { LiteSwitchStatus } from '#/api/core/lite-switch';

import { describe, expect, it, vi } from 'vitest';

import {
  cacheFormFromSaved,
  cachePayload,
  canApply,
  canRollback,
  dbFormFromSaved,
  dbPayload,
  isDirty,
  jobFormFromSaved,
  needsJobConfirm,
  runModeSummary,
  SECRET_MASK,
  secretState,
  validateCache,
  validateDb,
  validateJob,
  validateStorage,
  validHost,
  validHttpUrl,
  waitForBackend,
} from '../highPerformance-utils';

function status(over: Partial<LiteSwitchStatus> = {}): LiteSwitchStatus {
  return {
    capabilities: {
      cache: { switchable: true },
      db: { reason: '待实施', switchable: false },
      job: { switchable: true },
      storage: { reason: '待实施', switchable: false },
    },
    configState: 'OK',
    desktopShell: true,
    effective: {
      cache: 'local',
      db: 'sqlite',
      highPerformance: false,
      job: 'local',
      storage: 'local',
    },
    embeddedRedisRunning: true,
    localDynamicJobs: 0,
    pendingRestart: false,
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
        dbNames: {
          gateway: 'gy_gateway',
          rx: 'callfans_rx',
          standard: 'callfans-standard',
        },
        mode: 'sqlite',
        port: 3306,
      },
      hasPrevious: false,
      job: {
        configured: { accessToken: false, adminPassword: false },
        executorPort: 9997,
        groupId: null,
        mode: 'local',
      },
      storage: { configured: { secretKey: false }, mode: 'local' },
    },
    ...over,
  };
}

describe('表单校验', () => {
  it('host / url 格式', () => {
    expect(validHost('redis.example.com')).toBe(true);
    expect(validHost('10.0.0.5')).toBe(true);
    expect(validHost('[::1]')).toBe(true);
    for (const bad of ['', 'redis://h', 'h:6379', 'u@h', 'h/path', 'a b'])
      expect(validHost(bad)).toBe(false);
    expect(validHttpUrl('http://a.test:8080/xxl-job-admin')).toBe(true);
    expect(validHttpUrl('https://a.test')).toBe(true);
    for (const bad of [
      'ftp://a.test',
      'a.test:8080',
      'javascript:alert(1)',
      'http://u:p@a.test',
      'file:///etc/passwd',
    ])
      expect(validHttpUrl(bad)).toBe(false);
  });

  it('缓存：外部模式必须填 host 和端口，标准模式不校验必填', () => {
    const f = cacheFormFromSaved(status().saved.cache);
    expect(validateCache(f)).toEqual({});
    f.mode = 'redis';
    expect(validateCache(f).host).toContain('hostRequired');
    f.host = 'r.test';
    f.port = 70_000;
    expect(validateCache(f).port).toContain('portRange');
    f.port = 6379;
    f.database = 300;
    expect(validateCache(f).database).toContain('dbIndex');
    f.database = 2;
    f.password = 'a\nb';
    expect(validateCache(f).password).toContain('illegalChar');
    f.password = SECRET_MASK;
    expect(validateCache(f)).toEqual({});
  });

  it('定时：XXL 模式必须填地址，地址只接受 http/https 且最多 5 个', () => {
    const f = jobFormFromSaved(status().saved.job);
    f.mode = 'xxl';
    expect(validateJob(f).adminAddresses).toContain('addressRequired');
    f.adminAddresses = 'ftp://x';
    expect(validateJob(f).adminAddresses).toContain('urlFormat');
    f.adminAddresses = 'http://a.test/job,http://b.test/job';
    expect(validateJob(f)).toEqual({});
    f.adminAddresses = Array.from(
      { length: 6 },
      (_, i) => `http://h${i}.test/x`,
    ).join(',');
    expect(validateJob(f).adminAddresses).toContain('urlFormat');
    f.adminAddresses = 'http://a.test/job';
    f.appname = 'bad name';
    f.executorPort = 0;
    f.groupId = 0;
    const e = validateJob(f);
    expect(e.appname).toContain('appname');
    expect(e.executorPort).toContain('portRange');
    expect(e.groupId).toContain('groupId');
  });

  it('存储 / 数据库', () => {
    expect(
      validateStorage({
        accessKey: '',
        bucketPrefix: '',
        endpoint: '',
        secretKey: '',
      }),
    ).toEqual({});
    expect(
      validateStorage({
        accessKey: '',
        bucketPrefix: 'Bad_Name',
        endpoint: 'ftp://m',
        secretKey: '',
      }),
    ).toEqual({
      bucketPrefix: 'highPerformance.errors.bucket',
      endpoint: 'highPerformance.errors.urlFormat',
    });
    const d = dbFormFromSaved(status().saved.db);
    expect(validateDb(d)).toEqual({});
    d.host = 'jdbc:mysql://h';
    d.dbRx = 'a;b';
    expect(Object.keys(validateDb(d)).sort()).toEqual(['dbRx', 'host']);
  });
});

describe('脱敏占位处理', () => {
  it('已设置的凭据用 ****** 占位，未设置为空串，且永不使用后端返回的明文', () => {
    const f = cacheFormFromSaved({
      ...status().saved.cache,
      configured: { password: true },
      password: SECRET_MASK,
    });
    expect(f.password).toBe(SECRET_MASK);
    expect(cacheFormFromSaved(status().saved.cache).password).toBe('');
    const d = dbFormFromSaved({
      ...status().saved.db,
      configured: { password: true },
    });
    expect(d.password).toBe(SECRET_MASK);
  });

  it('凭据三种状态', () => {
    expect(secretState(SECRET_MASK, true)).toBe('kept');
    expect(secretState('', true)).toBe('cleared');
    expect(secretState('', false)).toBe('unset');
    expect(secretState('new-pass', true)).toBe('new');
  });

  it('请求体：未改动的凭据原样发送占位符，清除发空串，不 trim 凭据', () => {
    const f = cacheFormFromSaved({
      ...status().saved.cache,
      configured: { password: true },
    });
    f.host = '  r.test ';
    expect(cachePayload(f)).toMatchObject({
      host: 'r.test',
      password: SECRET_MASK,
    });
    f.password = '';
    expect(cachePayload(f).password).toBe('');
    f.password = ' p ';
    expect(cachePayload(f).password).toBe(' p ');
    expect(dbPayload(dbFormFromSaved(status().saved.db)).dbNames).toEqual({
      gateway: 'gy_gateway',
      rx: 'callfans_rx',
      standard: 'callfans-standard',
    });
  });

  it('脏检查', () => {
    const a = cacheFormFromSaved(status().saved.cache);
    const b = { ...a };
    expect(isDirty(a, b)).toBe(false);
    b.host = 'x';
    expect(isDirty(a, b)).toBe(true);
  });
});

describe('状态映射', () => {
  it('运行模式汇总', () => {
    expect(runModeSummary(status().effective).mode).toBe('standard');
    expect(
      runModeSummary({ ...status().effective, cache: 'redis' }),
    ).toMatchObject({ cacheExternal: true, jobExternal: false, mode: 'high' });
    expect(runModeSummary({ ...status().effective, job: 'xxl' })).toMatchObject(
      { jobExternal: true, mode: 'high' },
    );
  });

  it('待重启才能应用；有未保存修改时不能应用；重启中不能操作', () => {
    expect(canApply(status(), false)).toBe(false);
    const pending = status({ pendingRestart: true });
    expect(canApply(pending, false)).toBe(true);
    expect(canApply(pending, true)).toBe(false);
    expect(canApply(pending, false, true)).toBe(false);
    expect(canApply(undefined, false)).toBe(false);
  });

  it('还原为标准：生效或保存的任一项不是标准时可用', () => {
    expect(canRollback(status())).toBe(false);
    expect(
      canRollback(
        status({ effective: { ...status().effective, cache: 'redis' } }),
      ),
    ).toBe(true);
    const s = status();
    s.saved.job.mode = 'xxl';
    expect(canRollback(s)).toBe(true);
    expect(canRollback(s, true)).toBe(false);
  });

  it('切到 XXL 且本机有动态任务才需要确认', () => {
    expect(
      needsJobConfirm(status({ localDynamicJobs: 3 }), { mode: 'xxl' }),
    ).toBe(true);
    expect(
      needsJobConfirm(status({ localDynamicJobs: 0 }), { mode: 'xxl' }),
    ).toBe(false);
    expect(
      needsJobConfirm(status({ localDynamicJobs: 3 }), { mode: 'local' }),
    ).toBe(false);
    expect(
      needsJobConfirm(
        status({
          effective: { ...status().effective, job: 'xxl' },
          localDynamicJobs: 3,
        }),
        { mode: 'xxl' },
      ),
    ).toBe(false);
  });
});

describe('重启轮询', () => {
  function clock() {
    let t = 0;
    return {
      now: () => t,
      sleep: async (ms: number) => {
        t += ms;
      },
    };
  }

  it('先观察到停止、再恢复才算就绪', async () => {
    const c = clock();
    const answers = [true, true, false, false, true];
    const probe = vi.fn(async () => answers.shift() ?? true);
    const ticks: boolean[] = [];
    const r = await waitForBackend({
      ...c,
      intervalMs: 1000,
      onTick: (i) => ticks.push(i.sawDown),
      probe,
      timeoutMs: 60_000,
    });
    expect(r).toBe('ready');
    expect(probe).toHaveBeenCalledTimes(5);
    expect(ticks.slice(0, 2)).toEqual([false, false]);
  });

  it('一直没观察到停止（重启极快）：等满宽限时间后就绪', async () => {
    const c = clock();
    const r = await waitForBackend({
      ...c,
      downGraceMs: 5000,
      intervalMs: 1000,
      probe: async () => true,
      timeoutMs: 60_000,
    });
    expect(r).toBe('ready');
    expect(c.now()).toBeGreaterThanOrEqual(5000);
  });

  it('一直不可用：超时', async () => {
    const c = clock();
    const r = await waitForBackend({
      ...c,
      intervalMs: 2000,
      probe: async () => false,
      timeoutMs: 10_000,
    });
    expect(r).toBe('timeout');
  });

  it('probe 抛异常按不可用处理', async () => {
    const c = clock();
    let n = 0;
    const r = await waitForBackend({
      ...c,
      probe: async () => {
        n++;
        if (n < 3) throw new Error('net');
        return true;
      },
      timeoutMs: 60_000,
    });
    expect(r).toBe('ready');
  });

  it('使用假定时器（真实 setTimeout）也能推进', async () => {
    vi.useFakeTimers();
    try {
      let up = false;
      setTimeout(() => {
        up = true;
      }, 3500);
      const p = waitForBackend({
        intervalMs: 1000,
        probe: async () => up,
        timeoutMs: 30_000,
      });
      await vi.advanceTimersByTimeAsync(10_000);
      await expect(p).resolves.toBe('ready');
    } finally {
      vi.useRealTimers();
    }
  });
});
