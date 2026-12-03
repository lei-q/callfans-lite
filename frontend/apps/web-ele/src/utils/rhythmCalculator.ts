/**
 * 并发节奏模拟工具 rhythmCalculator.ts
 *
 * 模型：
 *   - 设备执行一次后进入冷却（默认 40s = 30s 基础操作 + 10s 动态频率）
 *   - S 型 / 线性：冷却结束后可重新投入使用，持续复用到总时长结束
 *   - 立即执行：每台仅执行一次，执行完生命周期结束
 *   - 脉冲：固定 W 波，每波发放 N/W 台，发完即止，不为凑速率补波
 *
 * 产出：总执行次数 ÷ 总时长（分钟）= 每分钟可用设备数
 *
 * 与后端对齐（以后端为准）：
 *   「节奏公式」——默认波数分档、S 型 / 线性 / 立即 / 脉冲的延迟与波大小、总时长推导——
 *   与后端 RhythmCalculator（backend/social/server/.../dispatch/rhythm/RhythmCalculator.java）逐项等价，
 *   取整方式一致（Java Math.round == JS Math.round；Java (int) 截断 == Math.trunc），
 *   由 __tests__/rhythmCalculator.golden.test.ts 对照后端金标文件逐项校验。
 *   后端没有对应实现、仅用于前端预览的部分：冷却复用模型（scheduleExecutions / maxCapacityExecutions /
 *   checkCapacity 容量校验），它只影响「提交前的容量预检」，不随请求提交给后端。
 *   后端脉冲入场的 ±20% 随机抖动无法在确定性预览里复现，预览按「无抖动的期望分配」展示。
 */

import { $t } from '@vben/locales';

export interface EntryMode {
  type: 'S_SHAPE' | 'LINEAR' | 'PULSE' | 'IMMEDIATELY';
}
export type EntryModeLiteral = 'S_SHAPE' | 'LINEAR' | 'PULSE' | 'IMMEDIATELY';

/** S 型入场方案：A 末秒补发 / B 归一化（默认）/ C 高陡峭度 */
export type SShapeVariant = 'A' | 'B' | 'C';

/** 默认冷却时间（秒）= 30 基础操作 + 10 动态频率 */
export const DEFAULT_COOLDOWN_SEC = 40;
/** 默认执行总时长（分钟）；与后端 ContentScheduleService.defaultDurationMinutes 无事件起止时间时的缺省 10 一致 */
export const DEFAULT_DURATION_MINUTES = 10;
/** 默认波间间隔（秒） */
export const DEFAULT_WAVE_INTERVAL_SEC = 10;

export interface SimResult {
  /** 总执行次数 */
  totalExecutions: number;
  /** 每分钟可用设备数 = totalExecutions / durationMinutes */
  avgThroughputPerMinute: number;
  /** 峰值分钟的执行次数 */
  maxThroughputPerMinute: number;
  /** 逐分钟执行次数，长度 = ceil(durationMinutes) */
  perMinuteLog: number[];
  /** 单台设备平均执行次数 */
  avgReusePerDevice: number;
  /** 单台设备在该时长内理论最多执行次数 */
  maxCyclesPerDevice: number;
  /** 实际生效波数（仅 PULSE） */
  effectiveRounds?: number;
}

export interface WaveOption {
  /** 波数，不传则按 N 与时长自动推导 */
  rounds?: number;
  /** 波间间隔（秒），默认 10 */
  waveInterval?: number;
  /** 每波递增台数 d（等差数列公差；后端 waveAmplitudeIncrement），不传 / ≤0 则均分 */
  waveAmplitudeIncrement?: number;
}

export interface CalcOptions {
  /** 执行总时长（分钟），默认 5 */
  durationMinutes?: number;
  /** 冷却时间（秒），默认 40 */
  cooldownSec?: number;
  /** 脉冲配置 */
  waveOpt?: WaveOption;
  /** S 型方案，默认 B（与后端 S_LINEAR 未指定 variant 时一致） */
  sShapeVariant?: SShapeVariant;
}

// ─── 异常 ───

export type CapacityErrorCode =
  | 'INVALID_DEVICES'
  | 'INVALID_DURATION'
  | 'INVALID_COOLDOWN'
  | 'INVALID_WAVE_INTERVAL'
  | 'ROUNDS_EXCEED_DEVICES'
  | 'WAVE_SPAN_EXCEEDS_DURATION'
  | 'UNSUPPORTED_MODE'
  | 'RATE_NOT_REACHABLE';

