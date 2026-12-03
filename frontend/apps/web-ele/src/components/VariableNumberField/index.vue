<template>
  <div class="variable-number-box">
    <el-tabs
      type="card"
      :model-value="mode || 'fixed'"
      @tab-change="handleModeChange"
    >
      <el-tab-pane
        :label="t('account.batchOperation.fixedValue', '固定值')"
        name="fixed"
        :disabled="disabled"
      >
        <el-input-number
          :model-value="modelValue"
          :max="max ?? 999999"
          :min="min ?? 0"
          :placeholder="
            t('account.batchOperation.enterFixedValue', '请输入固定值')
          "
          :precision="precision"
          :step="step"
          controlsPosition="right"
          style="width: 100%"
          :disabled="disabled"
          @update:model-value="(v: number | undefined) => emit('update:modelValue', v ?? null)"
        />
      </el-tab-pane>
      <el-tab-pane
        :label="t('account.batchOperation.rangeValue', '区间范围')"
        name="range"
        :disabled="disabled"
      >
        <div class="variable-number-row">
          <span class="variable-number-label">{{
            t('account.batchOperation.minValue', '最小值')
          }}</span>
          <el-input-number
            :model-value="rangeMin"
            :max="max ?? 999999"
            :min="min ?? 0"
            :placeholder="
              t('account.batchOperation.enterMinValue', '请输入最小值')
            "
            :precision="precision"
            :step="step"
            controlsPosition="right"
            style="width: 100%"
            :disabled="disabled"
            @update:model-value="(v: number | undefined) => emit('update:rangeMin', v ?? null)"
          />
        </div>
        <div class="variable-number-row">
          <span class="variable-number-label">{{
            t('account.batchOperation.maxValue', '最大值')
          }}</span>
          <el-input-number
            :model-value="rangeMax"
            :max="max ?? 999999"
            :min="min ?? 0"
            :placeholder="
              t('account.batchOperation.enterMaxValue', '请输入最大值')
            "
            :precision="precision"
            :step="step"
            style="width: 100%"
            :disabled="disabled"
            @update:model-value="(v: number | undefined) => emit('update:rangeMax', v ?? null)"
          />
        </div>
      </el-tab-pane>
      <el-tab-pane
        :label="t('account.batchOperation.increment', '递增')"
        name="increment"
        :disabled="disabled"
      >
        <div class="variable-number-row">
          <span class="variable-number-label">{{
            t('account.batchOperation.initialValue', '初始值')
          }}</span>
          <el-input-number
            :model-value="incrementInitial"
            :max="max ?? 999999"
            :min="min ?? 0"
            :placeholder="
              t('account.batchOperation.enterInitialValue', '请输入初始值')
            "
            :precision="precision"
            :step="step"
            style="width: 100%"
            :disabled="disabled"
            @update:model-value="(v: number | undefined) => emit('update:incrementInitial', v ?? null)"
          />
        </div>
        <div class="variable-number-row">
          <span class="variable-number-label">{{
            t('account.batchOperation.stepValue', '步长')
          }}</span>
          <el-input-number
            :model-value="incrementStep"
            :max="max ?? 999999"
            :min="step"
            :placeholder="
              t('account.batchOperation.enterStepValue', '请输入步长')
            "
            :precision="precision"
            :step="step"
            style="width: 100%"
            :disabled="disabled"
            @update:model-value="(v: number | undefined) => emit('update:incrementStep', v ?? null)"
          />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { $t } from '@vben/locales';

/**
 * 受控组件：所有子字段（_mode / _min / _max / _initial / _step）由父级表单模型驱动。
 * 与旧 SubmitForm 的 variableNumber 渲染对齐，区别在于通过 props + update:* 事件
 * 与 vben form 的 values 双向同步，而不是组件内部自持 state。
 */
withDefaults(
  defineProps<{
    /** 只读态：模式切换与输入框一并禁用，但保留控件展示 */
    disabled?: boolean;
    modelValue?: number | null;
    /** 当前模式：fixed | range | increment */
    mode?: string;
    rangeMin?: number | null;
    rangeMax?: number | null;
    incrementInitial?: number | null;
    incrementStep?: number | null;
    max?: number;
    min?: number;
    step?: number;
    precision?: number;
  }>(),
  {
    mode: 'fixed',
    max: 999_999,
    min: 0,
    step: 1,
    precision: 0,
    disabled: false,
  },
);

const emit = defineEmits<{
  'update:modelValue': [value: number | null];
  'update:mode': [value: string];
  'update:rangeMin': [value: number | null];
  'update:rangeMax': [value: number | null];
  'update:incrementInitial': [value: number | null];
  'update:incrementStep': [value: number | null];
}>();

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

function handleModeChange(name: string | number) {
  emit('update:mode', String(name));
}
</script>

<style scoped>
.variable-number-box {
  width: 100%;
}

.variable-number-box :deep(.el-tabs) {
  width: 100%;
}

.variable-number-box :deep(.el-tabs__header) {
  margin-bottom: 10px;
}

.variable-number-box :deep(.el-tabs__body),
.variable-number-box :deep(.el-tabs__content) {
  width: 100%;
}

.variable-number-box :deep(.el-tab-pane) {
  box-sizing: border-box;
  width: 100%;
}

.variable-number-box :deep(.el-input-number) {
  width: 100% !important;
  max-width: 100%;
}

.variable-number-box :deep(.el-input-number .el-input__wrapper) {
  flex-grow: 1;
  width: 100%;
}

.variable-number-row {
  display: grid;
  grid-template-columns: 70px 1fr;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

.variable-number-row:last-child {
  margin-bottom: 0;
}

.variable-number-label {
  color: rgb(0 0 0 / 65%);
}
</style>
