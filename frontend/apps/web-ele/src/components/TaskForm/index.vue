<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  getApplicationManagementPageApi,
  postApplicationManagementTypeApi,
  postTaskPlanPageApi,
} from '#/api';
import SubmitForm from '#/components/SubmitForm/index.vue';
import TagCascader from '#/components/TagCascader/index.vue';
import ComplianceAiButton from '#/compliance/components/ComplianceAiButton.vue';
import { useDictStore } from '#/store';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { trailingThrottle } from '#/utils/throttle';

import { formatScheduleWallClock } from '#/views/Task/component/Fullcalendar/scheduleSaveFormat';

import { buildTaskFormColumns } from './config';
import {
  FORM_TEMPLATE_PROP,
  applyFormTemplateToSubmitData,
  buildFormTemplateColumn,
  clearFormTemplateFromSubmitData,
  type FormTemplateItem,
} from './formTemplateHelper';
import {
  fetchDynamicFormDetail,
  formatDynamicFormFieldValue,
  normalizeElInputNumberValue,
  type DynamicFormColumnCtx,
} from './taskFormDynamicColumns';
import Slider from '#/components/Slider/index.vue';

import 'dayjs/locale/zh-cn';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';

dayjs.extend(utc);
dayjs.extend(timezone);
dayjs.locale('zh-cn');

import {
  getCurrentTimeWindow,
  resolveStartDayjs,
  roundMinutesToStep5,
} from '#/utils/time-range';

const minSliderValue = ref(0);
const maxSliderValue = ref(1439);
/** 左把手拖拽下限 = start 时间（对齐步长），禁止拖到过去 */
const dragMinValue = ref(0);

/**
 * intervalTime（repeatInterval）字段是否展示。
 * 与 scheduleTypeChangeFn 的 show 规则保持一致：仅 scheduleType === 'MINUTE' 时展示。
 */
const repeatIntervalVisible = computed(
  () => submitData.value.scheduleType === 'MINUTE',
);

/**
 * endTime 字段是否展示。
 * 与 scheduleTypeChangeFn 的 show 规则保持一致：有 scheduleType 且非 SINGLE 时展示。
 */
const endTimeVisible = computed(() => {
  const scheduleType = submitData.value.scheduleType;
  return !!scheduleType && scheduleType !== 'SINGLE';
});

/**
 * 计算 Slider 右把手拖拽上限（limit）及其限制来源（source）。
 * 单位：绝对分钟值（与 Slider min/max 坐标一致）。
 * intervalTime(repeatInterval) / endTime 为条件展示字段，仅在字段「出现（展示）」
 * 且有效时才参与上限计算。
 */
