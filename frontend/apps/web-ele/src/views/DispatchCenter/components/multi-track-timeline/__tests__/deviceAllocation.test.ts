import { describe, expect, it } from 'vitest';

import { resolveAllocation } from '../deviceAllocation';

describe('resolveAllocation（仅 deviceShortage===true 才 short）', () => {
  it('爬坡中：实际 < 计划但 deviceShortage 非 true → 不警告', () => {
    expect(resolveAllocation({ totalDevices: 10, executedDeviceCount: 10 }, 7)).toEqual({
      actual: 7,
      total: 10,
      short: false,
    });
    expect(
      resolveAllocation({ totalDevices: 10, executedDeviceCount: 7, deviceShortage: false }, 7)
        ?.short,
    ).toBe(false);
  });
  it('deviceShortage===true → short，X/N 取实时值', () => {
    expect(
      resolveAllocation({ totalDevices: 10, executedDeviceCount: 10, deviceShortage: true }, 7),
    ).toEqual({ actual: 7, total: 10, short: true });
  });
  it('实时 shortage 优先于事件字段', () => {
    expect(
      resolveAllocation({ totalDevices: 5, executedDeviceCount: 3, deviceShortage: false }, 3, true)
        ?.short,
    ).toBe(true);
    expect(
      resolveAllocation({ totalDevices: 5, executedDeviceCount: 3, deviceShortage: true }, 3, false)
        ?.short,
    ).toBe(false);
  });
  it('足额且无 shortage 不告警（回退事件字段）', () => {
    expect(resolveAllocation({ totalDevices: 5, executedDeviceCount: 5 })).toEqual({
      actual: 5,
      total: 5,
      short: false,
    });
  });
  it('PL 类取 contentCount 为 N', () => {
    expect(
      resolveAllocation(
        { taskCategory: 'PL', contentCount: 8, totalDevices: 2, deviceShortage: true },
        3,
      ),
    ).toMatchObject({ total: 8, actual: 3, short: true });
  });
  it('缺字段返回 null', () => {
    expect(resolveAllocation({ totalDevices: 5 })).toBeNull();
    expect(resolveAllocation({ executedDeviceCount: 5 })).toBeNull();
  });
});
