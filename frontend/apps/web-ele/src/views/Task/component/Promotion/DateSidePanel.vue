<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { preferences } from '@vben/preferences';
import dayjs from 'dayjs';

const props = defineProps<{
  accountInfo: Record<string, any>;
  miniMonth: number;
  miniYear: number;
  modelValue: Date;
  monthOptions: number[];
  selectedAccountIds: Array<number | string>;
  yearOptions: number[];
}>();

const emit = defineEmits<{
  (event: 'update:miniMonth', value: number): void;
  (event: 'update:miniYear', value: number): void;
  (event: 'update:modelValue', value: Date): void;
  (event: 'update:selectedAccountIds', value: Array<number | string>): void;
}>();

function sameIds(a: Array<number | string> = [], b: Array<number | string> = []) {
  if (a.length !== b.length) return false;
  return a.every((item, index) => `${item}` === `${b[index]}`);
}

const selectedIds = ref<Array<number | string>>([...props.selectedAccountIds]);
const syncingFromProps = ref(false);
watch(
  () => props.selectedAccountIds,
  (value) => {
    if (sameIds(selectedIds.value, value || [])) return;
    syncingFromProps.value = true;
    selectedIds.value = [...(value || [])];
    syncingFromProps.value = false;
  },
  { deep: true, immediate: true },
);
watch(
  selectedIds,
  (value) => {
    if (syncingFromProps.value) return;
    if (sameIds(value || [], props.selectedAccountIds || [])) return;
    emit('update:selectedAccountIds', [...(value || [])]);
  },
  { deep: true },
);

const accountLine = computed(() => {
  const ip = props.accountInfo.deviceIp || '-';
  const nick = props.accountInfo.nickName || props.accountInfo.accountName || '';
  if (!nick) return ip;
  return `${ip}（${nick}）`;
});

const accountCheckboxValue = computed(
  () => props.accountInfo.id ?? props.accountInfo.accountId ?? props.selectedAccountIds[0],
);
const miniCalendarRange = computed<[Date, Date]>(() => {
  const monthStart = dayjs(`${props.miniYear}-${props.miniMonth}-01`, 'YYYY-M-D');
  const weekDay = monthStart.day();
  const offsetFromMonday = (weekDay + 6) % 7;
  const rangeStart = monthStart.subtract(offsetFromMonday, 'day');
  const rangeEnd = rangeStart.add(41, 'day');
  return [rangeStart.toDate(), rangeEnd.toDate()];
});
const weekDayLabels = computed(() => {
  if (preferences.app.locale === 'en-US') return ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
  return ['一', '二', '三', '四', '五', '六', '日'];
});
const miniCalendarCells = computed(() => {
  const [start] = miniCalendarRange.value;
  const startDay = dayjs(start);
  const selected = dayjs(props.modelValue).format('YYYY-MM-DD');
  const today = dayjs().format('YYYY-MM-DD');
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
    case 'zh-TW':
      return 'zh-TW';
    case 'en-US':
      return 'en-US';
    case 'th-TH':
      return 'th-TH';
    case 'vi-VN':
      return 'vi-VN';
    case 'zh-CN':
    default:
      return 'zh-CN';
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
  return new Intl.DateTimeFormat(tag, { month: 'long' }).format(new Date(2000, month - 1, 1));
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
  const nextDate = dayjs(`${year}-${props.miniMonth}-${day}`, 'YYYY-M-D').toDate();
  emit('update:modelValue', nextDate);
}

function onMonthUpdate(value: number | string) {
  const month = Number(value);
  emit('update:miniMonth', month);
  const currentDay = dayjs(props.modelValue).date();
  const maxDay = dayjs(`${props.miniYear}-${month}-01`, 'YYYY-M-D').daysInMonth();
  const day = Math.min(currentDay, maxDay);
  const nextDate = dayjs(`${props.miniYear}-${month}-${day}`, 'YYYY-M-D').toDate();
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
          <el-option v-for="year in yearOptions" :key="year" :label="formatYearOption(year)" :value="year" />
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

    <el-checkbox-group v-model="selectedIds" class="account-list">
      <el-checkbox
        v-if="accountCheckboxValue != null && accountCheckboxValue !== ''"
        :value="accountCheckboxValue"
      >
        <span class="lab">{{ accountLine }}</span>
      </el-checkbox>
    </el-checkbox-group>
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

.account-list {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  box-sizing: border-box;
  width: 100%;
  max-width: 260px;
  margin-top: 10px;
  min-height: 0;
  overflow-y: auto;
}

.account-list :deep(.el-checkbox) {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  width: 100%;
  margin-right: 0 !important;
  margin-bottom: 0 !important;
  min-height: 18px;
}

.account-list :deep(.el-checkbox + .el-checkbox) {
  margin-top: 0 !important;
}

.account-list :deep(.el-checkbox__input) {
  flex-shrink: 0;
  align-self: flex-start;
  margin-top: 1px;
}

.account-list :deep(.el-checkbox__inner),
.account-list :deep(.el-checkbox__inner::after),
.account-list :deep(.el-checkbox__input.is-checked .el-checkbox__inner),
.account-list :deep(.el-checkbox__input.is-indeterminate .el-checkbox__inner) {
  transition: none !important;
}

.account-list :deep(.el-checkbox__label) {
  flex: 1;
  min-width: 0;
  padding-left: 0 !important;
  line-height: 1.2 !important;
  white-space: normal;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.lab {
  display: block;
  width: 100%;
}

.account-list :deep(.el-checkbox__input.is-checked .el-checkbox__inner),
.account-list :deep(.el-checkbox__input.is-indeterminate .el-checkbox__inner) {
  background-color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}
</style>
