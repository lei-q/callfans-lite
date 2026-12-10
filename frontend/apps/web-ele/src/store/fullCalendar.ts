import { ref } from 'vue';

import { defineStore } from 'pinia';

import { TimeZoneGroups } from '#/components/TimeZone/config';
import { LOCAL_TIMEZONE } from './modules/Timezone';

export type CalendarTimeZoneArea = {
  abbr?: string;
  flag?: string;
  label: string;
  value: string;
};

const STORAGE_KEY = 'timeZone';

/**
 * 旧版本允许手动选时区并把选择存进 localStorage；现在界面上的时间一律跟系统时区走，
 * 遗留的那份选择直接清掉，免得升级后仍按旧时区显示。
 */
try {
  localStorage.removeItem(STORAGE_KEY);
} catch {
  /* noop */
}

/** 从 TimeZoneGroups 扁平化构建 value → { label, flag, abbr } 的查找表 */
const timeZoneLabelMap: Record<string, Pick<CalendarTimeZoneArea, 'abbr' | 'flag' | 'label'>> =
  (() => {
    const map: Record<string, any> = {};
    for (const group of TimeZoneGroups) {
      for (const section of group) {
        for (const item of section.children) {
          map[item.value] = {
            abbr: item.abbr,
            flag: item.flag,
            label: item.label,
          };
        }
      }
    }
    return map;
  })();

/** 系统时区（Intl 取到的本机时区）：界面上不再有手动切换入口，只认这一个来源 */
function systemTimeZoneArea(): CalendarTimeZoneArea {
  const matched = timeZoneLabelMap[LOCAL_TIMEZONE];
  return matched
    ? { label: matched.label, value: LOCAL_TIMEZONE, flag: matched.flag, abbr: matched.abbr }
    : { label: LOCAL_TIMEZONE, value: LOCAL_TIMEZONE };
}

export const useFullCalendarStore = defineStore('fullCalendar', () => {
  const timeZone = ref<CalendarTimeZoneArea>(systemTimeZoneArea());

  /** 仅内存生效，不落盘：时区统一由系统决定 */
  function setTimeZone(area: CalendarTimeZoneArea) {
    timeZone.value = area;
  }

  function $reset() {
    timeZone.value = systemTimeZoneArea();
  }

  return {
    $reset,
    setTimeZone,
    timeZone,
  };
});
