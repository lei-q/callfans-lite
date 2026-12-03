import type { TimelineEvent } from '../types';

import { describe, expect, it } from 'vitest';

import {
  findConflictFreeTrackId,
  genEventId,
  hasTimeOverlap,
  normalizeEventTimes,
  pickMiddleTrackId,
  toApiPayload,
  validateMainEventTime,
  validateSubEventTime,
} from '../eventManagerHelpers';

const ev = (
  id: string,
  trackId: number,
  startTime: number,
  endTime: number,
  extra: any = {},
) =>
  ({
    eventId: id,
    trackId,
    startTime,
    endTime,
    eventName: id,
    ...extra,
  }) as TimelineEvent;

describe('eventManagerHelpers', () => {
  it('genEventId 格式', () => {
    expect(genEventId('ev')).toMatch(/^ev-\d+-[a-z0-9]{1,4}$/);
    expect(genEventId('sub').startsWith('sub-')).toBe(true);
  });
  it('pickMiddleTrackId', () => {
    expect(pickMiddleTrackId([])).toBe(0);
    expect(pickMiddleTrackId([{ id: 7 }])).toBe(7);
    expect(pickMiddleTrackId([{ id: 1 }, { id: 2 }])).toBe(1);
    expect(pickMiddleTrackId([{ id: 1 }, { id: 2 }, { id: 3 }])).toBe(2);
    expect(
      pickMiddleTrackId([{ id: 1 }, { id: 2 }, { id: 3 }, { id: 4 }]),
    ).toBe(2);
  });
  it('hasTimeOverlap：开/闭区间', () => {
    const peers = [{ startTime: 10, endTime: 20 }];
    expect(hasTimeOverlap(peers, 20, 30, true)).toBe(true);
    expect(hasTimeOverlap(peers, 20, 30, false)).toBe(false);
    expect(hasTimeOverlap(peers, 5, 12, false)).toBe(true);
  });
  it('findConflictFreeTrackId：跳过当前轨道/子事件/被排除事件，按顺序取第一个', () => {
    const events = [
      ev('a', 0, 10, 20),
      ev('b', 1, 10, 20),
      ev('s', 2, 10, 20, { parentId: 'a' }), // 子事件不参与
      ev('c', 3, 10, 20),
    ];
    expect(findConflictFreeTrackId(events, [0, 1, 2, 3], 0, 12, 18)).toBe(2);
    expect(findConflictFreeTrackId(events, [0, 1, 3], 0, 12, 18)).toBeNull();
    // 排除被剪切事件 b 后轨道 1 可用
    expect(findConflictFreeTrackId(events, [0, 1, 3], 0, 12, 18, 'b')).toBe(1);
  });
  it('validateSubEventTime', () => {
    const parent = { startTime: 10 * 60_000, endTime: 40 * 60_000 };
    const sib = [{ startTime: 15 * 60_000, endTime: 25 * 60_000 }];
    expect(validateSubEventTime(5 * 60_000, 20 * 60_000, parent, [])).toBe(
      'multiTrackTimeline.subEventMustBeWithinParent',
    );
    expect(validateSubEventTime(20 * 60_000, 30 * 60_000, parent, sib)).toBe(
      'multiTrackTimeline.subEventTimeOverlap',
    );
    expect(
      validateSubEventTime(25 * 60_000, 30 * 60_000, parent, sib),
    ).toBeNull();
    // 分钟精度：秒级越界仍视为范围内
    expect(
      validateSubEventTime(10 * 60_000 + 1, 40 * 60_000 + 30_000, parent, []),
    ).toBeNull();
  });
  it('validateMainEventTime', () => {
    expect(
      validateMainEventTime(0, 10, 'NOT_STARTED', true, 99_999),
    ).toBeNull();
    expect(
      validateMainEventTime(1000, 5000, 'NOT_STARTED', false, 10_000),
    ).toBe('multiTrackTimeline.cannotCreateEditInPast');
    expect(
      validateMainEventTime(7001, 9000, 'NOT_STARTED', false, 10_000),
    ).toBeNull(); // 容忍 3 秒
    expect(validateMainEventTime(0, 9000, 'STARTED', false, 10_000)).toBe(
      'multiTrackTimeline.endTimeMustBeInFuture',
    );
    expect(
      validateMainEventTime(0, 11_000, 'STARTED', false, 10_000),
    ).toBeNull();
  });
  it('normalizeEventTimes：track→trackId，时间字符串→时间戳', () => {
    const r = normalizeEventTimes({
      eventId: 'x',
      track: '2',
      startTime: '2030-01-01 10:00:00',
      endTime: 'bad',
    });
    expect(r.trackId).toBe(2);
    expect('track' in r).toBe(false);
    expect(r.startTime).toBe(new Date('2030-01-01 10:00:00').getTime());
    expect(r.endTime).toBe('bad');
    expect(normalizeEventTimes({ trackId: '3' }).trackId).toBe(3);
  });
  it('toApiPayload：trackId→track，时间格式化，带 projectId', () => {
    const t = new Date(2030, 0, 2, 3, 4, 5).getTime();
    const p = toApiPayload(ev('a', 4, t, t + 60_000), 'p9');
    expect(p.track).toBe(4);
    expect('trackId' in p).toBe(false);
    expect(p.projectId).toBe('p9');
    expect(p.startTime).toBe('2030-01-02 03:04:05');
    expect(p.endTime).toBe('2030-01-02 03:05:05');
  });
});
