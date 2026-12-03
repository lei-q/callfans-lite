import { describe, expect, it } from 'vitest';

import { isPastDay, validateProjectTimes } from '../timeValidation';

const NOW = new Date('2026-06-01T12:00:00').getTime();
const H = 3600_000;
const f = (ms: number) => ms;

describe('validateProjectTimes', () => {
  it('空 / 非法时间 → 不完整', () => {
    expect(validateProjectTimes('', f(NOW + H), NOW, 'create')).toEqual({
      ok: false,
      errorKey: 'errorIncompleteTime',
    });
    expect(validateProjectTimes(f(NOW), 'abc', NOW, 'edit')).toMatchObject({
      ok: false,
      errorKey: 'errorIncompleteTime',
    });
  });

  it('开始 >= 结束 → errorStartAfterEnd', () => {
    expect(validateProjectTimes(f(NOW + 2 * H), f(NOW + H), NOW, 'create')).toMatchObject({
      errorKey: 'errorStartAfterEnd',
    });
    expect(validateProjectTimes(f(NOW + H), f(NOW + H), NOW, 'edit')).toMatchObject({
      errorKey: 'errorStartAfterEnd',
    });
  });

  it('新建：结束时间早于当前时间 → errorEndBeforeNow（且不会出现 start>end 的静默修正）', () => {
    // 开始在过去、结束也在过去：旧逻辑会把 start 改成 now 导致 start>end 并提交
    expect(validateProjectTimes(f(NOW - 2 * H), f(NOW - H), NOW, 'create')).toEqual({
      ok: false,
      errorKey: 'errorEndBeforeNow',
    });
    expect(validateProjectTimes(f(NOW - H), f(NOW), NOW, 'create')).toMatchObject({
      errorKey: 'errorEndBeforeNow',
    });
  });

  it('编辑：同样校验结束时间必须晚于当前时间', () => {
    expect(validateProjectTimes(f(NOW + H), f(NOW + 2 * H), NOW, 'edit')).toMatchObject({ ok: true });
    expect(validateProjectTimes(f(NOW - 2 * H), f(NOW - H), NOW, 'edit')).toMatchObject({
      errorKey: 'errorEndBeforeNow',
    });
  });

  it('开始在过去、结束在未来 → 自动改为当前时间（新建 / 编辑）', () => {
    for (const mode of ['create', 'edit'] as const) {
      const r = validateProjectTimes(f(NOW - H), f(NOW + H), NOW, mode);
      expect(r).toEqual({ ok: true, startMs: NOW, corrected: true });
    }
  });

  it('开始在未来 → 保持原值', () => {
    expect(validateProjectTimes(f(NOW + H), f(NOW + 2 * H), NOW, 'create')).toEqual({
      ok: true,
      startMs: NOW + H,
      corrected: false,
    });
  });

  it('编辑已在执行的项目：开始时间不可改（不被修正），结束时间仍须晚于当前', () => {
    expect(validateProjectTimes(f(NOW - 5 * H), f(NOW + H), NOW, 'editRunning')).toEqual({
      ok: true,
      startMs: NOW - 5 * H,
      corrected: false,
    });
    expect(validateProjectTimes(f(NOW - 5 * H), f(NOW - H), NOW, 'editRunning')).toMatchObject({
      errorKey: 'errorEndBeforeNow',
    });
  });

  it('接受 YYYY-MM-DD HH:mm:ss 字符串', () => {
    const r = validateProjectTimes('2026-06-01 13:00:00', '2026-06-01 14:00:00', NOW, 'create');
    expect(r).toMatchObject({ ok: true, corrected: false });
  });
});

describe('isPastDay（结束时间选择器同样禁用过去日期）', () => {
  it('昨天禁用，今天及以后可选', () => {
    expect(isPastDay(new Date('2026-05-31T23:59:59'), NOW)).toBe(true);
    expect(isPastDay(new Date('2026-06-01T00:00:00'), NOW)).toBe(false);
    expect(isPastDay(new Date('2026-06-02T00:00:00'), NOW)).toBe(false);
  });
});
