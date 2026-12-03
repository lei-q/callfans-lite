import type { TimelineEvent } from '../types';

/**
 * timelineHelpers 纯函数单测。
 *
 * 期望值依据抽取前 index.vue 中的原实现手工推演（见各用例注释），
 * 用于保证拆分前后行为一致。
 */
import { describe, expect, it } from 'vitest';

import {
  calcPanOffsetForNow,
  calcPanOffsetForProjectStart,
  clampMenuPosition,
  computeDefaultTimelineStart,
  computeEventMaxEnd,
  computeTimeWindowEnd,
  estimateMainEventItemCount,
  estimateMenuHeight,
  formatRulerLabel,
  formatSlashDateTime,
  getEventBlockY,
  getSameTimeHighlightIds,
  hexToRgb,
  toTimestamp,
  truncateText,
} from '../timelineHelpers';

function ev(p: Partial<TimelineEvent> & { eventId: string }): TimelineEvent {
  return {
    trackId: 0,
    startTime: 0,
    endTime: 0,
    eventName: p.eventId,
    ...p,
  } as TimelineEvent;
}

describe('toTimestamp', () => {
  it('null/undefined 返回 fallback', () => {
    expect(toTimestamp(null, 5)).toBe(5);
    expect(toTimestamp(undefined, 6)).toBe(6);
  });
  it('数字原样返回，字符串按 Date 解析，非法值返回 fallback', () => {
    expect(toTimestamp(123, 0)).toBe(123);
    expect(toTimestamp('2024-01-01T00:00:00Z', 0)).toBe(
      Date.parse('2024-01-01T00:00:00Z'),
    );
    expect(toTimestamp('abc', 9)).toBe(9);
    expect(Number.isNaN(toTimestamp(undefined, Number.NaN))).toBe(true);
  });
});

describe('时间窗 / 默认起点', () => {
  it('computeDefaultTimelineStart：前推 12h 并向下对齐 5 分钟', () => {
    // (1_700_000_000_000 - 43_200_000) / 300_000 = 5_666_522.67 → floor
    expect(computeDefaultTimelineStart(1_700_000_000_000)).toBe(
      5_666_522 * 300_000,
    );
    expect(computeDefaultTimelineStart(1_700_000_000_000) % 300_000).toBe(0);
  });
  it('computeTimeWindowEnd：优先项目结束，其次开始+24h，否则 NaN', () => {
    expect(computeTimeWindowEnd(1000, 5000)).toBe(5000);
    expect(computeTimeWindowEnd(Number.NaN, 5000)).toBe(5000);
    expect(computeTimeWindowEnd(1000, Number.NaN)).toBe(1000 + 86_400_000);
    expect(Number.isNaN(computeTimeWindowEnd(Number.NaN, Number.NaN))).toBe(
      true,
    );
  });
  it('computeEventMaxEnd', () => {
    expect(computeEventMaxEnd([])).toBe(0);
    expect(computeEventMaxEnd(undefined)).toBe(0);
    expect(
      computeEventMaxEnd([{ endTime: 5 }, { endTime: 9 }, { endTime: 3 }]),
    ).toBe(9);
    expect(computeEventMaxEnd([{ endTime: 'x' as any }])).toBe(0);
  });
});

describe('视口平移目标', () => {
  it('calcPanOffsetForNow：当前时间落在视口 1/5 处', () => {
    // (1_000_000 - 0) * 0.001 - 1000/5 = 800
    expect(calcPanOffsetForNow(1_000_000, 0, 0.001, 1000)).toBe(800);
    expect(calcPanOffsetForNow(Number.NaN, 0, 0.001, 1000)).toBe(0);
  });
  it('calcPanOffsetForProjectStart：默认 1/5 处', () => {
    // abs=500, W/5=200 → 300
    expect(calcPanOffsetForProjectStart(500_000, 0, 0.001, 1000)).toBe(300);
  });
  it('calcPanOffsetForProjectStart：视口过窄时退到最小可见偏移 100', () => {
    // W=400 → W/5=80 < 100 → abs - 100 = 400
    expect(calcPanOffsetForProjectStart(500_000, 0, 0.001, 400)).toBe(400);
    expect(calcPanOffsetForProjectStart(Number.NaN, 0, 0.001, 400)).toBe(0);
  });
});

