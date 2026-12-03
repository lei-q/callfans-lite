/**
 * 前端节奏算法 ←→ 后端金标交叉验证。
 *
 * 期望值来自后端 RhythmCalculator 的金标文件（backend/social/server/src/test/resources/rhythm/*.golden），
 * 该文件由后端 *CharacterizationTest 守护。确定性部分（defaultRounds 分档、各模式延迟数组、脉冲波大小、
 * 总时长、抖动函数）逐项比较；随机抖动本身只校验范围不变量。
 */
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

import { describe, expect, it, vi } from 'vitest';

vi.mock('@vben/locales', () => ({
  $t: (key: string) => key,
}));

import {
  calcConcurrencyByMode,
  contentDelays,
  contentTotalDurationSec,
  defaultDurationMinutes,
  getDefaultRounds,
  pulseJitteredSize,
  pulseWaveSizes,
  type ContentRhythmLiteral,
} from '../rhythmCalculator';

// 本文件位于 frontend/apps/web-ele/src/utils/__tests__，向上 6 级到仓库根
const GOLDEN_DIR =
  resolve(
    __dirname,
    '../../../../../../backend/social/server/src/test/resources/rhythm',
  ) + '/';

function loadGolden(name: string): Map<string, string> {
  const text = readFileSync(GOLDEN_DIR + name, 'utf8');
  const map = new Map<string, string>();
  for (const line of text.split('\n')) {
    if (!line.trim()) continue;
    const idx = line.indexOf('\t');
    map.set(line.slice(0, idx), line.slice(idx + 1));
  }
  return map;
}

const contentGolden = loadGolden('content-rhythm.golden');
const entryGolden = loadGolden('entry-rhythm.golden');

function parseIntArray(raw: string): number[] {
  const inner = raw.trim().slice(1, -1).trim();
  return inner === '' ? [] : inner.split(',').map((x) => Number(x.trim()));
}

/** 金标场景名 → [后端内容节奏, params]，与 ContentRhythmCharacterizationTest.scenarios() 保持一致 */
const SCENARIOS: Record<
  string,
  [ContentRhythmLiteral | null, Record<string, unknown> | null]
> = {
  null: [null, null],
  IMMEDIATE: ['IMMEDIATE', null],
  LINEAR: ['LINEAR', null],
  'WAVE-default': ['WAVE_INCREMENT', null],
  'WAVE-r3-i7': ['WAVE_INCREMENT', { rounds: 3, waveInterval: 7 }],
  'WAVE-r50': ['WAVE_INCREMENT', { rounds: 50 }],
  'WAVE-rstr4-ineg': ['WAVE_INCREMENT', { rounds: '4', waveInterval: -1 }],
  'WAVE-rbad': ['WAVE_INCREMENT', { rounds: 'abc', waveInterval: 0 }],
  'S-novariant': ['S_LINEAR', null],
  'S-A': ['S_LINEAR', { variant: 'A' }],
  'S-B': ['S_LINEAR', { variant: 'B' }],
  'S-C': ['S_LINEAR', { variant: 'C' }],
  'S-c': ['S_LINEAR', { variant: 'c' }],
  'S-b': ['S_LINEAR', { variant: 'b' }],
  'S-x': ['S_LINEAR', { variant: 'x' }],
  'S-blank': ['S_LINEAR', { variant: '  ' }],
  'S-nonstring': ['S_LINEAR', { variant: 5 }],
};

describe('金标交叉验证：内容节奏延迟数组', () => {
  const delayKeys = [...contentGolden.keys()].filter((k) =>
    k.startsWith('delay|'),
  );

  it('金标文件已加载且包含全部场景', () => {
    expect(delayKeys.length).toBe(Object.keys(SCENARIOS).length * 60);
  });

  for (const key of delayKeys) {
    const [, name, nPart, tPart] = key.split('|') as [
      string,
      string,
      string,
      string,
    ];
    const total = Number(nPart.slice(2));
    const t = Number(tPart.slice(2));
    it(key, () => {
      const scenario = SCENARIOS[name];
      expect(scenario, `未知场景 ${name}`).toBeDefined();
      const [rhythm, params] = scenario!;
      expect(contentDelays(rhythm, params, total, t)).toEqual(
        parseIntArray(contentGolden.get(key)!),
      );
    });
  }
});

describe('金标交叉验证：默认波数分档', () => {
  it('getDefaultRounds 与后端 defaultRounds 一致', () => {
    const raw = contentGolden.get('defaultRounds')!;
    const pairs = raw.split(';').filter(Boolean);
    expect(pairs.length).toBe(16);
    for (const pair of pairs) {
      const [n, expected] = pair.split('->').map(Number) as [number, number];
      expect(getDefaultRounds(n), `N=${n}`).toBe(expected);
    }
  });
});