/** 容量校验异常，detail 中带调整建议，message 通过 i18n 构建 */
export class CapacityError extends Error {
  readonly code: CapacityErrorCode;
  readonly detail: Record<string, unknown>;

  constructor(
    code: CapacityErrorCode,
    message: string,
    detail: Record<string, unknown> = {},
  ) {
    super(message);
    this.name = 'CapacityError';
    this.code = code;
    this.detail = detail;
  }
}

// ─── 波数推导（与后端 RhythmCalculator.tierMin / defaultRounds 一致） ───

/** 分档下限：≤10→1，≤30→2，≤100→3，≤300→5，其余→10 */
export function tierMin(totalDevices: number): number {
  if (totalDevices <= 10) return 1;
  if (totalDevices <= 30) return 2;
  if (totalDevices <= 100) return 3;
  if (totalDevices <= 300) return 5;
  return 10;
}

/**
 * 推导默认波数：只取推荐区间下限（与后端 RhythmCalculator.defaultRounds 一致）。
 * ≤10→1，≤30→2，≤100→3，≤300→5，&gt;300→10。
 *
 * 之前前端取「区间内波跨度放得进总时长的最大值」，与后端不一致，已对齐。
 * 波跨度是否放得进总时长由调用方（PULSE 分支）另行校验并给出提示，不再影响默认波数。
 * 后两个参数仅为兼容旧调用签名，不再参与计算。
 */
export function getDefaultRounds(
  totalDevices: number,
  _durationMinutes: number = DEFAULT_DURATION_MINUTES,
  _waveInterval: number = DEFAULT_WAVE_INTERVAL_SEC,
): number {
  return tierMin(totalDevices);
}

// ─── 后端等价的节奏公式（内容节奏 delay / 脉冲波大小 / 总时长） ───

export type ContentRhythmLiteral =
  | 'IMMEDIATE'
  | 'LINEAR'
  | 'WAVE_INCREMENT'
  | 'S_LINEAR';

/** 前端入场模式 → 后端内容节奏（与后端 mapEntryToContentRhythm 一致） */
export function toContentRhythm(mode: EntryModeLiteral): ContentRhythmLiteral {
  switch (mode) {
    case 'IMMEDIATELY': {
      return 'IMMEDIATE';
    }
    case 'LINEAR': {
      return 'LINEAR';
    }
    case 'PULSE': {
      return 'WAVE_INCREMENT';
    }
    default: {
      return 'S_LINEAR';
    }
  }
}

/** 对应 Java Integer.parseInt / Number.intValue 的宽松转换：失败返回 null */
function toInt(o: unknown): null | number {
  if (o === null || o === undefined) return null;
  if (typeof o === 'number') return Number.isNaN(o) ? 0 : Math.trunc(o);
  const str = String(o);
  if (!/^[+-]?\d+$/.test(str)) return null;
  const v = Number(str);
  return v >= -2_147_483_648 && v <= 2_147_483_647 ? v : null;
}

/** params 取正整数，null / 非数字 / ≤0 回落默认值（后端 posIntOr） */
function posIntOr(o: unknown, defaultValue: number): number {
  const v = toInt(o);
  return v !== null && v > 0 ? v : defaultValue;
}

/**
 * 第 index 台（共 total 台）设备的派发延迟秒数。
 * 逐项等价后端 RhythmCalculator.contentDelaySeconds（含取整：LINEAR / S-B 用 Math.round，S-A/C 用 trunc）。
 *
 * @param rhythm 缺省按 S_LINEAR
 * @param params S_LINEAR: variant(A/B/C，缺省/空白 → B)；WAVE_INCREMENT: rounds / waveInterval
 */
