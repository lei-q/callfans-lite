import type { TimelineEvent } from '../types';

import { describe, expect, it } from 'vitest';

import {
  clampBodyDragStart,
  clampLeftDragStart,
  clampRightDragEnd,
  computeSnapTargets,
  findSiblingConflictIds,
  hasBatchResizeConflict,
  pickNearestSnapTarget,
  resolveCrossTrackIntent,
  shiftChildrenFromSnapshot,
} from '../composables/dragMath';
import { MIN_EVENT_MS } from '../constants';

const ev = (p: Partial<TimelineEvent> & { eventId: string }) =>
  ({
    trackId: 0,
    startTime: 0,
    endTime: 0,
    eventName: p.eventId,
    ...p,
  }) as TimelineEvent;

describe('clampBodyDragStart', () => {
  const base = {
    origStart: 2000,
    durMs: 1000,
    dxMs: 0,
    isEditMode: false,
    now: 1000,
    wasClamped: false,
    windowStart: Number.NaN,
    windowEnd: Number.NaN,
  };
  it('未来事件拖到过去时钳制到当前时间并标记', () => {
    expect(clampBodyDragStart({ ...base, dxMs: -5000 })).toEqual({
      ns: 1000,
      wasClamped: true,
    });
  });
  it('编辑模式不钳制', () => {
    expect(
      clampBodyDragStart({ ...base, dxMs: -5000, isEditMode: true }),
    ).toEqual({
      ns: -3000,
      wasClamped: false,
    });
  });
  it('被钳制后又拖回未来则清除标记', () => {
    expect(
      clampBodyDragStart({ ...base, dxMs: 500, wasClamped: true }),
    ).toEqual({
      ns: 2500,
      wasClamped: false,
    });
  });
  it('子事件钳制在父事件范围内', () => {
    const r = clampBodyDragStart({
      ...base,
      origStart: 5000,
      now: 0,
      dxMs: 9999,
      parent: { startTime: 4000, endTime: 8000 },
    });
    expect(r.ns).toBe(7000); // 父.end - dur
  });
  it('项目时间窗：start 不早于 now，end 不晚于窗口结束', () => {
    expect(
      clampBodyDragStart({
        ...base,
        isEditMode: true,
        dxMs: -9999,
        windowStart: 0,
      }).ns,
    ).toBe(1000);
    expect(
      clampBodyDragStart({ ...base, dxMs: 9999, windowEnd: 5000 }).ns,
    ).toBe(4000);
  });
});

describe('clampLeftDragStart / clampRightDragEnd', () => {
  it('左把手：不得越过 end - 最小时长', () => {
    const r = clampLeftDragStart({
      origStart: 2000,
      dxMs: 99_999,
      endTime: 20_000,
      isEditMode: true,
      now: 0,
      wasClamped: false,
      windowStart: Number.NaN,
    });
    expect(r.start).toBe(20_000 - MIN_EVENT_MS);
  });
  it('左把手：已开始事件不得向左拉过原 start（非编辑）', () => {
    const r = clampLeftDragStart({
      origStart: 500,
      dxMs: -300,
      endTime: 20_000,
      isEditMode: false,
      now: 1000,
      wasClamped: false,
      windowStart: Number.NaN,
    });
    expect(r.start).toBe(500);
  });
  it('右把手：最小时长与进行中守卫', () => {
    expect(
      clampRightDragEnd({
        origEnd: 5000,
        dxMs: -99_999,
        isRunning: false,
        isEditMode: false,
        now: 0,
        windowEnd: Number.NaN,
        startTime: 1000,
      }),
    ).toBe(1000 + MIN_EVENT_MS);
    expect(
      clampRightDragEnd({
        origEnd: 5000,
        dxMs: -4000,
        isRunning: true,
        isEditMode: false,
        now: 3000,
        windowEnd: Number.NaN,
        startTime: 0,
      }),
    ).toBe(Math.max(MIN_EVENT_MS, 3000));
  });
});

