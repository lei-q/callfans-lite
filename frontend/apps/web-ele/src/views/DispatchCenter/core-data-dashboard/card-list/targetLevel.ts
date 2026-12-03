/**
 * 目标水位卡片展示（纯函数）
 *
 * 阶梯尚未生效时后端推送的目标水位为 0，卡片会显示「当前/0」，容易被误读为目标为 0。
 * 这里依据项目详情的水位阶梯点位（waterLevelSteps）判断：
 * - 有阶梯但全部晚于当前时间 → 显示「—」，提示「阶梯尚未生效（最近生效时间 HH:mm）」；
 * - 后端新增 nextWaterLevelTarget/Time（最近未来阶梯）：未生效时用于 tooltip 的时间与目标，
 *   没有字段时回退为最早阶梯；
 * - 无阶梯信息且无目标值 → 显示「—」+「未生效」；
 * - 其它情况展示原值。
 */
export const TARGET_WATER_LEVEL_CODE = 'target_water_level';

export interface TargetStep {
  timePoint?: string;
  waterLevel?: number;
}

/** 后端水位 WS / dataStatistics 的 nextWaterLevelTarget / nextWaterLevelTime（最近未来阶梯） */
export interface NextStepInfo {
  target?: null | number;
  /** yyyy-MM-dd HH:mm:ss */
  time?: null | string;
}

export type TargetLevelDisplay =
  | { effective: false; nextTarget?: number; nextTime?: string }
  | { effective: true; value: number | string };

function parseTs(v?: string): number {
  if (!v) return Number.NaN;
  return new Date(String(v).trim().replace(' ', 'T')).getTime();
}

function pad(n: number) {
  return String(n).padStart(2, '0');
}

export function resolveTargetLevelDisplay(
  raw: null | number | string | undefined,
  steps: TargetStep[] | null | undefined,
  now: number,
  next?: NextStepInfo | null,
): TargetLevelDisplay {
  const points = (steps ?? [])
    .map((s) => parseTs(s.timePoint))
    .filter((t) => Number.isFinite(t))
    .sort((a, b) => a - b);

  if (points.length > 0 && points[0]! > now) {
    // 尚无任何已生效阶梯（是否生效仍依据项目详情阶梯）：
    // 最近生效时间 / 目标优先取后端 nextWaterLevelTime/Target，缺失时回退最早阶梯点位（旧逻辑）
    const nextTs = parseTs(next?.time ?? undefined);
    const d = new Date(Number.isFinite(nextTs) ? nextTs : points[0]!);
    const result: TargetLevelDisplay = {
      effective: false,
      nextTime: `${pad(d.getHours())}:${pad(d.getMinutes())}`,
    };
    if (typeof next?.target === 'number' && Number.isFinite(next.target)) {
      result.nextTarget = next.target;
    }
    return result;
  }
  if (points.length === 0 && (raw === null || raw === undefined || raw === '')) {
    return { effective: false };
  }
  return { effective: true, value: raw as number | string };
}
