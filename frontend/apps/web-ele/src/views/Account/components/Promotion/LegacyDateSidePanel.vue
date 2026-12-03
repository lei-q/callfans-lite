<script lang="ts" setup>
import { computed } from 'vue';

import { preferences } from '@vben/preferences';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

import AccountMultiSelect from './components/AccountMultiSelect/index.vue';

import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';

dayjs.extend(utc);
dayjs.extend(timezone);

type AccountOption = Record<string, any> & {
  accountId?: number | string;
  deviceIp?: string;
  id?: number | string;
  nickName?: string;
};

const props = defineProps<{
  accountOptions: AccountOption[];
  miniMonth: number;
  miniYear: number;
  modelValue: Date;
  monthOptions: number[];
  selectedAccountIds: Array<number | string>;
  yearOptions: number[];
}>();

const fullCalendarStore = useFullCalendarStore();
const calendarTz = computed(
  () => fullCalendarStore.timeZone?.value || LOCAL_TIMEZONE,
);

const emit = defineEmits<{
  (event: 'update:miniMonth', value: number): void;
  (event: 'update:miniYear', value: number): void;
  (event: 'update:modelValue', value: Date): void;
  (event: 'update:selectedAccountIds', value: Array<number | string>): void;
}>();

const selectedAccountIdsModel = computed<Array<number | string>>({
  get: () => props.selectedAccountIds || [],
  set: (val) => emit('update:selectedAccountIds', val),
});

const miniCalendarRange = computed<[Date, Date]>(() => {
  const monthStart = dayjs(`${props.miniYear}-${props.miniMonth}-01`, 'YYYY-M-D');
  const weekDay = monthStart.day();
  const offsetFromMonday = (weekDay + 6) % 7;
  const rangeStart = monthStart.subtract(offsetFromMonday, 'day');
  const rangeEnd = rangeStart.add(41, 'day');
  return [rangeStart.toDate(), rangeEnd.toDate()];
});
const weekDayLabels = computed(() => {
  if (preferences.app.locale === 'en-US')
    return ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
  return ['一', '二', '三', '四', '五', '六', '日'];
});
const miniCalendarCells = computed(() => {
  const [start] = miniCalendarRange.value;
  const startDay = dayjs(start);
  const tz = calendarTz.value;
  const selected = dayjs(props.modelValue).tz(tz).format('YYYY-MM-DD');
  const today = dayjs().tz(tz).format('YYYY-MM-DD');
  return Array.from({ length: 42 }, (_, index) => {
    const d = startDay.add(index, 'day');
    const ymd = d.format('YYYY-MM-DD');
    return {
      date: d.toDate(),
      day: d.date(),
      inCurrentMonth: d.month() + 1 === props.miniMonth,
      isSelected: ymd === selected,
      isToday: ymd === today,
    };
  });
});

function localeTag(): string {
  switch (preferences.app.locale) {
    case 'en-US': {
      return 'en-US';
    }
    case 'zh-TW': {
      return 'zh-TW';
    }
    case 'th-TH': {
      return 'th-TH';
    }
    case 'vi-VN': {
      return 'vi-VN';
    }
    default: {
      return 'zh-CN';
    }
  }
}

function formatYearOption(year: number): string {
  if (preferences.app.locale === 'en-US') return String(year);
  if (preferences.app.locale === 'th-TH' || preferences.app.locale === 'vi-VN') {
    return String(year);
  }
  return `${year}年`;
}

function formatMonthOption(month: number): string {
  if (preferences.app.locale === 'zh-CN' || preferences.app.locale === 'zh-TW') {
    return `${month}月`;
  }
  const tag = localeTag();
  return new Intl.DateTimeFormat(tag, { month: 'long' }).format(
    new Date(2000, month - 1, 1),
  );
}

function onCalendarUpdate(value: Date) {
  emit('update:modelValue', value);
}

