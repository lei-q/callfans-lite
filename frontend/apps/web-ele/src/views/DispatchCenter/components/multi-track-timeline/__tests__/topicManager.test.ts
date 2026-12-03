import type { TopicItem } from '../types/event-form';

// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  calcCooldownRemaining,
  COOLDOWN_SECONDS,
  QUEUE_JUMP_STORAGE_KEY,
  useQueueJumpCooldown,
} from '../composables/useQueueJumpCooldown';
import { adjustPercentages } from '../topicPercentage';

const t = (id: string, percentage: number) =>
  ({ id, name: id, percentage }) as TopicItem;
const pcts = (l: TopicItem[]) => l.map((x) => `${x.id}:${x.percentage}`);

describe('adjustPercentages', () => {
  it('合计未超 100：仅更新操作话题，其它引用不变', () => {
    const src = [t('A', 50), t('B', 30)];
    const r = adjustPercentages(src, 'A', 40);
    expect(pcts(r)).toEqual(['A:40', 'B:30']);
    expect(r[1]).toBe(src[1]);
  });
  it('合计超 100：其它话题同比缩放，最后一个补足余量', () => {
    // others=50, remaining=40 → B=floor(30*40/50)=24，C=40-24=16
    const r = adjustPercentages([t('A', 50), t('B', 30), t('C', 20)], 'A', 60);
    expect(pcts(r)).toEqual(['A:60', 'B:24', 'C:16']);
    expect(r.reduce((s, x) => s + x.percentage, 0)).toBe(100);
  });
  it('操作话题占满 100：其它归零', () => {
    expect(pcts(adjustPercentages([t('A', 50), t('B', 30)], 'A', 100))).toEqual(
      ['A:100', 'B:0'],
    );
  });
  it('新增模式（exceptId=null）按新合计缩放全部已有话题', () => {
    // others=100，新占比 50 → remaining=50：A=floor(60*50/100)=30, B=50-30=20
    expect(pcts(adjustPercentages([t('A', 60), t('B', 40)], null, 50))).toEqual(
      ['A:30', 'B:20'],
    );
  });
  it('其它话题合计为 0 时直接置 0', () => {
    expect(pcts(adjustPercentages([t('A', 0), t('B', 0)], 'A', 100))).toEqual([
      'A:100',
      'B:0',
    ]);
  });
});

describe('useQueueJumpCooldown', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(1_800_000_000_000);
    sessionStorage.clear();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('calcCooldownRemaining', () => {
    expect(calcCooldownRemaining(0, 0)).toBe(COOLDOWN_SECONDS);
    expect(calcCooldownRemaining(0, 29_999)).toBe(1);
    expect(calcCooldownRemaining(0, 30_000)).toBe(0);
  });

  it('startCooldown 写入 sessionStorage，倒计时结束后清理', () => {
    const c = useQueueJumpCooldown(() => 'ev1');
    c.mount();
    c.startCooldown('t1');
    expect(c.isAnyCooldown.value).toBe(true);
    expect(c.cooldownTopicIds.value.has('t1')).toBe(true);
    expect(c.queueJumpCooldownSeconds.value).toBe(COOLDOWN_SECONDS);
    expect(
      JSON.parse(sessionStorage.getItem(QUEUE_JUMP_STORAGE_KEY)!).ev1.t1,
    ).toBe(1_800_000_000_000);

    vi.advanceTimersByTime(10_000);
    expect(c.queueJumpCooldownSeconds.value).toBe(20);

    vi.advanceTimersByTime(20_500);
    expect(c.isAnyCooldown.value).toBe(false);
    // 注：到期瞬间 2s 同步轮询可能先于 tick 清掉 storage 记录，此时 lastQueuedTopicId 不会被置空
    // （沿用抽取前的行为；该值仅内部使用，不影响界面），因此这里不断言它。
    expect(
      JSON.parse(sessionStorage.getItem(QUEUE_JUMP_STORAGE_KEY)!).ev1,
    ).toEqual({});
    c.unmount();
  });

  it('没有 eventId 时不启动冷却', () => {
    const c = useQueueJumpCooldown(() => undefined);
    c.mount();
    c.startCooldown('t1');
    expect(c.isAnyCooldown.value).toBe(false);
    c.unmount();
  });

  it('clearCooldown（取消霸屏）立即清除', () => {
    const c = useQueueJumpCooldown(() => 'ev1');
    c.mount();
    c.startCooldown('t1');
    c.clearCooldown('t1');
    expect(c.isAnyCooldown.value).toBe(false);
    expect(
      JSON.parse(sessionStorage.getItem(QUEUE_JUMP_STORAGE_KEY)!).ev1,
    ).toEqual({});
    c.unmount();
  });

  it('mount 恢复未过期冷却；2s 轮询同步其它实例的新冷却；unmount 清空', () => {
    sessionStorage.setItem(
      QUEUE_JUMP_STORAGE_KEY,
      JSON.stringify({
        ev1: {
          old: 1_800_000_000_000 - 5000,
          expired: 1_800_000_000_000 - 99_000,
        },
      }),
    );
    const c = useQueueJumpCooldown(() => 'ev1');
    c.mount();
    expect(c.cooldownRemaining.old).toBe(25);
    expect(c.cooldownRemaining.expired).toBeUndefined();
    expect(c.lastQueuedTopicId.value).toBe('old');

    // 其它实例写入新的冷却
    const all = JSON.parse(sessionStorage.getItem(QUEUE_JUMP_STORAGE_KEY)!);
    all.ev1.other = Date.now();
    sessionStorage.setItem(QUEUE_JUMP_STORAGE_KEY, JSON.stringify(all));
    vi.advanceTimersByTime(2100);
    expect(c.cooldownRemaining.other).toBeGreaterThan(0);

    c.unmount();
    expect(Object.keys(c.cooldownRemaining)).toHaveLength(0);
    expect(c.lastQueuedTopicId.value).toBeNull();
  });
});

