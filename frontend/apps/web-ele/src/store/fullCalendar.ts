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

function loadFromStorage(): CalendarTimeZoneArea {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as CalendarTimeZoneArea;
      if (parsed?.value) return parsed;
    }
  } catch {
    /* noop */
  }
  const matched = timeZoneLabelMap[LOCAL_TIMEZONE];
  return matched
    ? { label: matched.label, value: LOCAL_TIMEZONE, flag: matched.flag, abbr: matched.abbr }
    : { label: LOCAL_TIMEZONE, value: LOCAL_TIMEZONE };
}

export const useFullCalendarStore = defineStore('fullCalendar', () => {
  const timeZone = ref<CalendarTimeZoneArea>(loadFromStorage());

  function setTimeZone(area: CalendarTimeZoneArea) {
    timeZone.value = area;
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(area));
    } catch {
      /* noop */
    }
  }

  function $reset() {
    timeZone.value = loadFromStorage();
  }

  return {
    $reset,
    setTimeZone,
    timeZone,
  };
});
