import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { useDevicePoolWebSocket } from '../useDevicePoolWebSocket';
import { useEventWebSocket } from '../useEventWebSocket';
import { useJobTaskWebSocket } from '../useJobTaskWebSocket';
import { useRemoteControlWebSocket } from '../useRemoteControlWebSocket';
import { useWaterLevelWebSocket } from '../useWaterLevelWebSocket';
import { calcBackoffDelay } from '../wsBackoff';

vi.mock('@vben/preferences', () => ({
  preferences: { app: { locale: 'zh-CN' } },
}));

class FakeWS {
  static instances: FakeWS[] = [];
  static CONNECTING = 0;
  static OPEN = 1;
  static CLOSING = 2;
  static CLOSED = 3;
  readyState = 0;
  onopen: any = null;
  onclose: any = null;
  onmessage: any = null;
  onerror: any = null;
  sent: string[] = [];
  constructor(public url: string) {
    FakeWS.instances.push(this);
  }
  close() {
    this.readyState = 3;
  }
  send(d: string) {
    this.sent.push(d);
  }
  // 测试辅助
  open() {
    this.readyState = 1;
    this.onopen?.({});
  }
  drop() {
    this.readyState = 3;
    this.onclose?.({ code: 1006 });
  }
}

beforeEach(() => {
  FakeWS.instances = [];
  vi.useFakeTimers();
  vi.spyOn(Math, 'random').mockReturnValue(0.5); // jitter 系数 = 1
  (globalThis as any).WebSocket = FakeWS;
  vi.spyOn(console, 'error').mockImplementation(() => {});
  vi.spyOn(console, 'warn').mockImplementation(() => {});
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe('calcBackoffDelay', () => {
  it('指数增长并以 30s 封顶（无抖动）', () => {
    const r = () => 0.5;
    const seq = [0, 1, 2, 3, 4, 5, 6, 10].map((n) =>
      calcBackoffDelay(n, { random: r }),
    );
    expect(seq).toEqual([1000, 2000, 4000, 8000, 16_000, 30_000, 30_000, 30_000]);
  });
  it('抖动在 ±20% 内且不超过上限', () => {
    expect(calcBackoffDelay(2, { random: () => 0 })).toBe(3200);
    expect(calcBackoffDelay(2, { random: () => 1 })).toBe(4800);
    expect(calcBackoffDelay(9, { random: () => 1 })).toBe(30_000);
  });
});

type Case = [string, () => { connect: () => void; disconnect: () => void }];
const cases: Case[] = [
  [
    'event',
    () => {
      const w = useEventWebSocket();
      return { connect: () => w.connect('p1', () => {}), disconnect: w.disconnect };
    },
  ],
  [
    'jobTask',
    () => {
      const w = useJobTaskWebSocket();
      return { connect: () => w.connect('p1', () => {}), disconnect: w.disconnect };
    },
  ],
  [
    'waterLevel',
    () => {
      const w = useWaterLevelWebSocket();
      return { connect: () => w.connect('p1', () => {}), disconnect: w.disconnect };
    },
  ],
  [
    'remoteControl',
    () => {
      const w = useRemoteControlWebSocket();
      return {
        connect: () => w.connect('p1', 'zh-CN', () => {}),
        disconnect: w.disconnect,
      };
    },
  ],
  [
    'devicePool',
    () => {
      const w = useDevicePoolWebSocket();
      return {
        connect: () => w.connect('p1', null, () => {}),
        disconnect: w.disconnect,
      };
    },
  ],
];

describe.each(cases)('%s WS 重连退避', (_name, make) => {
  it('连续失败时间隔递增（不再恒为 1 秒），成功 onopen 后清零', () => {
    const w = make();
    w.connect();
    const last = () => FakeWS.instances.at(-1)!;
    expect(FakeWS.instances).toHaveLength(1);

    // 第 1 次失败 → ~1s 后重连
    last().drop();
    vi.advanceTimersByTime(900);
    expect(FakeWS.instances).toHaveLength(1);
    vi.advanceTimersByTime(1200);
    expect(FakeWS.instances).toHaveLength(2);

    // 第 2 次失败 → ~2s（devicePool 含 0~1s 随机抖动，取 mock 0.5 → 500ms）
    last().drop();
    vi.advanceTimersByTime(1000);
    expect(FakeWS.instances).toHaveLength(2); // 旧缺陷：此时已又重连成第 3 个
    vi.advanceTimersByTime(2000);
    expect(FakeWS.instances).toHaveLength(3);

    // 第 3 次失败 → ~4s
    last().drop();
    vi.advanceTimersByTime(2500);
    expect(FakeWS.instances).toHaveLength(3);
    vi.advanceTimersByTime(2500);
    expect(FakeWS.instances).toHaveLength(4);

    // 连接成功 → 计数清零，再失败回到 ~1s
    last().open();
    last().drop();
    vi.advanceTimersByTime(1600);
    expect(FakeWS.instances).toHaveLength(5);
    w.disconnect();
  });

  it('主动 disconnect 后不再重连', () => {
    const w = make();
    w.connect();
    FakeWS.instances.at(-1)!.drop();
    w.disconnect();
    vi.advanceTimersByTime(60_000);
    expect(FakeWS.instances).toHaveLength(1);
  });
});