function onYearUpdate(value: number | string) {
  const year = Number(value);
  emit('update:miniYear', year);
  const currentDay = dayjs(props.modelValue).date();
  const maxDay = dayjs(`${year}-${props.miniMonth}-01`, 'YYYY-M-D').daysInMonth();
  const day = Math.min(currentDay, maxDay);
  const nextDate = dayjs(
    `${year}-${props.miniMonth}-${day}`,
    'YYYY-M-D',
  ).toDate();
  emit('update:modelValue', nextDate);
}

function onMonthUpdate(value: number | string) {
  const month = Number(value);
  emit('update:miniMonth', month);
  const currentDay = dayjs(props.modelValue).date();
  const maxDay = dayjs(`${props.miniYear}-${month}-01`, 'YYYY-M-D').daysInMonth();
  const day = Math.min(currentDay, maxDay);
  const nextDate = dayjs(
    `${props.miniYear}-${month}-${day}`,
    'YYYY-M-D',
  ).toDate();
  emit('update:modelValue', nextDate);
}
</script>

<template>
  <div class="side-controls">
    <div class="mini-calendar">
      <div class="mini-calendar-header">
        <el-select
          :model-value="miniYear"
          class="mini-year"
          size="small"
          @update:model-value="onYearUpdate"
        >
          <el-option
            v-for="year in yearOptions"
            :key="year"
            :label="formatYearOption(year)"
            :value="year"
          />
        </el-select>
        <el-select
          :model-value="miniMonth"
          class="mini-month"
          size="small"
          @update:model-value="onMonthUpdate"
        >
          <el-option
            v-for="month in monthOptions"
            :key="month"
            :label="formatMonthOption(month)"
            :value="month"
          />
        </el-select>
      </div>
      <div class="mini-calendar-body">
        <div class="mini-week-header">
          <div v-for="label in weekDayLabels" :key="label" class="mini-week-label">
            {{ label }}
          </div>
        </div>
        <div class="mini-grid">
          <button
            v-for="cell in miniCalendarCells"
            :key="dayjs(cell.date).format('YYYY-MM-DD')"
            type="button"
            :class="[
              'mini-day',
              {
                'is-selected': cell.isSelected,
                'is-today': cell.isToday,
                'is-out-month': !cell.inCurrentMonth,
              },
            ]"
            @click="onCalendarUpdate(cell.date)"
          >
            {{ cell.day }}
          </button>
        </div>
      </div>
    </div>

    <AccountMultiSelect
      v-model="selectedAccountIdsModel"
      :account-options="accountOptions"
    />
  </div>
</template>

<style scoped>
.side-controls {
  display: flex;
  flex-direction: column;
  flex: 0 0 260px;
  flex-shrink: 0;
  width: 260px;
  min-height: 0;
  max-width: 100%;
  margin-right: 10px;
  overflow-x: hidden;
}

.mini-calendar {
  box-sizing: border-box;
  flex-shrink: 0;
  max-width: 100%;
  border: 1px solid var(--el-border-color, #d9d9d9);
  border-radius: 4px;
  overflow: hidden;
}

.mini-calendar-header {
  display: flex;
  flex-wrap: nowrap;
  gap: 8px;
  align-items: center;
  padding: 10px 12px;
}

.mini-year {
  flex-shrink: 0;
  width: 100px;
}

.mini-month {
  flex: 1 1 auto;
  min-width: 112px;
}

.mini-day {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  margin: 0 auto;
  font-size: 14px;
  color: var(--el-text-color-primary);
}

.mini-day.is-selected {
  color: #fff;
  background: var(--el-color-primary);
  border-radius: 6px;
}

.mini-day.is-today:not(.is-selected) {
  font-weight: 600;
  color: var(--el-color-primary);
}

.mini-day.is-out-month:not(.is-selected) {
  color: var(--el-text-color-secondary);
}

.mini-day:hover:not(.is-selected) {
  background: #ecf5ff;
  border-radius: 6px;
}

.mini-calendar-body {
  padding: 12px 20px 0;
}

.mini-week-header {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  margin-bottom: 2px;
}

.mini-week-label {
  height: 32px;
  line-height: 32px;
  text-align: center;
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-regular);
}

.mini-grid {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  row-gap: 2px;
}

.mini-day {
  border: none;
  background: transparent;
  cursor: pointer;
}
</style>
