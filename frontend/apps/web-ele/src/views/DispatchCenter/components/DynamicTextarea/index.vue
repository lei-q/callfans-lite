<script setup lang="ts">
/**
 * DynamicTextarea — 动态文本域组件（编辑/预览双模式）
 *
 * 编辑模式：textarea，实时统计有效行数（非空行），限制 1000 行。
 * 预览模式：过滤输入框 + 有效行列表 + 拖拽排序。
 * 切换预览时自动清除无效行。
 *
 * @module DispatchCenter/components/DynamicTextarea/index.vue
 */
import { computed, nextTick, ref, watch } from 'vue';
import { $t } from '@vben/locales';

const props = withDefaults(
  defineProps<{
    modelValue: string;
    placeholder?: string;
    disabled?: boolean;
  }>(),
  {
    modelValue: '',
    placeholder: $t('dispatchCenter.dynamicTextarea.placeholder'),
    disabled: false,
  },
);

const emit = defineEmits<{
  'update:modelValue': [value: string];
}>();

// ==================== 模式 ====================
const mode = ref<'edit' | 'preview'>('edit');

// ==================== 编辑模式 ====================
const MAX_LINES = 1000;
const textareaRef = ref<HTMLTextAreaElement | null>(null);

/** 有效行（trim 后非空） */
const validLines = computed(() =>
  props.modelValue.split('\n').filter((line) => line.trim() !== ''),
);

const validLineCount = computed(() => validLines.value.length);
const isAtLimit = computed(() => validLineCount.value >= MAX_LINES);

/** 超过行数限制的警告 */
const limitWarning = computed(() =>
  isAtLimit.value ? $t('dispatchCenter.dynamicTextarea.limitWarning', { count: MAX_LINES }) : '',
);

function handleInput(e: Event) {
  const target = e.target as HTMLTextAreaElement;
  let value = target.value;

  // 检查有效行数是否超限
  const lines = value.split('\n').filter((l) => l.trim() !== '');
  if (lines.length > MAX_LINES) {
    // 回退到上一次的值
    target.value = props.modelValue;
    return;
  }

  emit('update:modelValue', value);
}

// ==================== 预览模式 ====================
const filterText = ref('');
const draggedIndex = ref<number | null>(null);
const dragOverIndex = ref<number | null>(null);

/** 过滤后的有效行（含原始索引） */
const filteredLines = computed(() => {
  const allValid = validLines.value;
  if (!filterText.value.trim()) {
    return allValid.map((text, i) => ({ text, originalIndex: i }));
  }
  const keyword = filterText.value.trim().toLowerCase();
  return allValid
    .map((text, i) => ({ text, originalIndex: i }))
    .filter((item) => item.text.toLowerCase().includes(keyword));
});

// ==================== 拖拽排序 ====================
function onDragStart(index: number) {
  draggedIndex.value = index;
}

function onDragOver(e: DragEvent, index: number) {
  e.preventDefault();
  dragOverIndex.value = index;
}

function onDragEnd() {
  if (draggedIndex.value === null || dragOverIndex.value === null) {
    draggedIndex.value = null;
    dragOverIndex.value = null;
    return;
  }

  const from = draggedIndex.value;
  const to = dragOverIndex.value;
  if (from === to) {
    draggedIndex.value = null;
    dragOverIndex.value = null;
    return;
  }

  // 重新排序有效行
  const allValid = [...validLines.value];
  const [moved] = allValid.splice(from, 1);
  allValid.splice(to, 0, moved!);

  // 重建完整文本：用新排序的有效行替换原来的有效行
  const originalLines = props.modelValue.split('\n');
  const validIndices: number[] = [];
  originalLines.forEach((line, i) => {
    if (line.trim() !== '') validIndices.push(i);
  });

  const result: string[] = [...originalLines];
  // 先清空所有有效行的位置
  validIndices.forEach((i) => (result[i] = ''));
  // 按新顺序填入
  let writeIdx = 0;
  for (let i = 0; i < result.length; i++) {
    if (result[i] === '' && writeIdx < allValid.length) {
      result[i] = allValid[writeIdx]!;
      writeIdx++;
    } else if (result[i] !== '') {
      result[i] = allValid[writeIdx]!;
      writeIdx++;
    }
  }

  emit('update:modelValue', result.join('\n'));
  draggedIndex.value = null;
  dragOverIndex.value = null;
}

function onDragLeave() {
  dragOverIndex.value = null;
}

// ==================== 模式切换 ====================
function switchToPreview() {
  // 切换预览前：移除无效行
  const cleaned = validLines.value.join('\n');
  if (cleaned !== props.modelValue) {
    emit('update:modelValue', cleaned);
    nextTick(() => {
      mode.value = 'preview';
    });
  } else {
    mode.value = 'preview';
  }
}

function switchToEdit() {
  mode.value = 'edit';
}

// ==================== 对外验证 ====================
async function validate(): Promise<boolean> {
  return validLineCount.value >= 1;
}

defineExpose({ validate, mode });

