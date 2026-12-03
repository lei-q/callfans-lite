import type { TimelineEvent } from '../types';

/**
 * 拖拽状态机差分测试：重构前的 useDragInteraction（_oldDrag.ts 原样副本）与
 * 重构后（抽出 dragMath.ts）在同一脚本化指针序列下，事件数据、状态 getter、
 * emit 序列、光标与提示消息必须逐步一致。
 */
import { computed, ref } from 'vue';

import { describe, expect, it, vi } from 'vitest';

import { useClickInteraction } from '../composables/useClickInteraction';
import { useDragInteraction as useNew } from '../composables/useDragInteraction';
import { useEventOverlap } from '../composables/useEventOverlap';
import { useTimelineScale } from '../composables/useTimelineScale';
import { useTrackManager } from '../composables/useTrackManager';
import { useDragInteraction as useOld } from './_oldDrag';

const messages: string[] = [];
vi.mock('@vben/locales', () => ({
  $t: (key: string) => key,
}));
// element-plus 的按需样式注入在 node 环境下无法加载 css，统一 mock
vi.mock('element-plus/es/components/message/style/css', () => ({}));
vi.mock('element-plus/es/components/message-box/style/css', () => ({}));
vi.mock('element-plus', () => ({
  ElMessage: {
    warning: (m: any) =>
      messages.push(`warn:${typeof m === 'string' ? m : JSON.stringify(m)}`),
  },
  ElMessageBox: { confirm: () => Promise.reject(new Error('cancel')) },
}));

const NOW = 1_800_000_000_000;
vi.useFakeTimers({ toFake: ['Date'] });
vi.setSystemTime(NOW);

const MIN = 60_000;
function mk(
  id: string,
  track: number,
  s: number,
  e: number,
  extra: any = {},
): TimelineEvent {
  return {
    eventId: id,
    trackId: track,
    startTime: NOW + s * MIN,
    endTime: NOW + e * MIN,
    eventName: id,
    eventStatus: 'NOT_STARTED',
    ...extra,
  } as TimelineEvent;
}
function baseEvents(): TimelineEvent[] {
  return [
    mk('a', 0, 10, 40),
    mk('s1', 0, 15, 25, { parentId: 'a' }),
    mk('s2', 0, 28, 35, { parentId: 'a' }),
    mk('b', 1, 20, 50),
    mk('c', 0, 60, 80),
    mk('d', 2, 30, 45),
    mk('e', 1, 70, 90),
  ];
}

type Step =
  | { dx: number; dy?: number; t: 'move' }
  | { dy?: number; ev: string; frac: number; t: 'down' }
  | { n: number; t: 'raf' }
  | { t: 'up' };

interface Opts {
  edit?: boolean;
  batch?: string[];
  window?: [number, number];
  steps: Step[];
}

