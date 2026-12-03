import type { TimelineEvent } from '../types';

/**
 * 渲染器差分测试：抽取前的原始绘制代码（_oldRenderer.ts，逐行取自备份 index.vue）
 * 与抽取/重构后的 useTimelineRenderer 在同一输入下的 Canvas 调用序列必须完全一致。
 */
import { computed, ref } from 'vue';

import { describe, expect, it, vi } from 'vitest';

import { useTimelineScale } from '../composables/useTimelineScale';
import { useTrackManager } from '../composables/useTrackManager';
import { LIGHT_COLORS } from '../constants';
import { createTimelineRenderer as createNew } from '../useTimelineRenderer';
import { createTimelineRenderer as createOld } from './_oldRenderer';

vi.mock('@vben/locales', () => ({
  $t: (key: string, p?: any) => (p ? `${key}:${JSON.stringify(p)}` : key),
}));

/** 记录所有 ctx 调用与属性赋值 */
function makeCtx(log: string[]) {
  const state: Record<string, any> = {};
  return new Proxy(
    {},
    {
      get(_t, prop: string) {
        if (prop === 'measureText') {
          return (s: string) => {
            log.push(`measureText(${s})`);
            return { width: s.length * 6 };
          };
        }
        if (prop === 'createLinearGradient') {
          return (...a: any[]) => {
            log.push(`createLinearGradient(${a.join(',')})`);
            return {
              addColorStop: (...b: any[]) =>
                log.push(`addColorStop(${b.join(',')})`),
            };
          };
        }
        if (prop in state) return state[prop];
        return (...a: any[]) => {
          log.push(
            `${prop}(${a.map((x) => (typeof x === 'object' ? 'obj' : String(x))).join(',')})`,
          );
        };
      },
      set(_t, prop: string, v) {
        state[prop] = v;
        log.push(`${prop}=${typeof v === 'object' ? 'obj' : String(v)}`);
        return true;
      },
    },
  ) as unknown as CanvasRenderingContext2D;
}

// 固定系统时间，保证"当前时间线"等依赖 Date.now() 的绘制可复现
const NOW = 1_800_000_000_000;
vi.useFakeTimers({ toFake: ['Date'] });
vi.setSystemTime(NOW);
const T0 = NOW - 3_600_000;

function mkEvents(): TimelineEvent[] {
  const mk = (
    id: string,
    track: number,
    s: number,
    e: number,
    extra: any = {},
  ) =>
    ({
      eventId: id,
      trackId: track,
      startTime: T0 + s,
      endTime: T0 + e,
      eventName: `事件${id}很长的名字用来测试截断`,
      eventStatus: 'NOT_STARTED',
      ...extra,
    }) as TimelineEvent;
  return [
    mk('a', 0, 600_000, 1_800_000, {
      eventStatus: 'STARTED',
      taskCategory: 'PL',
      contentCount: 5,
    }),
    // deviceShortage:true 覆盖警告色分支（警告色仅在后端 deviceShortage===true 时使用）
    mk('b', 1, 900_000, 2_400_000, { totalDevices: 7, deviceShortage: true }),
    mk('c', 0, 3_000_000, 3_600_000, {
      eventStatus: 'FINISHED',
      color: '#123456',
    }),
    mk('s1', 0, 700_000, 1_200_000, { parentId: 'a' }),
    mk('d', 2, 600_000, 1_800_000, { eventStatus: 'PAUSED' }), // 与 a 起止对齐
  ];
}

interface Scenario {
  name: string;
  ps?: string;
  dg?: null | string;
  ctt?: null | number;
  newTrackY?: null | number;
  floatY?: null | number;
  conflict?: string[];
  snap?: Array<{ time: number }>;
  selected?: null | string;
  multi?: string[];
  cut?: null | string;
  locked?: boolean;
  nearStart?: boolean;
  nearEnd?: boolean;
  nlh?: boolean;
  endDrag?: boolean;
  endBeforeNow?: boolean;
  zoom?: number;
  maxTracks?: null | number;
  detail?: any;
  bg?: boolean;
  size?: 'large' | 'medium' | 'small';
}

