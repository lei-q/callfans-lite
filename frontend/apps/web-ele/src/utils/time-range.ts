import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

dayjs.extend(utc);
dayjs.extend(timezone);

export const MINUTES_PER_DAY = 1440;

/** 按步长 5 对齐：余数 >=3 向上靠，<3 向下靠 */
export function roundMinutesToStep5(minutes: number): number {
  const remainder = minutes % 5;
  return remainder >= 3
    ? Math.ceil(minutes / 5) * 5
    : Math.floor(minutes / 5) * 5;
}

/** tooltip 格式化：跨天显示 +N HH:mm */
export function formatTimeWithDay(durationMinutes: number): string {
  const totalMinutes = Math.round(durationMinutes);
  const day = Math.floor(totalMinutes / MINUTES_PER_DAY);
  let remainder = totalMinutes % MINUTES_PER_DAY;
  if (remainder < 0) remainder += MINUTES_PER_DAY;
  const hours = Math.floor(remainder / 60);
  const minutes = remainder % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  const time = `${pad(hours)}:${pad(minutes)}`;
  return day > 0 ? `+${day} ${time}` : time;
}

/** pips 刻度标签：天边界 +Nd，时段显示上一段的结尾（2:59 代表 2:00-2:59 时段） */
export function formatPipsLabel(durationMinutes: number): string {
  const totalMinutes = Math.round(durationMinutes);
  const day = Math.floor(totalMinutes / MINUTES_PER_DAY);
  let remainder = totalMinutes % MINUTES_PER_DAY;
  if (remainder < 0) remainder += MINUTES_PER_DAY;
  if (remainder === 0 && day > 0) {
    return `+${day}d`;
  }
  // 偏移 -1：2:59 而非 3:00
  const adjusted = totalMinutes - 1;
  const adjDay = Math.floor(adjusted / MINUTES_PER_DAY);
  let adjRem = adjusted % MINUTES_PER_DAY;
  if (adjRem < 0) adjRem += MINUTES_PER_DAY;
  const hours = Math.floor(adjRem / 60);
  const minutes = adjRem % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(hours)}:${pad(minutes)}`;
}

/** 解析 start 字段为时区感知的 dayjs 对象 */
export function resolveStartDayjs(
  startValue: unknown,
  tz: string,
): dayjs.Dayjs {
  if (startValue instanceof Date) {
    return dayjs.tz(startValue.getTime(), tz);
  }
  if (typeof startValue === 'number') {
    return dayjs.tz(startValue, tz);
  }
  if (typeof startValue === 'string') {
    const d = dayjs.tz(startValue, tz);
    if (d.isValid()) return d;
    console.warn('[resolveStartDayjs] invalid string, falling back to now:', startValue);
    return dayjs.tz(undefined, tz);
  }
  console.warn('[resolveStartDayjs] unknown type, falling back to now:', typeof startValue, startValue);
  return dayjs.tz(undefined, tz);
}

/**
 * 以 start 为基准生成 -6h 对齐整点的 24h 窗口
 * @returns [窗口起点(分钟), 窗口终点(分钟)]
 */
export function getCurrentTimeWindow(
  startValue: unknown,
  tz: string,
): [number, number] {
  const base = resolveStartDayjs(startValue, tz);
  const currentMinutes = base.hour() * 60 + base.minute();
  const rounded = roundMinutesToStep5(currentMinutes);
  const alignedMin = Math.floor((rounded - 360) / 60) * 60;
  // 起止对齐步长 5，确保 pips 点位存在
  const rawMax = alignedMin + MINUTES_PER_DAY;
  const alignedMax = Math.round(rawMax / 5) * 5;
  return [alignedMin, alignedMax];
}
