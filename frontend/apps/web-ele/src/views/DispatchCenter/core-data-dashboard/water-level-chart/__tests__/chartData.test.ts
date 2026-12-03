import { describe, expect, it } from 'vitest';

import {
  buildTargetLevelSeries,
  computeNowMarkLine,
  computeYAxisMax,
  computeZoomRange,
  formatAxisTimeLabel,
  mergeStepTimesIntoChart,
  parseChartTime,
  toMinuteKey,
} from '../chartData';
import { DARK_CHART_UI, getChartUi, LIGHT_CHART_UI } from '../chartTheme';

const T = (h: number, m: number) => new Date(2030, 0, 1, h, m, 0).getTime();

describe('时间解析/格式化', () => {
  it('parseChartTime', () => {
    expect(parseChartTime('2030-01-01 10:30:00')).toBe(T(10, 30));
    expect(parseChartTime(null)).toBeNaN();
    expect(parseChartTime('')).toBeNaN();
    expect(parseChartTime('xx')).toBeNaN();
  });
  it('formatAxisTimeLabel', () => {
    expect(formatAxisTimeLabel('2030-01-01 10:30:00')).toBe('10:30');
    expect(formatAxisTimeLabel('10:30')).toBe('10:30');
    expect(formatAxisTimeLabel('abc')).toBe('abc');
    expect(formatAxisTimeLabel(undefined)).toBe('');
  });
  it('toMinuteKey', () => {
    expect(toMinuteKey(59_999)).toBe(0);
    expect(toMinuteKey(60_000)).toBe(1);
  });
});

describe('buildTargetLevelSeries', () => {
  const dts = [
    new Date(T(10, 0)),
    new Date(T(10, 30)),
    new Date(T(11, 0)),
    null,
  ];
  it('按阶梯取不晚于该时刻的最新水位，之前为 0', () => {
    const r = buildTargetLevelSeries(
      dts,
      [
        { timePoint: '2030-01-01 10:20:00', waterLevel: 50 },
        { timePoint: '2030-01-01 10:50:00', waterLevel: 80 },
        { timePoint: 'bad', waterLevel: 1 },
      ],
      7,
    );
    expect(r).toEqual([0, 50, 80, 7]);
  });
  it('无阶梯时回退到单一水位', () => {
    expect(buildTargetLevelSeries(dts, [], 12)).toEqual([12, 12, 12, 12]);
    expect(buildTargetLevelSeries(dts, [], undefined)).toEqual([0, 0, 0, 0]);
  });
});

describe('mergeStepTimesIntoChart', () => {
  it('把不在 X 轴上的阶梯时间点并入并按时间排序，已有分钟不重复', () => {
    const r = mergeStepTimesIntoChart(
      ['2030-01-01 10:00:00', '2030-01-01 11:00:00'],
      [new Date(T(10, 0)), new Date(T(11, 0))],
      [1, 2],
      [3, 4],
      [5, 6],
      [
        { timePoint: '2030-01-01 10:30:00' },
        { timePoint: '2030-01-01 11:00:30' },
      ],
    );
    expect(r.timePoints).toEqual([
      '2030-01-01 10:00:00',
      '2030-01-01 10:30',
      '2030-01-01 11:00:00',
    ]);
    expect(r.liveData).toEqual([1, null, 2]);
    expect(r.deviceData).toEqual([3, null, 4]);
    expect(r.naturalFlowData).toEqual([5, null, 6]);
    expect(r.datetimes.map((d) => d.getTime())).toEqual([
      T(10, 0),
      T(10, 30),
      T(11, 0),
    ]);
  });
});

describe('图表参数计算', () => {
  it('computeYAxisMax', () => {
    expect(
      computeYAxisMax(10, [20, 40], [1, null, 30], undefined, [50, 2]),
    ).toBe(Math.round(50 * 1.25));
    expect(computeYAxisMax(undefined, [], [], [], [])).toBe(0);
  });
  it('computeNowMarkLine', () => {
    const now = new Date(T(10, 30));
    const d = [new Date(T(10, 0)), new Date(T(10, 20)), new Date(T(10, 40))];
    expect(computeNowMarkLine(d, now)).toEqual({
      allFuture: false,
      nowIdx: 2,
      showMarkLine: true,
    });
    expect(
      computeNowMarkLine([new Date(T(11, 0)), new Date(T(12, 0))], now)
        .showMarkLine,
    ).toBe(false);
    expect(computeNowMarkLine([new Date(T(9, 0))], now).showMarkLine).toBe(
      false,
    );
  });
  it('computeZoomRange', () => {
    expect(computeZoomRange(10, null)).toEqual({
      startPct: 0,
      endPct: 100,
      minSpanPct: 10,
    });
    const r = computeZoomRange(60, null);
    expect(r.startPct).toBe(50);
    expect(r.minSpanPct).toBeCloseTo(100 / 60);
    expect(computeZoomRange(60, { start: 12, end: 34 })).toMatchObject({
      startPct: 12,
      endPct: 34,
    });
    expect(computeZoomRange(1000, null).minSpanPct).toBe(0.5);
  });
});

describe('chartTheme', () => {
  it('按主题返回配置', () => {
    expect(getChartUi(true)).toBe(DARK_CHART_UI);
    expect(getChartUi(false)).toBe(LIGHT_CHART_UI);
    expect(DARK_CHART_UI.tooltipText).toBe('#ffffff');
  });
});