export function contentDelaySeconds(
  rhythm: ContentRhythmLiteral | null | undefined,
  params: Record<string, unknown> | null | undefined,
  index: number,
  total: number,
  totalDurationSec: number,
): number {
  if (total <= 1 || index <= 0) return 0;
  const T = Math.max(1, totalDurationSec);
  const r = rhythm ?? 'S_LINEAR';
  const p = params ?? {};

  switch (r) {
    case 'IMMEDIATE': {
      return 0;
    }
    case 'LINEAR': {
      return Math.round((T * index) / Math.max(1, total - 1));
    }
    case 'WAVE_INCREMENT': {
      let rounds = posIntOr(p.rounds, tierMin(total));
      const waveInterval = posIntOr(p.waveInterval, DEFAULT_WAVE_INTERVAL_SEC);
      rounds = Math.min(rounds, total);
      const base = Math.floor(total / rounds);
      const extra = total % rounds;
      let cumulative = 0;
      for (let w = 0; w < rounds; w++) {
        const count = base + (w < extra ? 1 : 0);
        if (index < cumulative + count) return w * waveInterval;
        cumulative += count;
      }
      return (rounds - 1) * waveInterval;
    }
    case 'S_LINEAR': {
      let variant = 'B';
      const v = p.variant;
      if (typeof v === 'string' && v.trim() !== '') variant = v;
      const variantUpper = variant.toUpperCase();
      const steepness = variantUpper === 'C' ? 12 : 6;
      const k = steepness / T;
      const t0 = T / 2;
      const y = index + 1;
      const ratio = total / y - 1;
      let t = ratio <= 0 ? T : t0 - (1 / k) * Math.log(ratio);
      t = Math.max(0, Math.min(T, t));

      // B 方案归一化：拉伸到 [0, T]
      if (variantUpper === 'B' && total > 1) {
        const tMin = Math.max(0, t0 - (1 / k) * Math.log(total - 1));
        const tMax = T;
        const scale = tMax - tMin > 0 ? T / (tMax - tMin) : 1;
        t = Math.round((t - tMin) * scale);
        t = Math.max(0, Math.min(T, t));
      }
      return Math.trunc(t);
    }
    default: {
      return 0;
    }
  }
}

/** 全部 total 台设备的派发延迟数组 */
export function contentDelays(
  rhythm: ContentRhythmLiteral | null | undefined,
  params: Record<string, unknown> | null | undefined,
  total: number,
  totalDurationSec: number,
): number[] {
  const out: number[] = [];
  for (let i = 0; i < total; i++) {
    out.push(contentDelaySeconds(rhythm, params, i, total, totalDurationSec));
  }
  return out;
}

/**
 * 各波基础大小（未加随机抖动），逐项等价后端 RhythmCalculator.pulseWaveSizes：
 * - increment &gt; 0：等差数列，首项 a = (N − d·W(W−1)/2)/W，第 w 波 a + w·d，每波至少 1，
 *   再从后往前补差使总和等于 N；
 * - 否则均分，余数分给前几波。
 *
 * 注意：后端补差逻辑在「钳制到 1 之后总和超出 N」时会把最后一波减成负数
 * （如 N=10, W=10, d=1 → [1,1,1,1,1,2,3,4,5,-9]），这里按后端原样复现（金标覆盖）；
 * 预览使用时与后端发放逻辑一致按「至少 1 台、总数不超过 N」处理，见 pulseEntries。
 */
export function pulseWaveSizes(
  totalDevices: number,
  waveCount: number,
  increment?: null | number,
): number[] {
  const waveSizes = new Array<number>(waveCount).fill(0);
  if (increment !== null && increment !== undefined && increment > 0) {
    const d = increment;
    const sumExtra = (d * waveCount * (waveCount - 1)) / 2;
    const a = (totalDevices - sumExtra) / waveCount;
    for (let w = 0; w < waveCount; w++) {
      const ideal = a + w * d;
      let size = Math.round(ideal);
      if (size < 1) size = 1;
      waveSizes[w] = size;
    }
    const currentSum = waveSizes.reduce((acc, v) => acc + v, 0);
    let diff = totalDevices - currentSum;
    if (diff !== 0) {
      for (let i = waveCount - 1; i >= 0 && diff !== 0; i--) {
        const adjust = Math.min(diff, waveSizes[i]! > 1 ? waveSizes[i]! - 1 : 0);
        waveSizes[i]! += adjust;
        diff -= adjust;
      }
      if (diff !== 0) {
        waveSizes[waveCount - 1]! += diff;
        if (waveSizes[waveCount - 1]! < 1) waveSizes[waveCount - 1] = 1;
      }
    }
  } else {
    const base = Math.floor(totalDevices / waveCount);
    const rem = totalDevices % waveCount;
    for (let w = 0; w < waveCount; w++) {
      waveSizes[w] = base + (w < rem ? 1 : 0);
    }
  }
  return waveSizes;
}

