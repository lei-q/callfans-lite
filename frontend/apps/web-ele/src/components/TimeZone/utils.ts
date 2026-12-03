/*
 * @Author: 小妹 cuiling.liu@callfanai.com
 * @Date: 2026-05-07 17:34:47
 * @LastEditors: 小妹 cuiling.liu@callfanai.com
 * @LastEditTime: 2026-05-11 11:20:19
 * @FilePath: \workSpace\social-media-web-vue3\apps\web-ele\src\components\TimeZone\utils.ts
 * @Description: 这是默认设置,请设置`customMade`, 打开koroFileHeader查看配置 进行设置: https://github.com/OBKoro1/koro1FileHeader/wiki/%E9%85%8D%E7%BD%AE
 */
/**
 * TimeZone 工具（时间换算）
 *
 * - **不负责**界面多语言：日历标题、星期、按钮文案等由 FullCalendar `locale`、`preferences.app.locale`
 *   及 vue-i18n / `@vben/locales` 处理。
 * - **负责**：日程保存等场景下 `ZhUtc*` / `TgUtc*` 墙钟字段（见 `scheduleSaveFormat.ts`）。
 */
import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';

dayjs.extend(utc);
dayjs.extend(timezone);

export type ConvertTimezoneResult = {
  origin: {
    formatted: string;
    timestamp: number;
  };
  target: {
    formatted: string;
    timestamp: number;
  };
  zones: {
    from: string;
    to: string;
  };
};

function parseToUtcInstant(time: number | Date | string, originZone: string): dayjs.Dayjs {
  if (typeof time === 'number') {
    const d = dayjs(time);
    if (!d.isValid()) throw new Error(`Invalid millis: ${time}`);
    return dayjs.utc(time);
  }

  if (time instanceof Date) {
    return dayjs.utc(time.getTime());
  }

  if (typeof time === 'string') {
    const isoUtc = dayjs.utc(time);
    if (isoUtc.isValid()) return isoUtc;

    const wall = dayjs.tz(time, 'YYYY-MM-DD HH:mm:ss', originZone);
    if (wall.isValid()) return wall.utc();

    const datePart = time.match(/^[A-Za-z]{3} [A-Za-z]{3} \d{2} \d{4} \d{2}:\d{2}:\d{2}/)?.[0];
    if (datePart) {
      const parsed = dayjs(new Date(datePart));
      if (parsed.isValid()) return parsed.utc();
    }

    throw new Error(`Parse failed (time: ${JSON.stringify(time)})`);
  }

  throw new Error(`Unsupported time type: ${typeof time}`);
}

export function convertTimezone(
  time: number | Date | string,
  targetZone = LOCAL_TIMEZONE,
  originZone = LOCAL_TIMEZONE,
): ConvertTimezoneResult {
  const instant = parseToUtcInstant(time, originZone);
  const timestamp = instant.valueOf();

  return {
    origin: {
      formatted: instant.tz(originZone).format('YYYY-MM-DD HH:mm:ss'),
      timestamp,
    },
    target: {
      formatted: instant.tz(targetZone).format('YYYY-MM-DD HH:mm:ss'),
      timestamp,
    },
    zones: {
      from: originZone,
      to: targetZone,
    },
  };
}
