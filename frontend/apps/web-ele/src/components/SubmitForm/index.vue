<script setup lang="ts">
import type { FormInstance } from 'element-plus';

import { computed, nextTick, ref, watch } from 'vue';

import AdvancedSettingsPanel from '#/components/AdvancedSettingsPanel/index.vue';
import { isAdvancedConfigItem } from '#/utils/advanced-config';

import SubmitFormItem from './SubmitFormItem.vue';

interface FormItemConfig {
  [key: string]: any;
}

const props = withDefaults(
  defineProps<{
    /** 高级设置面板是否默认展开 */
    advancedDefaultExpanded?: boolean;
    /** 是否按 isAdvancedConfig 将表单项拆分为基础配置与高级设置 */
    advancedGrouping?: boolean;
    /** 高级设置面板标题 */
    advancedTitle?: string;
    baseForm?: Record<string, any>;
    columns?: FormItemConfig[];
    dateFormat?: string;
    formLayout?: Record<string, any> | string;
    labelWidth?: string;
    rules?: Record<string, any>;
    valueFormat?: string;
  }>(),
  {
    baseForm: () => ({}),
    columns: () => [],
    rules: () => ({}),
    dateFormat: 'YYYY-MM-DD',
    valueFormat: 'YYYY-MM-DD',
    formLayout: 'horizontal',
    labelWidth: '',
    advancedGrouping: false,
    advancedTitle: '高级设置',
    advancedDefaultExpanded: false,
  },
);

const baseForm = computed(() => props.baseForm);

const submitFormRef = ref<FormInstance>();
const advancedExpanded = ref(props.advancedDefaultExpanded);

const basicColumns = computed(() => {
  if (!props.advancedGrouping) return props.columns;
  return props.columns.filter((item) => !isAdvancedConfigItem(item));
});

const advancedColumns = computed(() => {
  if (!props.advancedGrouping) return [];
  return props.columns.filter((item) => isAdvancedConfigItem(item));
});

const resolvedFormLayout = computed(() => {
  if (typeof props.formLayout === 'object' && props.formLayout !== null) {
    return props.formLayout;
  }
  if (props.formLayout === 'vertical') {
    return { labelPosition: 'top' };
  }
  if (props.formLayout === 'inline') {
    return { inline: true };
  }

  return {};
});

watch(
  () => props.columns,
  (columns, oldColumns) => {
    if (columns !== oldColumns) {
      advancedExpanded.value = props.advancedDefaultExpanded;
    }
    initializeVariableNumberFields();
  },
  { deep: true, immediate: true },
);

watch(
  () => baseForm.value,
  () => {
    initializeVariableNumberFields();
  },
  { immediate: true },
);

watch(
  () => advancedColumns.value.length,
  (length) => {
    if (length === 0) {
      advancedExpanded.value = props.advancedDefaultExpanded;
    }
  },
);

async function validateFn() {
  try {
    await submitFormRef.value?.validate();
    return true;
  } catch (error) {
    const invalidFields = getInvalidFields(error);
    const hasAdvancedError = advancedColumns.value.some((item) => {
      const prop = item?.prop;
      return (
        prop &&
        invalidFields &&
        Object.prototype.hasOwnProperty.call(invalidFields, prop)
      );
    });
    if (hasAdvancedError) {
      advancedExpanded.value = true;
      await nextTick();
    }
    return false;
  }
}

function getInvalidFields(error: unknown): Record<string, any> | undefined {
  if (!error || typeof error !== 'object') return undefined;
  const fields = (error as Record<string, any>).fields;
  if (fields && typeof fields === 'object') {
    return fields as Record<string, any>;
  }
  return error as Record<string, any>;
}

function reset() {
  submitFormRef.value?.resetFields();
  props.columns.forEach((el) => {
    if (!['', null, undefined].includes(el.defaultValue)) {
      baseForm.value[el.prop] = el.defaultValue;
    }
  });
  advancedExpanded.value = props.advancedDefaultExpanded;
}

function clearValidate(field?: string | string[]) {
  submitFormRef.value?.clearValidate(field);
}

function validateField(field: string) {
  submitFormRef.value?.validateField(field);
}