function computeSliderLimitCore(): {
  limit: number | undefined;
  source: 'interval' | 'endTime' | null;
} {
  const start = submitData.value.start;
  const repeatInterval = submitData.value.repeatInterval;
  const endTime = submitData.value.endTime;
  const tz = tzIana.value;

  const hasInterval =
    repeatIntervalVisible.value &&
    repeatInterval != null &&
    repeatInterval !== '' &&
    Number(repeatInterval) > 0;
  const hasEndTime = endTimeVisible.value && endTime != null && endTime !== '';

  if ((!hasInterval && !hasEndTime) || start == null) {
    return { limit: undefined, source: null };
  }

  const startBase = resolveStartDayjs(start, tz);
  const startMinutes = roundMinutesToStep5(
    startBase.hour() * 60 + startBase.minute(),
  );

  let intervalCandidate: number | undefined;
  let endTimeCandidate: number | undefined;

  // startTime + durationTime（执行持续时间） + repeatInterval（间隔）
  // 语义对齐 Promotion.generateRecurringEvents：下一次执行 = 当前开始 + durationTime + repeatInterval
  if (hasInterval) {
    const durationMinutes = Number(submitData.value.durationTime ?? 0) || 0;
    intervalCandidate = roundMinutesToStep5(
      startMinutes + durationMinutes + Number(repeatInterval),
    );
  }

  // endTime 转为绝对分钟（基于 start 所在日的 00:00 起算）
  if (hasEndTime) {
    const endDayjs = dayjs.tz(endTime, tz);
    if (endDayjs.isValid()) {
      const startOfDay = startBase.startOf('day');
      const diffMinutes = Math.round(
        (endDayjs.valueOf() - startOfDay.valueOf()) / 60_000,
      );
      endTimeCandidate = roundMinutesToStep5(diffMinutes);
    }
  }

  let limit: number | undefined;
  let source: 'interval' | 'endTime' | null = null;

  if (intervalCandidate != null && endTimeCandidate != null) {
    if (intervalCandidate <= endTimeCandidate) {
      limit = intervalCandidate;
      source = 'interval';
    } else {
      limit = endTimeCandidate;
      source = 'endTime';
    }
  } else if (intervalCandidate != null) {
    limit = intervalCandidate;
    source = 'interval';
  } else if (endTimeCandidate != null) {
    limit = endTimeCandidate;
    source = 'endTime';
  }

  // 兜底：上限不得早于 start（避免滑块锁死），并 clamp 到窗口终点
  // （避免 endTime 跨天/越界时 limit 超出 Slider range 导致限制失效）
  if (limit != null) {
    if (limit < startMinutes) limit = startMinutes;
    const maxSlider = maxSliderValue.value;
    if (limit > maxSlider) limit = maxSlider;
  }

  return { limit, source };
}

/** 右把手拖拽上限，基于 repeatInterval 与 endTime 动态计算 */
const sliderMaxValueLimit = computed(() => computeSliderLimitCore().limit);

/** 延后执行开关 */
const delayEnabled = ref(false);

/**
 * Slider margin：固定 0，允许左右把手重叠（最小延后 0 分钟）。
 * noUiSlider 的 margin 是「两把手最小间距」，此前设 30 会阻止右把手拖到左把手（start）位置。
 */
const sliderEffectiveInterval = computed(() => 0);

/** maxValue 限制来源：interval（间隔时间）或 endTime（截止时间），用于超限提示文案 */
const sliderConstraintSource = computed(() => computeSliderLimitCore().source);

/** 根据 start 计算默认 timeZone：[start, start + durationMinutes] */
function calcDefaultTimeZone(durationMinutes = 120): [number, number] {
  const rawStart = submitData.value.start;
  const tz = tzIana.value;
  const base = resolveStartDayjs(rawStart, tz);
  const currentMinutes = base.hour() * 60 + base.minute();
  const tStart = roundMinutesToStep5(currentMinutes);

  // 动态 duration：若 maxValue 约束下的可延迟时长 > 120 则采用
  // const maxLimit = sliderMaxValueLimit.value;
  // if (maxLimit != null) {
  //   const maxDelay = maxLimit - tStart;
  //   if (maxDelay > 120) {
  //     durationMinutes = maxDelay;
  //   }
  // }

  // 兜底：tEnd 不得超过 Slider 的 max 范围，避免极端值引发连锁反应
  const maxSlider = maxSliderValue.value;
  let tEnd = roundMinutesToStep5(tStart + durationMinutes);
  if (tEnd > maxSlider) {
    tEnd = maxSlider;
  }

  return [tStart, tEnd];
}

function onDelayToggle(val: boolean) {
  console.log('onDelayToggle', val);
  delayEnabled.value = val;
  // 使用 nextTick 解耦：先让 v-if 完成 Slider 挂载/卸载，再更新 timeZone，
  // 避免 ElSwitch → Slider mount → emit → submitData → form re-render 的同步链
  nextTick(() => {
    if (val) {
      submitData.value.timeZone = calcDefaultTimeZone();
    } else {
      submitData.value.timeZone = [0, 0];
    }
    console.log('onDelayToggle', submitData.value.timeZone);
  });
}

const emit = defineEmits<{
  (e: 'submit-success', payload: Record<string, any>): void;
}>();