describe('吸附', () => {
  it('computeSnapTargets：阈值内对齐，start 侧不吸附到已过去的点', () => {
    const a = ev({ eventId: 'a', startTime: 1000, endTime: 2000 });
    const o = ev({ eventId: 'o', startTime: 995, endTime: 2005, trackId: 1 });
    const r = computeSnapTargets([a, o], a, 5000, 1, 10_000);
    // msPerPixel=1 → 阈值 8ms；origStart(5000) < now(10000) → start 侧不受"未来→过去"保护限制
    expect(r.map((t) => `${t.dragSide}:${t.type}`).sort()).toEqual([
      'end:end',
      'start:start',
    ]);
    expect(r.length).toBe(2);
    // 原始 start 在未来且参考点已过去 → start 侧被过滤
    const r2 = computeSnapTargets([a, o], a, 20_000, 1, 10_000);
    expect(r2.filter((t) => t.dragSide === 'start')).toHaveLength(0);
    expect(r2.filter((t) => t.dragSide === 'end')).toHaveLength(1);
  });
  it('pickNearestSnapTarget 取最近', () => {
    const t = pickNearestSnapTarget(
      [
        { eventId: 'x', time: 110, type: 'start', dragSide: 'start' },
        { eventId: 'y', time: 101, type: 'end', dragSide: 'start' },
      ],
      { startTime: 100, endTime: 200 },
    );
    expect(t?.eventId).toBe('y');
    expect(pickNearestSnapTarget([], { startTime: 0, endTime: 1 })).toBeNull();
  });
});

describe('冲突与同步', () => {
  it('findSiblingConflictIds：闭区间相接即冲突', () => {
    const p = ev({ eventId: 'p' });
    const s1 = ev({ eventId: 's1', parentId: 'p', startTime: 0, endTime: 10 });
    const s2 = ev({ eventId: 's2', parentId: 'p', startTime: 10, endTime: 20 });
    const s3 = ev({ eventId: 's3', parentId: 'p', startTime: 30, endTime: 40 });
    expect(findSiblingConflictIds(s1, [p, s1, s2, s3])).toEqual(['s2']);
  });
  it('hasBatchResizeConflict：选中与未选中同轨道重叠', () => {
    const a = ev({ eventId: 'a', startTime: 0, endTime: 10 });
    const b = ev({ eventId: 'b', startTime: 5, endTime: 15 });
    const c = ev({ eventId: 'c', startTime: 5, endTime: 15, trackId: 1 });
    expect(hasBatchResizeConflict([a, b], new Set(['a']))).toBe(true);
    expect(hasBatchResizeConflict([a, c], new Set(['a']))).toBe(false);
    expect(hasBatchResizeConflict([a, b], new Set(['a', 'b']))).toBe(false);
  });
  it('shiftChildrenFromSnapshot', () => {
    const ch = ev({ eventId: 'c', parentId: 'p', startTime: 99, endTime: 99 });
    const other = ev({ eventId: 'o', parentId: 'q', startTime: 1, endTime: 2 });
    shiftChildrenFromSnapshot([ch, other], 'p', { c: 10 }, { c: 20 }, 5);
    expect([ch.startTime, ch.endTime, other.startTime]).toEqual([15, 25, 1]);
  });
});

describe('resolveCrossTrackIntent', () => {
  const tracks = [
    { id: 0, y: 200 },
    { id: 1, y: 258 },
  ];
  const getTrackY = (id: number) => tracks.find((t) => t.id === id)!.y;
  const getTrackAtY = (y: number) =>
    tracks.find((t) => y >= t.y && y < t.y + 58)?.id ?? null;
  // 原轨道 0 中心 = 229
  const base = {
    startMouseY: 229,
    origTrackId: 0,
    multiSelected: false,
    tracks,
    getTrackY,
    getTrackAtY,
  };
  it('死区内无变化；回到原轨道 reset；进入其它轨道 track', () => {
    expect(resolveCrossTrackIntent({ ...base, my: 231 }).type).toBe('none');
    expect(resolveCrossTrackIntent({ ...base, my: 210 }).type).toBe('reset');
    expect(resolveCrossTrackIntent({ ...base, my: 299 })).toMatchObject({
      type: 'track',
      ctt: 1,
    });
  });
  it('轨道区外在上/下方新建', () => {
    expect(resolveCrossTrackIntent({ ...base, my: 140 })).toMatchObject({
      type: 'newTrack',
      ctt: -1,
    });
    expect(resolveCrossTrackIntent({ ...base, my: 340 })).toMatchObject({
      type: 'newTrack',
      ctt: 2,
    });
    // 距离超过 TRACK_ADD_MAX_MARGIN(100) 不新建
    expect(resolveCrossTrackIntent({ ...base, my: 20 }).type).toBe('none');
  });
  it('多选时 Y 方向大幅拖动被阻止', () => {
    expect(
      resolveCrossTrackIntent({ ...base, multiSelected: true, my: 260 }).type,
    ).toBe('blocked');
    expect(
      resolveCrossTrackIntent({ ...base, multiSelected: true, my: 232 }).type,
    ).toBe('none');
  });
});

