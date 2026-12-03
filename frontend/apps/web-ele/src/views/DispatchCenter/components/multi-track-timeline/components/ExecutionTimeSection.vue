<script lang="ts" setup>
import { computed, onMounted, ref } from 'vue';
import { $t } from '@vben/locales';
import { useVbenForm, z } from '#/adapter/form';
import { useDictStore, useDispatchTaskStore } from '#/store';
import { storeToRefs } from 'pinia';
import { formatDateTime } from '#/utils/date';

const dictStore = useDictStore();
const dispatchStore = useDispatchTaskStore();
const { selectedProjectDetail } = storeToRefs(dispatchStore);

const props = withDefaults(
  defineProps<{
    /** 事件状态，非 "待执行" 时禁用开始时间编辑 */
    eventStatus?: string;
    /** 是否只读（禁用所有控件） */
    disabled?: boolean;
  }>(),
  {
    disabled: false,
  },
);

/** 非待执行状态时开始时间不可修改 */
const startTimeDisabled = computed(
  () => props.eventStatus && props.eventStatus !== 'NOT_STARTED',
);

/** 防止 setValues 时 executeCycle onChange 误清 executeTimeRange */
let isSettingValues = false;

/** 控制时间范围选择器的显隐（依赖 executeCycle 是否为 CUSTOM_TIME） */
const showTimeRange = ref(false);

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'Select',
      fieldName: 'executeCycle',
      label: $t('dispatchCenter.eventForm.executeCycle'),
      componentProps: {
        disabled: props.disabled,
        options: [],
        labelKey: 'content',
        valueKey: 'name',
        placeholder: $t('dispatchCenter.eventForm.selectCycle'),
        onChange: (v: any) => {
          showTimeRange.value = v === 'CUSTOM_TIME';
          if (isSettingValues) return;
          if (v !== 'CUSTOM_TIME') {
            formApi.setValues({ executeTimeRange: null }, false);
          }
        },
      },
      rules: z.string().min(1, $t('dispatchCenter.eventForm.selectCycle')),
    },
    {
      component: 'Input',
      fieldName: 'executeTimeRange',
      label: $t('dispatchCenter.eventForm.timeRange'),
      dependencies: {
        show(values) {
          return values.executeCycle === 'CUSTOM_TIME';
        },
        triggerFields: ['executeCycle'],
      },
      rules: z
        .any()
        // 第一关：至少有一个值被填入（两个都空 → 提示选择起止时间）
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [start, end] = val;
            return !!(start || end);
          },
          { message: $t('multiTrackTimeline.pleaseSelectTimeRange') },
        )
        // 第二关：开始时间不能为空
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            return !!val[0];
          },
          { message: $t('multiTrackTimeline.pleaseSelectStartTime') },
        )
        // 第三关：结束时间不能为空
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            return !!val[1];
          },
          { message: $t('multiTrackTimeline.pleaseSelectEndTime') },
        )
        // 第四关：结束时间必须大于开始时间
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [start, end] = val;
            if (!start || !end) return true;
            return new Date(end).getTime() > new Date(start).getTime();
          },
          { message: $t('multiTrackTimeline.endTimeMustBeAfterStartTime') },
        )
        // 第五关：开始时间不能早于当前时间
        // ✅ 仅在【待执行/新增状态】启用；非待执行（编辑、已执行、取消等）直接放行
        .refine(
          (val) => {
            // ========== 关键判断 ==========
            // 非 NOT_STARTED 状态，跳过本条校验，直接返回 true
            if (startTimeDisabled.value) {
              return true;
            }
            // ==============================

            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [start] = val;
            if (!start || typeof start !== 'string') return true;
            const startTs = new Date(
              String(start).trim().replace(' ', 'T'),
            ).getTime();
            if (isNaN(startTs)) return true;
            return startTs >= Date.now();
          },
          { message: $t('multiTrackTimeline.startTimeExceedNow') },
        )
        // 第六关：结束时间不能超过项目结束时间
        .refine(
          (val) => {
            if (val === null || val === undefined) return true;
            if (!Array.isArray(val)) return false;
            const [, end] = val;
            if (!end || typeof end !== 'string') return true;
            const endTs = new Date(
              String(end).trim().replace(' ', 'T'),
            ).getTime();
            if (isNaN(endTs)) return true;
            const projectEndRaw = selectedProjectDetail.value?.endTime;
            if (!projectEndRaw) return true;
            const projectEndTs =
              typeof projectEndRaw === 'string'
                ? new Date(
                    String(projectEndRaw).trim().replace(' ', 'T'),
                  ).getTime()
                : Number(projectEndRaw);
            if (isNaN(projectEndTs)) return true;
            return endTs <= projectEndTs;
          },
          () => {
            const projectEndRaw = selectedProjectDetail.value?.endTime;
            const projectEndFormatted =
              typeof projectEndRaw === 'string'
                ? projectEndRaw
                : projectEndRaw != null
                  ? formatDateTime(Number(projectEndRaw))
                  : '';
            return {
              message: $t('multiTrackTimeline.endTimeExceedProjectEnd', {
                projectEndTime: projectEndFormatted,
              }),
            };
          },
        ),
      defaultValue: [],
    },
  ],
  showDefaultActions: false,
});
/** 禁用今天之前的日期（仅允许选择未来时间） */
function disabledDate(time: Date) {
  const today = new Date();
  today.setHours(0, 0, 0, 0);
  return time.getTime() < today.getTime();
}
async function validate(): Promise<boolean> {
  const { valid } = await formApi.validate();
  return valid;
}
async function getValues() {
  const { executeCycle, executeTimeRange } = await formApi.getValues();
  return { executeCycle, executeTimeRange };
}
async function reset() {
  showTimeRange.value = false;
  await formApi.resetForm();
}
function setValues(d: Record<string, any>) {
  let range: [string, string] | null = null;
  if (Array.isArray(d.executeTimeRange) && d.executeTimeRange.length === 2) {
    const toStr = (v: any): string => {
      if (v instanceof Date) return formatDateTime(v.getTime());
      if (typeof v === 'number') return formatDateTime(v);
      return String(v);
    };
    range = [toStr(d.executeTimeRange[0]), toStr(d.executeTimeRange[1])];
  }

  isSettingValues = true;
  formApi.setValues(
    {
      executeCycle: d.executeCycle || undefined,
      executeTimeRange: range ?? null,
    },
    false,
  );
  showTimeRange.value = (d.executeCycle || undefined) === 'CUSTOM_TIME';
  isSettingValues = false;
}
defineExpose({ validate, getValues, reset, setValues });

