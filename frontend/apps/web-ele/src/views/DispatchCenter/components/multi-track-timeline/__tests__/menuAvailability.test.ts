import { describe, expect, it } from 'vitest';

import { getEventMenuAvailability } from '../menuAvailability';

const NOW = 1_000_000;
const future = NOW + 1000;
const past = NOW - 1000;

describe('getEventMenuAvailability', () => {
  it('R13：只有 PAUSED 显示「启用」，CANCELLED / FINISHED / FAILED / NOT_STARTED / STARTED 不显示', () => {
    for (const status of ['CANCELLED', 'FINISHED', 'FAILED', 'NOT_STARTED', 'STARTED']) {
      expect(getEventMenuAvailability({ status, endTime: future, now: NOW }).enable).toBe('hidden');
    }
    expect(getEventMenuAvailability({ status: 'PAUSED', endTime: future, now: NOW }).enable).toBe('enabled');
  });

  it('R15：已过期的 PAUSED 事件「启用」置灰并给出 expired 原因', () => {
    expect(getEventMenuAvailability({ status: 'PAUSED', endTime: past, now: NOW })).toEqual({
      pause: 'hidden',
      enable: 'disabled',
      enableDisabledReason: 'expired',
    });
  });

  it('R15：续期（endTime 改到未来）后可启用', () => {
    expect(getEventMenuAvailability({ status: 'PAUSED', endTime: future, now: NOW }).enable).toBe('enabled');
  });

  it('暂停仅对运行中且未过期事件可用', () => {
    expect(getEventMenuAvailability({ status: 'STARTED', endTime: future, now: NOW }).pause).toBe('enabled');
    expect(getEventMenuAvailability({ status: 'STARTED', endTime: past, now: NOW }).pause).toBe('hidden');
    for (const status of ['PAUSED', 'NOT_STARTED', 'FINISHED', 'CANCELLED', 'FAILED']) {
      expect(getEventMenuAvailability({ status, endTime: future, now: NOW }).pause).toBe('hidden');
    }
  });

  it('endTime 缺失按未过期处理；endTime 恰等于 now 不算过期', () => {
    expect(getEventMenuAvailability({ status: 'PAUSED', now: NOW }).enable).toBe('enabled');
    expect(getEventMenuAvailability({ status: 'PAUSED', endTime: NOW, now: NOW }).enable).toBe('enabled');
  });
});
