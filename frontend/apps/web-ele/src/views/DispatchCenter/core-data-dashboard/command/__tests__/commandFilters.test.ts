import { describe, expect, it } from 'vitest';

import {
  applyCommandFilter,
  classifyCommandStatus,
  getFailReason,
  isAbnormalCommand,
  nextDisplayLimit,
} from '../commandFilters';

describe('classifyCommandStatus / isAbnormalCommand', () => {
  it.each([
    ['SUCCESS', 'success', false],
    ['FAIL', 'fail', true],
    ['CANCEL', 'cancel', true],
    ['IN_EXECUTION', 'running', false],
    ['BE_EXECUTED', 'pending', false],
    ['IN_QUEUE', 'pending', false],
    [undefined, 'pending', false],
  ])('%s → %s / 异常=%s', (st, cls, abn) => {
    expect(classifyCommandStatus(st as any)).toBe(cls);
    expect(isAbnormalCommand(st as any)).toBe(abn);
  });
});

describe('applyCommandFilter', () => {
  const list = [
    { id: 1, taskStatus: 'SUCCESS', eventId: 10, deviceId: 100 },
    { id: 2, taskStatus: 'FAIL', eventId: 10, deviceId: 101 },
    { id: 3, taskStatus: 'CANCEL', eventId: 11, deviceId: 100 },
    { id: 4, taskStatus: 'FAIL', eventId: 11, deviceId: 102 },
  ];
  it('无条件 → 原引用', () => {
    expect(applyCommandFilter(list, {})).toBe(list);
  });
  it('仅看异常', () => {
    expect(applyCommandFilter(list, { onlyAbnormal: true }).map((x) => x.id)).toEqual([2, 3, 4]);
  });
  it('按事件 / 设备（字符串与数字等价）', () => {
    expect(applyCommandFilter(list, { eventId: '10' }).map((x) => x.id)).toEqual([1, 2]);
    expect(applyCommandFilter(list, { deviceId: 100 }).map((x) => x.id)).toEqual([1, 3]);
  });
  it('组合：事件 11 + 仅异常', () => {
    expect(
      applyCommandFilter(list, { eventId: 11, onlyAbnormal: true }).map((x) => x.id),
    ).toEqual([3, 4]);
  });
});

describe('getFailReason', () => {
  it('兼容多个字段名，缺省为空串', () => {
    expect(getFailReason({ failReason: 'a' })).toBe('a');
    expect(getFailReason({ errorMsg: 'b' })).toBe('b');
    expect(getFailReason({})).toBe('');
  });
});

describe('nextDisplayLimit（L5：推送不再重置为 20）', () => {
  it('仅推送新数据：保持已加载条数', () => {
    expect(nextDisplayLimit(60, 20, 200, false)).toBe(60);
  });
  it('过滤条件变化：回到首批', () => {
    expect(nextDisplayLimit(60, 20, 200, true)).toBe(20);
  });
  it('列表变短：收敛；清空：回到首批', () => {
    expect(nextDisplayLimit(60, 20, 35, false)).toBe(35);
    expect(nextDisplayLimit(60, 20, 0, false)).toBe(20);
    expect(nextDisplayLimit(60, 20, 5, false)).toBe(20);
  });
});
