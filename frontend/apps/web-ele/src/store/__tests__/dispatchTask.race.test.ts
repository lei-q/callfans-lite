import { createPinia, setActivePinia } from 'pinia';
import { nextTick, ref } from 'vue';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const memStore = () => {
  const m = new Map<string, string>();
  return {
    clear: () => m.clear(),
    getItem: (k: string) => m.get(k) ?? null,
    removeItem: (k: string) => void m.delete(k),
    setItem: (k: string, v: string) => void m.set(k, String(v)),
  };
};
(globalThis as any).localStorage = memStore();
(globalThis as any).sessionStorage = memStore();

const h = vi.hoisted(() => ({ prefs: null as any }));
vi.mock('@vben/preferences', async () => {
  const { reactive } = await import('vue');
  h.prefs = reactive({ app: { locale: 'zh-CN' } });
  return { preferences: h.prefs };
});

// ---- 假 API：每个调用返回可手动 resolve 的 deferred ----
type Deferred<T = any> = { promise: Promise<T>; reject: (e?: any) => void; resolve: (v: T) => void };
const deferred = <T = any>(): Deferred<T> => {
  let resolve!: (v: T) => void;
  let reject!: (e?: any) => void;
  const promise = new Promise<T>((a, b) => {
    resolve = a;
    reject = b;
  });
  return { promise, reject, resolve };
};
const { api, batchCalls, detailCalls, eventCalls, wsInstances } = vi.hoisted(() => ({
  api: {} as any,
  batchCalls: [] as any[],
  detailCalls: {} as Record<string, any[]>,
  eventCalls: {} as Record<string, any[]>,
  wsInstances: {} as Record<string, any>,
}));
Object.assign(api, {
  batchOperationEventsApi: vi.fn((p: any) => {
    batchCalls.push(p);
    return Promise.resolve({});
  }),
  getDispatchDetailApi: vi.fn(({ projectId }: any) => {
    const d = deferred();
    (detailCalls[projectId] ||= []).push(d);
    return d.promise;
  }),
  getDispatchEventListApi: vi.fn(({ projectId }: any) => {
    const d = deferred();
    (eventCalls[projectId] ||= []).push(d);
    return d.promise;
  }),
  getDispatchPageApi: vi.fn(),
  queryProjectStrategyApi: vi.fn(async () => ({ data: {} })),
  saveProjectStrategyApi: vi.fn(async () => ({})),
});
vi.mock('#/api', () => ({
  ...new Proxy({}, { get: () => vi.fn() }),
  addDispatchEventApi: vi.fn(),
  batchOperationEventsApi: (p: any) => api.batchOperationEventsApi(p),
  deleteDispatchEventApi: vi.fn(),
  getDispatchDetailApi: (p: any) => api.getDispatchDetailApi(p),
  getDispatchEventListApi: (p: any) => api.getDispatchEventListApi(p),
  getDispatchPageApi: (p: any) => api.getDispatchPageApi(p),
  queryProjectStrategyApi: (p: any) => api.queryProjectStrategyApi(p),
  saveProjectStrategyApi: (p: any) => api.saveProjectStrategyApi(p),
  updateDispatchEventApi: vi.fn(),
}));

const wsMock = () => ({
  connect: vi.fn(),
  connectedProjectId: ref(null),
  disconnect: vi.fn(),
  isConnected: ref(false),
});
vi.mock('#/composables/useEventWebSocket', () => ({
  useEventWebSocket: () => (wsInstances.event = wsMock()),
}));
vi.mock('#/composables/useWaterLevelWebSocket', () => ({
  useWaterLevelWebSocket: () => (wsInstances.water = wsMock()),
}));
vi.mock('#/composables/useJobTaskWebSocket', () => ({
  useJobTaskWebSocket: () => (wsInstances.job = wsMock()),
}));
vi.mock('#/composables/useDevicePoolWebSocket', () => ({
  useDevicePoolWebSocket: () => (wsInstances.pool = wsMock()),
}));
vi.mock('#/dic-data', () => ({ DashboardCards: () => [] }));
vi.mock('#/store/modules/AccountPromotionScrcpy', () => ({
  takeMatrixHandoff: () => null,
}));
vi.mock('#/store/modules/dispatchTaskScrcpy', () => ({
  useDispatchTaskScrcpyStore: () => ({ clearActivityScrcpyContext: vi.fn() }),
}));

import { useDispatchTaskStore } from '../modules/dispatchTask';

const flush = async () => {
  for (let i = 0; i < 5; i++) await Promise.resolve();
  await nextTick();
  for (let i = 0; i < 5; i++) await Promise.resolve();
};

function setup() {
  setActivePinia(createPinia());
  const store = useDispatchTaskStore();
  // watcher 在 taskList 为空时直接 return，需先放入列表
  store.taskList = [{ projectId: 'A' }, { projectId: 'B' }] as any;
  return store;
}

beforeEach(() => {
  vi.useFakeTimers();
  for (const k of Object.keys(detailCalls)) delete detailCalls[k];
  for (const k of Object.keys(eventCalls)) delete eventCalls[k];
  batchCalls.length = 0;
  vi.clearAllMocks();
  localStorage.clear?.();
  vi.spyOn(console, 'error').mockImplementation(() => {});
});
afterEach(() => {
  vi.useRealTimers();
});

