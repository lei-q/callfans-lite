import type { TopicItem } from '../types/event-form';

/**
 * eventFormValidation 差分测试：与重构前 EventFormDrawer.vue 内的原函数（_oldEventFormFns.ts）
 * 在同一输入网格上对比返回值、alert 文案与 console 输出。
 */
import { describe, expect, it, vi } from 'vitest';

import {
  buildValidationFailureMessage,
  collectSectionFailures,
  resolveCooldownSec,
  resolveDurationMinutes,
  resolveTimeRange,
  toTimestamp,
  validateContentStrategy,
} from '../eventFormValidation';
import { makeOld } from './_oldEventFormFns';

const logs: string[] = [];
vi.mock('@vben/common-ui', () => ({
  alert: (m: string) => logs.push(`alert:${m}`),
}));
vi.mock('@vben/locales', () => ({
  $t: (k: string, p?: any) => (p ? `${k}:${JSON.stringify(p)}` : k),
}));

const NOW = new Date(2030, 0, 1, 10, 0, 0).getTime();
vi.useFakeTimers({ toFake: ['Date'] });
vi.setSystemTime(NOW);
vi.spyOn(console, 'log').mockImplementation(() => {});
vi.spyOn(console, 'error').mockImplementation(() => {});

const ENTRY = [
  { name: 'S_SHAPE', content: 'S型' },
  { name: 'LINEAR', content: '线性' },
  { name: 'PULSE', content: '脉冲' },
  { name: 'IMMEDIATELY', content: '立即' },
  { name: 'OTHER', content: '其它' },
];
const FREQ = [
  { name: 'LOW', content: '低', mark: '10-20' },
  { name: 'HIGH', content: '高', mark: '3-5' },
  { name: 'BAD', content: '坏', mark: 'abc' },
];
const dictStore = {
  getDictOptions: (t: string) =>
    t === 'ENTRY_RHYTHM' ? ENTRY : t === 'OPERATION_FREQUENCY' ? FREQ : [],
};

const topic = (over: Partial<TopicItem> = {}) =>
  ({
    id: 't',
    name: '话题',
    percentage: 50,
    presetTopicPoolContent: 'a\nb\nc\n\nd',
    expansionCount: 10,
    devices: [],
    ...over,
  }) as any;

describe('toTimestamp', () => {
  it('各种格式', () => {
    expect(toTimestamp(123)).toBe(123);
    expect(toTimestamp('')).toBeNaN();
    expect(toTimestamp('456')).toBe(456);
    expect(toTimestamp('2030-01-01 10:00:00')).toBe(
      new Date('2030-01-01T10:00:00').getTime(),
    );
    expect(toTimestamp('2030-01-01T10:00:00')).toBe(
      new Date('2030-01-01T10:00:00').getTime(),
    );
  });
});

describe('时间解析与校验 与重构前一致', () => {
  const ctxCases = [
    { projectEndRaw: undefined },
    { projectEndRaw: '2030-01-01 12:00:00' },
    { projectEndRaw: NOW + 60_000 }, // 早于默认开始（now+2min）→ 用 now+7min
    {
      projectEndRaw: NOW + 3_600_000,
      eventId: 'e1',
      eventStartTime: NOW + 600_000,
    },
    { projectEndRaw: 'garbage', eventId: '', eventStartTime: 1 },
  ];
  const mergedCases: Array<Record<string, any>> = [
    {},
    { executeTimeRange: ['2030-01-01 10:10:00', '2030-01-01 10:40:00'] },
    { executeTimeRange: [NOW, NOW + 90 * 60_000] },
    { executeTimeRange: ['', ''] },
    { executeTimeRange: [NOW] },
  ];
  it('resolveTimeRange / resolveDurationMinutes', () => {
    for (const ctx of ctxCases) {
      const old = makeOld({
        dictStore,
        showContentStrategy: { value: true },
        selectedProjectDetail: { value: { endTime: ctx.projectEndRaw } },
        eventDetail: {
          value: {
            eventId: (ctx as any).eventId,
            startTime: (ctx as any).eventStartTime,
          },
        },
        alert: () => {},
        getEventSelectedDeviceIds: async () => null,
        checkDispatchLabelDeviceApi: async () => ({ data: true }),
      });
      for (const merged of mergedCases) {
        expect(resolveTimeRange(merged, ctx as any)).toEqual(
          old.resolveTimeRange(merged),
        );
        expect(resolveDurationMinutes(merged, ctx as any)).toBe(
          old.resolveDurationMinutes(merged),
        );
      }
    }
  });
  it('resolveCooldownSec', () => {
    const old = makeOld({
      dictStore,
      showContentStrategy: { value: true },
      selectedProjectDetail: { value: {} },
      eventDetail: { value: {} },
      alert: () => {},
      getEventSelectedDeviceIds: async () => null,
      checkDispatchLabelDeviceApi: async () => ({ data: true }),
    });
    const mark = (n: string) => FREQ.find((f) => f.name === n)?.mark;
    for (const merged of [
      {},
      { operationFrequency: 'LOW' },
      { operationFrequency: 'HIGH' },
      { operationFrequency: 'BAD' },
      { operationFrequency: 'LOW', customOperationFrequency: '7-9' },
      { customOperationFrequency: '0-1' },
      { customOperationFrequency: '' },
    ]) {
      expect(resolveCooldownSec(merged, mark)).toBe(
        old.resolveCooldownSec(merged),
      );
    }
    expect(resolveCooldownSec({ operationFrequency: 'HIGH' }, mark)).toBe(33);
    expect(resolveCooldownSec({}, mark)).toBe(40);
  });
});

