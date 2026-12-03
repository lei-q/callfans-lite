import { describe, expect, it } from 'vitest';

import { resolveRpaTaskId } from '../../components/device-cluster/pauseTask';
import {
  collectAllFiltered,
  collectTags,
  filterByTags,
  resolveStatusLabel,
  sortIdleFirst,
} from '../deviceFilters';

describe('sortIdleFirst', () => {
  it('空闲→队列中→活动中→异常→禁用，未知垫底，同级稳定', () => {
    const list = [
      { id: 1, accountStatus: 'DISABLED' },
      { id: 2, accountStatus: 'ACTIVE' },
      { id: 3, accountStatus: 'IDLE' },
      { id: 4, accountStatus: 'EXCEPTION' },
      { id: 5, accountStatus: 'QUEUE' },
      { id: 6, accountStatus: 'IDLE' },
      { id: 7, accountStatus: '' },
    ];
    expect(sortIdleFirst(list).map((x) => x.id)).toEqual([3, 6, 5, 2, 4, 1, 7]);
    expect(list[0]!.id).toBe(1); // 不修改入参
  });
});

describe('标签筛选', () => {
  const list = [
    { id: 1, deviceTagList: ['a', 'b'] },
    { id: 2, deviceTagList: ['c'] },
    { id: 3 },
  ];
  it('collectTags 去重', () => {
    expect(collectTags([...list, { deviceTagList: ['a'] }])).toEqual(['a', 'b', 'c']);
  });
  it('filterByTags：并集；空数组不过滤', () => {
    expect(filterByTags(list, ['b', 'c']).map((x) => x.id)).toEqual([1, 2]);
    expect(filterByTags(list, [])).toHaveLength(3);
  });
});

describe('collectAllFiltered（跨页全选）', () => {
  const makePager = (total: number) => {
    const calls: Array<[number, number]> = [];
    const fetchPage = async (page: number, size: number) => {
      calls.push([page, size]);
      const start = (page - 1) * size;
      const items = Array.from(
        { length: Math.max(0, Math.min(size, total - start)) },
        (_, i) => start + i,
      );
      return { items, total };
    };
    return { calls, fetchPage };
  };
  it('分批取完全部', async () => {
    const { calls, fetchPage } = makePager(250);
    const r = await collectAllFiltered(fetchPage, { pageSize: 100 });
    expect(r.items).toHaveLength(250);
    expect(r.truncated).toBe(false);
    expect(calls).toHaveLength(3);
  });
  it('超过上限截断并标记 truncated，且不继续请求', async () => {
    const { calls, fetchPage } = makePager(5000);
    const r = await collectAllFiltered(fetchPage, { max: 2000, pageSize: 100 });
    expect(r.items).toHaveLength(2000);
    expect(r.total).toBe(5000);
    expect(r.truncated).toBe(true);
    expect(calls).toHaveLength(20);
  });
  it('恰好等于上限不算截断', async () => {
    const { fetchPage } = makePager(2000);
    const r = await collectAllFiltered(fetchPage, { max: 2000, pageSize: 500 });
    expect(r.items).toHaveLength(2000);
    expect(r.truncated).toBe(false);
  });
  it('空结果', async () => {
    const { fetchPage } = makePager(0);
    const r = await collectAllFiltered(fetchPage);
    expect(r).toEqual({ items: [], total: 0, truncated: false });
  });
});

describe('resolveRpaTaskId', () => {
  const jobs = [
    { deviceId: 1, eventId: 10, rpaJobId: 'old', triggerTime: '2026-01-01 10:00:00', finishTime: null },
    { deviceId: 1, eventId: 10, rpaJobId: 'new', triggerTime: '2026-01-01 11:00:00', finishTime: null },
    { deviceId: 1, eventId: 11, rpaJobId: 'other-ev', triggerTime: '2026-01-01 12:00:00', finishTime: null },
    { deviceId: 1, eventId: 10, rpaJobId: 'done', triggerTime: '2026-01-01 13:00:00', finishTime: '2026-01-01 13:05:00' },
    { deviceId: 2, eventId: 10, rpaJobId: 'dev2', triggerTime: '2026-01-01 14:00:00', finishTime: null },
  ];
  it('事件项自带 id 优先', () => {
    expect(resolveRpaTaskId({ rapTaskId: 'X' }, '1', jobs)).toBe('X');
  });
  it('同设备同事件未结束的最新任务', () => {
    expect(resolveRpaTaskId({ eventId: '10' }, '1', jobs)).toBe('new');
  });
  it('没有 eventId 取该设备最新未结束任务', () => {
    expect(resolveRpaTaskId({}, '1', jobs)).toBe('other-ev');
  });
  it('找不到返回 undefined', () => {
    expect(resolveRpaTaskId({ eventId: 10 }, '99', jobs)).toBeUndefined();
  });
});

describe('resolveStatusLabel（活动中 + activeReason）', () => {
  const t = { standby: '待命（在直播间）', tip: '已入场，等待任务' };
  it('ACTIVE + STANDBY_IN_ROOM → 待命（在直播间）+ tooltip', () => {
    expect(
      resolveStatusLabel(
        { accountStatus: 'ACTIVE', accountStatusName: '活动中', activeReason: 'STANDBY_IN_ROOM' },
        t,
      ),
    ).toEqual({ text: '待命（在直播间）', tip: '已入场，等待任务' });
  });
  it('ACTIVE + EXECUTING / NONE / 缺省 → 原样', () => {
    for (const activeReason of ['EXECUTING', 'NONE', undefined]) {
      expect(
        resolveStatusLabel(
          { accountStatus: 'ACTIVE', accountStatusName: '活动中', activeReason },
          t,
        ),
      ).toEqual({ text: '活动中' });
    }
  });
  it('非活动状态即便带 STANDBY_IN_ROOM 也不改写', () => {
    expect(
      resolveStatusLabel(
        { accountStatus: 'IDLE', accountStatusName: '空闲', activeReason: 'STANDBY_IN_ROOM' },
        t,
      ),
    ).toEqual({ text: '空闲' });
  });
  it('状态码大小写不敏感；筛选/排序仍按 accountStatus（不受影响）', () => {
    expect(
      resolveStatusLabel({ accountStatus: 'active', accountStatusName: 'x', activeReason: 'STANDBY_IN_ROOM' }, t).text,
    ).toBe('待命（在直播间）');
    const list = [
      { accountStatus: 'ACTIVE', activeReason: 'STANDBY_IN_ROOM' },
      { accountStatus: 'IDLE' },
    ];
    expect(sortIdleFirst(list).map((d) => d.accountStatus)).toEqual(['IDLE', 'ACTIVE']);
  });
});
