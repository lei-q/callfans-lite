import type { TimelineEvent } from '../types';

/**
 * useEventManager 差分测试：重构前（_oldEventManager.ts 原样副本）与重构后
 * 对同一操作序列产生的 emit / API 调用 / 弹窗提示 / 事件数据必须一致。
 */
import { computed, ref } from 'vue';

import { describe, expect, it, vi } from 'vitest';

import { useClickInteraction } from '../composables/useClickInteraction';
import { useEventManager as useNew } from '../composables/useEventManager';
import { useOperationHistory } from '../composables/useOperationHistory';
import { useTrackManager } from '../composables/useTrackManager';
import { useEventManager as useOld } from './_oldEventManager';

const log: string[] = [];
const J = (v: any) => JSON.stringify(v);

vi.mock('element-plus/es/components/message/style/css', () => ({}));
vi.mock('element-plus', () => ({
  ElMessage: {
    success: (m: string) => log.push(`msg.success:${m}`),
    warning: (m: string) => log.push(`msg.warning:${m}`),
  },
}));
vi.mock('@vben/common-ui', () => ({
  alert: (m: any) => log.push(`alert:${J(m)}`),
  confirm: (o: any) => {
    log.push(`confirm:${J(o)}`);
    return Promise.resolve();
  },
}));
vi.mock('@vben/locales', () => ({
  $t: (k: string, p?: any) => (p ? `${k}:${J(p)}` : k),
}));
vi.mock('#/store', () => ({
  useDispatchTaskStore: () => ({
    skipNextBatchSync: false,
    cancelPendingBatchSync: () => log.push('cancelPendingBatchSync'),
  }),
}));
vi.mock('#/api', () => {
  const rec = (name: string) => (p: any) => {
    log.push(`api.${name}:${J(p)}`);
    return Promise.resolve({
      code: 200,
      data:
        name === 'getDispatchEventListApi'
          ? [
              {
                eventId: 'srv1',
                track: '1',
                startTime: '2030-01-01 10:00:00',
                endTime: '2030-01-01 11:00:00',
                eventName: 'srv',
              },
            ]
          : { eventId: 'new-id' },
    });
  };
  return {
    addDispatchEventApi: rec('addDispatchEventApi'),
    continueDispatchEventApi: rec('continueDispatchEventApi'),
    deleteDispatchEventApi: rec('deleteDispatchEventApi'),
    dispatchEventTerminatedApi: rec('dispatchEventTerminatedApi'),
    getDispatchEventListApi: rec('getDispatchEventListApi'),
    stopDispatchStopEventApi: rec('stopDispatchStopEventApi'),
    updateDispatchEventApi: rec('updateDispatchEventApi'),
  };
});

const NOW = 1_800_000_000_000;
vi.useFakeTimers({ toFake: ['Date'] });
vi.setSystemTime(NOW);

const MIN = 60_000;
const mk = (
  id: string,
  track: number,
  s: number,
  e: number,
  extra: any = {},
): TimelineEvent =>
  ({
    eventId: id,
    trackId: track,
    startTime: NOW + s * MIN,
    endTime: NOW + e * MIN,
    eventName: id,
    eventStatus: 'NOT_STARTED',
    ...extra,
  }) as TimelineEvent;
const base = (): TimelineEvent[] => [
  mk('a', 0, 10, 40),
  mk('b', 1, 10, 40),
  mk('c', 0, 60, 80),
  mk('s1', 0, 15, 25, { parentId: 'a' }),
];
const d = (s: number) => new Date(NOW + s * MIN).toISOString();

interface Env {
  maxTracks?: null | number;
  edit?: boolean;
  projectId?: null | string;
  locked?: boolean;
  cm?: Partial<{
    clickTime: number;
    createMode: boolean;
    visible: boolean;
    x: number;
    y: number;
  }>;
  copied?: any;
  cut?: null | string;
  selected?: null | string;
}

