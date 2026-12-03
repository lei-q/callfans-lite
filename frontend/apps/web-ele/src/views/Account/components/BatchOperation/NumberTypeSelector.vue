<script setup lang="ts">
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

const props = withDefaults(
  defineProps<{
    fieldConfig: Record<string, any>;
    formData: Record<string, any>;
    itemIndex?: number;
  }>(),
  { itemIndex: 0 },
);

const emit = defineEmits<{
  (event: 'mode-change', mode: string, index: number): void;
}>();

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

function toNullableNumber(value: any): null | number {
  if (value === '' || value === null || value === undefined) return null;
  const n = Number(value);
  return Number.isNaN(n) ? null : n;
}

function getNumberFieldValue(key: string): null | number {
  return toNullableNumber(props.formData[key]);
}

function setNumberFieldValue(key: string, value: null | number) {
  props.formData[key] = value;
}

function updateField(prop: string, value: null | number) {
  setNumberFieldValue(prop, value);
}

function onFixedValueChange(value: null | number) {
  updateField(props.fieldConfig.prop, value);
}

function onMinValueChange(value: null | number) {
  updateField(`${props.fieldConfig.prop}_min`, value);
}

function onMaxValueChange(value: null | number) {
  updateField(`${props.fieldConfig.prop}_max`, value);
}

function onInitialValueChange(value: null | number) {
  updateField(`${props.fieldConfig.prop}_initial`, value);
}

function onStepValueChange(value: null | number) {
  updateField(`${props.fieldConfig.prop}_step`, value);
}

const validationStatus = ref('');
const validationHelp = ref('');

const currentMode = computed({
  get() {
    return (props.formData[`${props.fieldConfig.prop}_mode`] as string) || 'fixed';
  },
  set(val: string) {
    handleModeChange(val);
  },
});

watch(
  () => props.fieldConfig,
  (val) => {
    if (val?.prop) initializeDefaultValues();
  },
  { immediate: true },
);

function initializeDefaultValues() {
  const { prop } = props.fieldConfig;
  const fd = props.formData;
  if (fd[`${prop}_min`] === undefined) fd[`${prop}_min`] = props.fieldConfig.min ?? null;
  if (fd[`${prop}_max`] === undefined) fd[`${prop}_max`] = props.fieldConfig.max ?? null;
  if (fd[`${prop}_initial`] === undefined) fd[`${prop}_initial`] = props.fieldConfig.min ?? null;
  if (fd[`${prop}_step`] === undefined) fd[`${prop}_step`] = props.fieldConfig.step ?? null;
  fd[prop] = toNullableNumber(fd[prop]);
  fd[`${prop}_min`] = toNullableNumber(fd[`${prop}_min`]);
  fd[`${prop}_max`] = toNullableNumber(fd[`${prop}_max`]);
  fd[`${prop}_initial`] = toNullableNumber(fd[`${prop}_initial`]);
  fd[`${prop}_step`] = toNullableNumber(fd[`${prop}_step`]);
}

function validateFixedValue() {
  if (currentMode.value !== 'fixed') return;
  const { prop, min, max } = props.fieldConfig;
  const value = props.formData[prop];
  if (value === undefined || value === null || value === '') {
    validationStatus.value = 'error';
    validationHelp.value = t('account.batchOperation.enterFixedValue', '请输入固定值');
    return;
  }
  if (min !== undefined && value < min) {
    validationStatus.value = 'error';
    validationHelp.value = t('account.batchOperation.valueTooSmall', `值不能小于 ${min}`);
  } else if (max !== undefined && value > max) {
    validationStatus.value = 'error';
    validationHelp.value = t('account.batchOperation.valueTooLarge', `值不能大于 ${max}`);
  } else if (!validatePrecision(value)) {
    validationStatus.value = 'error';
    validationHelp.value = getPrecisionErrorMessage();
  } else {
    validationStatus.value = 'success';
    validationHelp.value = '';
  }
}

function validatePrecision(value: unknown): boolean {
  const { precision } = props.fieldConfig;
  if (precision === undefined || precision === null) return true;
  if (value === null || value === undefined || value === '') return true;
  const num = Number(value);
  if (Number.isNaN(num)) return false;
  return getDecimalPlaces(num) <= precision;
}

