<script lang="ts" setup>
/**
 * WaterLevelModal — 水位阈值设置弹窗
 *
 * 支持一次添加多条新阶梯；列表含历史 + 本次新增。
 * 删除：有 id 走 removeWaterLevelStep，无 id 仅本地移除。
 *
 * @module DispatchCenter/components/WaterLevelModal
 */
import { computed, reactive, ref } from 'vue';

import { useVbenForm } from '#/adapter/form';
import { $t } from '@vben/locales';
import { useVbenModal } from '@vben/common-ui';
import { useDispatchTaskStore, useDictStore } from '#/store';
import { storeToRefs } from 'pinia';
import { ElMessage, ElMessageBox } from 'element-plus';
import { CircleCloseFilled } from '@element-plus/icons-vue';

import {
  updateDispatchWaterLevelApi,
  removeDispatchWaterLevelStepApi,
  getDispatchDetailApi,
  type WaterLevelStepItem,
} from '#/api';

defineOptions({ inheritAttrs: false });

const dispatchStore = useDispatchTaskStore();
const { selectedProjectDetail } = storeToRefs(dispatchStore);
const dictStore = useDictStore();

type StepRow = WaterLevelStepItem & { _key: string };

const steps = ref<StepRow[]>([]);
const removingKey = ref('');
const draft = reactive<{
  timePoint: string;
  waterLevel: number | undefined;
}>({
  timePoint: '',
  waterLevel: undefined,
});

let stepKeySeed = 0;
function nextStepKey() {
  stepKeySeed += 1;
  return `step-${stepKeySeed}`;
}

function sortSteps(list: StepRow[]) {
  return [...list].sort(
    (a, b) =>
      new Date(a.timePoint).getTime() - new Date(b.timePoint).getTime(),
  );
}

/** 精确到分，提交时统一成 HH:mm:00 */
function normalizeMinuteTime(value?: string) {
  const text = String(value ?? '').trim();
  if (!text) return '';
  const matched = text.match(/^(\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2})/);
  return matched ? `${matched[1]}:00` : text;
}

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
  value: () => new Date(Date.now() + item.minutes * 60 * 1000),
}));

function mapDetailSteps(detail: Record<string, any> | null): StepRow[] {
  const rawSteps = detail?.waterLevelSteps;
  if (!Array.isArray(rawSteps)) return [];
  return sortSteps(
    rawSteps
      .filter((item) => item?.timePoint && item?.waterLevel != null)
      .map((item) => ({
        _key: nextStepKey(),
        id: item.id,
        timePoint: item.timePoint,
        waterLevel: item.waterLevel,
      })),
  );
}

async function refreshProjectDetail() {
  const projectId =
    dispatchStore.selectedProject ||
    selectedProjectDetail.value?.projectId;
  if (!projectId) {
    throw new Error('missing projectId');
  }
  const res = await getDispatchDetailApi({ projectId });
  if (res?.data) {
    dispatchStore.selectedProjectDetail = {
      ...res.data,
      waterLevelSteps: [...(res.data.waterLevelSteps ?? [])],
    };
  }
  return dispatchStore.selectedProjectDetail;
}

function syncStepsToStore(list: StepRow[]) {
  const prev = selectedProjectDetail.value || {};
  dispatchStore.selectedProjectDetail = {
    ...prev,
    waterLevelSteps: list.map(({ id, timePoint, waterLevel }) => ({
      ...(id != null ? { id } : {}),
      timePoint,
      waterLevel,
    })),
  };
}

function applyDetailToForm(detail: Record<string, any> | null) {
  formApi.resetForm();
  draft.timePoint = '';
  draft.waterLevel = undefined;
  steps.value = [];

  if (!detail) return;

  formApi.updateSchema([
    {
      fieldName: 'slope',
      componentProps: {
        max: Math.max(detail?.deviceIds?.length || 100, 2),
      },
    },
    {
      fieldName: 'entryMode',
      componentProps: {
        options: dictStore.getDictOptions('ENTRY_MODE') || [],
      },
    },
  ]);

  formApi.setValues({
    slope: detail.slope || 1,
    peak: detail.peak || 1,
    entryMode: detail.entryMode || 'SMART_MIXED',
  });

  steps.value = mapDetailSteps(detail);
}

const stepCountLabel = computed(() =>
  $t('dispatchCenter.waterLevel.currentStepConfig', {
    count: steps.value.length,
  }),
);

function getDraftStep(): WaterLevelStepItem | 'incomplete' | null {
  const timePoint = normalizeMinuteTime(draft.timePoint);
  const { waterLevel } = draft;
  const hasTime = Boolean(timePoint);
  const hasValue = waterLevel != null && waterLevel >= 1;
  if (!hasTime && !hasValue) return null;
  if (!hasTime || !hasValue) return 'incomplete';
  return { timePoint, waterLevel };
}