function run(create: any, o: Opts) {
  messages.length = 0;
  // 手动驱动的 rAF 队列（自动滚动循环）
  let rafQueue: Array<[number, () => void]> = [];
  let rafId = 0;
  (globalThis as any).requestAnimationFrame = (cb: () => void) => {
    rafQueue.push([++rafId, cb]);
    return rafId;
  };
  (globalThis as any).cancelAnimationFrame = (id: number) => {
    rafQueue = rafQueue.filter(([i]) => i !== id);
  };
  const trace: any[] = [];
  const events = ref<TimelineEvent[]>(baseEvents());
  const scale = useTimelineScale(ref('medium'));
  const trackManager = useTrackManager(
    computed(() => events.value),
    null,
    1,
  );
  const overlap = useEventOverlap(computed(() => events.value));
  const selectedEventId = ref<null | string>(null);
  const selectedEventIds = ref(new Set<string>());
  const clickState = useClickInteraction(
    selectedEventId,
    selectedEventIds,
    () => {},
  );
  const panOffset = ref(-100);
  const startTime = NOW;
  const style = { cursor: '' };
  const canvas: any = {
    style,
    getBoundingClientRect: () => ({
      left: 0,
      top: 0,
      width: 1200,
      height: 400,
    }),
  };
  const emits: string[] = [];
  trackManager.computeTracks(false, null);

  const api = create(
    computed(() => events.value),
    selectedEventId,
    selectedEventIds,
    () => {},
    (evs: TimelineEvent[], isDrag?: boolean) => {
      emits.push(
        `${isDrag ? 'D' : 'F'}:${JSON.stringify(evs.map((e) => [e.eventId, e.trackId, e.startTime, e.endTime]))}`,
      );
    },
    scale.scaleConfig,
    (t: number, sc?: any) => scale.timeToX(t, panOffset.value, startTime, sc),
    (x: number, sc?: any) => scale.xToTime(x, panOffset.value, startTime, sc),
    scale.dxToMs,
    scale.getTickIntervals,
    trackManager.tracks,
    trackManager.getTrackY,
    trackManager.getTrackAtY,
    trackManager.addTrack,
    trackManager.renumberTracks,
    overlap.snapOverlap,
    overlap.snapSubOverlap,
    overlap.detectConflicts,
    overlap.resolveOverlaps,
    overlap.detectBatchConflicts,
    () => {},
    (m: string, infos?: any) =>
      messages.push(`revert:${m}:${infos ? infos.length : ''}`),
    ref(canvas),
    clickState,
    trackManager.trackLimitReached,
    ref(!!o.edit),
    () => messages.push('commit'),
    ref(o.window?.[0] ?? Number.NaN),
    ref(o.window?.[1] ?? Number.NaN),
    () => messages.push('cancelSync'),
  );

  if (o.batch) {
    clickState.enterBatchMode(o.batch[0]!);
    for (const id of o.batch.slice(1)) clickState.toggleBatchSelection(id);
  }

  let sx = 0;
  let sy = 0;
  const snap = (label: string) => {
    trace.push({
      label,
      events: JSON.stringify(events.value),
      ps: api.getPs(),
      dg: api.getDgId(),
      ctt: api.getCrossTrackTarget(),
      nth: api.getNewTrackY(),
      fy: api.getDragFloatY(),
      cids: api.getConflictIds(),
      hac: api.getHasConflict(),
      snaps: api.getSnapTargets(),
      yb: api.getYBlocked(),
      nlh: api.getNlh(),
      nsb: api.getNearStartB(),
      neb: api.getNearEndB(),
      cursor: style.cursor,
      sel: [...selectedEventIds.value].sort(),
      msgs: [...messages],
      emits: [...emits],
      pan: panOffset.value,
    });
  };
  const rect = canvas.getBoundingClientRect();
  o.steps.forEach((st, i) => {
    switch (st.t) {
      case 'down': {
        const ev = events.value.find((e) => e.eventId === st.ev)!;
        const x1 = scale.timeToX(ev.startTime, panOffset.value, startTime);
        const x2 = scale.timeToX(ev.endTime, panOffset.value, startTime);
        sx = x1 + (x2 - x1) * st.frac;
        const ty = trackManager.getTrackY(ev.trackId);
        sy = ty + 29 + (st.dy ?? 0);
        api.onPD(
          {
            clientX: sx,
            clientY: sy,
            button: 0,
            ctrlKey: false,
            metaKey: false,
          } as any,
          rect,
          panOffset,
        );

        break;
      }
      case 'move': {
        api.onPM(
          { clientX: sx + st.dx, clientY: sy + (st.dy ?? 0) } as any,
          rect,
          panOffset,
        );

        break;
      }
      case 'raf': {
        for (let k = 0; k < st.n; k++) {
          const q = rafQueue;
          rafQueue = [];
          for (const [, cb] of q) cb();
        }

        break;
      }
      default: {
        api.onPU(panOffset);
      }
    }
    snap(`${i}:${st.t}`);
  });
  return trace;
}