describe('F2 切换项目的竞态保护', () => {
  it('A→B 快速切换：A 的详情响应后到，不覆盖 B', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    store.selectProject('B');
    await flush();
    // 先 B 后 A 返回
    for (const d of detailCalls.B!) d.resolve({ data: { projectId: 'B', projectStatus: 'CONFIGURING' } });
    await flush();
    for (const d of detailCalls.A!) d.resolve({ data: { projectId: 'A', projectStatus: 'EXECUTING' } });
    await flush();
    expect(store.selectedProject).toBe('B');
    expect(store.selectedProjectDetail?.projectId).toBe('B');
  });

  it('A 响应在 B 之前返回也不会污染（A 先 resolve，随后 B）', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    store.selectProject('B');
    await flush();
    for (const d of detailCalls.A!) d.resolve({ data: { projectId: 'A', projectStatus: 'EXECUTING' } });
    await flush();
    expect(store.selectedProjectDetail?.projectId).not.toBe('A');
    for (const d of detailCalls.B!) d.resolve({ data: { projectId: 'B', projectStatus: 'CONFIGURING' } });
    await flush();
    expect(store.selectedProjectDetail?.projectId).toBe('B');
  });

  it('fetchTimelineEvents：A 的事件响应后到，不覆盖 B 的事件', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    const pa = store.fetchTimelineEvents('A');
    store.selectProject('B');
    await flush();
    const pb = store.fetchTimelineEvents('B');
    eventCalls.B!.at(-1)!.resolve({ data: [{ eventId: 'b1', startTime: 1, endTime: 2, track: '0' }] });
    await pb;
    eventCalls.A!.at(-1)!.resolve({ data: [{ eventId: 'a1', startTime: 1, endTime: 2, track: '0' }] });
    await pa;
    expect(store.timelineEvents.map((e: any) => e.eventId)).toEqual(['b1']);
  });

  it('batchUpdateTimelineEvents 的 300ms 定时器：切换项目后不会把旧项目事件写回，且变更落盘到原项目', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    for (const d of detailCalls.A!) d.resolve({ data: { projectId: 'A', projectStatus: 'CONFIGURING' } });
    await flush();
    store.batchUpdateTimelineEvents([{ eventId: 'a1', trackId: 0, startTime: 1, endTime: 2 } as any]);
    store.selectProject('B');
    await flush();
    await vi.advanceTimersByTimeAsync(500);
    await flush();
    // 只发了一次，且 projectId 是 A（落盘到原项目）
    expect(batchCalls).toHaveLength(1);
    expect(batchCalls[0].projectId).toBe('A');
    // 没有为 A 重新拉取事件列表（不会写回）
    expect(eventCalls.A ?? []).toHaveLength(0);
    expect(store.timelineEvents.find((e: any) => e.eventId === 'a1')).toBeUndefined();
  });

  it('batch 定时器触发时仍在原项目：照常刷新', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    store.batchUpdateTimelineEvents([{ eventId: 'a1', trackId: 0, startTime: 1, endTime: 2 } as any]);
    await vi.advanceTimersByTimeAsync(400);
    await flush();
    expect(batchCalls).toHaveLength(1);
    expect(eventCalls.A).toHaveLength(1);
  });
});

describe('F3 语言切换', () => {
  it('detail 为 null 时语言切换不抛 TypeError，并重取时间轴', async () => {
    const store = setup();
    store.selectProject('A'); // detail 仍在途 => null
    await flush();
    const before = (eventCalls.A ?? []).length;
    expect(store.selectedProjectDetail).toBeNull();
    h.prefs.app.locale = 'en-US';
    await flush();
    expect((eventCalls.A ?? []).length).toBeGreaterThan(before); // 之前用例遗留的 store 也会响应全局语言变化
    eventCalls.A!.at(-1)!.resolve({ data: [{ eventId: 'a1', startTime: 1, endTime: 2, track: '1' }] });
    await flush();
    expect(store.timelineEvents.map((e: any) => e.eventId)).toEqual(['a1']);
  });
});

describe('F8 释放与恢复', () => {
  it('disposeRealtime 断开所有 WS 并取消批量同步；resumeRealtime 重新建连', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    for (const d of detailCalls.A!) d.resolve({ data: { projectId: 'A', projectStatus: 'EXECUTING', business: 'X' } });
    await flush();
    store.disposeRealtime();
    for (const k of ['event', 'water', 'job', 'pool']) {
      expect(wsInstances[k]!.disconnect).toHaveBeenCalled();
    }
    wsInstances.event!.connect.mockClear();
    const p = store.resumeRealtime();
    await flush();
    for (const d of detailCalls.A!.slice(1)) d.resolve({ data: { projectId: 'A', projectStatus: 'EXECUTING', business: 'X' } });
    await p;
    await flush();
    expect(wsInstances.event!.connect).toHaveBeenCalledWith('A', expect.any(Function));
  });

  it('$reset（登出）清空选中、取消定时器、断开连接', async () => {
    const store = setup();
    store.selectProject('A');
    await flush();
    store.batchUpdateTimelineEvents([{ eventId: 'a1' } as any]);
    store.$reset();
    await vi.advanceTimersByTimeAsync(1000);
    expect(batchCalls).toHaveLength(0);
    expect(store.selectedProject).toBeNull();
    expect(wsInstances.pool!.disconnect).toHaveBeenCalled();
  });
});
