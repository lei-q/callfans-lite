<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import VariableSelector from '../VariableSelector.vue';

interface StructuredItem {
  textType: string;
  value: string;
  displayName?: string;
  displayText?: string;
  fieldEn?: string;
  fieldCh?: string;
  fieldValue?: string;
  templateId?: string | number;
  templateName?: string;
  componentId?: string;
  paramType?: string;
}

const props = withDefaults(
  defineProps<{
    modelValue?: string;
    placeholder?: string;
    disabled?: boolean;
    allNodesParams?: Array<Record<string, any>>;
    currentRowId?: string;
    onlyTextLibrary?: boolean;
    flowLibrary?: boolean;
    textLibrary?: boolean;
    componentLibrary?: boolean;
    componentId?: number | string;
  }>(),
  {
    modelValue: '',
    placeholder: '',
    disabled: false,
    allNodesParams: () => [],
    currentRowId: '',
    onlyTextLibrary: false,
    flowLibrary: true,
    textLibrary: true,
    componentLibrary: false,
    componentId: '',
  },
);

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void;
  (e: 'change', value: string): void;
  (e: 'input', value: string): void;
  (e: 'blur'): void;
}>();

const structuredData = ref<StructuredItem[]>([]);
const currentInput = ref('');
const showVariableSelector = ref(false);
const cursorPosition = ref(0);
const showTextEditModal = ref(false);
const editingText = ref('');
const editingIndex = ref(-1);
const inputRef = ref<HTMLInputElement | null>(null);

const currentIdValue = computed(() => props.currentRowId);

watch(
  () => props.modelValue,
  (newVal) => parseValue(newVal),
  { immediate: true },
);

function parseValue(value?: string) {
  if (!value) {
    structuredData.value = [];
    return;
  }
  try {
    const data = JSON.parse(value);
    structuredData.value = Array.isArray(data)
      ? data
      : [{ textType: 'text', value }];
  } catch {
    structuredData.value = [{ textType: 'text', value }];
  }
}

function formatTagText(item: StructuredItem) {
  if (item.textType === 'component') {
    if (item.templateName) return item.templateName;
    return item.displayName || item.value;
  }
  if (item.textType === 'textLibrary') {
    return item.displayText || item.fieldEn || item.value;
  }
  return item.value;
}

function getPlaceholder() {
  if (structuredData.value.length > 0) {
    return $t('wcm.continueInputOrSelect');
  }
  return props.placeholder || $t('common.pleaseInput');
}

function removeTag(index: number) {
  structuredData.value.splice(index, 1);
  updateValue();
}

function handleInput(event: Event) {
  const target = event.target as HTMLInputElement;
  currentInput.value = target.value;
  cursorPosition.value = target.selectionStart || 0;
  emit('input', currentInput.value);
}

function handleKeydown(event: KeyboardEvent) {
  const target = event.target as HTMLInputElement;
  if (event.key === 'Enter') {
    event.preventDefault();
    if (currentInput.value.trim()) {
      structuredData.value.push({
        textType: 'text',
        value: currentInput.value.trim(),
      });
      currentInput.value = '';
      updateValue();
    }
  } else if (event.key === '#' && !props.disabled) {
    event.preventDefault();
    showVariableSelector.value = true;
    cursorPosition.value = target.selectionStart || 0;
    const beforeCursor = currentInput.value.slice(0, cursorPosition.value - 1);
    const afterCursor = currentInput.value.slice(cursorPosition.value);
    currentInput.value = beforeCursor + afterCursor;
  }
}

function handleBlur() {
  if (currentInput.value.trim()) {
    structuredData.value.push({
      textType: 'text',
      value: currentInput.value.trim(),
    });
    currentInput.value = '';
    updateValue();
  }
  emit('blur');
}

function handleFocus(event: FocusEvent) {
  const target = event.target as HTMLInputElement;
  cursorPosition.value = target.selectionStart || 0;
}

function handleVariableSelect(
  variableText: string,
  paramInfo: Record<string, any>,
) {
  if (!variableText) return;

  if (props.onlyTextLibrary) {
    structuredData.value.push({
      textType: 'textLibrary',
      value: variableText,
      fieldEn: paramInfo.fieldEn,
      fieldCh: paramInfo.fieldCh,
      displayText: paramInfo.displayText,
      fieldValue: paramInfo.fieldValue,
    });
    updateValue();
    showVariableSelector.value = false;
    return;
  }

  const newItem: StructuredItem = {
    textType:
      paramInfo.type === 'textLibrary' ? 'textLibrary' : 'component',
    value: variableText,
  };

  if (paramInfo.type === 'workflow') {
    newItem.componentId = paramInfo.nodeId;
    if (paramInfo.displayName) newItem.displayName = paramInfo.displayName;
    if (paramInfo.paramType) newItem.paramType = paramInfo.paramType;
  } else if (paramInfo.type === 'textLibrary') {
    newItem.fieldEn = paramInfo.fieldEn;
    newItem.fieldCh = paramInfo.fieldCh;
    if (paramInfo.displayText) newItem.displayText = paramInfo.displayText;
    if (paramInfo.fieldValue) newItem.fieldValue = paramInfo.fieldValue;
  } else if (paramInfo.type === 'template') {
    newItem.templateId = paramInfo.templateId;
    newItem.templateName = paramInfo.templateName;
    newItem.value = variableText;
  }

  structuredData.value.push(newItem);
  updateValue();
  showVariableSelector.value = false;
}