/** 脉冲波大小随机抖动 ±20%（至少 1 台）；randomUnit 取自 [0,1)。与后端 pulseJitteredSize 一致（预览不使用，仅供对照） */
export function pulseJitteredSize(waveSize: number, randomUnit: number): number {
  const jitter = 1 + (randomUnit - 0.5) * 0.4;
  return Math.max(1, Math.round(waveSize * jitter));
}

/**
 * 内容节奏总时长（秒），等价后端 RhythmCalculator.contentTotalDurationSec：
 * 显式 durationMinutes(&gt;0) 优先；否则 max(1, ceil(totalToFire·60/density))，density 缺省 10；totalToFire ≤ 0 取默认分钟数。
 */
export function contentTotalDurationSec(
  durationMinutes: null | number | undefined,
  interactionDensity: null | number | undefined,
  totalToFire: number,
  defaultMinutes: () => number,
): number {
  if (durationMinutes !== null && durationMinutes !== undefined && durationMinutes > 0) {
    return Math.trunc(durationMinutes) * 60;
  }
  const density =
    interactionDensity !== null && interactionDensity !== undefined && interactionDensity > 0
      ? interactionDensity
      : 10;
  if (totalToFire <= 0) return defaultMinutes() * 60;
  return Math.max(1, Math.ceil((totalToFire * 60) / density));
}

/**
 * 事件起止时间 → 默认时长（整数分钟，最少 1；无有效区间取 10），
 * 等价后端 ContentScheduleService.defaultDurationMinutes。
 */
export function defaultDurationMinutes(
  startMs: null | number | undefined,
  endMs: null | number | undefined,
): number {
  if (
    startMs !== null && startMs !== undefined && endMs !== null && endMs !== undefined &&
    Number.isFinite(startMs) && Number.isFinite(endMs)
  ) {
    const s = Math.floor((endMs - startMs) / 1000);
    if (s > 0) return Math.max(1, Math.floor(s / 60));
  }
  return 10;
}

// ─── 入场时刻（延迟取自上面后端等价函数） ───

/**
 * 脉冲：按 pulseWaveSizes 分配各波台数，第 w 波在 w × interval 秒发放。
 * 预览取「无抖动的期望分配」：每波至少 1 台、累计不超过 N（与后端发放时的 max(1,·) 与截断一致），
 * 不复现后端 ±20% 随机抖动。
 */
function pulseEntries(
  totalDevices: number,
  rounds: number,
  waveInterval: number,
  increment?: number,
): { entries: number[]; effectiveRounds: number } {
  const sizes = pulseWaveSizes(totalDevices, rounds, increment);
  const entries: number[] = [];
  let emitted = 0;
  let effectiveRounds = 0;

  for (let w = 0; w < rounds && emitted < totalDevices; w++) {
    let count = Math.max(1, sizes[w] ?? 0);
    if (emitted + count > totalDevices) count = totalDevices - emitted;
    if (count <= 0) continue;
    const t = w * waveInterval;
    for (let j = 0; j < count; j++) entries.push(t);
    emitted += count;
    effectiveRounds++;
  }
  return { entries, effectiveRounds };
}

// ─── 执行次数统计 ───

/**
 * 复用模式（S型/线性）采用最大容量模型：
 * 全部设备从 t=0 就绪，每台按冷却间隔循环至时长结束。
 * 节点数 = 总执行次数（目标速率 × 时长），而非设备台数。
 */
function maxCapacityExecutions(
  totalDevices: number,
  totalSeconds: number,
  cooldownSec: number,
): number {
  return totalDevices * (Math.floor(totalSeconds / cooldownSec) + 1);
}

/**
 * 将需求时刻分配给设备，遵守冷却约束。
 * 设备全部从 t=0 就绪，取最早可用设备处理每个需求时刻。
 * 超过总时长则丢弃。
 */
function scheduleExecutions(
  demand: number[],
  totalDevices: number,
  totalSeconds: number,
  cooldownSec: number,
): number[] {
  const available = new Array<number>(totalDevices).fill(0);
  const stamps: number[] = [];

  for (const t of demand) {
    // 找最早可用的设备
    let best = 0;
    for (let d = 1; d < totalDevices; d++) {
      if (available[d] < available[best]) best = d;
    }
    const start = Math.max(t, available[best]);
    if (start <= totalSeconds) {
      stamps.push(start);
      available[best] = start + cooldownSec;
    }
  }
  return stamps;
}