function getDecimalPlaces(num: number): number {
  const s = num.toString();
  return s.includes('.') ? (s.split('.')[1]?.length ?? 0) : 0;
}

function getPrecisionErrorMessage(): string {
  const { precision } = props.fieldConfig;
  return precision === 0
    ? t('account.batchOperation.enterInteger', '请输入整数')
    : t('account.batchOperation.maxDecimals', `最多 ${precision} 位小数`);
}

function getValidationHelp() {
  return currentMode.value === 'fixed' ? validationHelp.value : '';
}

function handleModeChange(mode: string) {
  const { prop } = props.fieldConfig;
  const fd = props.formData;
  fd[`${prop}_mode`] = mode;
  fd[prop] = null;
  fd[`${prop}_min`] = toNullableNumber(props.fieldConfig.min);
  fd[`${prop}_max`] = toNullableNumber(props.fieldConfig.max);
  fd[`${prop}_initial`] = toNullableNumber(props.fieldConfig.min);
  fd[`${prop}_step`] = toNullableNumber(props.fieldConfig.step);
  validationStatus.value = '';
  validationHelp.value = '';
  emit('mode-change', mode, props.itemIndex ?? 0);
}

function validate(): boolean {
  const { prop, required, min, max } = props.fieldConfig;
  const fd = props.formData;
  const mode = currentMode.value;

  if (mode === 'fixed') {
    const val = fd[prop];
    if (required && (val === undefined || val === null || val === '')) {
      validationStatus.value = 'error';
      validationHelp.value = t('account.batchOperation.enterFixedValue', '请输入固定值');
      return false;
    }
  }

  if (mode === 'range') {
    const vMin = fd[`${prop}_min`];
    const vMax = fd[`${prop}_max`];
    if (!vMin && vMin !== 0) {
      ElMessage.warning(t('account.batchOperation.enterMinValue', '请输入最小值'));
      return false;
    }
    if (!vMax && vMax !== 0) {
      ElMessage.warning(t('account.batchOperation.enterMaxValue', '请输入最大值'));
      return false;
    }
    if (vMin >= vMax) {
      ElMessage.warning(t('account.batchOperation.minLessThanMax', '最小值须小于最大值'));
      return false;
    }
    if (min !== undefined && vMin < min) {
      ElMessage.warning(t('account.batchOperation.minTooSmall', `最小值不能小于 ${min}`));
      return false;
    }
    if (max !== undefined && vMax > max) {
      ElMessage.warning(t('account.batchOperation.maxTooLarge', `最大值不能大于 ${max}`));
      return false;
    }
    if (!validatePrecision(vMin) || !validatePrecision(vMax)) {
      ElMessage.warning(getPrecisionErrorMessage());
      return false;
    }
  }

  if (mode === 'increment') {
    const initial = fd[`${prop}_initial`];
    const step = fd[`${prop}_step`];
    if (!initial && initial !== 0) {
      ElMessage.warning(t('account.batchOperation.enterInitialValue', '请输入初始值'));
      return false;
    }
    if (!step && step !== 0) {
      ElMessage.warning(t('account.batchOperation.enterStepValue', '请输入步长'));
      return false;
    }
    if (step <= 0) {
      ElMessage.warning(t('account.batchOperation.stepMustPositive', '步长须大于 0'));
      return false;
    }
    if (min !== undefined && initial < min) {
      ElMessage.warning(t('account.batchOperation.initialTooSmall', `初始值不能小于 ${min}`));
      return false;
    }
    if (!validatePrecision(initial) || !validatePrecision(step)) {
      ElMessage.warning(getPrecisionErrorMessage());
      return false;
    }
  }

  return true;
}

function getCurrentValue() {
  const { prop } = props.fieldConfig;
  const fd = props.formData;
  const mode = currentMode.value;
  switch (mode) {
    case 'fixed':
      return fd[prop] ?? 0;
    case 'range': {
      const vmin = fd[`${prop}_min`] ?? 0;
      const vmax = fd[`${prop}_max`] ?? 0;
      return vmin >= vmax ? vmin : Math.floor(Math.random() * (vmax - vmin + 1)) + vmin;
    }
    case 'increment':
      return fd[`${prop}_initial`] ?? 0;
    default:
      return 0;
  }
}