const dictStore = useDictStore();
const fullCalendarStore = useFullCalendarStore();

function translate(key: string) {
  return $t(key);
}

const visible = ref(false);
const confirmLoading = ref(false);
const submitFormRef = ref<InstanceType<typeof SubmitForm>>();
const columns = ref<any[]>([]);
const otherColumns = ref<any[]>([]);
const formColumns = ref<any[]>([]);
const submitData = ref<Record<string, any>>({});
/** 批量编辑：不回显参数，弹框里的值（含空值）原样提交 */
const batchMode = ref(false);
const taskTypeCache = ref<Record<string, any[]>>({});
const applicationTypeList = ref<any[]>([]);
const appList = ref<any[]>([]);
const taskList = ref<any[]>([]);
const tagNameValue = ref<number | string | undefined>(undefined);
const formTemplateList = ref<FormTemplateItem[]>([]);

const tzIana = computed(
  () => fullCalendarStore.timeZone?.value ?? LOCAL_TIMEZONE,
);

const baseColumns = computed(() => buildTaskFormColumns((k) => translate(k)));

const dynamicCtx = computed(
  (): DynamicFormColumnCtx => ({
    dictInfo: dictStore.dictInfo as Record<string, any>,
    submitData,
    t: translate,
  }),
);

function generateVariableNumberByRange(
  minRaw: unknown,
  maxRaw: unknown,
  col: Record<string, any> = {},
) {
  const min = Number(minRaw);
  const max = Number(maxRaw);
  if (!Number.isFinite(min) || !Number.isFinite(max)) return maxRaw;
  if (min >= max) return min;

  const precision = Number.isFinite(Number(col?.precision))
    ? Number(col.precision)
    : 0;
  const scale = 10 ** Math.max(0, precision);
  const minInt = Math.round(min * scale);
  const maxInt = Math.round(max * scale);
  if (minInt >= maxInt) return Number((minInt / scale).toFixed(precision));

  const stepRaw = Number(col?.step);
  const stepInt =
    Number.isFinite(stepRaw) && stepRaw > 0 ? Math.round(stepRaw * scale) : 1;
  const safeStep = stepInt > 0 ? stepInt : 1;

  const span = maxInt - minInt;
  const slots = Math.floor(span / safeStep);
  if (slots <= 0) {
    return Number((minInt / scale).toFixed(precision));
  }
  const hit = Math.floor(Math.random() * (slots + 1));
  const valueInt = minInt + hit * safeStep;
  const clamped = Math.min(valueInt, maxInt);
  return Number((clamped / scale).toFixed(precision));
}

function compactVariableNumberPayload(data: Record<string, any>) {
  otherColumns.value.forEach((col) => {
    if (col?.type !== 'variableNumber' || !col.prop) return;
    const prop = col.prop;
    const mode = data[`${prop}_mode`] || 'fixed';
    if (mode === 'range') {
      data[prop] = generateVariableNumberByRange(
        data[`${prop}_min`],
        data[`${prop}_max`],
        col,
      );
    } else if (mode === 'increment') {
      const initial = Number(data[`${prop}_initial`] ?? 0);
      const step = Number(data[`${prop}_step`] ?? 0);
      data[prop] = initial + step;
    }
  });
  return data;
}