function mergeDraftIntoSteps(
  list: WaterLevelStepItem[],
  draftStep: WaterLevelStepItem,
): WaterLevelStepItem[] {
  const result = [...list];
  const existsIdx = result.findIndex(
    (item) => normalizeMinuteTime(item.timePoint) === draftStep.timePoint,
  );
  if (existsIdx >= 0) {
    result[existsIdx] = {
      ...result[existsIdx]!,
      waterLevel: draftStep.waterLevel,
    };
  } else {
    result.push(draftStep);
  }
  return result.sort(
    (a, b) =>
      new Date(a.timePoint).getTime() - new Date(b.timePoint).getTime(),
  );
}

function addDraftStep() {
  const draftStep = getDraftStep();
  if (draftStep === 'incomplete') {
    ElMessage.warning($t('dispatchCenter.waterLevel.stepIncomplete'));
    return;
  }
  if (!draftStep) return;

  const existsIdx = steps.value.findIndex(
    (item) =>
      normalizeMinuteTime(item.timePoint) === draftStep.timePoint,
  );
  if (existsIdx >= 0) {
    steps.value[existsIdx] = {
      ...steps.value[existsIdx]!,
      waterLevel: draftStep.waterLevel,
    };
  } else {
    steps.value.push({
      _key: nextStepKey(),
      timePoint: draftStep.timePoint,
      waterLevel: draftStep.waterLevel,
    });
  }
  steps.value = sortSteps(steps.value);
  draft.timePoint = '';
  draft.waterLevel = undefined;
}

async function removeStep(item: StepRow) {
  if (removingKey.value) return;

  try {
    await ElMessageBox.confirm(
      $t('common.confirmDelete'),
      $t('common.tip'),
      {
        type: 'warning',
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
      },
    );
  } catch {
    return;
  }

  // 本次新加的，未落库，直接本地删
  if (item.id == null) {
    steps.value = steps.value.filter((row) => row._key !== item._key);
    syncStepsToStore(steps.value);
    return;
  }

  removingKey.value = item._key;
  try {
    await removeDispatchWaterLevelStepApi({ id: item.id });
    steps.value = steps.value.filter((row) => row._key !== item._key);
    syncStepsToStore(steps.value);

    const pending = steps.value.filter((row) => row.id == null);
    const detail = await refreshProjectDetail();
    steps.value = sortSteps([...mapDetailSteps(detail), ...pending]);
  } catch (error) {
    console.error('[DispatchCenter] 删除水位阶梯失败:', error);
  } finally {
    removingKey.value = '';
  }
}

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'Slider',
      fieldName: 'slope',
      label: $t('dispatchCenter.waterLevel.slope'),
      defaultValue: 1,
      componentProps: {
        min: 1,
        max: 100,
        step: 1,
        size: 'small',
        'format-tooltip': (v: number) =>
          `${v} ${$t('dispatchCenter.waterLevel.unitPerMin')}`,
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'peak',
      label: $t('dispatchCenter.waterLevel.peak'),
      defaultValue: 1,
      rules: 'required',
      componentProps: {
        min: 1,
        max: 99999999,
        step: 1,
        controlsPosition: 'right',
      },
    },
    {
      component: 'Select',
      fieldName: 'entryMode',
      label: $t('dispatchCenter.waterLevel.entryMode'),
      defaultValue: 'SMART_MIXED',
      rules: 'required',
      componentProps: {
        options: dictStore.getDictOptions('ENTRY_MODE') || [],
        labelKey: 'content',
        valueKey: 'name',
      },
    },
  ],
  commonConfig: {
    labelWidth: 150,
  },
  showDefaultActions: false,
  handleSubmit: async (values: Record<string, any>) => {
    const draftStep = getDraftStep();
    if (draftStep === 'incomplete') {
      ElMessage.warning($t('dispatchCenter.waterLevel.stepIncomplete'));
      return;
    }

    let waterLevelSteps: WaterLevelStepItem[] = steps.value.map(
      ({ id, timePoint, waterLevel }) => ({
        ...(id != null ? { id } : {}),
        timePoint,
        waterLevel,
      }),
    );

    // 最后一条填完整但未点添加，确认时一并提交
    if (draftStep) {
      waterLevelSteps = mergeDraftIntoSteps(waterLevelSteps, draftStep);
    }

    if (!waterLevelSteps.length) {
      ElMessage.warning($t('dispatchCenter.waterLevel.stepRequired'));
      return;
    }

    await updateDispatchWaterLevelApi({
      projectId:
        dispatchStore.selectedProject ||
        selectedProjectDetail.value?.projectId,
      appId: selectedProjectDetail.value?.appId,
      slope: values.slope,
      peak: values.peak,
      entryMode: values.entryMode,
      waterLevelSteps,
    });

    // 先保存，再拉详情同步阶梯列表；失败时保留本地已有详情，不置空
    try {
      await refreshProjectDetail();
    } catch (error) {
      console.error('[DispatchCenter] 水位保存后刷新详情失败:', error);
    }
    modalApi.close();
  },
});

