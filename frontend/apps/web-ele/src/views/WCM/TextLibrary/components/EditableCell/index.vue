<script setup lang="ts">
import { computed, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import {
  getColumnStateValue,
  getEditableRowValue,
  isColumnFieldDisabled,
} from '../../config';

const props = withDefaults(
  defineProps<{
    dataColumn?: string;
    dataRowKey?: string | number;
    fieldProp: string;
    options?: Array<Record<string, any>>;
    record: Record<string, any>;
    rowValue?: string;
    selectedKeys?: string[];
    uiType?: 'input' | 'select';
  }>(),
  {
    dataColumn: '',
    dataRowKey: '',
    options: () => [],
    rowValue: '',
    selectedKeys: () => [],
    uiType: 'input',
  },
);

const emit = defineEmits<{
  batchFn: [payload: { type: string; value: unknown }];
  editableCellFocus: [];
  updateCell: [value: unknown];
}>();

const cellValue = ref('');
const originalValue = ref('');
const disabled = ref(false);

const optionLabelKey = 'content';
const optionValueKey = 'name';

const stateColumnKey = computed(() => props.dataColumn || props.fieldProp);

function syncCellValue() {
  const newVal = getEditableRowValue(props.record, props.fieldProp);
  originalValue.value = newVal ?? '';
  let display = newVal ?? '';

  if (!['state', 'suiteName'].includes(props.fieldProp)) {
    if (props.record.execState === 'IN_EXECUTION') {
      display = $t('textLibrary.generating');
    } else if (props.record.execState === 'IN_QUEUE') {
      display = $t('textLibrary.queuing');
    }
  }

  const normalized = String(display ?? '').replace(/\r?\n/g, ' ');
  if (isColumnFieldDisabled(props.record.columnState, stateColumnKey.value)) {
    cellValue.value = String(newVal ?? '').replace(/\r?\n/g, ' ');
  } else {
    cellValue.value = normalized;
  }

  const generatingText = $t('textLibrary.generating');
  const queuingText = $t('textLibrary.queuing');
  disabled.value = [queuingText, generatingText].includes(String(cellValue.value));
}

watch(
  () => [
    props.rowValue,
    props.record.execState,
    props.record[props.fieldProp],
    getColumnStateValue(props.record.columnState, stateColumnKey.value),
  ],
  () => syncCellValue(),
  { immediate: true },
);

const isDisabledField = computed(() =>
  isColumnFieldDisabled(props.record.columnState, stateColumnKey.value),
);

function handleAction(value: unknown) {
  if ((props.selectedKeys?.length || 0) > 1) {
    emit('batchFn', { value, type: 'edit' });
    return;
  }
  if (value !== originalValue.value) {
    originalValue.value = String(value ?? '');
    emit('updateCell', value);
  }
}

function onInputBlur() {
  if (cellValue.value !== originalValue.value) {
    handleAction(cellValue.value);
  }
}

function onSelectChange(value: unknown) {
  handleAction(value);
}

function onFocus() {
  emit('editableCellFocus');
}

function onPaste(event: ClipboardEvent) {
  if ((props.selectedKeys?.length || 0) <= 1) return;
  const clipboardData = event.clipboardData;
  if (!clipboardData) return;
  const pastedText = clipboardData
    .getData('text')
    .split('\r\n')
    .filter((row) => row.trim())
    .flatMap((row) => row.split('\t'));
  event.preventDefault();
  emit('batchFn', { value: pastedText, type: 'paste' });
}
</script>

<template>
  <div
    class="editable-cell"
    :class="{
      disabled: isDisabledField,
      'editable-cell--select': uiType === 'select',
    }"
    :data-column="dataColumn || fieldProp"
    :data-row-key="dataRowKey ?? record.id"
  >
    <el-select
      v-if="uiType === 'select'"
      v-model="cellValue"
      filterable
      :disabled="['IN_EXECUTION', 'IN_QUEUE'].includes(record.execState)"
      @change="onSelectChange"
      @focus="onFocus"
    >
      <el-option
        v-for="op in options"
        :key="op[optionValueKey]"
        :label="op[optionLabelKey]"
        :value="op[optionValueKey]"
      />
    </el-select>
    <el-tooltip
      v-else
      placement="top"
      :show-after="500"
      popper-class="text-library-cell-tooltip"
      :disabled="!cellValue"
      :content="String(cellValue)"
    >
      <el-input
        v-model="cellValue"
        :disabled="disabled"
        @blur="onInputBlur"
        @focus="onFocus"
        @keyup.enter="onInputBlur"
        @paste="onPaste"
      />
    </el-tooltip>
  </div>