function initFormData(type: string | number) {
  const sourceData = submitData.value || {};
  const next: Record<string, any> = {
    id: sourceData.id,
  };

  columns.value.forEach((el) => {
    if (![null, undefined, ''].includes(sourceData[el.prop])) {
      next[el.prop] = formatDynamicFormFieldValue(sourceData[el.prop], el.type);
    } else if (![null, undefined, ''].includes(el.defaultValue)) {
      next[el.prop] = formatDynamicFormFieldValue(el.defaultValue, el.type);
    }
  });

  otherColumns.value.forEach((el) => {
    if (
      type === 'init' &&
      ![null, undefined, ''].includes(sourceData[el.prop])
    ) {
      next[el.prop] = formatDynamicFormFieldValue(sourceData[el.prop], el.type);
    } else if (![null, undefined, ''].includes(el.defaultValue)) {
      next[el.prop] = formatDynamicFormFieldValue(el.defaultValue, el.type);
    }

    if (el.type === 'variableNumber' && el.prop) {
      const prop = el.prop;
      const keys = [
        `${prop}_mode`,
        `${prop}_min`,
        `${prop}_max`,
        `${prop}_initial`,
        `${prop}_step`,
      ];
      keys.forEach((key) => {
        if (!Object.prototype.hasOwnProperty.call(sourceData, key)) return;
        if (key.endsWith('_mode')) {
          next[key] = sourceData[key];
        } else {
          next[key] = normalizeElInputNumberValue(sourceData[key]);
        }
      });
    }
  });

  const invalidValue = [null, undefined, ''];
  if (!invalidValue.includes(sourceData.tagId)) {
    next.tagId = sourceData.tagId;
  }

  if (!invalidValue.includes(sourceData.formTemplateId)) {
    next.formTemplateId = sourceData.formTemplateId;
  }

  // 保留 timeZone（Slider 拖拽后的值，initFormData 不重置它）
  if (sourceData.timeZone !== undefined) {
    next.timeZone = sourceData.timeZone;
  }

  // 保留 start 字段（initFormData 重建 submitData 时不包含它）
  if (sourceData.start !== undefined) {
    next.start = sourceData.start;
  }

  // 保留 durationTime（执行持续时间，参与 Slider 上限计算）
  if (sourceData.durationTime !== undefined) {
    next.durationTime = sourceData.durationTime;
  }

  submitData.value = next;
}

async function searchTitleCore(val: string) {
  let result: any[] = [];
  try {
    if (val?.length) {
      const res: any = await postTaskPlanPageApi({
        pageNum: 1,
        pageSize: 20,
        title: val,
      });
      const payload = res?.data ?? res ?? {};
      result = payload.records || [];
    }
  } catch (error) {
    console.error('[TaskForm] searchTitleCore failed:', error);
    result = [];
  } finally {
    const titleCol = columns.value.find((c) => c.prop === 'title');
    if (titleCol) titleCol.options = result;
    taskList.value = result;
  }
}

const searchTitleFn = trailingThrottle(searchTitleCore, 500);

async function selectTitleFn(selected: Record<string, any>) {
  const id = selected?.value ?? selected?.id;
  const checkOption = taskList.value.find((el) => String(el.id) === String(id));
  if (checkOption) {
    const merged = { ...submitData.value, ...checkOption };
    delete merged.id;
    submitData.value = merged;
  }
  await searchTitleCore(checkOption?.title || '');
  await applicationTypeChange('init');
}

function rebuildFormColumns() {
  const templateCol = buildFormTemplateColumn(
    formTemplateList.value,
    translate,
  );
  const merged = [...columns.value];
  if (templateCol) {
    merged.push(templateCol);
  }
  formColumns.value = [...merged, ...otherColumns.value];
}

function applyFormTemplateById(templateId: unknown) {
  if (!templateId) {
    const next = { ...submitData.value };
    delete next[FORM_TEMPLATE_PROP];
    clearFormTemplateFromSubmitData(
      otherColumns.value,
      next,
      formatDynamicFormFieldValue,
    );
    submitData.value = next;
    nextTick(() => submitFormRef.value?.clearValidate());
    return;
  }
  const template = formTemplateList.value.find(
    (item) => String(item.id) === String(templateId),
  );
  if (!template) {
    return;
  }
  const next = { ...submitData.value, [FORM_TEMPLATE_PROP]: templateId };
  applyFormTemplateToSubmitData(
    template,
    otherColumns.value,
    next,
    formatDynamicFormFieldValue,
  );
  submitData.value = next;
  nextTick(() => submitFormRef.value?.clearValidate());
}