/**
 * 生成执行时刻列表。
 * reusable=true 时设备冷却结束后重新投入；false 时每台仅执行一次。
 */
function buildExecutions(
  entries: number[],
  totalSeconds: number,
  cooldownSec: number,
  reusable: boolean,
): number[] {
  const stamps: number[] = [];
  for (const t0 of entries) {
    if (t0 > totalSeconds) continue;
    if (!reusable) {
      stamps.push(t0);
      continue;
    }
    for (let t = t0; t <= totalSeconds; t += cooldownSec) stamps.push(t);
  }
  return stamps;
}

function summarize(
  stamps: number[],
  totalDevices: number,
  durationMinutes: number,
  totalSeconds: number,
  cooldownSec: number,
  effectiveRounds?: number,
): SimResult {
  const minutes = Math.max(1, Math.ceil(durationMinutes));
  const perMinuteLog = new Array<number>(minutes).fill(0);
  for (const t of stamps) {
    const m = Math.min(Math.floor(t / 60), minutes - 1);
    perMinuteLog[m]++;
  }

  const totalExecutions = stamps.length;
  return {
    totalExecutions,
    avgThroughputPerMinute: totalExecutions / durationMinutes,
    maxThroughputPerMinute: Math.max(...perMinuteLog),
    perMinuteLog,
    avgReusePerDevice: totalDevices > 0 ? totalExecutions / totalDevices : 0,
    maxCyclesPerDevice: Math.floor(totalSeconds / cooldownSec) + 1,
    ...(effectiveRounds != null ? { effectiveRounds } : {}),
  };
}

// ─── 参数校验 ───

function validateBase(
  totalDevices: number,
  durationMinutes: number,
  cooldownSec: number,
): void {
  if (!Number.isFinite(totalDevices) || totalDevices <= 0) {
    const detail = { totalDevices };
    throw new CapacityError(
      'INVALID_DEVICES',
      $t('dispatchCenter.rhythmCalculator.INVALID_DEVICES', detail as any),
      detail,
    );
  }
  if (!Number.isFinite(durationMinutes) || durationMinutes <= 0) {
    const detail = { durationMinutes };
    throw new CapacityError(
      'INVALID_DURATION',
      $t('dispatchCenter.rhythmCalculator.INVALID_DURATION', detail as any),
      detail,
    );
  }
  if (!Number.isFinite(cooldownSec) || cooldownSec <= 0) {
    const detail = { cooldownSec };
    throw new CapacityError(
      'INVALID_COOLDOWN',
      $t('dispatchCenter.rhythmCalculator.INVALID_COOLDOWN', detail as any),
      detail,
    );
  }
}

// ─── 统一入口 ───

/**
 * 计算指定模式下的总执行次数与每分钟可用设备数。
 *
 * @throws CapacityError 参数非法或脉冲波跨度超出执行时长
 */