function normalizeInputNumberBound(
  value: unknown,
  fallback: number,
): null | number {
  if (value === null || value === undefined || value === '') return fallback;
  if (typeof value === 'number' && Number.isFinite(value)) return value;
  const n = Number(value);
  return Number.isFinite(n) ? n : fallback;
}

function initializeVariableNumberFields() {
  if (!props.columns?.length || !baseForm.value) return;
  props.columns.forEach((item) => {
    if (item.type !== 'variableNumber') return;
    const prop = item.prop;
    const modeProp = `${prop}_mode`;
    if (['', null, undefined].includes(baseForm.value[modeProp])) {
      baseForm.value[modeProp] = 'fixed';
    }
    const rawMain = baseForm.value[prop];
    if (typeof rawMain === 'string' && rawMain !== '') {
      const n = Number(rawMain);
      if (Number.isFinite(n)) baseForm.value[prop] = n;
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_min`])) {
      baseForm.value[`${prop}_min`] = item.min ?? 0;
    } else {
      baseForm.value[`${prop}_min`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_min`],
        item.min ?? 0,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_max`])) {
      baseForm.value[`${prop}_max`] = item.max ?? 999_999;
    } else {
      baseForm.value[`${prop}_max`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_max`],
        item.max ?? 999_999,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_initial`])) {
      baseForm.value[`${prop}_initial`] = item.min ?? 0;
    } else {
      baseForm.value[`${prop}_initial`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_initial`],
        item.min ?? 0,
      );
    }
    if (['', null, undefined].includes(baseForm.value[`${prop}_step`])) {
      baseForm.value[`${prop}_step`] = item.step ?? 1;
    } else {
      baseForm.value[`${prop}_step`] = normalizeInputNumberBound(
        baseForm.value[`${prop}_step`],
        item.step ?? 1,
      );
    }
  });
}

function handleVariableNumberModeChange(item: FormItemConfig, mode: string) {
  const prop = item.prop;
  baseForm.value[`${prop}_mode`] = mode;
  initializeVariableNumberFields();
  clearValidate([prop]);
}

defineExpose({
  clearValidate,
  reset,
  validateField,
  validateFn,
});
</script>

<template>
  <el-form
    ref="submitFormRef"
    :model="baseForm"
    :rules="rules"
    class="submit-form"
    :label-width="labelWidth"
    v-bind="resolvedFormLayout"
  >
    <SubmitFormItem
      v-for="item in basicColumns"
      :key="item.prop || item.slot"
      :item="item"
      :base-form="baseForm"
      :date-format="dateFormat"
      :value-format="valueFormat"
      @clear-validate="clearValidate"
      @mode-change="handleVariableNumberModeChange"
      @validate-field="validateField"
    >
      <template
        v-for="(_, slotName) in $slots"
        :key="slotName"
        #[slotName]="slotProps"
      >
        <slot :name="slotName" v-bind="slotProps || {}"></slot>
      </template>
    </SubmitFormItem>

    <AdvancedSettingsPanel
      v-if="advancedColumns.length > 0"
      v-model:expanded="advancedExpanded"
      :title="advancedTitle"
    >
      <SubmitFormItem
        v-for="item in advancedColumns"
        :key="item.prop || item.slot"
        :item="item"
        :base-form="baseForm"
        :date-format="dateFormat"
        :value-format="valueFormat"
        @clear-validate="clearValidate"
        @mode-change="handleVariableNumberModeChange"
        @validate-field="validateField"
      >
        <template
          v-for="(_, slotName) in $slots"
          :key="slotName"
          #[slotName]="slotProps"
        >
          <slot :name="slotName" v-bind="slotProps || {}"></slot>
        </template>
      </SubmitFormItem>
    </AdvancedSettingsPanel>
  </el-form>
</template>

<style scoped>
.submit-form :deep(.el-input-number),
.submit-form :deep(.el-date-editor) {
  width: 100%;
}

.submit-form :deep(.el-form-item__content) {
  flex: 1;
  min-width: 0;
}

.submit-form :deep(.el-cascader) {
  width: 100%;
}

.submit-form :deep(.el-cascader .el-input) {
  width: 100%;
}

.submit-form :deep(.el-select-dropdown__item) {
  height: auto;
  min-height: 34px;
  padding-top: 4px;
  padding-bottom: 4px;
  line-height: 1.3;
}
</style>