async function run(
  create: any,
  env: Env,
  script: (m: any, ctx: any) => Promise<void> | void,
) {
  log.length = 0;
  vi.setSystemTime(NOW);
  let seed = 0;
  vi.spyOn(Math, 'random').mockImplementation(() => (seed += 0.137) % 1);
  const events = ref<TimelineEvent[]>(base());
  const trackManager = useTrackManager(
    computed(() => events.value),
    env.maxTracks ?? null,
    1,
  );
  trackManager.computeTracks(false, null);
  const selectedEventId = ref<null | string>(env.selected ?? null);
  const selectedEventIds = ref(new Set<string>());
  const clickState = useClickInteraction(
    selectedEventId,
    selectedEventIds,
    () => {},
  );
  const history = useOperationHistory();
  const copiedEvent = ref<any>(env.copied ?? null);
  const cutEventId = ref<null | string>(env.cut ?? null);
  const cm = {
    visible: false,
    x: 0,
    y: 0,
    evId: '',
    isSub: false,
    createMode: false,
    eventStatus: 'NOT_STARTED',
    clickTime: 0,
    ...env.cm,
  };
  const m = create(
    computed(() => events.value),
    (ev: string, ...args: any[]) => {
      log.push(`emit:${ev}:${J(args[0])}`);
      if (ev === 'update:events') events.value = args[0];
    },
    (_ev: string, id: any) => log.push(`emitSelect:${id}`),
    selectedEventId,
    selectedEventIds,
    copiedEvent,
    cutEventId,
    clickState,
    history,
    trackManager,
    {
      setData: (data: any) => (
        log.push(`drawer.setData:${J(data)}`),
        { open: () => log.push('drawer.open') }
      ),
      open() {},
      close() {},
    },
    ref({ pixelsPerMs: 0.001, msPerPixel: 1000 }),
    (x: number) => NOW + x * 1000,
    (t: number) => (t - NOW) / 1000,
    ref({ subEventDefault: '#sub' }),
    () => log.push('render'),
    ref(!!env.edit),
    ref(0),
    NOW,
    cm,
    () => log.push('clMenu'),
    ref(!!env.locked),
    computed(() => selectedEventId.value !== null),
    computed(() => copiedEvent.value !== null),
    ref(env.projectId === undefined ? 'p1' : env.projectId),
    env.maxTracks ?? null,
  );
  await script(m, { events, copiedEvent, cutEventId });
  await vi.advanceTimersByTimeAsync(10);
  log.push(
    `FINAL:${J(events.value)}|copied:${J(copiedEvent.value)}|cut:${cutEventId.value}|tracks:${J(trackManager.tracks.value)}`,
  );
  return [...log];
}

const confirmCreate =
  (over: any = {}, ctx: any = {}) =>
  (m: any) =>
    m.confirmEvent(
      {
        eventName: ' 新事件 ',
        startTime: d(20),
        endTime: d(30),
        taskCategory: 'X',
        ...over,
      },
      'createEvent',
      { mode: 'createEvent', targetTrackId: 0, ...ctx },
    );