export function calcConcurrencyByMode(
  entryMode: EntryModeLiteral,
  totalDevices: number,
  options: CalcOptions = {},
): SimResult {
  const {
    durationMinutes = DEFAULT_DURATION_MINUTES,
    cooldownSec = DEFAULT_COOLDOWN_SEC,
    waveOpt,
    sShapeVariant = 'B',
  } = options;

  validateBase(totalDevices, durationMinutes, cooldownSec);
  const totalSeconds = Math.round(durationMinutes * 60);

  switch (entryMode) {
    case 'S_SHAPE': {
      // 最大容量模型：全部设备 t=0 就绪，冷却循环
      // 执行事件按 S 曲线分布在时间轴上，设备按冷却认领
      const totalExecutions = maxCapacityExecutions(
        totalDevices,
        totalSeconds,
        cooldownSec,
      );
      const demand = contentDelays(
        'S_LINEAR',
        { variant: sShapeVariant },
        totalExecutions,
        totalSeconds,
      )
        .filter((t) => t <= totalSeconds)
        .sort((a, b) => a - b);
      const stamps = scheduleExecutions(
        demand,
        totalDevices,
        totalSeconds,
        cooldownSec,
      );
      return summarize(
        stamps,
        totalDevices,
        durationMinutes,
        totalSeconds,
        cooldownSec,
      );
    }
    case 'LINEAR': {
      const totalExecutions = maxCapacityExecutions(
        totalDevices,
        totalSeconds,
        cooldownSec,
      );
      const demand = contentDelays('LINEAR', null, totalExecutions, totalSeconds)
        .filter((t) => t <= totalSeconds)
        .sort((a, b) => a - b);
      const stamps = scheduleExecutions(
        demand,
        totalDevices,
        totalSeconds,
        cooldownSec,
      );
      return summarize(
        stamps,
        totalDevices,
        durationMinutes,
        totalSeconds,
        cooldownSec,
      );
    }
    case 'IMMEDIATELY': {
      const entries = new Array<number>(totalDevices).fill(0);
      const stamps = buildExecutions(entries, totalSeconds, cooldownSec, false);
      return summarize(stamps, totalDevices, durationMinutes, totalSeconds, cooldownSec);
    }
    case 'PULSE': {
      const waveInterval = waveOpt?.waveInterval ?? DEFAULT_WAVE_INTERVAL_SEC;
      if (!Number.isFinite(waveInterval) || waveInterval <= 0) {
        const detail = { waveInterval };
        throw new CapacityError(
          'INVALID_WAVE_INTERVAL',
          $t('dispatchCenter.rhythmCalculator.INVALID_WAVE_INTERVAL', detail as any),
          detail,
        );
      }

      const rounds = waveOpt?.rounds ?? getDefaultRounds(totalDevices);

      if (rounds > totalDevices) {
        const detail = { rounds, totalDevices, suggestedRounds: totalDevices };
        throw new CapacityError(
          'ROUNDS_EXCEED_DEVICES',
          $t('dispatchCenter.rhythmCalculator.ROUNDS_EXCEED_DEVICES', detail as any),
          detail,
        );
      }

      const span = (rounds - 1) * waveInterval;
      if (span > totalSeconds) {
        const detail = {
          rounds,
          waveInterval,
          span,
          totalSeconds,
          suggestedDurationMinutes: Number((span / 60).toFixed(2)),
          suggestedRounds: Math.floor(totalSeconds / waveInterval) + 1,
          suggestedWaveInterval: Math.max(
            1,
            Math.floor(totalSeconds / Math.max(1, rounds - 1)),
          ),
        };
        throw new CapacityError(
          'WAVE_SPAN_EXCEEDS_DURATION',
          $t('dispatchCenter.rhythmCalculator.WAVE_SPAN_EXCEEDS_DURATION', detail as any),
          detail,
        );
      }

      const { entries, effectiveRounds } = pulseEntries(
        totalDevices,
        rounds,
        waveInterval,
        waveOpt?.waveAmplitudeIncrement,
      );
      const stamps = buildExecutions(entries, totalSeconds, cooldownSec, false);
      return summarize(
        stamps,
        totalDevices,
        durationMinutes,
        totalSeconds,
        cooldownSec,
        effectiveRounds,
      );
    }
    default: {
      const detail = { entryMode };
      throw new CapacityError(
        'UNSUPPORTED_MODE',
        $t('dispatchCenter.rhythmCalculator.UNSUPPORTED_MODE', detail as any),
        detail,
      );
    }
  }
}

// ─── 容量校验 ───

export interface CapacityCheck {
  /** 是否满足目标速率 */
  feasible: boolean;
  /** 目标速率（条/分钟） */
  targetRatePerMinute: number;
  /** 实际可达速率（条/分钟） */
  actualRatePerMinute: number;
  /** 达成目标所需最少设备数 */
  requiredDevices: number;
  /** 缺口速率 */
  shortfall: number;
  /** 该模式下的设备利用率（相对理论上限） */
  utilization: number;
  /** 可行的替代模式 */
  alternativeModes: EntryModeLiteral[];
  /** 调整建议（通过 i18n 构建） */
  suggestion: string;
  sim: SimResult;
}

const ALL_MODES: EntryModeLiteral[] = ['S_SHAPE', 'LINEAR', 'PULSE', 'IMMEDIATELY'];

/** 将模式 key 转为文案，调用方传字典 content，未提供时回退 key */
function fmtMode(
  mode: EntryModeLiteral,
  labels?: Partial<Record<EntryModeLiteral, string>>,
): string {
  return labels?.[mode] ?? mode;
}

/** 复用模式（S型/线性）的 key 集合，用于无替代模式时的通用建议 */
const REUSABLE_MODES: EntryModeLiteral[] = ['S_SHAPE', 'LINEAR'];