function generateNumberValue(mode: string, formData: Record<string, any>, idx = 0) {
  const { prop, min } = props.fieldConfig;
  switch (mode) {
    case 'fixed':
      return Number(formData[prop]) || 0;
    case 'range': {
      const vMin = Number(formData[`${prop}_min`]);
      const vMax = Number(formData[`${prop}_max`]);
      if (!vMin && vMin !== 0) return min ?? 0;
      if (!vMax && vMax !== 0) return vMin;
      if (vMin >= vMax) return vMin;
      return Math.floor(Math.random() * (vMax - vMin + 1)) + vMin;
    }
    case 'increment': {
      const initial = Number(formData[`${prop}_initial`]);
      const step = Number(formData[`${prop}_step`]);
      if (!initial && initial !== 0) return min ?? 0;
      if (!step && step !== 0) return initial;
      return initial + step * idx;
    }
    default:
      return 0;
  }
}

defineExpose({
  generateNumberValue,
  getCurrentValue,
  validate,
});
</script>

<template>
  <div class="number-type-selector">
    <el-tabs v-model="currentMode" type="border-card">
      <el-tab-pane
        :label="t('account.batchOperation.fixedValue', '固定数值')"
        name="fixed"
      >
        <el-form-item :label="t('account.batchOperation.fixedValue', '固定数值')">
          <el-input-number
            :model-value="getNumberFieldValue(fieldConfig.prop)"
            :min="0"
            :placeholder="t('account.batchOperation.enterFixedValue', '请输入固定值')"
            :step="fieldConfig.step || 1"
            style="width: 100%"
            @update:model-value="onFixedValueChange"
            @blur="validateFixedValue"
          />
          <div v-if="getValidationHelp()" class="field-error">{{ getValidationHelp() }}</div>
        </el-form-item>
      </el-tab-pane>

      <el-tab-pane
        :label="t('account.batchOperation.rangeValue', '范围取值')"
        name="range"
      >
        <el-form-item :label="t('account.batchOperation.minValue', '最小值')">
          <el-input-number
            :model-value="getNumberFieldValue(`${fieldConfig.prop}_min`)"
            :placeholder="t('account.batchOperation.enterMinValue', '请输入最小值')"
            :step="fieldConfig.step || 1"
            style="width: 100%"
            @update:model-value="onMinValueChange"
          />
        </el-form-item>
        <el-form-item :label="t('account.batchOperation.maxValue', '最大值')">
          <el-input-number
            :model-value="getNumberFieldValue(`${fieldConfig.prop}_max`)"
            :placeholder="t('account.batchOperation.enterMaxValue', '请输入最大值')"
            :step="fieldConfig.step || 1"
            style="width: 100%"
            @update:model-value="onMaxValueChange"
          />
        </el-form-item>
      </el-tab-pane>

      <el-tab-pane
        :label="t('account.batchOperation.increment', '递增')"
        name="increment"
      >
        <el-form-item :label="t('account.batchOperation.initialValue', '初始值')">
          <el-input-number
            :model-value="getNumberFieldValue(`${fieldConfig.prop}_initial`)"
            :max="fieldConfig.max"
            :min="fieldConfig.min || 0"
            :placeholder="t('account.batchOperation.enterInitialValue', '请输入初始值')"
            style="width: 100%"
            @update:model-value="onInitialValueChange"
          />
        </el-form-item>
        <el-form-item :label="t('account.batchOperation.stepValue', '步长')">
          <el-input-number
            :model-value="getNumberFieldValue(`${fieldConfig.prop}_step`)"
            :min="1"
            :placeholder="t('account.batchOperation.enterStepValue', '请输入步长')"
            :step="fieldConfig.step || 1"
            style="width: 100%"
            @update:model-value="onStepValueChange"
          />
        </el-form-item>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped lang="less">
.number-type-selector {
  margin-bottom: 20px;

  :deep(.el-tabs__content) {
    padding: 16px;
    background-color: var(--el-fill-color-blank);
  }

  :deep(.el-form-item) {
    margin-bottom: 16px;

    &:last-child {
      margin-bottom: 0;
    }
  }

  .field-error {
    color: var(--el-color-danger);
    font-size: 12px;
    line-height: 1.4;
    margin-top: 4px;
  }
}
</style>
