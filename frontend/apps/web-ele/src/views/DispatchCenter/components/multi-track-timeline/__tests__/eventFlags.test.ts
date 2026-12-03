import { describe, expect, it } from 'vitest';

import {
  applyEventFlags,
  extractEventFlags,
  resolveCancelDominanceTarget,
  resolveScreenDominance,
} from '../eventFlags';

describe('extractEventFlags', () => {
  it('提取三个字段，保留 null topicId', () => {
    expect(
      extractEventFlags({
        eventId: '1',
        screenDominance: true,
        screenDominanceTopicId: null,
        deviceShortage: false,
        other: 1,
      }),
    ).toEqual({ screenDominance: true, screenDominanceTopicId: null, deviceShortage: false });
  });
  it('字段全缺 → undefined', () => {
    expect(extractEventFlags({ eventId: '1' })).toBeUndefined();
  });
  it('只含部分字段', () => {
    expect(extractEventFlags({ deviceShortage: true })).toEqual({ deviceShortage: true });
  });
});

describe('applyEventFlags（WS → 事件列表）', () => {
  it('有变化才写入并返回 true；无变化返回 false', () => {
    const events: any[] = [
      { eventId: 'a', screenDominance: false },
      { eventId: 'b' },
    ];
    const map = new Map([
      ['a', { screenDominance: true, screenDominanceTopicId: 't1', deviceShortage: true }],
    ]);
    expect(applyEventFlags(events, map)).toBe(true);
    expect(events[0]).toMatchObject({
      screenDominance: true,
      screenDominanceTopicId: 't1',
      deviceShortage: true,
    });
    expect(events[1]).toEqual({ eventId: 'b' });
    expect(applyEventFlags(events, map)).toBe(false);
  });
  it('霸屏结束：true → false 并清掉 topicId', () => {
    const events: any[] = [{ eventId: 'a', screenDominance: true, screenDominanceTopicId: 't1' }];
    applyEventFlags(events, new Map([['a', { screenDominance: false, screenDominanceTopicId: null }]]));
    expect(events[0].screenDominance).toBe(false);
    expect(events[0].screenDominanceTopicId).toBeNull();
  });
});

describe('resolveScreenDominance', () => {
  it('WS 优先于事件列表字段', () => {
    const r = resolveScreenDominance(
      new Map([['e', { screenDominance: false }]]),
      [{ eventId: 'e', screenDominance: true, screenDominanceTopicId: 't' } as any],
      'e',
    );
    expect(r).toEqual({ active: false, topicId: null });
  });
  it('无 WS 时回退事件列表', () => {
    expect(
      resolveScreenDominance(new Map(), [
        { eventId: 'e', screenDominance: true, screenDominanceTopicId: 't9' } as any,
      ], 'e'),
    ).toEqual({ active: true, topicId: 't9' });
  });
  it('霸屏中但 topicId 为 null → 事件级（topicId null）', () => {
    expect(
      resolveScreenDominance(new Map([['e', { screenDominance: true, screenDominanceTopicId: null }]]), [], 'e'),
    ).toEqual({ active: true, topicId: null });
  });
  it('未霸屏时忽略残留 topicId；未知事件 / 无 eventId → 未霸屏', () => {
    expect(
      resolveScreenDominance(new Map([['e', { screenDominance: false, screenDominanceTopicId: 't' }]]), [], 'e'),
    ).toEqual({ active: false, topicId: null });
    expect(resolveScreenDominance(new Map(), [], 'zz')).toEqual({ active: false, topicId: null });
    expect(resolveScreenDominance(new Map(), [], undefined)).toEqual({ active: false, topicId: null });
  });
});

describe('resolveCancelDominanceTarget（取消霸屏按钮与目标）', () => {
  const topics = [
    { id: 't1', name: '话题一' },
    { id: 't2', name: '话题二' },
  ];
  it('后端霸屏中且有 topicId → 按钮可见，目标为该话题', () => {
    expect(
      resolveCancelDominanceTarget({ active: true, topicId: 't2' }, null, topics),
    ).toEqual({ visible: true, topic: topics[1] });
  });
  it('后端霸屏中 topicId 为 null → 事件级（topic=null）；有冷却话题时仍以后端为准', () => {
    expect(
      resolveCancelDominanceTarget({ active: true, topicId: null }, null, topics),
    ).toEqual({ visible: true, topic: null });
    expect(
      resolveCancelDominanceTarget({ active: true, topicId: null }, 't1', topics),
    ).toEqual({ visible: true, topic: null });
  });
  it('后端 topicId 不在话题列表 → 事件级', () => {
    expect(
      resolveCancelDominanceTarget({ active: true, topicId: 'gone' }, null, topics),
    ).toEqual({ visible: true, topic: null });
  });
  it('后端未霸屏但冷却中（刚触发、WS 尚未推送）→ 辅助显示，目标为冷却话题', () => {
    expect(
      resolveCancelDominanceTarget({ active: false, topicId: null }, 't1', topics),
    ).toEqual({ visible: true, topic: topics[0] });
  });
  it('既未霸屏也无冷却 → 不显示', () => {
    expect(
      resolveCancelDominanceTarget({ active: false, topicId: null }, null, topics),
    ).toEqual({ visible: false, topic: null });
  });
});