// ==================== 行内编辑（预览模式） ====================
function updateLineText(originalIndex: number, newText: string) {
  const lines = props.modelValue.split('\n');
  const validIndices: number[] = [];
  lines.forEach((line, i) => {
    if (line.trim() !== '') validIndices.push(i);
  });
  if (originalIndex < validIndices.length) {
    lines[validIndices[originalIndex]!] = newText;
    emit('update:modelValue', lines.join('\n'));
  }
}
</script>

<template>
  <div class="dynamic-textarea">
    <!-- 模式切换 + 行数统计 -->
    <div class="dt-header">
      <el-radio-group v-model="mode" size="small" :disabled="disabled">
        <el-radio-button value="edit" @click="switchToEdit"
          >{{ $t('dispatchCenter.dynamicTextarea.edit') }}</el-radio-button
        >
        <el-radio-button value="preview" @click="switchToPreview"
          >{{ $t('dispatchCenter.dynamicTextarea.preview') }}</el-radio-button
        >
      </el-radio-group>
      <span class="dt-line-count">
        {{ $t('dispatchCenter.dynamicTextarea.validLines') }}：<strong>{{ validLineCount }}</strong> / {{ MAX_LINES }}
      </span>
    </div>

    <!-- 行数超限警告 -->
    <div v-if="limitWarning" class="dt-limit-warn">{{ limitWarning }}</div>

    <!-- 编辑模式 -->
    <div v-if="mode === 'edit'" class="dt-edit">
      <textarea
        ref="textareaRef"
        class="dt-textarea"
        :value="modelValue"
        :placeholder="placeholder"
        :disabled="disabled"
        :rows="Math.max(10, Math.min(20, validLineCount + 2))"
        @input="handleInput"
      />
    </div>

    <!-- 预览模式 -->
    <div v-else class="dt-preview">
      <!-- 过滤输入 -->
      <el-input
        v-model="filterText"
        :placeholder="$t('dispatchCenter.dynamicTextarea.filterPlaceholder')"
        clearable
        size="small"
        class="dt-filter"
      />

      <!-- 行列表（支持拖拽排序） -->
      <div class="dt-line-list">
        <div
          v-for="(item, index) in filteredLines"
          :key="item.originalIndex"
          class="dt-line-item"
          :class="{
            'dt-dragging': draggedIndex === index,
            'dt-drag-over': dragOverIndex === index,
          }"
          draggable="true"
          @dragstart="onDragStart(index)"
          @dragover="onDragOver($event, index)"
          @dragend="onDragEnd"
          @dragleave="onDragLeave"
        >
          <span class="dt-drag-handle" :title="$t('dispatchCenter.dynamicTextarea.dragHint')">⠿</span>
          <span class="dt-line-num">{{ index + 1 }}</span>
          <el-input
            :model-value="item.text"
            size="small"
            class="dt-line-input"
            @update:model-value="
              (v) => updateLineText(item.originalIndex, v as string)
            "
          />
        </div>

        <!-- 空状态 -->
        <div v-if="filteredLines.length === 0" class="dt-empty">
          {{ filterText ? $t('dispatchCenter.dynamicTextarea.noMatch') : $t('dispatchCenter.dynamicTextarea.noContent') }}
        </div>
      </div>
    </div>
  </div>
</template>

<style lang="scss" scoped>
.dynamic-textarea {
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  overflow: hidden;
  width: 100%;
}

.dt-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  background: var(--el-fill-color-light);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.dt-line-count {
  font-size: 12px;
  color: var(--el-text-color-secondary);

  strong {
    color: var(--el-color-primary);
    font-weight: 600;
  }
}

.dt-limit-warn {
  padding: 4px 12px;
  font-size: 12px;
  color: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
}

.dt-edit {
  padding: 8px 12px;
}

.dt-textarea {
  width: 100%;
  min-height: 120px;
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
  font-size: 13px;
  line-height: 1.6;
  font-family: inherit;
  resize: vertical;
  outline: none;
  transition: border-color 0.2s;

  &:focus {
    border-color: var(--el-color-primary);
  }

  &:disabled {
    background: var(--el-fill-color-light);
    cursor: not-allowed;
    color: var(--el-text-color-regular);
  }
}

.dt-preview {
  padding: 8px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.dt-filter {
  width: 100%;
}

.dt-preview-count {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dt-line-list {
  max-height: 400px;
  overflow-y: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}

.dt-line-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  border-bottom: 1px solid var(--el-border-color-extra-light);
  cursor: grab;
  transition: background 0.15s;

  &:last-child {
    border-bottom: none;
  }

  &:hover {
    background: var(--el-fill-color-light);
  }

  &.dt-dragging {
    opacity: 0.4;
    background: var(--el-color-primary-light-9);
  }

  &.dt-drag-over {
    border-top: 2px solid var(--el-color-primary);
  }
}

.dt-drag-handle {
  flex-shrink: 0;
  color: var(--el-text-color-placeholder);
  font-size: 14px;
  cursor: grab;
  user-select: none;
}

.dt-line-num {
  flex-shrink: 0;
  width: 28px;
  text-align: center;
  font-size: 11px;
  color: var(--el-text-color-placeholder);
  font-variant-numeric: tabular-nums;
}

.dt-line-input {
  flex: 1;
}

.dt-empty {
  padding: 24px;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-placeholder);
}
</style>