function run(create: typeof createOld, sc: Scenario) {
  const log: string[] = [];
  const events = ref<TimelineEvent[]>(mkEvents());
  const trackManager = useTrackManager(
    computed(() => events.value),
    sc.maxTracks ?? null,
    1,
  );
  const scale = useTimelineScale(ref(sc.size ?? 'medium'));
  if (sc.zoom) scale.zoomLevel.value = sc.zoom;
  const canvas = {
    width: 0,
    height: 0,
    getBoundingClientRect: () => ({
      width: 1200,
      height: 500,
      left: 0,
      top: 0,
    }),
  } as any;
  const panOffset = ref(-200);
  const startTime = T0 - 600_000;
  const renderer = create({
    canvasRef: ref(canvas),
    colors: ref({ ...LIGHT_COLORS }) as any,
    cutEventId: ref(sc.cut ?? null),
    drag: {
      getConflictIds: () => sc.conflict ?? [],
      getCrossTrackTarget: () => sc.ctt ?? null,
      getDgId: () => sc.dg ?? null,
      getDragFloatY: () => sc.floatY ?? null,
      getHasConflict: () => !!sc.conflict,
      getNearEndB: () => !!sc.nearEnd,
      getNearStartB: () => !!sc.nearStart,
      getNewTrackY: () => sc.newTrackY ?? null,
      getNlh: () => !!sc.nlh,
      getPs: () => (sc.ps ?? 'idle') as any,
      getSnapTargets: () => sc.snap ?? [],
    },
    eventBgImage: ref(sc.bg ? ({ w: 1 } as any) : null),
    eventExecuteCounts: ref(
      new Map([
        ['a', 3],
        ['b', 2],
      ]),
    ),
    getEvents: () => events.value,
    getProjectDetail: () =>
      sc.detail ?? { startTime: T0 - 300_000, endTime: NOW + 7_200_000 },
    getStartTime: () => startTime,
    getTickIntervals: scale.getTickIntervals,
    isDraggingEndLine: ref(!!sc.endDrag),
    isEndLineBeforeNow: ref(!!sc.endBeforeNow),
    isLocked: ref(!!sc.locked),
    panOffset,
    scaleConfig: scale.scaleConfig as any,
    selectedEventId: ref(sc.selected ?? null),
    selectedEventIds: ref(new Set(sc.multi ?? [])),
    timeToX: scale.timeToX as any,
    trackManager,
    xToTime: scale.xToTime as any,
    zoomLevel: scale.zoomLevel,
  } as any);
  renderer.setContext(makeCtx(log));
  const g = globalThis as any;
  const prevWin = g.window;
  g.window = { devicePixelRatio: 2 };
  try {
    renderer.render();
  } finally {
    g.window = prevWin;
  }
  return log;
}

const scenarios: Scenario[] = [
  { name: '空闲' },
  { name: '选中主事件', selected: 'a' },
  { name: '选中子事件 + 多选', selected: 's1', multi: ['a', 'b'] },
  { name: '剪切 + 背景图', cut: 'b', bg: true },
  { name: '锁定', locked: true },
  { name: '冲突', conflict: ['a', 'b'] },
  {
    name: '拖拽主体到上方新轨道',
    ps: 'drag-body',
    dg: 'a',
    floatY: 10,
    newTrackY: 5,
    ctt: null,
    snap: [{ time: T0 + 900_000 }],
  },
  {
    name: '拖拽主体到下方新轨道（上限）',
    ps: 'drag-body',
    dg: 'b',
    floatY: 400,
    newTrackY: 300,
    maxTracks: 3,
  },
  { name: '拖拽到其它轨道', ps: 'drag-body', dg: 'a', floatY: 150, ctt: 1 },
  { name: '拖左把手 + 吸附', ps: 'drag-left', dg: 'a', snap: [{ time: T0 }] },
  { name: '拖右把手（子事件）', ps: 'drag-right', dg: 's1' },
  { name: '悬停起止/当前线', nearStart: true, nearEnd: true, nlh: true },
  {
    name: '结束线拖动无效态',
    endDrag: true,
    endBeforeNow: true,
    nearEnd: true,
  },
  { name: '无项目详情', detail: {} },
  { name: '高缩放秒级刻度', zoom: 25 },
  { name: '低缩放 + small', zoom: 0.2, size: 'small' },
];

describe('useTimelineRenderer 与原绘制代码的 Canvas 调用序列一致', () => {
  for (const sc of scenarios) {
    it(sc.name, () => {
      const a = run(createOld, sc);
      const b = run(createNew, sc);
      expect(a.length).toBeGreaterThan(20);
      expect(b).toEqual(a);
    });
  }
});
