<script lang="ts" setup>
/**
 * 顶栏时钟：只显示本机系统时区下的当前时间。
 * - 时区跟系统走（Intl 解析出的时区），桌面端不提供手动切换；
 * - 因此这里只是展示，不响应点击，也不再挂时区选择弹窗。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { storeToRefs } from 'pinia';

import { useFullCalendarStore } from '#/store/fullCalendar';

dayjs.extend(utc);
dayjs.extend(timezone);

const fullCalendarStore = useFullCalendarStore();
const { timeZone: fcTimeZoneRef } = storeToRefs(fullCalendarStore);

const nowTick = ref(dayjs());
let clockTimer: ReturnType<typeof setInterval> | undefined;

/** 系统时区的本地化名称（如「中国 • 上海」），和日历工具栏口径一致 */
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
  <div v-if="resolvedTimeZoneLabel" class="time-zone-info">
    <span class="time-zone-name">{{ resolvedTimeZoneLabel }}</span>
    <span class="time-zone-sep">：</span>
    <span class="time-zone-time">{{ currentTimeText }}</span>
  </div>
</template>

<style scoped>
.time-zone-info {
  display: inline-flex;
  align-items: center;
  padding: 0 8px;
  margin-right: 4px;
  color: hsl(var(--foreground));
  white-space: nowrap;
}
.time-zone-name {
  white-space: nowrap;
}
/* 等宽数字，防止秒数跳动宽度抖动 */
.time-zone-time {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
</style>