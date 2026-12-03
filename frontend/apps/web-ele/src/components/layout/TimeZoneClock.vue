<script lang="ts" setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { storeToRefs } from 'pinia';

import TimeZone from '#/components/TimeZone/index.vue';
import { useFullCalendarStore } from '#/store/fullCalendar';

dayjs.extend(utc);
dayjs.extend(timezone);

const fullCalendarStore = useFullCalendarStore();
const { timeZone: fcTimeZoneRef } = storeToRefs(fullCalendarStore);

const timeZoneRef = ref<InstanceType<typeof TimeZone> | null>(null);
const nowTick = ref(dayjs());
let clockTimer: ReturnType<typeof setInterval> | undefined;

/** 和 Fullcalendar 工具栏保持同一文案 */
const resolvedTimeZoneLabel = computed(() => {
  const area = fcTimeZoneRef.value;
  if (!area) return '';
  const key = `fullcalendar.timeZone.${area.abbr}`;
  const tx = $t(key as any);
  if (area.abbr && tx !== key) return tx;
  return area.label || '';
});

/** 当前时区实时时间 */
const currentTimeText = computed(() => {
  const tzValue = fcTimeZoneRef.value?.value;
  if (!tzValue) return '';
  return nowTick.value.tz(tzValue).format('HH:mm:ss');
});

function openTimeZone() {
  timeZoneRef.value?.open?.();
}

function startClock() {
  if (clockTimer) return;
  clockTimer = setInterval(() => {
    nowTick.value = dayjs();
  }, 1000);
}

onMounted(() => {
  startClock();
});

onBeforeUnmount(() => {
  if (clockTimer) {
    clearInterval(clockTimer);
    clockTimer = undefined;
  }
});
</script>

<template>
  <el-button
    v-if="resolvedTimeZoneLabel"
    class="time-zone-info"
    link
    type="primary"
    :title="$t('timeZone.title')"
    @click="openTimeZone"
  >
    <span class="time-zone-name">{{ resolvedTimeZoneLabel }}</span>
    <span class="time-zone-sep">：</span>
    <span class="time-zone-time">{{ currentTimeText }}</span>
  </el-button>
  <TimeZone ref="timeZoneRef" />
</template>

<style scoped>
.time-zone-name {
  white-space: nowrap;
}
/* 等宽数字，防止秒数跳动宽度抖动 */
.time-zone-time {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
</style>
