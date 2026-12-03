<script setup lang="ts">
import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { storeToRefs } from 'pinia';
import { computed, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { updateSystemPlanApi } from '#/api';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import Fullcalendar from '#/views/Task/component/Fullcalendar/index.vue';
import { toRepeatEventRgbaColor } from '#/views/Task/component/Fullcalendar/calendarHelpers';
import {
  formatScheduleForCalendarDisplay,
  parseScheduleInstant,
  scheduleSaveFormat,
} from '#/views/Task/component/Fullcalendar/scheduleSaveFormat';

dayjs.extend(utc);
dayjs.extend(timezone);

type DictOption = { content?: string; name?: string };

const props = withDefaults(
  defineProps<{
    planScopeOptions?: DictOption[];
    rowType?: string;
  }>(),
  {
    planScopeOptions: () => [],
    rowType: '',
  },
);

const emit = defineEmits<{
  (event: 'success', payload?: { refreshType?: string }): void;
}>();

const visible = ref(false);
const loading = ref(false);
const confirmLoading = ref(false);
const externalVersion = ref(0);
const submitData = ref<Record<string, any>>({});
const calendarEvents = ref<Record<string, any>[]>([]);
/** 接口还原后的主日程（不含循环子项），对齐旧项目 calendarEvents 仅 parent */
const basePlanSchedules = ref<Record<string, any>[]>([]);
const viewRange = ref({ endMs: 0, startMs: 0 });
const delScheduleIds = ref<Array<number | string>>([]);

const fullCalendarStore = useFullCalendarStore();
const { timeZone } = storeToRefs(fullCalendarStore);

const isView = computed(() => props.rowType === 'view');

const planScopeName = computed(() => {
  const name = submitData.value?.planScope;
  if (!name) return '';
  return props.planScopeOptions.find((item) => item.name === name)?.content || '';
});

function calendarTz() {
  return timeZone.value.value || LOCAL_TIMEZONE;
}

function getMillis(value: any) {
  const ms = parseScheduleInstant(value, calendarTz());
  return Number.isNaN(ms) ? 0 : ms;
}

/** 对齐旧项目 dateUtils.generateRecurringEvents：仅展开当前视图范围内的循环子项 */
function generateRecurringEventsInRange(
  baseEvent: Record<string, any>,
  range: { endMs: number; startMs: number },
) {
  if (!baseEvent.repeatEndTime || baseEvent.scheduleType === 'SINGLE') return [];
  if (!range.startMs || !range.endMs) return [];

  const list: Record<string, any>[] = [];
  const startMs = getMillis(baseEvent.start);
  const endMs = getMillis(baseEvent.end);
  const duration = Math.max(5 * 60 * 1000, endMs - startMs);
  const repeatEnd = getMillis(baseEvent.repeatEndTime);
  const { startMs: rangeStart, endMs: rangeEnd } = range;

  let current = startMs;
  let guard = 0;
  while (current <= repeatEnd && guard < 2000) {
    guard += 1;
    if (current >= endMs) {
      const currentStart = current;
      const currentEnd = current + duration;
      const inRange =
        (currentStart >= rangeStart && currentStart <= rangeEnd) ||
        (currentEnd >= rangeStart && currentEnd <= rangeEnd) ||
        (currentStart <= rangeStart && currentEnd >= rangeEnd);
      if (inRange && current !== startMs) {
        const baseColour =
          baseEvent.taskColour || baseEvent.backgroundColor || baseEvent.color || '#409eff';
        const repeatColour = toRepeatEventRgbaColor(baseColour);
        list.push({
          ...baseEvent,
          backgroundColor: repeatColour,
          borderColor: repeatColour,
          color: repeatColour,
          end: currentEnd,
          id: `${baseEvent.id}-repeat-${guard}`,
          repeatParentId: baseEvent.id,
          scheduleStart: startMs,
          start: currentStart,
          taskColour: repeatColour,
          // 后面的循环子日程是「还没执行」的，不能继承父级这一次的执行状态
          taskStatus: undefined,
          taskStatusEnum: undefined,
          taskId: undefined,
          rpaTaskId: undefined,
          rpaJobId: undefined,
        });
      }
    }
    if (baseEvent.scheduleType === 'MINUTE') {
      const interval = Number(baseEvent.repeatInterval || 0);
      current += duration + interval * 60 * 1000;
    } else if (baseEvent.scheduleType === 'DAY') {
      current = dayjs.tz(current, calendarTz()).add(1, 'day').valueOf();
    } else if (baseEvent.scheduleType === 'WEEK') {
      current = dayjs.tz(current, calendarTz()).add(1, 'week').valueOf();
    } else if (baseEvent.scheduleType === 'MONTH') {
      current = dayjs.tz(current, calendarTz()).add(1, 'month').valueOf();
    } else {
      break;
    }
  }
  return list;
}

function formatPlanSchedulesBase(list: any[] = []) {
  const tz = calendarTz();
  const formatted: Record<string, any>[] = [];
  list.forEach((el) => {
    const event = formatScheduleForCalendarDisplay(el, tz);
    if (!event || !Number.isFinite(event.start)) return;
    formatted.push(event);
  });
  return formatted;
}

function refreshCalendarEventsForRange() {
  const base = basePlanSchedules.value;
  const range = viewRange.value;
  const merged: Record<string, any>[] = [...base];
  if (range.startMs && range.endMs) {
    base.forEach((ev) => {
      merged.push(...generateRecurringEventsInRange(ev, range));
    });
  }
  calendarEvents.value = merged;
  externalVersion.value += 1;
}

function onCalendarRangeChange(payload: {
  endMs?: number;
  startMs?: number;
}) {
  viewRange.value = {
    endMs: payload.endMs ?? 0,
    startMs: payload.startMs ?? 0,
  };
  refreshCalendarEventsForRange();
}

function open(params: Record<string, any>) {
  loading.value = true;
  const data = { ...(params || {}) };
  submitData.value = {
    ...data,
    planName: data.planName || $t('plannedManage.unnamedPlan'),
    planScope: data.planScope || 'PUBLIC',
  };
  delScheduleIds.value = [];
  viewRange.value = { endMs: 0, startMs: 0 };
  basePlanSchedules.value = formatPlanSchedulesBase(data.taskSchedules || []);
  calendarEvents.value = [...basePlanSchedules.value];
  externalVersion.value += 1;
  visible.value = true;
  setTimeout(() => {
    loading.value = false;
  }, 200);
}

function close() {
  visible.value = false;
  loading.value = false;
  confirmLoading.value = false;
  submitData.value = {};
  calendarEvents.value = [];
  basePlanSchedules.value = [];
  viewRange.value = { endMs: 0, startMs: 0 };
  delScheduleIds.value = [];
}

function updateCalendarRecords(record: Record<string, any>, operationType: string) {
  if (operationType === 'cutEvent') {
    basePlanSchedules.value = basePlanSchedules.value.filter(
      (item) => item.id != record.id && item.repeatParentId != record.id,
    );
    refreshCalendarEventsForRange();
    return;
  }
  const idx = basePlanSchedules.value.findIndex((item) => item.id == record.id);
  const tz = calendarTz();
  const merged = {
    ...(idx > -1 ? basePlanSchedules.value[idx] : {}),
    ...record,
    end: parseScheduleInstant(record.end, tz),
    start: parseScheduleInstant(record.start, tz),
  };
  if (idx > -1) {
    basePlanSchedules.value[idx] = merged;
  } else {
    basePlanSchedules.value.push(merged);
  }
  refreshCalendarEventsForRange();
}

function onCalendarSave(payload: { operationType: string; record: Record<string, any> }) {
  updateCalendarRecords(payload.record, payload.operationType);
}

function onBatchCalendarSave(payload: { operationType: string; records: Record<string, any>[] }) {
  for (const record of payload.records) {
    updateCalendarRecords(record, payload.operationType);
  }
}

function onCalendarDelete(payload: { scheduleIds: Array<number | string> }) {
  const ids = payload?.scheduleIds || [];
  if (!ids.length) return;
  ids.forEach((id) => {
    basePlanSchedules.value = basePlanSchedules.value.filter(
      (item) => item.id != id && item.repeatParentId != id,
    );
    if (typeof id === 'number' || /^\d+$/.test(String(id))) {
      delScheduleIds.value.push(id);
    }
  });
  refreshCalendarEventsForRange();
}

function findDuplicateStart(records: Record<string, any>[]) {
  const seen = new Set<number>();
  for (const item of records) {
    const ms = getMillis(item.start);
    if (!ms) continue;
    if (seen.has(ms)) {
      return dayjs(ms).tz(calendarTz()).format('YYYY-MM-DD');
    }
    seen.add(ms);
  }
  return '';
}

async function submit(planState = 'DRAFT') {
  if (isView.value) return;
  confirmLoading.value = true;
  try {
    if (!submitData.value?.planName) {
      ElMessage.warning($t('plannedManage.enterPlanName'));
      return;
    }
    const baseRecords = basePlanSchedules.value.filter((item) => !item.repeatParentId);
    const duplicateDate = findDuplicateStart(baseRecords);
    if (duplicateDate) {
      ElMessage.warning($t('plannedManage.saveFailed', { date: duplicateDate }));
      return;
    }
    const taskSchedules = baseRecords.map((item) =>
      scheduleSaveFormat(item, timeZone.value.value || LOCAL_TIMEZONE, item.durationTime || 10),
    );
    const payload: Record<string, any> = {
      ...submitData.value,
      delScheduleIds: [...new Set(delScheduleIds.value)],
      planState: submitData.value.planState || planState,
      taskSchedules,
    };
    delete payload.planSchedules;
    const response: any = await updateSystemPlanApi(payload);
    ElMessage.success($t('common.operationSuccess'));
    close();
    emit('success', { refreshType: payload?.id ? 'getPageList' : 'init' });
  } finally {
    confirmLoading.value = false;
  }
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    destroy-on-close
    size="80%"
    :close-on-click-modal="true"
    :show-close="true"
    @close="close"
  >
    <template #header>
      <div class="header-box">
        <div class="plan-scope">
          <span class="name">{{ planScopeName }}</span>
        </div>
        <div class="plan-box">
          <template v-if="isView">
            {{ submitData.planName }}
          </template>
          <template v-else>
            <el-input
              v-model="submitData.planName"
              :maxlength="30"
              :placeholder="$t('plannedManage.enterPlanNamePlaceholder')"
            />
          </template>
        </div>
      </div>
    </template>
    <div v-loading="loading" class="content">
      <Fullcalendar
        v-if="visible"
        :account-ids="[0]"
        :disabled="isView"
        :enable-event-batch-delete="!isView"
        :enable-event-drag="!isView"
        :events="calendarEvents"
        :external-version="externalVersion"
        :show-account-in-tooltip="false"
        :show-plan-schedule-sign="false"
        :slot-step-minutes="10"
        @delete-schedule="onCalendarDelete"
        @range-change="onCalendarRangeChange"
        @save-event="onCalendarSave"
        @batch-save-event="onBatchCalendarSave"
      />
    </div>
    <template #footer>
      <div class="footer-box">
        <el-button @click="close">
          {{ isView ? $t('common.close') : $t('common.cancel') }}
        </el-button>
        <el-button v-if="!isView" type="primary" :loading="confirmLoading" @click="submit('DRAFT')">
          {{ $t('common.save') }}
        </el-button>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.header-box {
  display: flex;
  align-items: center;
  width: 100%;
}

.plan-scope {
  margin-right: 10px;
}

.plan-scope .name {
  display: inline-flex;
  align-items: center;
  padding: 4px 12px;
  font-size: 12px;
  background-color: #a5f4a5;
  border-radius: 2px;
}

.plan-box {
  flex: 1;
  padding-right: 20px;
}

.content {
  height: calc(100vh - 190px);
  overflow: hidden;
}

.footer-box {
  display: flex;
  justify-content: center;
  gap: 10px;
}
</style>