const body = (ev: string, dx: number, dy = 0): Step[] => [
  { t: 'down', ev, frac: 0.5 },
  { t: 'move', dx: dx / 2, dy: dy / 2 },
  { t: 'move', dx, dy },
  { t: 'up' },
];

const cases: Array<[string, Opts]> = [
  ['拖动主体右移无冲突', { steps: body('d', 80) }],
  ['拖动主体左移到当前时间之前（钳制）', { steps: body('d', -800) }],
  ['拖动主体与同轨道事件冲突回滚', { steps: body('b', 400) }],
  ['拖动主体跨轨道到已有轨道', { steps: body('d', 20, -70) }],
  ['拖动主体跨轨道到上方新建轨道', { steps: body('d', 20, -240) }],
  ['拖动主体跨轨道到下方新建轨道', { steps: body('a', 20, 260) }],
  ['拖动主体吸附到其它事件边缘', { steps: body('d', 0.5 * 8 * 5) }],
  ['拖动父事件带子事件', { steps: body('a', 120) }],
  ['拖动子事件在父事件内', { steps: body('s1', 24) }],
  ['拖动子事件超出父事件', { steps: body('s1', -300) }],
  ['拖动子事件与同级冲突', { steps: body('s1', 90) }],
  [
    '左把手拉伸',
    {
      steps: [
        { t: 'down', ev: 'd', frac: 0.01 },
        { t: 'move', dx: -40 },
        { t: 'move', dx: 30 },
        { t: 'up' },
      ],
    },
  ],
  [
    '左把手拉伸到极短（最小时长）',
    {
      steps: [
        { t: 'down', ev: 'd', frac: 0.01 },
        { t: 'move', dx: 900 },
        { t: 'up' },
      ],
    },
  ],
  [
    '右把手拉伸',
    {
      steps: [
        { t: 'down', ev: 'd', frac: 0.99 },
        { t: 'move', dx: 60 },
        { t: 'up' },
      ],
    },
  ],
  [
    '右把手拉伸与后面事件冲突',
    {
      steps: [
        { t: 'down', ev: 'c', frac: 0.99 },
        { t: 'move', dx: 400 },
        { t: 'up' },
      ],
    },
  ],
  [
    '右把手收缩父事件，子事件夹紧',
    {
      steps: [
        { t: 'down', ev: 'a', frac: 0.99 },
        { t: 'move', dx: -90 },
        { t: 'up' },
      ],
    },
  ],
  [
    '左把手收缩父事件，子事件后移',
    {
      steps: [
        { t: 'down', ev: 'a', frac: 0.01 },
        { t: 'move', dx: 70 },
        { t: 'up' },
      ],
    },
  ],
  ['批量拖动', { batch: ['a', 'd'], steps: body('d', 60) }],
  [
    '批量拖动尝试跨轨道（被阻止）',
    { batch: ['a', 'd'], steps: body('d', 40, 150) },
  ],
  ['批量拖动冲突回滚', { batch: ['c', 'd'], steps: body('d', 500) }],
  [
    '批量左把手',
    {
      batch: ['c', 'd'],
      steps: [
        { t: 'down', ev: 'd', frac: 0.01 },
        { t: 'move', dx: -50 },
        { t: 'up' },
      ],
    },
  ],
  [
    '批量右把手',
    {
      batch: ['c', 'd'],
      steps: [
        { t: 'down', ev: 'd', frac: 0.99 },
        { t: 'move', dx: 50 },
        { t: 'up' },
      ],
    },
  ],
  [
    '项目时间窗钳制',
    { window: [NOW - 3_600_000, NOW + 60 * MIN], steps: body('d', 500) },
  ],
  [
    '项目时间窗钳制（左右把手）',
    {
      window: [NOW - 3_600_000, NOW + 100 * MIN],
      steps: [
        { t: 'down', ev: 'e', frac: 0.99 },
        { t: 'move', dx: 500 },
        { t: 'up' },
      ],
    },
  ],
  ['编辑模式拖到过去', { edit: true, steps: body('d', -800) }],
  [
    '编辑模式左把手到过去',
    {
      edit: true,
      steps: [
        { t: 'down', ev: 'd', frac: 0.01 },
        { t: 'move', dx: -900 },
        { t: 'up' },
      ],
    },
  ],
  [
    '拖到左边缘触发自动滚动并推进若干帧',
    {
      steps: [
        { t: 'down', ev: 'd', frac: 0.5 },
        { t: 'move', dx: -300 },
        { t: 'raf', n: 4 },
        { t: 'up' },
      ],
    },
  ],
  [
    '拖到右边缘自动滚动（时间窗右边界停止）',
    {
      window: [NOW - 3_600_000, NOW + 100 * MIN],
      steps: [
        { t: 'down', ev: 'd', frac: 0.5 },
        { t: 'move', dx: 520 },
        { t: 'raf', n: 6 },
        { t: 'up' },
      ],
    },
  ],
];