watch(
  () => submitData.value[FORM_TEMPLATE_PROP],
  (templateId) => {
    applyFormTemplateById(templateId);
  },
);

function cancelFn() {
  visible.value = false;
  submitData.value = {};
  tagNameValue.value = undefined;
  formTemplateList.value = [];
  delayEnabled.value = false;
  submitFormRef.value?.reset();
  confirmLoading.value = false;
}

async function open(params: Record<string, any>) {
  try {
    batchMode.value = !!params?.__batchMode;
    delete params.__batchMode;
    const tempColumns = JSON.parse(JSON.stringify(baseColumns.value));
    tempColumns.forEach((el: any) => {
      if (el.prop === 'title') {
        el.options = [];
        el.searchFn = searchTitleFn;
        el.selectFn = selectTitleFn;
      } else if (el.prop === 'appId') {
        el.options = appList.value;
        el.change = applicationTypeChange;
      } else if (el.prop === 'programId') {
        el.change = programChangeFn;
      } else if (el.prop === 'scheduleType') {
        el.options = dictStore.getDictOptions('SCHEDULE_TYPE');
        el.change = scheduleTypeChangeFn;
      }

      // 任务名称允许在创建后继续修改；应用/程序仍锁定（批量编辑时锁定）
      if (['appId', 'programId'].includes(el.prop)) {
        el.disabled = !!params?.id || batchMode.value;
      }
    });

    const isCreate = !params?.id;
    const effectiveScheduleType =
      params?.scheduleType || (isCreate ? 'SINGLE' : '');
    const tz = tzIana.value;
    const deadlineDisplay = formatScheduleWallClock(
      params?.endTime ?? params?.repeatEndTime,
      tz,
    );
    columns.value = tempColumns;
    submitData.value = {
      ...params,
      ...(effectiveScheduleType ? { scheduleType: effectiveScheduleType } : {}),
      ...(deadlineDisplay ? { endTime: deadlineDisplay } : {}),
    };
    // 回显：编辑时才把已存储的 delayTimeRange 转为 timeZone
    if (
      params.id &&
      params.delayTimeRange != null &&
      !submitData.value.timeZone
    ) {
      submitData.value.timeZone = calcDefaultTimeZone(
        Number(params.delayTimeRange),
      );
      console.log('open', submitData.value.timeZone);

      delete submitData.value.delayTimeRange;
    }

    // 初始化延后执行开关
    delayEnabled.value = Number(params.delayTimeRange) > 0;

    // 延后时间默认值：start → +2h（新建且未设置时）
    if (
      !submitData.value.timeZone ||
      !Array.isArray(submitData.value.timeZone) ||
      submitData.value.timeZone.length < 2
    ) {
      submitData.value.timeZone = calcDefaultTimeZone();
      console.log('start → +2h', submitData.value.timeZone);
    }

    // 提前计算 Slider 窗口（在 initFormData 覆盖 submitData 之前）
    const [winMin, winMax] = getCurrentTimeWindow(
      submitData.value.start,
      tzIana.value,
    );
    minSliderValue.value = winMin;
    maxSliderValue.value = winMax;
    const startBase = resolveStartDayjs(submitData.value.start, tzIana.value);
    dragMinValue.value = roundMinutesToStep5(
      startBase.hour() * 60 + startBase.minute(),
    );

    tagNameValue.value =
      params?.tagId !== undefined &&
      params?.tagId !== null &&
      params?.tagId !== ''
        ? params.tagId
        : undefined;

    scheduleTypeChangeFn(effectiveScheduleType);
    // 先把弹窗显示出来，选项类接口在后台补（原来要等应用/任务类型接口返回才显示，打开很慢）
    visible.value = true;
    void hydrateOpenOptions(params);
  } catch (error) {
    console.error('[TaskForm] open failed:', error);
  }
}

/**
 * 打开弹窗后再补下拉选项，避免弹窗等待接口：
 * 应用列表（首次）、任务名称搜索（编辑时）、任务类型（按应用缓存）。
 */