describe('validateContentStrategy 与重构前一致', () => {
  const grid: Array<[string, Record<string, any>, TopicItem[]]> = [];
  for (const entryRhythm of [
    'S_SHAPE',
    'LINEAR',
    'PULSE',
    'IMMEDIATELY',
    'OTHER',
    'MISSING',
  ]) {
    for (const [totalDevices, interactionIntimacy] of [
      [100, 10],
      [5, 60],
      [1, 1],
      [0, 5],
      [200, 30],
    ] as const) {
      for (const topics of [
        [topic()],
        [topic({ presetTopicPoolContent: 'x', expansionCount: 1 })],
        [
          topic({ devices: [1, 2] as any }),
          topic({
            name: '',
            percentage: 30,
            devices: Array.from({ length: 50 }).fill(1) as any,
          }),
        ],
        [],
      ]) {
        grid.push([
          `${entryRhythm}/${totalDevices}/${interactionIntimacy}/${topics.length}`,
          {
            entryRhythm,
            totalDevices,
            interactionIntimacy,
            operationFrequency: 'LOW',
            executeTimeRange: [NOW + 120_000, NOW + 30 * 60_000],
          },
          topics as TopicItem[],
        ]);
      }
    }
  }
  it('网格对比（返回值 + alert 文案）', () => {
    const results = { true: 0, false: 0 };
    const selected = { value: { endTime: undefined as any } };
    const eventDetail = { value: {} as any };
    for (const showContentStrategy of [true, false]) {
      const old = makeOld({
        dictStore,
        showContentStrategy: { value: showContentStrategy },
        selectedProjectDetail: selected,
        eventDetail,
        alert: (m: string) => logs.push(`alert:${m}`),
        getEventSelectedDeviceIds: async () => null,
        checkDispatchLabelDeviceApi: async () => ({ data: true }),
      });
      for (const [, merged, topics] of grid) {
        logs.length = 0;
        const a = old.validateContentStrategy(merged, topics);
        const aLogs = [...logs];
        logs.length = 0;
        const b = validateContentStrategy(merged, topics, {
          getDictOptions: dictStore.getDictOptions,
          showContentStrategy,
          timeRangeCtx: {},
        });
        expect(b).toBe(a);
        expect(logs).toEqual(aLogs);
        results[String(a) as 'false' | 'true']++;
      }
    }
    // 网格需同时覆盖通过与失败
    expect(results.true).toBeGreaterThan(0);
    expect(results.false).toBeGreaterThan(0);
  }, 60_000);
  it('网格中包含话题内容不足与并发不足的 alert', () => {
    const msgs: string[] = [];
    for (const [, merged, topics] of grid) {
      logs.length = 0;
      validateContentStrategy(merged, topics, {
        getDictOptions: dictStore.getDictOptions,
        showContentStrategy: true,
        timeRangeCtx: {},
      });
      msgs.push(...logs);
    }
    expect(msgs.some((m) => m.includes('topicContentInsufficientHeader'))).toBe(
      true,
    );
    expect(msgs.some((m) => m.includes('concurrencyTooLow'))).toBe(true);
  }, 60_000);
});

describe('分区校验提示', () => {
  const sections = [
    { group: 'eventInfo' },
    { group: 'eventInfo' },
    { group: 'taskScript' },
    { group: 'contentStrategy' },
  ];
  it('collectSectionFailures：同组只保留最后一条', () => {
    expect(
      collectSectionFailures(sections, [false, 'x', true, 'noTopics']),
    ).toEqual([
      { group: 'eventInfo', reason: 'x' },
      { group: 'contentStrategy', reason: 'noTopics' },
    ]);
    expect(
      collectSectionFailures(sections, [true, true, undefined, true]),
    ).toEqual([]);
  });
  it('buildValidationFailureMessage', () => {
    expect(
      buildValidationFailureMessage([
        { group: 'eventInfo' },
        { group: 'contentStrategy', reason: 'editing' },
        { group: 'contentStrategy', reason: 'noTopics' },
        { group: 'taskScript' },
        { group: 'unknown' },
      ]),
    ).toBe(
      [
        'dispatchCenter.eventForm.validationFailed',
        '• dispatchCenter.eventForm.eventInfo',
        '• dispatchCenter.topic.contentStrategyEditingHint',
        '• dispatchCenter.eventForm.createAtLeastOneTopic',
        '• dispatchCenter.eventForm.taskScript',
        '• unknown',
      ].join('\n'),
    );
  });
});