const cases: Array<[string, Env, (m: any, c: any) => any]> = [
  [
    '新增：无冲突（调 API 并刷新）',
    {},
    confirmCreate({ startTime: d(45), endTime: d(55) }),
  ],
  [
    '新增：默认轨道冲突 → 换到无冲突轨道',
    {},
    confirmCreate({ startTime: d(100), endTime: d(110) }, { targetTrackId: 0 }),
  ],
  [
    '新增：所有轨道冲突 → 自动新增轨道',
    {},
    confirmCreate({ startTime: d(15), endTime: d(35) }, { targetTrackId: 0 }),
  ],
  [
    '新增：达到最大轨道数 → 提示',
    { maxTracks: 2 },
    confirmCreate({ startTime: d(15), endTime: d(35) }, { targetTrackId: 0 }),
  ],
  [
    '新增：无 projectId 走本地 emit',
    { projectId: null },
    confirmCreate({ startTime: d(45), endTime: d(55) }),
  ],
  [
    '新增：时间格式非法',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: 'x', startTime: 'abc', endTime: d(5) },
        'createEvent',
        { mode: 'createEvent' },
      ),
  ],
  [
    '新增：开始晚于结束',
    {},
    confirmCreate({ startTime: d(50), endTime: d(40) }),
  ],
  [
    '新增：非编辑模式过去时间',
    {},
    confirmCreate({ startTime: d(-30), endTime: d(-20) }),
  ],
  [
    '新增：编辑模式过去时间',
    { edit: true },
    confirmCreate({ startTime: d(-30), endTime: d(-20) }),
  ],
  [
    '新增：空名称使用默认',
    {},
    confirmCreate({ eventName: '   ', startTime: d(45), endTime: d(55) }),
  ],
  [
    '编辑：不冲突',
    {},
    (m: any) =>
      m.confirmEvent(
        {
          eventName: 'A2',
          startTime: d(12),
          endTime: d(42),
          taskCategory: 'Y',
        },
        'editEvent',
        { mode: 'editEvent', eventId: 'a' },
      ),
  ],
  [
    '编辑：冲突 → 迁移事件与子事件到新轨道',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: 'A2', startTime: d(12), endTime: d(65) },
        'editEvent',
        { mode: 'editEvent', eventId: 'a' },
      ),
  ],
  [
    '编辑：事件不存在',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: 'A2', startTime: d(12), endTime: d(42) },
        'editEvent',
        { mode: 'editEvent', eventId: 'zzz' },
      ),
  ],
  [
    '编辑：已开始事件结束时间在过去',
    {},
    async (m: any, c: any) => {
      c.events.value[0].eventStatus = 'STARTED';
      await m.confirmEvent(
        { eventName: 'A', startTime: d(-30), endTime: d(-5) },
        'editEvent',
        { mode: 'editEvent', eventId: 'a' },
      );
    },
  ],
  [
    '编辑：无 projectId',
    { projectId: null },
    (m: any) =>
      m.confirmEvent(
        { eventName: 'A2', startTime: d(12), endTime: d(42) },
        'editEvent',
        { mode: 'editEvent', eventId: 'a' },
      ),
  ],
  [
    '子事件：新增成功',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: '子', startTime: d(30), endTime: d(35) },
        'createSub',
        { mode: 'createSub', parentId: 'a' },
      ),
  ],
  [
    '子事件：超出父事件',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: '子', startTime: d(5), endTime: d(35) },
        'createSub',
        { mode: 'createSub', parentId: 'a' },
      ),
  ],
  [
    '子事件：与同级重叠',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: '子', startTime: d(20), endTime: d(30) },
        'createSub',
        { mode: 'createSub', parentId: 'a' },
      ),
  ],
  [
    '子事件：编辑成功',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: '', startTime: d(16), endTime: d(24) },
        'editSub',
        { mode: 'editSub', eventId: 's1', parentId: 'a' },
      ),
  ],
  [
    '子事件：父事件不存在',
    {},
    (m: any) =>
      m.confirmEvent(
        { eventName: '子', startTime: d(30), endTime: d(35) },
        'createSub',
        { mode: 'createSub', parentId: 'nope' },
      ),
  ],
  [
    '粘贴：复制粘贴无冲突',
    {
      copied: {
        eventName: 'a',
        trackId: 1,
        startTime: 0,
        endTime: 0,
        duration: 10 * MIN,
      },
      cm: { clickTime: NOW + 90 * MIN, y: 100 },
    },
    (m: any) => m.pasteEvent(),
  ],
  [
    '粘贴：冲突 → 换轨道',
    {
      copied: { eventName: 'a', trackId: 1, duration: 10 * MIN },
      cm: { clickTime: NOW + 12 * MIN, y: 100 },
    },
    (m: any) => m.pasteEvent(),
  ],
  [
    '粘贴：剪切粘贴',
    {
      copied: { eventName: 'c', trackId: 0, duration: 20 * MIN },
      cut: 'c',
      cm: { clickTime: NOW + 100 * MIN, y: 100 },
    },
    (m: any) => m.pasteEvent(),
  ],
  [
    '粘贴：非编辑模式过去时间',
    {
      copied: { eventName: 'a', duration: 10 * MIN },
      cm: { clickTime: NOW - 5 * MIN },
    },
    (m: any) => m.pasteEvent(),
  ],
  [
    '粘贴：轨道满且冲突',
    {
      maxTracks: 2,
      copied: { eventName: 'a', duration: 30 * MIN },
      cm: { clickTime: NOW + 15 * MIN, y: 100 },
    },
    (m: any) => m.pasteEvent(),
  ],
  [
    '打开新增对话框（右键菜单）',
    {
      cm: {
        visible: true,
        createMode: true,
        clickTime: NOW + 30 * MIN,
        y: 100,
      },
    },
    (m: any) => m.openCreateDlg(),
  ],
  ['打开新增对话框（按钮）', {}, (m: any) => m.openCreateDlg()],
  [
    '打开新增对话框（指定时间/轨道）',
    {},
    (m: any) => m.openCreateDlg({ time: NOW + 10 * MIN, trackId: 1 }),
  ],
  [
    '打开新增对话框（右键过去时间）',
    { cm: { visible: true, createMode: true, clickTime: NOW - 10 * MIN } },
    (m: any) => m.openCreateDlg(),
  ],
  [
    '打开新增对话框（无项目）',
    { projectId: null },
    (m: any) => m.openCreateDlg(),
  ],
  [
    '编辑对话框 / 子事件对话框',
    {},
    (m: any, c: any) => {
      m.editEvent(c.events.value[0]);
      m.osDlg(c.events.value[0]);
      m.osDlg(c.events.value[0], c.events.value[3]);
    },
  ],
  [
    '暂停/启用/终止/删除/清空/撤销',
    {},
    async (m: any) => {
      m.pauseEvent('a');
      m.enableEvent('a');
      m.terminateEvent('b');
      m.deleteEvent('c');
      m.clearAllEvents();
      m.undo();
      m.redo();
    },
  ],
  [
    '复制/剪切',
    { selected: 'a' },
    (m: any) => {
      m.copySelectedEvent();
      m.cutEvent('b');
      m.copyEventById('c');
    },
  ],
];

describe('useEventManager 重构前后行为一致（差分）', () => {
  for (const [name, env, script] of cases) {
    it(name, async () => {
      const a = await run(useOld, env, script);
      const b = await run(useNew, env, script);
      expect(b).toEqual(a);
      expect(a.length).toBeGreaterThanOrEqual(1);
    });
  }
});