async function hydrateOpenOptions(params: Record<string, any>) {
  try {
    if (!appList.value?.length) {
      const res: any = await getApplicationManagementPageApi({
        applicationStatus: 0,
        current: 1,
        size: 10000,
      });
      const payload = res?.data ?? res ?? {};
      appList.value = payload.records || [];
      const appCol = columns.value.find((el: any) => el.prop === 'appId');
      if (appCol) appCol.options = appList.value;
    }

    if (params?.id) {
      await searchTitleCore(params.title);
    }

    await applicationTypeChange('init');
  } catch (error) {
    console.error('[TaskForm] hydrate options failed:', error);
  }
}

async function applicationTypeChange(val: unknown) {
  try {
    let options: any[] = [];
    const { appId } = submitData.value;
    if (appId) {
      const cache = taskTypeCache.value;
      if (!(cache[appId] && cache[appId].length)) {
        const res: any = await postApplicationManagementTypeApi({
          applicationStatus: 0,
          bizTypes: ['DAILY_TASK'],
          id: appId,
          systemConfig: 1,
        });
        options = res?.data ?? res ?? [];
        cache[appId] = options;
        taskTypeCache.value = { ...cache };
      } else {
        options = cache[appId] || [];
      }
    }

    applicationTypeList.value = options;
    columns.value.forEach((el) => {
      if (el.prop === 'programId') {
        el.options = options;
      }
    });

    if (val !== 'init') {
      delete submitData.value.programId;
    }

    await programChangeFn(val);
  } catch (error) {
    console.error('[TaskForm] applicationTypeChange failed:', error);
  }
}

async function programChangeFn(type: unknown) {
  formTemplateList.value = [];
  if (type !== 'init') {
    delete submitData.value[FORM_TEMPLATE_PROP];
  }

  let dyn: any[] = [];
  const { programId } = submitData.value;
  if (programId) {
    const detail = await fetchDynamicFormDetail(programId, dynamicCtx.value);
    dyn = detail.columns;
    formTemplateList.value = detail.formTemplate;
  }
  otherColumns.value = dyn;

  await initFormData(type as string | number);
  rebuildFormColumns();
  await nextTick();
  submitFormRef.value?.clearValidate();
}

async function submitFn() {
  confirmLoading.value = true;
  try {
    // 批量编辑：参数留空是正常的，不做必填校验
    const valid = batchMode.value
      ? true
      : await submitFormRef.value?.validateFn?.();
    if (!valid) {
      return;
    }

    // 批量编辑：参数按弹框里的值原样提交，空值显式给 null（= 清空）
    let data = JSON.parse(JSON.stringify(submitData.value));
    if (batchMode.value) {
      const paramProps = new Set<string>(['tagId']);
      otherColumns.value.forEach((col: any) => {
        if (col?.prop) paramProps.add(col.prop);
      });
      paramProps.forEach((prop) => {
        const value = data[prop];
        if (value === undefined || value === null || value === '') {
          data[prop] = null;
        }
      });
    }
    data = compactVariableNumberPayload(data);

    // 任务名称以 title 输入为准，同步到后端读取的 scheduleName
    if (data.title) {
      data.scheduleName = data.title;
    }

    if (
      submitData.value.tagId !== undefined &&
      submitData.value.tagId !== null &&
      submitData.value.tagId !== ''
    ) {
      data.tagId = submitData.value.tagId;
    }

    const { scheduleType } = data;
    if (scheduleType !== 'MINUTE') {
      data.repeatInterval = undefined;
    }
    if (scheduleType === 'SINGLE') {
      data.endTime = undefined;
    }

    if (data.endTime) {
      data.endTime = dayjs
        .tz(data.endTime, tzIana.value)
        .format('YYYY-MM-DD HH:mm:ss');
    }

    // 提交：timeZone [start, end] → delayTimeRange（分钟）
    if (!delayEnabled.value) {
      // 批量编辑不主动下发延后时间，避免覆盖各条日程自己的设置
      if (!batchMode.value) data.delayTimeRange = 0;
      delete data.timeZone;
    } else if (
      data.timeZone &&
      Array.isArray(data.timeZone) &&
      data.timeZone.length === 2
    ) {
      data.delayTimeRange = Math.max(0, data.timeZone[1] - data.timeZone[0]);
      delete data.timeZone;
    }

    emit('submit-success', data);
    visible.value = false;
    cancelFn();
  } finally {
    confirmLoading.value = false;
  }
}

