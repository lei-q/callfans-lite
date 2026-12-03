import { describe, expect, it } from 'vitest';

import { evaluateThreshold, toNumeric } from '../threshold';

describe('toNumeric', () => {
  it('数字 / 数字字符串 / 带 % 字符串', () => {
    expect(toNumeric(3)).toBe(3);
    expect(toNumeric('84.21')).toBe(84.21);
    expect(toNumeric('12%')).toBe(12);
    expect(toNumeric('abc')).toBeNull();
    expect(toNumeric(undefined)).toBeNull();
    expect(toNumeric(Number.NaN)).toBeNull();
  });
});

describe('evaluateThreshold', () => {
  const failRate = { danger: 20, warn: 10 };
  it('高于方向：≥ 触发（边界值含）', () => {
    expect(evaluateThreshold(9.99, failRate)).toBe('normal');
    expect(evaluateThreshold(10, failRate)).toBe('warn');
    expect(evaluateThreshold('19.9', failRate)).toBe('warn');
    expect(evaluateThreshold(20, failRate)).toBe('danger');
    expect(evaluateThreshold('84.21', failRate)).toBe('danger');
  });
  it('低于方向：≤ 触发', () => {
    const t = { danger: 1, direction: 'below' as const, warn: 5 };
    expect(evaluateThreshold(6, t)).toBe('normal');
    expect(evaluateThreshold(5, t)).toBe('warn');
    expect(evaluateThreshold(0, t)).toBe('danger');
  });
  it('无阈值 / 无法解析 → normal', () => {
    expect(evaluateThreshold(100)).toBe('normal');
    expect(evaluateThreshold('x', failRate)).toBe('normal');
    expect(evaluateThreshold(30, {})).toBe('normal');
  });
  it('只配 warn', () => {
    expect(evaluateThreshold(50, { warn: 30 })).toBe('warn');
  });
});
