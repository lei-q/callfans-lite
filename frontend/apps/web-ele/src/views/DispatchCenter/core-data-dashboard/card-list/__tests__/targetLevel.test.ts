import { describe, expect, it } from 'vitest';

import { resolveTargetLevelDisplay } from '../targetLevel';

const NOW = new Date('2026-06-01T12:00:00').getTime();

describe('resolveTargetLevelDisplay', () => {
  it('阶梯全部晚于当前时间 → 未生效，并给出最近生效时间 HH:mm', () => {
    const r = resolveTargetLevelDisplay(0, [
      { timePoint: '2026-06-01 14:30:00', waterLevel: 50 },
      { timePoint: '2026-06-01 13:05:00', waterLevel: 20 },
    ], NOW);
    expect(r).toEqual({ effective: false, nextTime: '13:05' });
  });
  it('已有生效阶梯 → 显示原值', () => {
    expect(
      resolveTargetLevelDisplay(20, [{ timePoint: '2026-06-01 11:00:00', waterLevel: 20 }], NOW),
    ).toEqual({ effective: true, value: 20 });
  });
  it('无阶梯且无值 → 未生效（无时间）', () => {
    expect(resolveTargetLevelDisplay(undefined, [], NOW)).toEqual({ effective: false });
    expect(resolveTargetLevelDisplay('', null, NOW)).toEqual({ effective: false });
  });
  it('无阶梯信息但有值（含 0）→ 不臆断，显示原值', () => {
    expect(resolveTargetLevelDisplay(0, [], NOW)).toEqual({ effective: true, value: 0 });
  });
});

describe('resolveTargetLevelDisplay 接入后端 nextWaterLevelTarget/Time', () => {
  const future = [
    { timePoint: '2026-06-01 13:05:00', waterLevel: 20 },
    { timePoint: '2026-06-01 14:30:00', waterLevel: 50 },
  ];
  it('阶梯未生效：用后端字段（时间 HH:mm + 目标），而非最早阶梯', () => {
    // 后端回落展示最近未来阶梯，raw 为 30（不是 0）；后端字段与项目详情不同，以后端为准
    const r = resolveTargetLevelDisplay(
      30,
      future,
      NOW,
      { target: 30, time: '2026-06-01 12:45:00' },
    );
    expect(r).toEqual({ effective: false, nextTime: '12:45', nextTarget: 30 });
  });
  it('后端字段只有目标无时间 → 时间回退最早阶梯', () => {
    expect(
      resolveTargetLevelDisplay(20, future, NOW, { target: 20, time: null }),
    ).toEqual({ effective: false, nextTime: '13:05', nextTarget: 20 });
  });
  it('没有后端字段 → 回退旧逻辑（仅时间）', () => {
    expect(resolveTargetLevelDisplay(0, future, NOW)).toEqual({
      effective: false,
      nextTime: '13:05',
    });
    expect(resolveTargetLevelDisplay(0, future, NOW, {})).toEqual({
      effective: false,
      nextTime: '13:05',
    });
  });
  it('已有生效阶梯：即使有未来阶梯字段也显示原值（目标 ≠ 下一阶梯）', () => {
    expect(
      resolveTargetLevelDisplay(
        20,
        [{ timePoint: '2026-06-01 11:00:00', waterLevel: 20 }, ...future],
        NOW,
        { target: 50, time: '2026-06-01 13:05:00' },
      ),
    ).toEqual({ effective: true, value: 20 });
  });
  it('无阶梯信息时不凭后端字段臆断，显示原值', () => {
    expect(
      resolveTargetLevelDisplay(30, [], NOW, { target: 30, time: '2026-06-01 13:05:00' }),
    ).toEqual({ effective: true, value: 30 });
  });
  it('时间格式非法 → 忽略该时间', () => {
    expect(
      resolveTargetLevelDisplay(0, future, NOW, { target: 9, time: 'bad' }),
    ).toEqual({ effective: false, nextTime: '13:05', nextTarget: 9 });
  });
});