function scheduleTypeChangeFn(val: string) {
  columns.value.forEach((el) => {
    if (el.prop === 'repeatInterval') {
      el.show = val === 'MINUTE';
    } else if (el.prop === 'endTime') {
      el.show = !!val && val !== 'SINGLE';
    }
  });
}

function disabledDate(d: Date) {
  const tz = tzIana.value;
  const cur = dayjs(d).tz(tz).startOf('day');
  const today = dayjs().tz(tz).startOf('day');
  const start = submitData.value?.start
    ? dayjs(submitData.value.start).tz(tz).startOf('day')
    : today;
  const min = start.isBefore(today) ? start : today;
  return cur.isBefore(min);
}

function handleTagPathChange(
  _path: unknown,
  selectedNode: { id?: number | string } | null,
) {
  submitData.value = {
    ...submitData.value,
    tagId: selectedNode?.id,
  };
}

defineExpose({
  cancelFn,
  open,
});
</script>

<template>
  <ElDialog
    v-model="visible"
    :before-close="cancelFn"
    :close-on-click-modal="false"
    :title="
      batchMode || submitData?.id
        ? $t('taskForm.editSchedule')
        : $t('taskForm.newSchedule')
    "
    width="800px"
    class="task-form-dialog"
  >
    <SubmitForm
      ref="submitFormRef"
      :base-form="submitData"
      :columns="formColumns"
      :compliance="true"
      entry="task"
      advanced-grouping
      :form-layout="{ labelWidth: '150px' }"
    >
      <template #taskTag>
        <div class="task-tag-cascader">
          <TagCascader
            class="task-tag-cascader-inner"
            v-model="tagNameValue"
            @change-path="handleTagPathChange"
          />
        </div>
      </template>
      <template #endTime>
        <div class="end-time-field">
          <ElDatePicker
            v-model="submitData.endTime"
            type="datetime"
            value-format="YYYY-MM-DD HH:mm:ss"
            format="YYYY-MM-DD HH:mm:ss"
            style="width: 100%"
            :disabled-date="disabledDate"
          />
        </div>
      </template>

      <template #delayTimeRange>
        <div class="flex w-full flex-col">
          <div>
            <ElSwitch v-model="delayEnabled" @change="onDelayToggle" />
          </div>
          <Slider
            v-if="delayEnabled"
            v-model="submitData.timeZone"
            :constraint-source="sliderConstraintSource"
            :max="maxSliderValue"
            :max-value="sliderMaxValueLimit"
            :min="minSliderValue"
            :min-value="dragMinValue"
            :slider-interval="sliderEffectiveInterval"
          />
        </div>
      </template>
    </SubmitForm>

    <template #footer>
      <ComplianceAiButton :controller="submitFormRef?.unifiedAi" />
      <ElButton @click="cancelFn">{{ $t('taskForm.cancel') }}</ElButton>
      <ElButton type="primary" :loading="confirmLoading" @click="submitFn">
        {{
          batchMode || submitData?.id
            ? $t('taskForm.updateSchedule')
            : $t('taskForm.addSchedule')
        }}
      </ElButton>
    </template>
  </ElDialog>
</template>

<style scoped>
.task-tag-cascader {
  width: 100%;
  min-width: 0;
}

.task-tag-cascader-inner {
  width: 100%;
}

.end-time-field {
  width: 100%;
}

.task-form-dialog :deep(.el-dialog__body) {
  padding-top: 8px;
}
</style>