const [WaterLevelModal, modalApi] = useVbenModal({
  title: $t('dispatchCenter.waterLevel.setWaterLevel'),
  showCancelButton: true,
  showConfirmButton: true,
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) return;

    // 打开时重新拉详情，保证历史阶梯是最新的
    try {
      const detail = await refreshProjectDetail();
      applyDetailToForm(detail ?? selectedProjectDetail.value);
    } catch (error) {
      console.error('[DispatchCenter] 打开水位弹窗拉详情失败:', error);
      applyDetailToForm(selectedProjectDetail.value);
    }
  },
  onConfirm: async () => {
    await formApi.validateAndSubmitForm();
  },
  onCancel() {
    modalApi.close();
  },
});

function open(opts: { defaultValue: number; appId?: string }) {
  modalApi
    .setData({ defaultValue: opts.defaultValue, appId: opts.appId })
    .open();
}

defineExpose({ open });
</script>

<template>
  <WaterLevelModal class="w-[640px]">
    <Form />

    <div class="step-form">
      <div class="step-form-row">
        <div class="step-form-label">
          {{ $t('dispatchCenter.waterLevel.stepTime') }}
        </div>
        <el-date-picker
          v-model="draft.timePoint"
          type="datetime"
          :shortcuts="shortcuts"
          value-format="YYYY-MM-DD HH:mm"
          format="YYYY-MM-DD HH:mm"
          time-format="HH:mm"
          :show-now="false"
          :default-time="new Date(Date.now() + 10 * 60 * 1000)"
          :placeholder="$t('dispatchCenter.waterLevel.stepTimePlaceholder')"
          class="step-form-control"
        />
      </div>
      <div class="step-form-row">
        <div class="step-form-label">
          {{ $t('dispatchCenter.waterLevel.stepValue') }}
        </div>
        <div class="step-form-value-row">
          <el-input-number
            v-model="draft.waterLevel"
            :min="1"
            :max="99999999"
            :step="1"
            controls-position="right"
            :placeholder="$t('dispatchCenter.waterLevel.stepValuePlaceholder')"
            class="step-form-control"
          />
          <el-button type="primary" @click="addDraftStep">
            {{ $t('dispatchCenter.waterLevel.addStep') }}
          </el-button>
        </div>
      </div>
    </div>

    <div class="step-list-wrap">
      <div class="step-list-title">{{ stepCountLabel }}</div>
      <div v-if="steps.length" class="step-list">
        <div
          v-for="item in steps"
          :key="item._key"
          class="step-list-item"
        >
          <span class="step-time">{{ item.timePoint }}</span>
          <span class="step-value">{{ item.waterLevel }}</span>
          <el-icon
            class="step-remove"
            :class="{ 'is-disabled': removingKey === item._key }"
            @click="removeStep(item)"
          >
            <CircleCloseFilled />
          </el-icon>
        </div>
      </div>
      <div v-else class="step-list-empty">
        {{ $t('dispatchCenter.waterLevel.stepEmpty') }}
      </div>
    </div>
  </WaterLevelModal>
</template>

<style scoped>
.step-form {
  margin-top: 4px;
  padding: 0 2px;
}

.step-form-row {
  display: flex;
  align-items: center;
  margin-bottom: 14px;
}

.step-form-label {
  width: 150px;
  flex-shrink: 0;
  padding-right: 12px;
  text-align: right;
  color: var(--el-text-color-regular);
  font-size: 14px;
}

.step-form-control {
  flex: 1;
  min-width: 0;
}

.step-form :deep(.el-date-editor),
.step-form-value-row :deep(.el-input-number) {
  width: 100%;
}

.step-form-value-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 0;
}

.step-list-wrap {
  margin: 4px 8px 8px 150px;
  padding: 10px 12px 8px;
  border: 1px dashed var(--el-border-color);
  border-radius: 6px;
}

.step-list-title {
  margin-bottom: 6px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.step-list {
  max-height: 240px;
  overflow: auto;
}

.step-list-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 6px 4px;
  font-size: 13px;
}

.step-list-item:hover {
  background: var(--el-fill-color-light);
}

.step-time {
  flex: 1;
  min-width: 0;
  color: var(--el-text-color-primary);
}

.step-value {
  width: 48px;
  text-align: right;
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-regular);
}

.step-remove {
  color: var(--el-color-danger);
  cursor: pointer;
  font-size: 16px;
  opacity: 0;
  transition: opacity 0.15s;
}

.step-list-item:hover .step-remove {
  opacity: 1;
}

.step-remove.is-disabled {
  pointer-events: none;
  opacity: 0.4;
}

.step-list-empty {
  padding: 12px 0 8px;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
</style>