/** 不复用模式：每台仅执行一次，总执行次数恒等于设备数 */
function isSingleShotMode(mode: EntryModeLiteral): boolean {
  return mode === 'IMMEDIATELY' || mode === 'PULSE';
}

/** 求达成目标速率所需最少设备数 */
function solveRequiredDevices(
  mode: EntryModeLiteral,
  targetRate: number,
  options: CalcOptions,
): number {
  const durationMinutes = options.durationMinutes ?? DEFAULT_DURATION_MINUTES;

  // 不复用模式：N / T = R → 闭式精确解
  if (isSingleShotMode(mode)) {
    return Math.ceil(targetRate * durationMinutes);
  }

  // 复用模式：先用最大容量公式做下限估计，再仿真二分校准
  // 因为 S 曲线分布会导致部分事件超出时间窗口被丢弃
  const cooldownSec = options.cooldownSec ?? DEFAULT_COOLDOWN_SEC;
  const totalSeconds = Math.round(durationMinutes * 60);
  const cyclesPerDevice = Math.floor(totalSeconds / cooldownSec) + 1;
  let lo = Math.max(1, Math.ceil((targetRate * durationMinutes) / cyclesPerDevice));

  if (simRate(mode, lo, options) >= targetRate) return lo;

  let hi = lo * 2;
  const cap = 200_000;
  while (hi <= cap && simRate(mode, hi, options) < targetRate) hi *= 2;
  if (hi > cap && simRate(mode, cap, options) < targetRate)
    return Number.POSITIVE_INFINITY;

  while (lo < hi) {
    const mid = Math.floor((lo + hi) / 2);
    if (simRate(mode, mid, options) >= targetRate) hi = mid;
    else lo = mid + 1;
  }
  return lo;
}

function simRate(
  mode: EntryModeLiteral,
  devices: number,
  options: CalcOptions,
): number {
  try {
    return calcConcurrencyByMode(mode, devices, options).avgThroughputPerMinute;
  } catch {
    return 0;
  }
}

/**
 * 二分求达成目标速率的最长执行时长（分钟）。
 *
 * 速率对时长单调不增：时长越短，设备复用轮次越少，但除数也越小，净效果是速率上升。
 * 不能用「总执行次数 ÷ 目标速率」直接推算——复用模式下总次数随时长变化，不是常数。
 *
 * @returns 满足目标的最长时长；无解返回 null
 */
function solveMaxDuration(
  mode: EntryModeLiteral,
  devices: number,
  targetRate: number,
  options: CalcOptions,
): number | null {
  const rateAt = (dm: number) => {
    try {
      return calcConcurrencyByMode(mode, devices, { ...options, durationMinutes: dm })
        .avgThroughputPerMinute;
    } catch {
      return 0;
    }
  };

  const floorMinutes = 0.1;
  if (rateAt(floorMinutes) < targetRate) return null;

  let lo = floorMinutes;
  let hi = options.durationMinutes ?? DEFAULT_DURATION_MINUTES;
  if (rateAt(hi) >= targetRate) return hi;

  for (let i = 0; i < 40; i++) {
    const mid = (lo + hi) / 2;
    if (rateAt(mid) >= targetRate) lo = mid;
    else hi = mid;
  }
  return Number(lo.toFixed(2));
}

/**
 * 校验设备组合能否支撑目标速率。返回诊断结果，不抛容量不足异常。
 * 参数非法或波跨度超限仍会抛 CapacityError。
 */