// ====== F10：编辑权限按事件状态判断（运行中 / 已过期可编辑，已结束只读） ======
import { isEventEditable, isEventReadonly } from '../utils';

describe('F10 isEventReadonly / isEventEditable（按状态，与编辑模式/过期无关）', () => {
  const withStatus = (eventStatus: string, s = 0, e = 1000) =>
    ev({ eventId: 'x', eventStatus, startTime: s, endTime: e } as any);
  it.each(['FINISHED', 'CANCELLED', 'CANCELED', 'FAILED'])(
    '%s 只读',
    (st) => {
      expect(isEventReadonly(withStatus(st))).toBe(true);
      expect(isEventEditable(withStatus(st))).toBe(false);
    },
  );
  it.each(['NOT_STARTED', 'STARTED', 'EXECUTING', 'PAUSED', undefined])(
    '%s 可编辑（即使已过期）',
    (st) => {
      const e = withStatus(st as any, 0, 10); // endTime=10 远早于 now
      expect(isEventEditable(e, false, 1_000_000)).toBe(true);
    },
  );
});

describe('F10 已开始事件的保护（不可拖回已执行部分）', () => {
  const now = 10_000;
  it('主体拖动：运行中事件向左拖时起点钳制到 now 并标记 clampedToNow（非编辑模式与编辑模式一致）', () => {
    for (const isEditMode of [false, true]) {
      const r = clampBodyDragStart({
        origStart: 5000,
        durMs: 8000,
        dxMs: -3000,
        isEditMode,
        isStarted: true,
        now,
        wasClamped: false,
        windowStart: Number.NaN,
        windowEnd: Number.NaN,
      });
      expect(r.ns).toBe(now);
      expect(r.clampedToNow).toBe(true);
    }
  });
  it('主体拖动：向右拖到未来不受限', () => {
    const r = clampBodyDragStart({
      origStart: 5000,
      durMs: 8000,
      dxMs: 20_000,
      isEditMode: false,
      isStarted: true,
      now,
      wasClamped: false,
      windowStart: Number.NaN,
      windowEnd: Number.NaN,
    });
    expect(r.ns).toBe(25_000);
    expect(r.clampedToNow).toBeUndefined();
  });
  it('左把手：已开始事件不能向左延伸；向右收缩只能到 ≥ now', () => {
    const base = {
      origStart: 5000,
      endTime: 50_000,
      isEditMode: false,
      isStarted: true,
      now,
      wasClamped: false,
      windowStart: 0,
    };
    // 向左延伸 → 保持原起点（不再被 windowStart 钳到 now）
    expect(clampLeftDragStart({ ...base, dxMs: -3000 }).start).toBe(5000);
    // 向右但仍在已执行部分内 → 钳到 now
    expect(clampLeftDragStart({ ...base, dxMs: 2000 }).start).toBe(now);
    // 向右越过 now → 自由
    expect(clampLeftDragStart({ ...base, dxMs: 8000 }).start).toBe(13_000);
  });
  it('右把手：已开始（含已过期）事件结束时间不得早于 now，编辑模式同样生效', () => {
    for (const isEditMode of [false, true]) {
      expect(
        clampRightDragEnd({
          origEnd: 8000,
          dxMs: -6000,
          isRunning: false,
          isStarted: true,
          isEditMode,
          now,
          windowEnd: Number.NaN,
          startTime: -5000,
        }),
      ).toBe(now);
    }
  });
  it('未开始事件行为不变（回归）：不传 isStarted 时与旧实现一致', () => {
    expect(
      clampBodyDragStart({
        origStart: 2000,
        durMs: 1000,
        dxMs: -5000,
        isEditMode: false,
        now: 1000,
        wasClamped: false,
        windowStart: Number.NaN,
        windowEnd: Number.NaN,
      }),
    ).toEqual({ ns: 1000, wasClamped: true });
  });
});