import { normalizeTo100 } from '../topicPercentage';

describe('normalizeTo100（F12：增删话题后总和恒为 100）', () => {
  const sum = (l: TopicItem[]) => l.reduce((s, x) => s + x.percentage, 0);

  it('删除一个话题后按比例归一，余数给最大项', () => {
    // 删除 C(20) 后 A:50 B:30 → 合计 80；×100/80：A=62.5→62, B=37.5→37，余 1 给最大项 A
    const r = normalizeTo100([t('A', 50), t('B', 30)]);
    expect(pcts(r)).toEqual(['A:63', 'B:37']);
    expect(sum(r)).toBe(100);
  });
  it('已是 100 → 引用不变', () => {
    const src = [t('A', 60), t('B', 40)];
    const r = normalizeTo100(src);
    expect(r[0]).toBe(src[0]);
    expect(r[1]).toBe(src[1]);
  });
  it('只剩一个话题 → 100；空列表 → 空', () => {
    expect(pcts(normalizeTo100([t('A', 30)]))).toEqual(['A:100']);
    expect(normalizeTo100([])).toEqual([]);
  });
  it('全部为 0 → 均分，余数给靠前者', () => {
    const r = normalizeTo100([t('A', 0), t('B', 0), t('C', 0)]);
    expect(pcts(r)).toEqual(['A:34', 'B:33', 'C:33']);
    expect(sum(r)).toBe(100);
  });
  it('新增话题（pinned）保持其占比，其余补足到 100', () => {
    // 新话题 N=30；其余 A:40 B:20（合计 60）需补到 70：A=floor(40*70/60)=46, B=floor(20*70/60)=23，余 1 给 A
    const r = normalizeTo100([t('A', 40), t('B', 20), t('N', 30)], 'N');
    expect(pcts(r)).toEqual(['A:47', 'B:23', 'N:30']);
    expect(sum(r)).toBe(100);
  });
  it('新增话题占满 100：其余归零', () => {
    const r = normalizeTo100([t('A', 40), t('N', 100)], 'N');
    expect(pcts(r)).toEqual(['A:0', 'N:100']);
  });
  it('新增时其余合计为 0：补足额均分给其余', () => {
    const r = normalizeTo100([t('A', 0), t('B', 0), t('N', 40)], 'N');
    expect(pcts(r)).toEqual(['A:30', 'B:30', 'N:40']);
  });
  it('随机性质：总和恒 100、均为非负整数', () => {
    let seed = 7;
    const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
    for (let k = 0; k < 300; k++) {
      const n = 1 + Math.floor(rnd() * 7);
      const list = Array.from({ length: n }, (_, i) => t(`T${i}`, Math.floor(rnd() * 90)));
      const pin = rnd() > 0.5 ? `T${Math.floor(rnd() * n)}` : null;
      const r = normalizeTo100(list, pin);
      expect(sum(r)).toBe(100);
      expect(r.every((x) => Number.isInteger(x.percentage) && x.percentage >= 0)).toBe(true);
    }
  });
});