describe('时间格式化', () => {
  it('formatSlashDateTime', () => {
    expect(formatSlashDateTime(new Date(2024, 0, 5, 3, 4, 5))).toBe(
      '2024/01/05 03:04:05',
    );
    expect(
      formatSlashDateTime(new Date(2024, 11, 25, 23, 59, 59).getTime()),
    ).toBe('2024/12/25 23:59:59');
  });
  it('formatRulerLabel', () => {
    const midnight = new Date(2024, 0, 5, 0, 0, 0).getTime();
    const afternoon = new Date(2024, 0, 5, 14, 30, 0).getTime();
    // 零点 + 主刻度 >= 1min → 完整日期
    expect(formatRulerLabel(midnight, 3_600_000, 600_000)).toBe(
      '2024-01-05 00:00:00',
    );
    // 零点但主刻度 < 1min，次刻度 < 1min → 带秒
    expect(formatRulerLabel(midnight, 30_000, 5000)).toBe('00:00:00');
    expect(formatRulerLabel(afternoon, 3_600_000, 60_000)).toBe('14:30');
    expect(formatRulerLabel(afternoon, 60_000, 10_000)).toBe('14:30:00');
  });
});

describe('canvas 文本 / 颜色', () => {
  const ctx = { measureText: (s: string) => ({ width: s.length * 10 }) } as any;
  it('truncateText', () => {
    expect(truncateText(ctx, 'hello', 100)).toBe('hello');
    expect(truncateText(ctx, 'hello', 0)).toBe('');
    // 'hello world' 11 字符超 55：最多 4 字符 + 省略号(5*10=50 ≤ 55)
    expect(truncateText(ctx, 'hello world', 55)).toBe('hell…');
    expect(truncateText(ctx, 'abc', 15)).toBe('…');
  });
  it('hexToRgb', () => {
    expect(hexToRgb('#ff8000')).toEqual([255, 128, 0]);
    expect(hexToRgb('#FFFFFF')).toEqual([255, 255, 255]);
    expect(hexToRgb('red')).toBeNull();
    expect(hexToRgb('#fff')).toBeNull();
  });
});

describe('事件几何 / 高亮', () => {
  it('getEventBlockY：主事件垂直居中，子事件贴父事件底部', () => {
    const parent = ev({ eventId: 'p' });
    const sub = ev({ eventId: 's', parentId: 'p' });
    const orphan = ev({ eventId: 'o', parentId: 'none' });
    // 主：100 + (58-38)/2
    expect(getEventBlockY(parent, 100, 38, [parent, sub])).toBe(110);
    // 子：parentY=110，+38-18
    expect(getEventBlockY(sub, 100, 18, [parent, sub])).toBe(130);
    // 找不到父事件：100+(58-18)/2=120 → +20
    expect(getEventBlockY(orphan, 100, 18, [orphan])).toBe(140);
  });
  it('getSameTimeHighlightIds：不同轨道起止对齐的事件被高亮，同轨道主事件不参与', () => {
    const a = ev({ eventId: 'a', trackId: 1, startTime: 100, endTime: 200 });
    const b = ev({ eventId: 'b', trackId: 2, startTime: 200, endTime: 300 }); // 与 a.end 对齐
    const c = ev({ eventId: 'c', trackId: 1, startTime: 200, endTime: 300 }); // 同轨道主事件
    const d = ev({ eventId: 'd', trackId: 3, startTime: 150, endTime: 250 }); // 无对齐
    const e = ev({ eventId: 'e', trackId: 4, startTime: 100, endTime: 120 }); // 起点相同
    const ids = getSameTimeHighlightIds([a, b, c, d, e], 'a');
    expect([...ids].sort()).toEqual(['b', 'e']);
    expect(getSameTimeHighlightIds([a, b], 'zzz').size).toBe(0);
    expect(getSameTimeHighlightIds([a, b], null).size).toBe(0);
  });
});

describe('右键菜单位置', () => {
  it('estimateMainEventItemCount（沿用原行为：非编辑模式恒为 1）', () => {
    expect(estimateMainEventItemCount('NOT_STARTED', true)).toBe(5);
    expect(estimateMainEventItemCount('PAUSED', true)).toBe(5);
    expect(estimateMainEventItemCount('STARTED', true)).toBe(6);
    expect(estimateMainEventItemCount('FINISHED', true)).toBe(1);
    expect(estimateMainEventItemCount('NOT_STARTED', false)).toBe(1);
  });
  it('estimateMenuHeight', () => {
    expect(estimateMenuHeight(5)).toBe(188);
    expect(estimateMenuHeight(1)).toBe(44);
  });
  it('clampMenuPosition', () => {
    expect(clampMenuPosition(100, 100, 200, 1024, 768)).toEqual({
      x: 100,
      y: 100,
    });
    expect(clampMenuPosition(1000, 700, 200, 1024, 768)).toEqual({
      x: 864,
      y: 568,
    });
    expect(clampMenuPosition(10, 10, 2000, 100, 100)).toEqual({ x: 0, y: 0 });
  });
});
