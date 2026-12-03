import type { CalendarTimeZoneArea } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { convertTimezone } from '#/components/TimeZone/utils';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

dayjs.extend(utc);
dayjs.extend(timezone);

const ZH_ZONE = LOCAL_TIMEZONE;
const WALL_FORMAT = 'YYYY-MM-DD HH:mm:ss';
const WALL_RE = /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/;
/** executionTime 与 TgUtc 相差超过该阈值时，认为 executionTime 为历史脏数据，优先墙钟 */
const EXEC_TG_DIVERGE_MS = 9 * 60 * 60 * 1000;

function calendarZone(areaOrIana: CalendarTimeZoneArea | string | undefined): string {
  if (!areaOrIana) return ZH_ZONE;
  return typeof areaOrIana === 'string' ? areaOrIana : areaOrIana.value || ZH_ZONE;
}

/**
 * 接口 executionTime / endTime（毫秒时间戳，兼容秒级与纯数字字符串）
 * 对齐旧项目 assembleDate：new Date(el.executionTime).getTime()
 */
export function parseApiExecutionMillis(
  time: Date | number | string | null | undefined,
): number {
  if (time === null || time === undefined || time === '') {
    return Number.NaN;
  }
  if (typeof time === 'number') {
    return time < 1e12 ? time * 1000 : time;
  }
  if (time instanceof Date) {
    return time.getTime();
  }
  const s = String(time).trim();
  if (/^\d+$/.test(s)) {
    const n = Number(s);
    return n < 1e12 ? n * 1000 : n;
  }
  return parseScheduleInstant(time, ZH_ZONE);
}

/**
 * 将日历上的 start/end（毫秒或墙钟串）解析为 UTC 时间戳。
 * 墙钟串必须按当前日历时区解析（夏威夷等），不能用浏览器本地时区。
 */
export function parseScheduleInstant(
  time: Date | number | string | null | undefined,
  calendarZone: string,
): number {
  if (time === null || time === undefined || time === '') {
    return Number.NaN;
  }
  if (typeof time === 'number') {
    const ms = time < 1e12 ? time * 1000 : time;
    return dayjs.utc(ms).valueOf();
  }
  if (time instanceof Date) {
    return dayjs.utc(time.getTime()).valueOf();
  }
  const s = String(time).trim();
  if (/^\d+$/.test(s)) {
    return parseApiExecutionMillis(s);
  }
  if (WALL_RE.test(s)) {
    return dayjs.tz(s, WALL_FORMAT, calendarZone).valueOf();
  }
  if (/^\d{4}-\d{2}-\d{2}T/.test(s)) {
    const parsed = dayjs(s);
    if (parsed.isValid()) return parsed.valueOf();
  }
  const asUtc = dayjs.utc(s);
  if (asUtc.isValid()) return asUtc.valueOf();
  const fallback = dayjs(s);
  return fallback.isValid() ? fallback.valueOf() : Number.NaN;
}

export function formatScheduleWallClock(
  time: Date | number | string | null | undefined,
  calendarZone: string,
): string {
  const ms = parseScheduleInstant(time, calendarZone);
  if (!Number.isFinite(ms)) return '';
  return dayjs(ms).tz(calendarZone).format(WALL_FORMAT);
}

function pickWallInstant(
  sources: Array<Date | number | string | null | undefined>,
  calendarZone: string,
): number {
  for (const source of sources) {
    if (source === null || source === undefined || source === '') continue;
    const ms = parseScheduleInstant(source, calendarZone);
    if (Number.isFinite(ms)) return ms;
  }
  return Number.NaN;
}

/**
 * 旧项目 assembleDate：仅用 executionTime + durationTime + endTime
 */
export function assembleScheduleFromApi(el: Record<string, any>) {
  const start = parseApiExecutionMillis(el.executionTime);
  if (!Number.isFinite(start)) return null;

  const durationMinutes = Number(el.durationTime ?? 10) || 10;
  const end = start + durationMinutes * 60 * 1000;

  let repeatEndTime: number | undefined;
  if (el.endTime != null && el.endTime !== '') {
    const rep = parseApiExecutionMillis(el.endTime);
    if (Number.isFinite(rep)) repeatEndTime = rep;
  }

  const now = Date.now();
  const colour = el.taskColour || el.backgroundColor || el.color || '#409eff';
  let color = end >= now ? colour : '#C0C0C0';
  if (repeatEndTime != null && repeatEndTime >= now) {
    color = colour;
  }

  return {
    ...el,
    backgroundColor: color,
    borderColor: color,
    color,
    end,
    id: el.scheduleId ?? el.id,
    repeatEndTime,
    start,
    taskColour: colour,
    title: el.scheduleName || el.title || '',
  };
}

