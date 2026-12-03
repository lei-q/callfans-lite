/**
 * 仪表盘卡片阈值判定（纯函数，可单测）
 */
export type ThresholdDirection = 'above' | 'below';
export type AlertLevel = 'danger' | 'normal' | 'warn';

export interface CardThreshold {
  /** 'above'（默认）：值 ≥ 阈值触发；'below'：值 ≤ 阈值触发 */
  direction?: ThresholdDirection;
  /** 严重阈值 */
  danger?: number;
  /** 预警阈值 */
  warn?: number;
}

/** 把卡片原始值（number / "84.21" / "12%"）转成数值；无法解析返回 null */
export function toNumeric(raw: unknown): null | number {
  if (typeof raw === 'number') return Number.isFinite(raw) ? raw : null;
  if (typeof raw === 'string') {
    const n = Number.parseFloat(raw.replace('%', '').trim());
    return Number.isFinite(n) ? n : null;
  }
  return null;
}

function hit(
  value: number,
  limit: number | undefined,
  direction: ThresholdDirection,
): boolean {
  if (limit === undefined || limit === null) return false;
  return direction === 'below' ? value <= limit : value >= limit;
}

export function evaluateThreshold(
  raw: unknown,
  threshold?: CardThreshold | null,
): AlertLevel {
  if (!threshold) return 'normal';
  const value = toNumeric(raw);
  if (value === null) return 'normal';
  const dir = threshold.direction ?? 'above';
  if (hit(value, threshold.danger, dir)) return 'danger';
  if (hit(value, threshold.warn, dir)) return 'warn';
  return 'normal';
}