onMounted(() => {
  formApi.updateSchema([
    {
      fieldName: 'executeCycle',
      componentProps: { options: dictStore.getDictOptions('EXECUTE_CYCLE') },
    },
  ]);
});

const shortcutList = [
  { i18nKey: 'after10Min', minutes: 10 },
  { i18nKey: 'after20Min', minutes: 20 },
  { i18nKey: 'after30Min', minutes: 30 },
  { i18nKey: 'after1Hour', minutes: 60 },
  { i18nKey: 'after2Hour', minutes: 120 },
  { i18nKey: 'after4Hour', minutes: 240 },
];

const shortcuts = shortcutList.map((item) => ({
  text: $t(`dispatchCenter.dataPicker.${item.i18nKey}`),
  value: () => {
    const end = new Date(Date.now() + item.minutes * 60 * 1000);
    return end;
  },
}));
</script>

<template>
  <Form>
    <template
      #executeTimeRange="{ modelValue, 'onUpdate:modelValue': onUpdate }"
    >
      <div v-if="showTimeRange" class="time-range-row">
        <el-date-picker
          :model-value="(modelValue as any)?.[0] ?? ''"
          :shortcuts="shortcuts"
          :show-now="false"
          type="datetime"
          :placeholder="$t('dispatchCenter.eventForm.selectStartTime')"
          format="YYYY-MM-DD HH:mm:ss"
          value-format="YYYY-MM-DD HH:mm:ss"
          :disabled="props.disabled || startTimeDisabled"
          :default-time="new Date(Date.now() + 10 * 60 * 1000)"
          :disabled-date="disabledDate"
          @update:model-value="
            (v: string) => onUpdate([v, (modelValue as any)?.[1] ?? ''])
          "
        />
        <span class="time-range-sep">{{
          $t('dispatchCenter.taskForm.to')
        }}</span>
        <el-date-picker
          :model-value="(modelValue as any)?.[1] ?? ''"
          :shortcuts="shortcuts"
          :show-now="false"
          type="datetime"
          :placeholder="$t('dispatchCenter.eventForm.selectEndTime')"
          format="YYYY-MM-DD HH:mm:ss"
          value-format="YYYY-MM-DD HH:mm:ss"
          :disabled="props.disabled"
          :disabled-date="disabledDate"
          :default-time="new Date(Date.now() + 20 * 60 * 1000)"
          @update:model-value="
            (v: string) => onUpdate([(modelValue as any)?.[0] ?? '', v])
          "
        />
      </div>
    </template>
  </Form>
</template>

<style lang="scss" scoped>
.time-range-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  :deep(.el-date-editor) {
    flex: 1;
    min-width: 0;
  }

  .time-range-sep {
    flex-shrink: 0;
    color: var(--el-text-color-secondary);
    font-size: 13px;
  }
}
</style>