</template>

<style scoped lang="less">
.editable-cell {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  box-sizing: border-box;

  :deep(.el-tooltip__trigger) {
    display: flex;
    width: 100%;
    height: 100%;
    min-width: 0;
    min-height: 0;
  }

  :deep(.el-select),
  :deep(.el-input) {
    width: 100%;
    height: 100%;
    min-width: 0;
    min-height: 0;
  }

  :deep(.el-input__wrapper) {
    width: 100%;
    height: 100%;
    min-height: 100%;
    padding: 0 8px;
    border-radius: 0;
    background: transparent;
    border: 1px solid transparent;
    box-shadow: none;
    box-sizing: border-box;
    align-items: center;
    justify-content: center;
  }

  :deep(.el-input__inner) {
    height: 100%;
    font-size: 14px;
    line-height: inherit;
    text-align: center;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  :deep(.el-input__wrapper:hover) {
    border-color: var(--el-color-primary);
  }

  :deep(.el-input__wrapper.is-focus) {
    border-color: var(--el-color-primary);
    box-shadow: none;
  }
}

/* 与旧项目 .disabled .ant-input { background-color: #f5f5f5 } 一致 */
.disabled {
  :deep(.el-input__wrapper) {
    background-color: #f5f5f5;
    cursor: not-allowed;
  }

  :deep(.el-input__inner) {
    color: var(--el-text-color-secondary);
  }
}

/* 与旧项目 ant-select 一致：铺满单元格，文字+箭头整体居中 */
.editable-cell--select {
  align-items: center;
  justify-content: center;
  padding: 0;
  width: 100%;
  height: 100%;

  :deep(.el-select) {
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    height: 100%;
  }

  :deep(.el-select__wrapper) {
    display: flex;
    align-items: center;
    justify-content: center;
    width: 100%;
    max-width: 100%;
    height: 100%;
    min-height: 32px;
    font-size: 14px;
    line-height: 1.5;
    padding: 0 8px;
    background: transparent;
    border: 1px solid transparent;
    box-shadow: none !important;
    transition: background 0.3s;
  }

  :deep(.el-select__wrapper:hover),
  :deep(.el-select__wrapper.is-focused) {
    border-color: #215acc;
    box-shadow: none !important;
  }

  :deep(.el-select__selection) {
    display: inline-flex;
    flex: 0 1 auto;
    align-items: center;
    justify-content: center;
    min-width: 0;
    height: 100%;
    margin: 0;
  }

  :deep(.el-select__selected-item),
  :deep(.el-select__placeholder) {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    height: 100%;
    font-size: 14px;
    line-height: 1.5;
    text-align: center;
  }

  :deep(.el-select__suffix) {
    display: inline-flex;
    align-items: center;
    flex-shrink: 0;
    height: 100%;
    margin-left: 4px;
  }

  :deep(.el-select__caret),
  :deep(.el-select__icon) {
    display: inline-flex;
    align-items: center;
    line-height: 1;
  }
}

html:not(.dark) .editable-cell--select.disabled {
  :deep(.el-select__wrapper) {
    background-color: #f5f5f5;
  }
}
</style>

<style lang="less">
html.dark .editable-cell,
body.dark .editable-cell,
.dark .editable-cell {
  &.disabled {
    :deep(.el-input__wrapper) {
      background-color: rgb(255 255 255 / 8%);
    }
  }

  &.editable-cell--select.disabled {
    :deep(.el-select__wrapper) {
      background-color: rgb(255 255 255 / 8%);
    }
  }

  :deep(.el-select__wrapper:hover),
  :deep(.el-select__wrapper.is-focused) {
    border-color: #409eff;
  }
}

/* tooltip 挂到 body，与旧项目 ant-tooltip 一致展示完整内容 */
.text-library-cell-tooltip {
  max-width: min(520px, 90vw);
  word-break: break-all;
  line-height: 1.5;
}
</style>
