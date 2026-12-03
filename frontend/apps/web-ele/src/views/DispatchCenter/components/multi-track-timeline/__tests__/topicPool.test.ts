import { describe, expect, it } from 'vitest';

import type { TopicItem } from '../types/event-form';

import {
  calcDuplicateRate,
  calcTagMatch,
  deleteTopicTemplate,
  duplicateWarnPercent,
  instantiateTemplate,
  loadTopicTemplates,
  saveTopicTemplate,
  topicMatchesKeyword,
} from '../topicPool';

const mem = () => {
  const m = new Map<string, string>();
  return {
    getItem: (k: string) => m.get(k) ?? null,
    setItem: (k: string, v: string) => void m.set(k, v),
  };
};
const topic = (id: string, name: string, content = '', completed = 5) =>
  ({ completed, id, name, percentage: 50, presetTopicPoolContent: content }) as TopicItem;

describe('重复率（提示而非拦截）', () => {
  it('有效行 ≤ 1 → null', () => {
    expect(calcDuplicateRate('')).toBeNull();
    expect(calcDuplicateRate('a\n\n  ')).toBeNull();
  });
  it('最大重复行占比', () => {
    expect(calcDuplicateRate('a\na\na\na\nb')).toBeCloseTo(0.8);
    expect(calcDuplicateRate('a\nb\nc\nd')).toBeCloseTo(0.25);
  });
  it('≥ 80% 才给出提示百分比', () => {
    expect(duplicateWarnPercent('a\na\na\na\nb')).toBe(80);
    expect(duplicateWarnPercent('a\na\nb\nc')).toBeNull();
    expect(duplicateWarnPercent('a\na')).toBe(100);
  });
});

describe('calcTagMatch', () => {
  const devices = [
    { deviceId: '1', deviceTagList: ['美国', 'A'] },
    { deviceId: '2', deviceTagList: ['日本'] },
    { deviceId: '3', deviceTagList: [] },
    { deviceId: '4' },
  ];
  it('无标签 → null（显示 —）', () => {
    expect(calcTagMatch(devices, [])).toBeNull();
  });
  it('全池范围：台数与占比', () => {
    expect(calcTagMatch(devices, ['美国', '日本'])).toEqual({ matched: 2, percent: 50, total: 4 });
    expect(calcTagMatch(devices, ['火星'])).toEqual({ matched: 0, percent: 0, total: 4 });
  });
  it('限定设备 ID 范围', () => {
    expect(calcTagMatch(devices, ['美国'], ['1', '2'])).toEqual({ matched: 1, percent: 50, total: 2 });
  });
  it('范围内无设备数据 → null', () => {
    expect(calcTagMatch(devices, ['美国'], ['99'])).toBeNull();
    expect(calcTagMatch([], ['美国'])).toBeNull();
  });
  it('占比保留一位小数', () => {
    const d = [
      { deviceId: 'a', deviceTagList: ['x'] },
      { deviceId: 'b' },
      { deviceId: 'c' },
    ];
    expect(calcTagMatch(d, ['x'])!.percent).toBe(33.3);
  });
});

describe('topicMatchesKeyword', () => {
  const t = topic('1', 'Hello 话题', '欢迎来到直播间\nNice');
  it('话题名 / 内容 / 大小写', () => {
    expect(topicMatchesKeyword(t, 'hello')).toBe(true);
    expect(topicMatchesKeyword(t, '直播间')).toBe(true);
    expect(topicMatchesKeyword(t, 'NICE')).toBe(true);
    expect(topicMatchesKeyword(t, 'zzz')).toBe(false);
    expect(topicMatchesKeyword(t, '   ')).toBe(true);
  });
});

describe('话题池模板（localStorage，按项目隔离）', () => {
  it('保存 → 读取；进度清零；同名覆盖', () => {
    const s = mem();
    expect(saveTopicTemplate(s, 'P1', '模板A', [topic('1', 'a', 'x', 9)], 1000)).toBe(true);
    expect(saveTopicTemplate(s, 'P1', '模板A', [topic('2', 'b')], 2000)).toBe(true);
    const list = loadTopicTemplates(s, 'P1');
    expect(list).toHaveLength(1);
    expect(list[0]!.topics[0]!.name).toBe('b');
    expect(list[0]!.topics[0]!.completed).toBe(0);
  });
  it('按项目隔离', () => {
    const s = mem();
    saveTopicTemplate(s, 'P1', 't', [topic('1', 'a')]);
    expect(loadTopicTemplates(s, 'P2')).toEqual([]);
    expect(loadTopicTemplates(s, 'P1')).toHaveLength(1);
  });
  it('空名称 / 空话题 / 无项目 / 无存储 → 失败', () => {
    const s = mem();
    expect(saveTopicTemplate(s, 'P1', '  ', [topic('1', 'a')])).toBe(false);
    expect(saveTopicTemplate(s, 'P1', 'n', [])).toBe(false);
    expect(saveTopicTemplate(s, null, 'n', [topic('1', 'a')])).toBe(false);
    expect(saveTopicTemplate(undefined, 'P1', 'n', [topic('1', 'a')])).toBe(false);
  });
  it('存储抛错（配额满）返回 false 不崩溃', () => {
    const bad = { getItem: () => null, setItem: () => { throw new Error('quota'); } };
    expect(saveTopicTemplate(bad, 'P1', 'n', [topic('1', 'a')])).toBe(false);
  });
  it('损坏数据读取为空', () => {
    const s = mem();
    s.setItem('dispatch-topic-pool-templates:P1', '{bad');
    expect(loadTopicTemplates(s, 'P1')).toEqual([]);
  });
  it('删除；实例化生成新 id', () => {
    const s = mem();
    saveTopicTemplate(s, 'P1', 'n', [topic('1', 'a'), topic('2', 'b')], 5);
    const [tpl] = loadTopicTemplates(s, 'P1');
    let i = 0;
    const out = instantiateTemplate(tpl!, () => `new-${i++}`);
    expect(out.map((x) => x.id)).toEqual(['new-0', 'new-1']);
    deleteTopicTemplate(s, 'P1', tpl!.id);
    expect(loadTopicTemplates(s, 'P1')).toEqual([]);
  });
});
