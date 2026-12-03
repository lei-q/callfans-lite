<script lang="ts" setup>
import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { computed, reactive, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';
import type { FormInstance, FormRules } from 'element-plus';

import { useDictStore } from '#/store';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { formatScheduleWallClock } from '#/views/Task/component/Fullcalendar/scheduleSaveFormat';

dayjs.extend(utc);
dayjs.extend(timezone);

export type ScheduleFormPayload = Record<string, any>;

const props = defineProps<{
  event?: null | ScheduleFormPayload;
  modelValue: boolean;
}>();

const emit = defineEmits<{
  (event: 'submit', payload: ScheduleFormPayload): void;
  (event: 'update:modelValue', value: boolean): void;
}>();

const dictStore = useDictStore();
const fullCalendarStore = useFullCalendarStore();
const calendarTz = computed(
  () => fullCalendarStore.timeZone?.value ?? LOCAL_TIMEZONE,
);
const scheduleTypeOptions = computed(() => dictStore.getDictOptions('SCHEDULE_TYPE'));

const formRef = ref<FormInstance>();
const formState = reactive<ScheduleFormPayload>({
  endTime: '',
  repeatInterval: 5,
  scheduleType: 'SINGLE',
  start: '',
  end: '',
  title: '',
});

const showRepeatInterval = computed(() => formState.scheduleType === 'MINUTE');
const showEndTime = computed(
  () => !!formState.scheduleType && formState.scheduleType !== 'SINGLE',
);

const minuteOptions = computed(() =>
  [5, 10, 15, 30, 60].map((value) => ({
    label: $t('task.intervalMinutes', { n: value }),
    value,
  })),
);

const rules = computed<FormRules>(() => ({
  endTime: [
    {
      message: $t('taskForm.pleaseSelectEndTime'),
      required: showEndTime.value,
      trigger: 'change',
    },
  ],
  repeatInterval: [
    {
      message: $t('taskForm.pleaseSelectIntervalTime'),
      required: showRepeatInterval.value,
      trigger: 'change',
    },
  ],
  scheduleType: [{ message: $t('taskForm.pleaseSelectRepeatType'), required: true, trigger: 'change' }],
  start: [{ message: $t('task.startTimeRequired'), required: true, trigger: 'change' }],
  end: [{ message: $t('task.endTimeRequired'), required: true, trigger: 'change' }],
  title: [{ message: $t('task.titleRequired'), required: true, trigger: 'blur' }],
}));

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
});

watch(
  () => props.event,
  (event) => {
    formState.title = event?.title || '';
    formState.start = event?.start || '';
    formState.end = event?.end || '';
    formState.scheduleType = event?.scheduleType || 'SINGLE';
    formState.repeatInterval = event?.repeatInterval ?? 5;
    const deadline = event?.repeatEndTime ?? event?.endTime;
    formState.endTime = formatScheduleWallClock(deadline, calendarTz.value);
  },
  { immediate: true },
);

watch(
  () => formState.scheduleType,
  (val) => {
    if (val !== 'MINUTE') {
      formState.repeatInterval = 5;
    }
    if (val === 'SINGLE') {
      formState.endTime = '';
    }
  },
);

function close() {
  visible.value = false;
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  if (new Date(formState.end || '').getTime() <= new Date(formState.start || '').getTime()) {
    ElMessage.warning($t('task.endTimeLaterThanStart'));
    return;
  }

  const deadlineStr = formState.endTime;
  const payload: ScheduleFormPayload = { ...props.event, ...formState };
  payload.repeatEndTime = deadlineStr || undefined;
  delete payload.endTime;

  if (payload.scheduleType !== 'MINUTE') {
    payload.repeatInterval = undefined;
  }

  if (payload.scheduleType === 'SINGLE') {
    payload.repeatEndTime = undefined;
    payload.repeatInterval = undefined;
  }

  emit('submit', payload);
  close();
}
</script>

<template>
  <el-dialog v-model="visible" :title="$t('task.editSchedule')" destroy-on-close width="560px">
    <el-form ref="formRef" :model="formState" :rules="rules" label-width="96px">
      <el-form-item :label="$t('task.taskName')" prop="title">
        <el-input v-model="formState.title" />
      </el-form-item>
      <el-form-item :label="$t('taskForm.repeatType')" prop="scheduleType">
        <el-select v-model="formState.scheduleType" class="w-full">
          <el-option
            v-for="item in scheduleTypeOptions"
            :key="String(item.name)"
            :label="item.content"
            :value="item.name"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="showRepeatInterval" :label="$t('taskForm.intervalTime')" prop="repeatInterval">
        <el-select v-model="formState.repeatInterval" class="w-full">
          <el-option v-for="item in minuteOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="showEndTime" :label="$t('taskForm.endTime')" prop="endTime">
        <el-date-picker
          v-model="formState.endTime"
          class="w-full"
          format="YYYY-MM-DD HH:mm:ss"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
        />
      </el-form-item>
      <el-form-item :label="$t('task.startTime')" prop="start">
        <el-date-picker
          v-model="formState.start"
          class="w-full"
          format="YYYY-MM-DD HH:mm:ss"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
        />
      </el-form-item>
      <el-form-item :label="$t('task.endTime')" prop="end">
        <el-date-picker
          v-model="formState.end"
          class="w-full"
          format="YYYY-MM-DD HH:mm:ss"
          type="datetime"
          value-format="YYYY-MM-DD HH:mm:ss"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="close">{{ $t('common.cancel') }}</el-button>
      <el-button type="primary" @click="submit">{{ $t('common.confirm') }}</el-button>
    </template>
  </el-dialog>
</template>
