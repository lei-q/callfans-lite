<script setup lang="ts">
import { type CalendarTimeZoneArea, useFullCalendarStore } from '#/store/fullCalendar';

import { $t, $te } from '@vben/locales';
import { computed, nextTick, onBeforeUnmount, ref } from 'vue';

import { TimeZoneGroups } from './config';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

dayjs.extend(utc);
dayjs.extend(timezone);

const FLAG_IMAGES = import.meta.glob<{ default: string }>(
  '../../assets/image/flag/*.png',
  { eager: true },
);

function getFlagSrc(flag?: string) {
  if (!flag) return '';
  return FLAG_IMAGES[`../../assets/image/flag/${flag}.png`]?.default ?? '';
}

const emit = defineEmits<{
  (e: 'afterSuccess'): void;
}>();

function translate(key: string) {
  return $t(key as any);
}

function translateExists(key: string) {
  return $te(key as any);
}

const visible = ref(false);
const nowTick = ref(dayjs());
const isSecondEven = ref(false);
const applying = ref(false);

let timer: ReturnType<typeof setInterval> | undefined;

const fcStore = useFullCalendarStore();

const translatedTimeZoneGroups = computed(() => {
  const groupLabelMap: Record<string, string> = {
    AFRICA: translate('timeZone.groups.africa'),
    AMERICAS: translate('timeZone.groups.americas'),
    ASIA_PACIFIC: translate('timeZone.groups.asiaPacific'),
    EUROPE_SOUTH_NORTH_EAST: translate('timeZone.groups.europeSouthNorthEast'),
    EUROPE_WEST_CENTRAL: translate('timeZone.groups.europeWestCentral'),
    MIDDLE_EAST: translate('timeZone.groups.middleEast'),
  };

  return TimeZoneGroups.map((group) =>
    group.map((child) => ({
      ...child,
      label: groupLabelMap[child.prop] || child.label,
      children: child.children.map((area) => ({
        ...area,
        label: translateExists(`fullcalendar.timeZone.${area.abbr}`)
          ? translate(`fullcalendar.timeZone.${area.abbr}`)
          : area.label,
      })),
    })),
  );
});

function formatTime(tz: string, format = 'DD') {
  return nowTick.value.tz(tz).format(format);
}

function pickTimeZone(area: CalendarTimeZoneArea) {
  if (applying.value) return;
  if (fcStore.timeZone.value?.value === area.value) {
    cancelFn();
    return;
  }
  applying.value = true;
  fcStore.setTimeZone(area);
  cancelFn();
  nextTick(() => {
    emit('afterSuccess');
    window.setTimeout(() => {
      applying.value = false;
    }, 600);
  });
}

function open() {
  visible.value = true;
  timer = setInterval(() => {
    nowTick.value = dayjs();
    isSecondEven.value = dayjs().second() % 2 === 0;
  }, 1000);
}

function cancelFn() {
  visible.value = false;
  if (timer) {
    clearInterval(timer);
    timer = undefined;
  }
}

onBeforeUnmount(() => {
  if (timer) clearInterval(timer);
});

defineExpose({
  cancelFn,
  open,
});
</script>

<template>
  <ElDialog
    v-model="visible"
    append-to-body
    destroy-on-close
    :footer="false"
    :title="$t('timeZone.title')"
    width="1100px"
    class="time-zone-dialog"
    @closed="cancelFn"
  >
    <ul class="card">
      <li v-for="(item, index) in translatedTimeZoneGroups" :key="index">
        <div v-for="(child, childIndex) in item" :key="childIndex" class="card-item">
          <h3 class="title">{{ child.label }}</h3>
          <div class="list">
            <div
              v-for="area in child.children"
              :key="area.value"
              class="list-item"
              role="button"
              tabindex="0"
              @click.stop="pickTimeZone(area)"
              @keydown.enter.prevent="pickTimeZone(area)"
            >
              <ElTooltip placement="top" :teleported="true">
                <template #content>
                  {{ formatTime(area.value, 'YYYY-MM-DD dddd') }}
                </template>
                <div class="day">{{ formatTime(area.value) }}</div>
              </ElTooltip>
              <div class="clock">
                <span class="clock-label">{{ formatTime(area.value, 'HH') }}</span>
                <span class="blink" :class="{ opacity: isSecondEven }">:</span>
                <span class="clock-label right">{{ formatTime(area.value, 'mm') }}</span>
              </div>
              <img
                v-if="getFlagSrc(area.flag)"
                :src="getFlagSrc(area.flag)"
                alt=""
                class="flag"
                loading="lazy"
                decoding="async"
              />
              <span v-else class="flag-ph" aria-hidden="true" />
              <div class="label">{{ area.label }}</div>
            </div>
          </div>
        </div>
      </li>
    </ul>
  </ElDialog>
</template>

<style scoped>
.card {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 15px;
  padding-bottom: 20px;
}

.card-item {
  padding: 19px 5px 10px;
  font-size: 13px;
  color: var(--el-text-color-primary);
  background-color: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}

.title {
  padding: 0 0 10px;
  margin: 0;
  overflow: hidden;
  font-size: 16px;
  font-weight: bold;
  color: var(--el-text-color-primary);
  text-overflow: ellipsis;
}

.list-item {
  display: flex;
  gap: 5px;
  align-items: center;
  margin-bottom: 5px;
  cursor: pointer;
}

.list-item:last-child {
  margin-bottom: 0;
}

.list-item:hover .label {
  text-decoration: underline;
}

.day {
  position: relative;
  display: inline-block;
  align-self: center;
  padding: 0 1px;
  font-size: 10px;
  color: var(--el-text-color-primary);
  background-color: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
}

.day::before {
  position: absolute;
  top: -3px;
  left: -1px;
  width: calc(100% + 2px);
  height: 3px;
  content: '';
  background-color: red;
}

.clock {
  font-size: 12px;
  font-weight: bold;
  color: #409eff;
}

.blink.opacity {
  opacity: 0;
}

.clock-label {
  font-family: monospace;
}

.label {
  flex: 1;
  color: var(--el-text-color-regular);
}

.flag {
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  border-radius: 2px;
  object-fit: cover;
}

.flag-ph {
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  border-radius: 2px;
  background: rgb(0 0 0 / 8%);
}
</style>