function updateValue() {
  const processedData = structuredData.value.map((item) => {
    if (item.templateId && item.templateName) {
      return { ...item, value: `#${item.templateId}` };
    }
    return item;
  });
  const jsonValue = JSON.stringify(processedData, null, 2);
  emit('update:modelValue', jsonValue);
  emit('change', jsonValue);
}

function editTextItem(index: number) {
  const item = structuredData.value[index];
  if (item?.textType === 'text') {
    editingIndex.value = index;
    editingText.value = item.value;
    showTextEditModal.value = true;
    nextTick(() => inputRef.value?.focus());
  }
}

function confirmTextEdit() {
  if (
    editingIndex.value >= 0 &&
    editingText.value !== structuredData.value[editingIndex.value]?.value
  ) {
    structuredData.value[editingIndex.value]!.value = editingText.value;
    updateValue();
  }
  cancelTextEdit();
}

function cancelTextEdit() {
  showTextEditModal.value = false;
  editingText.value = '';
  editingIndex.value = -1;
}

function handleTextEditKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter') {
    event.preventDefault();
    confirmTextEdit();
  } else if (event.key === 'Escape') {
    event.preventDefault();
    cancelTextEdit();
  }
}
</script>

<template>
  <div class="variable-input-wrapper">
    <div class="input-container">
      <div class="input-content">
        <span
          v-for="(item, index) in structuredData"
          :key="index"
          class="inline-tag"
          :class="item.textType"
        >
          <span
            v-if="item.textType === 'text'"
            class="tag-text editable-text"
            :title="
              $t('wcm.doubleClickEdit', { text: formatTagText(item) })
            "
            @dblclick="editTextItem(index)"
          >
            {{ formatTagText(item) }}
          </span>
          <span v-else class="tag-text">{{ formatTagText(item) }}</span>
          <span class="tag-close" @click="removeTag(index)">×</span>
        </span>

        <input
          ref="inputRef"
          class="inline-input"
          :placeholder="getPlaceholder()"
          :disabled="disabled"
          :value="currentInput"
          @input="handleInput"
          @keydown="handleKeydown"
          @blur="handleBlur"
          @focus="handleFocus"
        />
      </div>
    </div>

    <VariableSelector
      :visible="showVariableSelector"
      :all-nodes-params="allNodesParams"
      :only-text-library="onlyTextLibrary"
      :current-row-id="currentIdValue"
      :flow-library="flowLibrary"
      :text-library="textLibrary"
      :component-library="componentLibrary"
      :component-id="componentId"
      @select="handleVariableSelect"
      @update:visible="showVariableSelector = $event"
    />

    <el-dialog
      v-model="showTextEditModal"
      :title="$t('wcm.editText')"
      width="400px"
      append-to-body
      align-center
      @close="cancelTextEdit"
    >
      <el-input
        v-model="editingText"
        type="textarea"
        :rows="4"
        :autosize="{ minRows: 2, maxRows: 6 }"
        :placeholder="$t('wcm.pleaseEnterTextContent')"
        @keydown="handleTextEditKeydown"
      />
      <template #footer>
        <el-button @click="cancelTextEdit">{{ $t('wcm.cancel') }}</el-button>
        <el-button type="primary" @click="confirmTextEdit">
          {{ $t('wcm.confirm') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.variable-input-wrapper {
  width: 100%;
}

.input-container {
  min-height: 32px;
  padding: 0 6px;
  background: #fff;
  border: 1px solid #d9d9d9;
  border-radius: 6px;
  transition: all 0.3s;
}

.input-container:focus-within {
  border-color: #40a9ff;
  box-shadow: 0 0 0 2px rgb(24 144 255 / 20%);
}

.input-content {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
  min-height: 36px;
  padding: 2px 0;
}

.inline-tag {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  padding: 4px 8px;
  font-size: 12px;
  line-height: 1.4;
  cursor: default;
  border-radius: 4px;
  transition: all 0.2s;
}

.inline-tag.component {
  color: #1890ff;
  background: #e6f7ff;
  border: 1px solid #91d5ff;
}

.inline-tag.textLibrary {
  color: #52c41a;
  background: #f6ffed;
  border: 1px solid #b7eb8f;
}

.inline-tag.text {
  color: #262626;
  background: #f5f5f5;
  border: 1px solid #d9d9d9;
}

.inline-tag .tag-text {
  margin-right: 4px;
  word-break: break-all;
}

.inline-tag .tag-close {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 12px;
  height: 12px;
  font-size: 8px;
  line-height: 1;
  color: #666;
  cursor: pointer;
  background: rgb(0 0 0 / 10%);
  border-radius: 50%;
  transition: all 0.2s;
}

.inline-tag .tag-close:hover {
  color: #333;
  background: rgb(0 0 0 / 20%);
}

.inline-input {
  flex: 1;
  min-width: 60px;
  min-height: 24px;
  padding: 6px 0;
  margin: 0;
  font-size: 14px;
  line-height: 24px;
  background: transparent;
  border: none;
  outline: none;
}

.inline-input::placeholder {
  color: #bfbfbf;
}
</style>