describe('金标交叉验证：总时长', () => {
  // 与 ContentRhythmCharacterizationTest 里的 4 个事件对应（毫秒时间戳，仅差值有意义）
  const base = Date.UTC(2026, 0, 1, 10, 0, 0);
  const events: Record<string, [null | number, null | number]> = {
    noTime: [null, null],
    withTime: [base, base + (25 * 60 + 30) * 1000],
    reversed: [base + 30 * 60 * 1000, base],
    tiny: [base, base + 20 * 1000],
  };
  const durationKeys = [...contentGolden.keys()].filter((k) =>
    k.startsWith('duration|'),
  );

  it('覆盖全部 980 个场景', () => {
    expect(durationKeys.length).toBe(980);
  });

  it('contentTotalDurationSec / defaultDurationMinutes 与后端逐项一致', () => {
    const parseNullable = (s: string): null | number =>
      s === 'null' ? null : Number(s);
    const mismatches: string[] = [];
    for (const key of durationKeys) {
      const parts = key.split('|');
      const ev = events[parts[1]!]!;
      const min = parseNullable(parts[2]!.slice('min='.length));
      const den = parseNullable(parts[3]!.slice('den='.length));
      const fire = Number(parts[4]!.slice('fire='.length));
      const actual = contentTotalDurationSec(min, den, fire, () =>
        defaultDurationMinutes(ev[0], ev[1]),
      );
      if (actual !== Number(contentGolden.get(key))) {
        mismatches.push(`${key}: ts=${actual} golden=${contentGolden.get(key)}`);
      }
    }
    expect(mismatches).toEqual([]);
  });
});

describe('金标交叉验证：脉冲波大小（等差递增）', () => {
  const pulseKeys = [...entryGolden.keys()].filter((k) =>
    k.startsWith('pulse|N='),
  );

  it('覆盖全部场景', () => {
    expect(pulseKeys.length).toBe(63);
  });

  for (const key of pulseKeys) {
    it(key, () => {
      const m = /^pulse\|N=(\d+)\|W=(\d+)\|inc=(-?\d+|null)$/.exec(key)!;
      const inc = m[3] === 'null' ? null : Number(m[3]);
      expect(pulseWaveSizes(Number(m[1]), Number(m[2]), inc)).toEqual(
        parseIntArray(entryGolden.get(key)!),
      );
    });
  }

  it('脉冲抖动函数 pulseJitteredSize 与后端一致，且落在 ±20% 范围内', () => {
    const raw = entryGolden.get('pulseJitter')!;
    for (const item of raw.split(';').filter(Boolean)) {
      const m = /^(\d+)@([\d.]+)->(\d+)$/.exec(item)!;
      const size = Number(m[1]);
      const r = Number(m[2]);
      const expected = Number(m[3]);
      expect(pulseJitteredSize(size, r), item).toBe(expected);
      expect(expected).toBeGreaterThanOrEqual(1);
      expect(expected).toBeLessThanOrEqual(Math.max(1, Math.round(size * 1.2)));
    }
  });

  it('无增量均分时：总和 = N、各波差值 ≤ 1、余数在前', () => {
    for (const [n, w] of [
      [10, 3],
      [100, 7],
      [37, 5],
    ] as const) {
      const sizes = pulseWaveSizes(n, w);
      expect(sizes.reduce((a, b) => a + b, 0)).toBe(n);
      expect(Math.max(...sizes) - Math.min(...sizes)).toBeLessThanOrEqual(1);
      expect([...sizes].sort((a, b) => b - a)).toEqual(sizes);
    }
  });
});

describe('预览模型不变量（冷却复用模型为前端独有，只校验范围）', () => {
  it('PULSE：单台只执行一次，总执行次数恒为 N，波数 = 默认分档', () => {
    for (const n of [5, 20, 80, 250, 400]) {
      const r = calcConcurrencyByMode('PULSE', n, { durationMinutes: 10 });
      expect(r.totalExecutions).toBe(n);
      expect(r.effectiveRounds).toBe(getDefaultRounds(n));
    }
  });

  it('PULSE 带等差递增：总和仍为 N，且每波至少 1 台', () => {
    const r = calcConcurrencyByMode('PULSE', 100, {
      durationMinutes: 10,
      waveOpt: { rounds: 5, waveAmplitudeIncrement: 5 },
    });
    expect(r.totalExecutions).toBe(100);
    expect(r.effectiveRounds).toBe(5);
  });

  it('IMMEDIATELY：每台一次，总数 = N', () => {
    expect(
      calcConcurrencyByMode('IMMEDIATELY', 30, { durationMinutes: 5 })
        .totalExecutions,
    ).toBe(30);
  });

  it('S_SHAPE / LINEAR：吞吐不超过理论上限 N × (⌊T/冷却⌋+1)，且 > 0', () => {
    for (const mode of ['S_SHAPE', 'LINEAR'] as const) {
      const r = calcConcurrencyByMode(mode, 10, {
        durationMinutes: 5,
        cooldownSec: 40,
      });
      expect(r.totalExecutions).toBeGreaterThan(0);
      expect(r.totalExecutions).toBeLessThanOrEqual(10 * (Math.floor(300 / 40) + 1));
    }
  });

  it('S 型默认方案为 B（与后端未指定 variant 一致）', () => {
    const def = calcConcurrencyByMode('S_SHAPE', 10, { durationMinutes: 5 });
    const b = calcConcurrencyByMode('S_SHAPE', 10, {
      durationMinutes: 5,
      sShapeVariant: 'B',
    });
    expect(def.perMinuteLog).toEqual(b.perMinuteLog);
  });
});
