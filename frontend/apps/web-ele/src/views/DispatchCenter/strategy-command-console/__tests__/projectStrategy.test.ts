import { describe, expect, it } from 'vitest';

import {
  diffFromProject,
  normalizeProjectStrategy,
  projectDefaultsForEvent,
  resolveNewEventDefaults,
} from '../projectStrategy';

describe('normalizeProjectStrategy', () => {
  it('空 / 非对象 → {}', () => {
    expect(normalizeProjectStrategy(null)).toEqual({});
    expect(normalizeProjectStrategy('x')).toEqual({});
    expect(normalizeProjectStrategy([])).toEqual({});
  });
  it('平铺字段：只保留已知字段', () => {
    expect(
      normalizeProjectStrategy({ actionFailureRate: 30, foo: 1, entryRhythm: 'LINEAR' }),
    ).toEqual({ actionFailureRate: 30, entryRhythm: 'LINEAR' });
  });
  it('分组字段被拍平，平铺优先', () => {
    const r = normalizeProjectStrategy({
      behaviorStrategy: { entryRhythm: 'A', exitRhythm: 'B' },
      riskStrategy: { actionFailureRate: 10, deviceExclusion: false },
      exitRhythm: 'C',
    });
    expect(r).toEqual({
      actionFailureRate: 10,
      deviceExclusion: false,
      entryRhythm: 'A',
      exitRhythm: 'C',
    });
  });
  it('dynamicResponse 仅保留已有三个字段', () => {
    const r = normalizeProjectStrategy({
      dynamicResponse: { maxDevices: 50, monitorMetric: 'x', zzz: 1 },
    });
    expect(r.dynamicResponse).toEqual({
      adjustmentIntervalSeconds: null,
      maxDevices: 50,
      monitorMetric: 'x',
    });
  });
});

describe('resolveNewEventDefaults', () => {
  it('无项目策略 → 回退 event-form-defaults 常量', () => {
    expect(resolveNewEventDefaults(null)).toEqual({
      actionFailureRate: 20,
      blockStrategy: 'GLOBAL_PAUSE',
      deviceExclusion: true,
      operationFrequency: 'MED_FREQ',
    });
  });
  it('项目策略覆盖常量，未提供的字段保持常量', () => {
    const r = resolveNewEventDefaults({ actionFailureRate: 35, entryRhythm: 'LINEAR' });
    expect(r.actionFailureRate).toBe(35);
    expect(r.entryRhythm).toBe('LINEAR');
    expect(r.blockStrategy).toBe('GLOBAL_PAUSE');
  });
});

describe('diffFromProject（覆盖项）', () => {
  const project = { actionFailureRate: 30, entryRhythm: 'LINEAR' };
  it('与项目默认一致 → 无覆盖项', () => {
    expect(
      diffFromProject({ actionFailureRate: 30, entryRhythm: 'LINEAR' }, project),
    ).toEqual([]);
  });
  it('事件字段缺省视为取项目默认，不算覆盖', () => {
    expect(diffFromProject({}, project)).toEqual([]);
  });
  it('不同的字段列为覆盖项', () => {
    expect(
      diffFromProject({ actionFailureRate: 50, blockStrategy: 'X', entryRhythm: 'LINEAR' }, project),
    ).toEqual(['actionFailureRate', 'blockStrategy']);
  });
  it('无项目策略时与常量/Section 兜底比较', () => {
    expect(diffFromProject({ actionFailureRate: 20 }, null)).toEqual([]);
    expect(diffFromProject({ actionFailureRate: 21 }, null)).toEqual(['actionFailureRate']);
  });
  it('customOperationFrequency 仅 CUSTOM 时参与比较', () => {
    expect(
      diffFromProject({ customOperationFrequency: '1-2', operationFrequency: 'MED_FREQ' }, null),
    ).toEqual([]);
    expect(
      diffFromProject({ customOperationFrequency: '1-2', operationFrequency: 'CUSTOM' }, null),
    ).toEqual(['operationFrequency', 'customOperationFrequency']);
  });
  it('无事件 → []', () => {
    expect(diffFromProject(null, project)).toEqual([]);
  });
});

describe('projectDefaultsForEvent（恢复为项目默认）', () => {
  it('返回完整可回填值，恢复后覆盖项为空', () => {
    const project = { actionFailureRate: 30, deviceExclusion: false };
    const restored = projectDefaultsForEvent(project);
    expect(restored.actionFailureRate).toBe(30);
    expect(restored.deviceExclusion).toBe(false);
    expect(diffFromProject({ ...restored }, project)).toEqual([]);
  });
});