function resolveStartEndForDisplay(el: Record<string, any>, calendarZone: string) {
  const assembled = assembleScheduleFromApi(el);
  const execStart = parseApiExecutionMillis(el.executionTime);
  const tgStart = pickWallInstant([el.TgUtcStart, el.tgUtcStart], calendarZone);

  let start = assembled?.start ?? Number.NaN;
  let end = assembled?.end ?? Number.NaN;
  let repeatEnd = assembled?.repeatEndTime ?? Number.NaN;

  const preferTg =
    Number.isFinite(tgStart) &&
    (!Number.isFinite(execStart) ||
      (calendarZone !== ZH_ZONE && Math.abs(tgStart - execStart) > EXEC_TG_DIVERGE_MS));

  if (preferTg) {
    start = tgStart;
    const durationMinutes = Number(el.durationTime ?? 10) || 10;
    const tgEnd = pickWallInstant([el.TgUtcEnd, el.tgUtcEnd], calendarZone);
    end = Number.isFinite(tgEnd) ? tgEnd : start + durationMinutes * 60 * 1000;
    const tgRepeat = pickWallInstant(
      [el.TgUtcEndTime, el.tgUtcEndTime, el.endTime],
      calendarZone,
    );
    if (Number.isFinite(tgRepeat)) repeatEnd = tgRepeat;
  }

  if (!Number.isFinite(start)) {
    const execMs = parseApiExecutionMillis(el.executionTime);
    if (Number.isFinite(execMs)) start = execMs;
    if (!Number.isFinite(start) && el.start != null && el.start !== '') {
      start = parseScheduleInstant(el.start, calendarZone);
    }
    if (!Number.isFinite(start)) {
      start = pickWallInstant([el.ZhUtcStart], ZH_ZONE);
    }
    if (!Number.isFinite(start)) {
      start = pickWallInstant([el.TgUtcStart, el.tgUtcStart], calendarZone);
    }
  }
  if (!Number.isFinite(end)) {
    const durationMinutes = Number(el.durationTime ?? 10) || 10;
    end =
      pickWallInstant(
        [el.executionEndTime, el.end, el.TgUtcEnd, el.tgUtcEnd],
        calendarZone,
      ) || start + durationMinutes * 60 * 1000;
  }
  if (!Number.isFinite(repeatEnd)) {
    const rep = pickWallInstant(
      [el.endTime, el.repeatEndTime, el.TgUtcEndTime, el.tgUtcEndTime],
      calendarZone,
    );
    if (Number.isFinite(rep)) repeatEnd = rep;
  }

  return { start, end, repeatEnd };
}

/**
 * 从接口日程还原到日历展示（对齐旧项目 formatTimezone + assembleDate）
 */
export function formatScheduleForCalendarDisplay(
  el: Record<string, any>,
  calendarZone: string = ZH_ZONE,
) {
  const { start, end, repeatEnd } = resolveStartEndForDisplay(el, calendarZone);
  if (!Number.isFinite(start)) return null;

  const safeEnd = Number.isFinite(end)
    ? end
    : start + (Number(el.durationTime ?? 10) || 10) * 60 * 1000;

  const colour = el.taskColour || el.backgroundColor || el.color || '#409eff';
  const now = Date.now();
  let color = safeEnd >= now ? colour : '#C0C0C0';
  if (Number.isFinite(repeatEnd) && repeatEnd >= now) {
    color = colour;
  }

  return {
    ...el,
    backgroundColor: color,
    borderColor: color,
    color,
    end: safeEnd,
    id: el.scheduleId ?? el.id,
    repeatEndTime: Number.isFinite(repeatEnd) ? repeatEnd : undefined,
    start,
    taskColour: colour,
    title: el.scheduleName || el.title || '',
  };
}

export function scheduleSaveFormat(
  el: Record<string, any>,
  calendarTimeZone: CalendarTimeZoneArea | string = ZH_ZONE,
  durationTime = 10,
) {
  const tgZone = calendarZone(calendarTimeZone);

  const taskSchedule: Record<string, any> = {
    ...el,
    endTime: el.repeatEndTime ?? el.endTime,
  };

  const startMs = parseScheduleInstant(taskSchedule.start, tgZone);
  const endMs = parseScheduleInstant(taskSchedule.end, tgZone);

  taskSchedule.ZhUtcStart = convertTimezone(startMs, ZH_ZONE, tgZone).target.formatted;
  taskSchedule.TgUtcStart = convertTimezone(startMs, tgZone, tgZone).target.formatted;
  taskSchedule.executionTime = convertTimezone(startMs, ZH_ZONE, tgZone).target.timestamp;

  taskSchedule.ZhUtcEnd = convertTimezone(endMs, ZH_ZONE, tgZone).target.formatted;
  taskSchedule.TgUtcEnd = convertTimezone(endMs, tgZone, tgZone).target.formatted;
  taskSchedule.executionEndTime = convertTimezone(endMs, ZH_ZONE, tgZone).target.timestamp;

  const endTimeRaw = taskSchedule.endTime;

  if (endTimeRaw) {
    const repeatMs = parseScheduleInstant(endTimeRaw, tgZone);
    taskSchedule.ZhUtcEndTime = convertTimezone(repeatMs, ZH_ZONE, tgZone).target.formatted;
    taskSchedule.TgUtcEndTime = convertTimezone(repeatMs, tgZone, tgZone).target.formatted;
    taskSchedule.endTime = convertTimezone(repeatMs, ZH_ZONE, tgZone).target.timestamp;
  }

  if ((endTimeRaw && taskSchedule.endTime < taskSchedule.executionTime) || !endTimeRaw) {
    taskSchedule.endTime = null;
    taskSchedule.scheduleType = 'SINGLE';
    taskSchedule.repeatInterval = null;
  }

  taskSchedule.durationTime =
    (taskSchedule.executionEndTime - taskSchedule.executionTime) / 1000 / 60 || durationTime;

  if (taskSchedule.taskTag != null && taskSchedule.taskTag !== '') {
    taskSchedule.tagId = taskSchedule.tagId ?? taskSchedule.taskTag;
  }
  delete taskSchedule.taskTag;

  delete taskSchedule.id;
  delete taskSchedule.end;
  delete taskSchedule.start;
  delete taskSchedule.repeatEndTime;
  delete taskSchedule.repeatParentId;

  return taskSchedule;
}