export function checkCapacity(
  entryMode: EntryModeLiteral,
  totalDevices: number,
  targetRatePerMinute: number,
  options: CalcOptions = {},
  modeLabels?: Partial<Record<EntryModeLiteral, string>>,
): CapacityCheck {
  const sim = calcConcurrencyByMode(entryMode, totalDevices, options);
  const durationMinutes = options.durationMinutes ?? DEFAULT_DURATION_MINUTES;
  const cooldownSec = options.cooldownSec ?? DEFAULT_COOLDOWN_SEC;
  const totalSeconds = Math.round(durationMinutes * 60);

  const actual = sim.avgThroughputPerMinute;
  const feasible = actual >= targetRatePerMinute;
  const requiredDevices = feasible
    ? totalDevices
    : solveRequiredDevices(entryMode, targetRatePerMinute, options);

  const theoreticalMax =
    (totalDevices * (Math.floor(totalSeconds / cooldownSec) + 1)) /
    durationMinutes;

  const alternativeModes = feasible
    ? []
    : ALL_MODES.filter(
        (m) => m !== entryMode && simRate(m, totalDevices, options) >= targetRatePerMinute,
      );

  let suggestion: string;
  if (feasible) {
    suggestion = $t('dispatchCenter.rhythmCalculator.feasible');
  } else {
    const parts: string[] = [];
    if (Number.isFinite(requiredDevices)) {
      parts.push(
        $t('dispatchCenter.rhythmCalculator.suggestionAddDevices', { count: requiredDevices }),
      );
    }

    // 替代模式只提一次：优先列出实测可行的，没有时再提示复用模式
    if (alternativeModes.length > 0) {
      parts.push(
        $t('dispatchCenter.rhythmCalculator.suggestionSwitchMode', {
          modes: alternativeModes.map((m) => fmtMode(m, modeLabels)).join(' / '),
        }),
      );
    } else if (entryMode === 'IMMEDIATELY' || entryMode === 'PULSE') {
      parts.push(
        $t('dispatchCenter.rhythmCalculator.suggestionSwitchReusable', {
          modes: REUSABLE_MODES.map((m) => fmtMode(m, modeLabels)).join(' / '),
        }),
      );
    }

    const maxDuration = solveMaxDuration(
      entryMode,
      totalDevices,
      targetRatePerMinute,
      options,
    );
    // 缩短时长建议：仅当建议值 ≥ 1 分钟（过短无实际意义）
    if (
      maxDuration != null &&
      maxDuration < durationMinutes &&
      maxDuration >= 1
    ) {
      parts.push(
        $t('dispatchCenter.rhythmCalculator.suggestionShortenDuration', { minutes: maxDuration }),
      );
    }

    // 缩短冷却仅对复用模式有效（立即/脉冲每台只执行一次，冷却无影响）
    if (!isSingleShotMode(entryMode) && cooldownSec > 1) {
      parts.push($t('dispatchCenter.rhythmCalculator.suggestionReduceCooldown'));
    }
    suggestion =
      parts.length > 0
        ? `${$t('dispatchCenter.rhythmCalculator.suggestionPrefix')}${parts.join($t('dispatchCenter.rhythmCalculator.orJoin'))}。`
        : $t('dispatchCenter.rhythmCalculator.suggestionFallback');
  }

  return {
    feasible,
    targetRatePerMinute,
    actualRatePerMinute: actual,
    requiredDevices,
    shortfall: Math.max(0, targetRatePerMinute - actual),
    utilization: theoreticalMax > 0 ? actual / theoreticalMax : 0,
    alternativeModes,
    suggestion,
    sim,
  };
}

/**
 * 校验并在容量不足时抛出异常，供前端直接捕获展示。
 *
 * @throws CapacityError RATE_NOT_REACHABLE
 */
export function assertCapacity(
  entryMode: EntryModeLiteral,
  totalDevices: number,
  targetRatePerMinute: number,
  options: CalcOptions = {},
  modeLabels?: Partial<Record<EntryModeLiteral, string>>,
): CapacityCheck {
  const result = checkCapacity(
    entryMode,
    totalDevices,
    targetRatePerMinute,
    options,
    modeLabels,
  );
  if (!result.feasible) {
    throw new CapacityError(
      'RATE_NOT_REACHABLE',
      $t('dispatchCenter.rhythmCalculator.notFeasible', {
        actual: result.actualRatePerMinute.toFixed(1),
        target: targetRatePerMinute,
        shortfall: result.shortfall.toFixed(1),
        suggestion: result.suggestion,
      }),
      {
        entryMode,
        totalDevices,
        durationMinutes: options.durationMinutes ?? DEFAULT_DURATION_MINUTES,
        cooldownSec: options.cooldownSec ?? DEFAULT_COOLDOWN_SEC,
        targetRatePerMinute,
        actualRatePerMinute: result.actualRatePerMinute,
        shortfall: result.shortfall,
        requiredDevices: result.requiredDevices,
        alternativeModes: result.alternativeModes,
      },
    );
  }
  return result;
}

// ─── 向后兼容别名 ───

/** @deprecated 使用 getDefaultRounds */
export const getDefaultWaveCount = getDefaultRounds;

/** @deprecated 使用 WaveOption */
export type PulseOption = WaveOption;
