import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { convertTimezone } from '#/components/TimeZone/utils';
import { MINUTES_PER_DAY } from '#/utils/time-range';

dayjs.extend(utc);
dayjs.extend(timezone);

/** 与旧项目 formatDate(new Date(), 'yyyy-MM-dd hh:mm:ss') 一致 */
function formatLocalDateTime(date: Date) {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** 旧项目：formatDate + convertTimezone(本地此刻, 业务时区, LOCAL_TIMEZONE) */
export function resolveBatchScheduleCurrentDate(timeZone: string) {
  const now = formatLocalDateTime(new Date());
  return convertTimezone(now, timeZone || LOCAL_TIMEZONE, LOCAL_TIMEZONE).target.formatted;
}

/** 业务时区下的今天 YYYY-MM-DD */
export function getBatchScheduleTodayKey(timeZone: string) {
  return dayjs().tz(timeZone || LOCAL_TIMEZONE).format('YYYY-MM-DD');
}

/**
 * 禁用业务时区「今天之前」的日期（今天可选择，日历按本地展示日比较，与提交时按业务时区解析 YYYY-MM-DD 一致）。
 * 例：业务时区夏威夷为 5/19 时，5/19 可选，5/18 及更早不可选（即使用户浏览器在东八区已是 5/20）。
 */
export function isBatchScheduleDateDisabled(date: Date, timeZone: string) {
  if (!date) return false;
  const todayKey = getBatchScheduleTodayKey(timeZone);
  const pickKey = dayjs(date).format('YYYY-MM-DD');
  // 修改：小于今天才禁用，当日等于todayKey返回false，可以选中
  return pickKey < todayKey;
}

/** 默认可选的最小发布日期：业务时区的明天（保持原有逻辑不变） */
export function getDefaultBatchScheduleStartDate(timeZone: string) {
  return dayjs()
    .tz(timeZone || LOCAL_TIMEZONE)
    .add(1, 'day')
    .format('YYYY-MM-DD');
}

/**
 * 业务时区下当前时刻对应的“当天分钟数”（0-1439）。
 * 用于判断“当天调度”时哪些时间段已过期。
 */
export function getBatchScheduleNowMinutes(timeZone: string): number {
  const now = dayjs().tz(timeZone || LOCAL_TIMEZONE);
  return now.hour() * 60 + now.minute();
}

/**
 * 业务时区下，当前时刻之后第一个可选的 5 分钟边界（窗口起始下限）。
 * 向上取整到 5 的倍数（已过期的时间段不可选），并限制在一天内（0-1439）。
 */
export function getBatchScheduleNextSelectableMinute(timeZone: string): number {
  const nowMinutes = getBatchScheduleNowMinutes(timeZone);
  const roundedUp = Math.ceil(nowMinutes / 5) * 5;
  return Math.min(roundedUp, MINUTES_PER_DAY - 1);
}

/**
 * 距离下一个 5 分钟边界的毫秒数。
 * 用于在时间流逝 / 业务时区午夜跨天后自动刷新过期限制；边界恰在当前时刻时取下一个边界。
 */
export function getBatchScheduleMsUntilNextBoundary(timeZone: string): number {
  const now = dayjs().tz(timeZone || LOCAL_TIMEZONE);
  const mod = now.minute() % 5;
  const minutesToBoundary = mod === 0 ? 5 : 5 - mod;
  const nextBoundary = now.add(minutesToBoundary, 'minute').startOf('minute');
  // +250ms 缓冲：确保定时器触发时已越过边界，避免按旧边界重复计算
  return nextBoundary.diff(now) + 250;
}