describe('useDragInteraction 重构前后行为一致（差分）', () => {
  for (const [name, opts] of cases) {
    it(name, () => {
      const a = run(useOld, opts);
      const b = run(useNew, opts);
      expect(b).toEqual(a);
      // 保证用例确实触发了交互（不是空转）
      expect(
        a.some(
          (s) => s.ps !== 'idle' || s.emits.length > 0 || s.msgs.length > 0,
        ),
      ).toBe(true);
    });
  }
});

describe('差分用例覆盖自检（确保关键分支真的被走到）', () => {
  const all = cases.flatMap(([, o]) => run(useNew, o));
  it.each([
    ['跨轨道目标', (s: any) => s.ctt !== null],
    ['新建轨道', (s: any) => s.nth !== null],
    ['Y 轴吸附目标', (s: any) => s.snaps.length > 0],
    ['多选 Y 轴阻止', (s: any) => s.yb === true],
    ['冲突标记', (s: any) => s.hac === true],
    [
      '还原提示',
      (s: any) => s.msgs.some((m: string) => m.startsWith('revert:')),
    ],
    ['提交快照', (s: any) => s.msgs.includes('commit')],
    [
      '最终提交 emit',
      (s: any) => s.emits.some((m: string) => m.startsWith('F:')),
    ],
  ])('%s', (_n, pred) => {
    expect(all.some((s) => pred(s))).toBe(true);
  });
});

describe('F1：拖到轨道区外新建轨道，trackId 必须是有效轨道 id（直接断言，非对拍）', () => {
  const finalEv = (trace: any[], id: string) =>
    JSON.parse(trace.at(-1).events).find((e: any) => e.eventId === id);

  it('拖到轨道上方新建轨道：trackId 有效（重排后为 0）', () => {
    const t = run(useNew, { steps: body('d', 20, -240) });
    const ev = finalEv(t, 'd');
    expect(typeof ev.trackId).toBe('number');
    expect(Number.isNaN(ev.trackId)).toBe(false);
    // 新轨道在最上方，重排号后 d 为 0，原轨道整体下移
    expect(ev.trackId).toBe(0);
    expect(finalEv(t, 'a').trackId).toBe(1);
    expect(finalEv(t, 'b').trackId).toBe(2);
  });
  it('拖到轨道下方新建轨道：trackId 有效（为新的最大轨道）', () => {
    const t = run(useNew, { steps: body('a', 20, 340) });
    const ev = finalEv(t, 'a');
    expect(typeof ev.trackId).toBe('number');
    // 新轨道在最下方（原 0/1/2 之后），c 仍留在 0 轨道，a 迁到 3
    expect(ev.trackId).toBe(3);
    expect(finalEv(t, 'c').trackId).toBe(0);
    // 子事件随父事件迁移到同一轨道
    expect(finalEv(t, 's1').trackId).toBe(ev.trackId);
  });
});
