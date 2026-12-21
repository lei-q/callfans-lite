<script setup lang="ts">
import { Plus } from '#/components/AppIcon/element-plus';
import { computed, ref, watch } from 'vue';
import draggable from 'vuedraggable';

import { $t } from '@vben/locales';

import ComplianceChecker from '#/compliance/components/ComplianceChecker.vue';
import { formatProcessUrl } from '#/utils/asset-url';

export type FieldItem = {
  __dragKey?: string;
  error?: boolean;
  isSaved?: boolean;
  value: any;
};

const props = withDefaults(
  defineProps<{
    /** 账号标识，用于合规抽屉里区分同名字段 */
    accountLabel?: string;
    /** 账号在当前批次中的序号，用于合规结果排序 */
    accountIndex?: number;
    /** 合规反馈回传的入口标识 */
    entry?: string;
    /** 执行行序号，用于合规结果排序 */
    execRowIndex?: number;
    fieldConfig: Record<string, any>;
    /** 字段（列）序号，用于合规结果排序 */
    fieldIndex?: number;
    fieldProp: string;
    isSaved?: boolean;
    itemSavedStates?: boolean[];
    /** 投放平台名，用于合规规则域路由 */
    platform?: string;
    selected?: boolean;
    value: any;
  }>(),
  {
    accountLabel: '',
    accountIndex: 0,
    entry: '',
    execRowIndex: 0,
    fieldIndex: 0,
    isSaved: false,
    itemSavedStates: () => [],
    platform: '',
    selected: false,
  },
);

/** 同名列在抽屉里会重复，标题带上账号便于定位 */
const checkerLabel = computed(() =>
  [props.fieldConfig.label, props.accountLabel].filter(Boolean).join(' · '),
);

/** 抽屉内按字段顺序排列，同字段再按账号、执行行排序 */
const complianceOrder = computed(
  () =>
    1000 +
    (props.fieldIndex ?? 0) * 10_000 +
    (props.accountIndex ?? 0) * 100 +
    (props.execRowIndex ?? 0),
);

const emit = defineEmits<{
  addDefault: [event: MouseEvent];
  click: [event: MouseEvent, index: number | null];
  delete: [event: MouseEvent, index: number | null];
  executionRowsChange: [config: Record<string, any>];
  itemsReorder: [
    data: { items: FieldItem[]; newIndex: number; oldIndex: number },
  ];
}>();

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

const PLACEHOLDER_DRAG_FILTER =
  '.field-input, input, textarea, select, .el-input, .el-input__wrapper, .el-textarea, .el-textarea__inner, .el-date-editor, .el-select';

const showDeleteIcon = ref(false);
const currentDeleteIndex = ref(-1);
const placeholderItems = ref<FieldItem[]>([]);
let dragKeySeed = 0;

const fieldHint = computed(() => {
  const inputTypes = ['input', 'textarea', 'text'];
  const selectTypes = ['select', 'uploadFile', 'file'];
  const dateTypes = ['date', 'datetime'];
  const label = props.fieldConfig.label;

  if (inputTypes.includes(props.fieldConfig.type)) {
    return `${t('common.pleaseInput', '请输入')}${label}`;
  }
  if (selectTypes.includes(props.fieldConfig.type)) {
    return `${t('common.pleaseSelect', '请选择')}${label}`;
  }
  if (dateTypes.includes(props.fieldConfig.type)) {
    return `${t('common.pleaseSelect', '请选择')}${label}`;
  }
  return `${t('common.pleaseInput', '请输入')}${label}`;
});

const isNumberType = computed(() =>
  ['inputNumber', 'variableNumber'].includes(props.fieldConfig.type),
);
const isTextType = computed(() =>
  ['input', 'textarea'].includes(props.fieldConfig.type),
);
const isDateType = computed(() =>
  ['date', 'datetime'].includes(props.fieldConfig.type),
);
const isInputOrDateType = computed(() => isTextType.value || isDateType.value);
/** 表格内直接输入（非 Alt 选中圆点模式）时不走 Sortable，避免空格被拖拽逻辑吞掉 */
const isInlineTextEditing = computed(
  () => isInputOrDateType.value && !props.selected,
);
const isSelectType = computed(() =>
  ['select', 'radio', 'checkbox'].includes(props.fieldConfig.type),
);

const datePickerType = computed(() =>
  props.fieldConfig.showTime === false ? 'date' : 'datetime',
);
const dateValueFormat = computed(() => {
  const raw =
    props.fieldConfig.valueFormat ||
    props.fieldConfig.dateFormat ||
    (datePickerType.value === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DD HH:mm:ss');
  return String(raw).trim() || 'YYYY-MM-DD HH:mm:ss';
});
const dateDisplayFormat = computed(() => {
  const raw = props.fieldConfig.dateFormat || dateValueFormat.value;
  return String(raw).trim() || dateValueFormat.value;
});

function formatParamsTrim(p: string | undefined) {
  return p?.trim() || '';
}

function getEmptyPlaceholder(): FieldItem {
  const fileTypes = ['uploadFile', 'uploadVideo', 'uploadImg'];
  if (fileTypes.includes(props.fieldConfig.type)) {
    return { value: {}, isSaved: false, error: false };
  }
  return { value: '', isSaved: false, error: false };
}

watch(
  () => props.value,
  (newVal) => {
    const base =
      Array.isArray(newVal) && newVal.length > 0
        ? newVal
        : [getEmptyPlaceholder()];
    base.forEach((it, i) => {
      if (it && typeof it === 'object' && !(it as FieldItem).__dragKey) {
        (it as FieldItem).__dragKey =
          `${props.fieldProp}-${i}-${++dragKeySeed}`;
      }
    });
    placeholderItems.value = base as FieldItem[];
  },
  { immediate: true },
);

function getItemSavedState(index: number) {
  const item = placeholderItems.value[index];
  if (!item) return false;
  return item.isSaved === true && hasItemContent(item);
}

function getItemValue(item: any) {
  const fileTypes = ['uploadFile', 'uploadVideo', 'uploadImg'];
  if (fileTypes.includes(props.fieldConfig.type)) {
    return item?.value && typeof item.value === 'object' ? item.value : null;
  }
  return item?.value ?? item ?? '';
}

function getSelectDisplayText(content: any = null) {
  const value = getItemValue(content);
  if (value == null || value === '') return '';
  const cfg = props.fieldConfig;
  const vk = cfg.valueKey || 'value';
  const lk = cfg.labelKey || 'label';
  const opt = cfg.options?.find((o: any) => o?.[vk] === value);
  return opt ? opt[lk] : value;
}

function getFileItem(content: any = null) {
  const file = getItemValue(content);
  return file && typeof file === 'object' ? file : null;
}

function hasItemContent(item: FieldItem) {
  if (!item || typeof item !== 'object') return false;
  const fileTypes = ['uploadFile', 'uploadVideo', 'uploadImg'];
  if (fileTypes.includes(props.fieldConfig.type)) {
    const val = item.value;
    if (!val || typeof val !== 'object') return false;
    if (Object.keys(val).length === 0) return false;
    return !!(val as any).fileUrl;
  }
  const v = item.value;
  return v != null && String(v).trim() !== '';
}

function textNum(val: string) {
  if (!val) return 0;
  return val.split('\n').filter((l) => l.trim()).length;
}

function syncInputChange(item: FieldItem, val: string) {
  const regexStr = props.fieldConfig.regex;
  if (regexStr) {
    const reg = new RegExp(String(regexStr).trim().replace(/d/g, '\\d'));
    item.error = !!(val && !reg.test(val));
  }
  emit('executionRowsChange', props.fieldConfig);
}

function handleClick(event: MouseEvent, index: number | null = null) {
  emit('click', event, index);
}

function handleAddClick(event: MouseEvent) {
  emit('addDefault', event);
}

function handleDelete(event: MouseEvent, index: number | null = null) {
  emit('delete', event, index);
}

function handleMouseDown(evt: MouseEvent) {
  const target = evt.target as HTMLElement;
  const isInput = target.closest(
    '.field-input, input, textarea, select, .el-input, .el-textarea, .el-date-editor, .el-select',
  );
  if (!isInput) return;

  const el = target.closest('.placeholder-item');
  if (!el) return;

  const old = el.getAttribute('draggable');
  el.setAttribute('draggable', 'false');
  setTimeout(() => {
    document.addEventListener(
      'mouseup',
      () => {
        el.setAttribute('draggable', old || 'false');
      },
      { once: true },
    );
  }, 0);
}

function handleItemDragStart(evt: DragEvent) {
  const target = evt.target as HTMLElement;
  const isInput = target.closest(
    '.field-input, input, textarea, select, .el-input, .el-textarea, .el-date-editor, .el-select',
  );
  if (isInput) {
    evt.preventDefault();
    evt.stopPropagation();
  }
}

function onDragStart(evt: DragEvent) {
  const target = evt.target as HTMLElement;
  const inInput = target.closest(
    '.field-input, input, textarea, select, .el-input, .el-textarea, .el-date-editor, .el-select',
  );
  if (inInput) {
    evt.preventDefault();
    evt.stopPropagation();
  }
}

function handleDragEnd(evt: any) {
  document.body.style.removeProperty('cursor');
  document.documentElement.style.removeProperty('cursor');
  if (evt.oldIndex !== evt.newIndex) {
    emit('itemsReorder', {
      oldIndex: evt.oldIndex,
      newIndex: evt.newIndex,
      items: [...placeholderItems.value],
    });
  }
}

function isImageFile(file: any) {
  if (!file) return false;
  const url = file.url || file.fileUrl || '';
  const ext = url.split('.').pop()?.toLowerCase();
  return ['jpg', 'jpeg', 'png', 'gif', 'bmp', 'webp', 'svg'].includes(
    ext || '',
  );
}

function isVideoFile(file: any) {
  if (!file) return false;
  const url = file.url || file.fileUrl || '';
  const ext = url.split('.').pop()?.toLowerCase();
  return ['mp4', 'mov', 'avi', 'wmv', 'flv', 'webm', 'mkv', 'm4v'].includes(
    ext || '',
  );
}
</script>

<template>
  <div
    class="field-placeholder"
    :class="{ 'field-selected': selected, 'text-type': isInputOrDateType }"
  >
    <div class="field-circles-area">
      <div v-if="isInlineTextEditing" class="draggable-container flex-1">
        <div
          v-for="(item, index) in placeholderItems"
          :key="item.__dragKey ?? index"
          class="placeholder-item"
        >
          <div class="field-input">
            <template v-if="isDateType">
              <el-date-picker
                v-model="item.value"
                :type="datePickerType"
                :format="
                  formatParamsTrim(fieldConfig.dateFormat) || dateDisplayFormat
                "
                :value-format="
                  formatParamsTrim(fieldConfig.valueFormat) || dateValueFormat
                "
                :disabled="fieldConfig.disabled || false"
                :placeholder="fieldHint"
                style="width: 100%"
                @change="() => emit('executionRowsChange', props.fieldConfig)"
              />
            </template>
            <template v-else-if="fieldConfig.type === 'textarea'">
              <el-input
                v-model="item.value"
                type="textarea"
                :rows="2"
                :maxlength="fieldConfig.maxLength || 100"
                show-word-limit
                :disabled="fieldConfig.disabled || false"
                :placeholder="fieldHint"
                :class="{ 'error-input': item.error }"
                @update:model-value="(v: string) => syncInputChange(item, v)"
              />
              <span v-if="fieldConfig.isNum" class="text-num">
                {{ t('account.batchOperation.rowCount', '行数:')
                }}{{ textNum(String(item.value ?? '')) }}
              </span>
            </template>
            <template v-else>
              <el-input
                v-model="item.value"
                :maxlength="fieldConfig.maxLength || 20"
                clearable
                :disabled="fieldConfig.disabled || false"
                :placeholder="fieldHint"
                :class="{ 'error-input': item.error }"
                @update:model-value="(v: string) => syncInputChange(item, v)"
              />
            </template>

            <ComplianceChecker
              v-if="isTextType"
              v-model="item.value"
              :entry="entry"
              :label="checkerLabel"
              :platform="platform"
              :sort-order="complianceOrder"
              :toolbar="false"
              @update:model-value="
                (v) => syncInputChange(item, String(v ?? ''))
              "
            />

            <div v-if="item.error" class="error-message-tooltip">
              {{ t('account.batchOperation.formatError', '格式错误') }}
            </div>
          </div>
        </div>
      </div>

      <draggable
        v-else
        v-model="placeholderItems"
        class="draggable-container"
        :class="{ 'flex-1': isInputOrDateType }"
        item-key="__dragKey"
        direction="horizontal"
        :animation="0"
        :filter="PLACEHOLDER_DRAG_FILTER"
        :prevent-on-filter="false"
        @start="onDragStart"
        @end="handleDragEnd"
      >
        <template #item="{ element: item, index }">
          <div
            class="placeholder-item"
            @mousedown="handleMouseDown"
            @dragstart="(e: DragEvent) => handleItemDragStart(e)"
          >
            <div
              :class="[
                'field-circle',
                {
                  'has-content': hasItemContent(item),
                  saved: getItemSavedState(index) && hasItemContent(item),
                  empty: !hasItemContent(item),
                },
              ]"
              @click="handleClick($event, index)"
              @mouseenter="
                showDeleteIcon = true;
                currentDeleteIndex = index;
              "
              @mouseleave="showDeleteIcon = false"
            >
              <div v-if="hasItemContent(item)" class="field-content">
                <span v-if="isNumberType" class="number-content content-tag">
                  {{ getItemValue(item) }}
                </span>

                <el-tooltip
                  v-else-if="isInputOrDateType"
                  :content="String(getItemValue(item) ?? '')"
                  placement="top"
                  :disabled="String(getItemValue(item) ?? '').trim() === ''"
                >
                  <div class="field-input disabled">
                    <span>{{ item.value }}</span>
                  </div>
                </el-tooltip>

                <span
                  v-else-if="isSelectType"
                  class="select-content content-tag"
                >
                  {{ getSelectDisplayText(item) }}
                </span>

                <template v-else>
                  <div
                    v-if="
                      ['uploadImg', 'uploadVideo', 'uploadFile'].includes(
                        fieldConfig.type,
                      )
                    "
                    class="file-content"
                  >
                    <img
                      v-if="isImageFile(getFileItem(item))"
                      :src="formatProcessUrl(getFileItem(item)!.fileUrl)"
                      class="image-content"
                      draggable="false"
                      alt=""
                    />
                    <video
                      v-else-if="isVideoFile(getFileItem(item))"
                      :src="formatProcessUrl(getFileItem(item)!.fileUrl)"
                      class="video-content"
                      draggable="false"
                      autoplay
                      muted
                      loop
                      controlslist="nodownload"
                      disablepictureinpicture
                      @contextmenu.prevent
                      @click.stop="handleClick($event, index)"
                    />
                    <el-tooltip
                      v-else
                      :content="
                        getFileItem(item)?.name ||
                        getFileItem(item)?.fileName ||
                        ''
                      "
                      placement="bottom"
                      :disabled="
                        !(
                          getFileItem(item)?.name || getFileItem(item)?.fileName
                        )
                      "
                    >
                      <span class="file-name content-tag">
                        {{
                          getFileItem(item)?.name || getFileItem(item)?.fileName
                        }}
                      </span>
                    </el-tooltip>
                  </div>
                  <el-icon v-else><Plus /></el-icon>
                </template>
              </div>

              <template v-else>
                <el-icon v-if="!isInputOrDateType || selected"
                  ><Plus
                /></el-icon>
              </template>

              <div
                v-if="
                  !isInputOrDateType &&
                  showDeleteIcon &&
                  currentDeleteIndex === index
                "
                class="delete-icon"
                @click.stop="handleDelete($event, index)"
              >
                ×
              </div>
            </div>
          </div>
        </template>
      </draggable>

      <template v-if="!isInputOrDateType">
        <div class="virtual-circle" @click="handleAddClick($event)">
          <el-icon><Plus /></el-icon>
        </div>
        <div class="field-hint">{{ fieldHint }}</div>
      </template>
    </div>
  </div>
</template>

<style scoped lang="less">
:deep(.field-input) {
  width: 100%;
  padding: 5px;
  position: relative;

  .error-input :deep(.el-textarea__inner),
  .error-input :deep(.el-input__wrapper) {
    box-shadow: 0 0 0 1px var(--el-color-danger) inset;
  }

  .error-message-tooltip {
    position: absolute;
    top: 100%;
    left: 0;
    margin-top: 4px;
    padding: 4px 8px;
    background-color: var(--el-color-danger);
    color: var(--el-color-white);
    font-size: 12px;
    line-height: 1.2;
    border-radius: 4px;
    white-space: nowrap;
    z-index: 10;
  }

  &.disabled {
    margin: 5px;
    padding: 4px 11px;
    border: 1px solid var(--el-border-color);
    border-radius: 4px;
    color: var(--el-text-color-secondary);
    background-color: var(--el-fill-color-light);
    cursor: not-allowed;
    word-break: break-word;
  }

  .text-num {
    font-size: 10px;
    float: right;
    background-color: var(--el-fill-color-blank);
    padding: 2px;
    position: absolute;
    bottom: 7px;
    right: 7px;
    border-radius: 2px;
  }
}

.field-placeholder {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  padding: 6px;

  &.field-selected {
    background-color: var(--el-color-primary-light-9);
  }

  &.text-type {
    align-items: initial;

    .placeholder-item {
      flex: 1 1 auto;
      max-width: 100%;
    }

    .field-circle {
      width: auto;
      height: auto;
      border: none;
      border-radius: 0;
      flex: 1 1 0;
      max-width: 100%;

      &:hover {
        transform: none;
      }
    }
  }

  .field-circles-area {
    display: flex;
    flex-wrap: nowrap;
    gap: 8px;
    justify-content: flex-start;
    align-items: center;
  }

  .placeholder-item {
    display: inline-flex;
    align-items: center;
    min-height: 60px;
    position: relative;
  }

  .field-circle {
    position: relative;
    width: 40px;
    height: 40px;
    border: 2px solid var(--el-color-primary);
    border-radius: 50%;
    display: flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;
    transition: all 0.3s;

    &.has-content {
      background-color: var(--el-color-primary-light-9);

      /* 与保存后一致：有数值内容即去掉外圈，仅保留 number-content 小标签（初始化 isSaved 仍为 false 时也对齐） */
      &:has(.number-content) {
        width: auto;
        height: auto;
        min-height: 40px;
        border: none;
        border-radius: 0;
        background: transparent;
        padding: 0;

        .field-content {
          padding: 5px;

          .number-content {
            font-size: 14px;
            color: var(--el-color-primary);
            font-weight: 500;
            background: var(--el-color-primary-light-9);
            padding: 2px 6px;
            border-radius: 4px;
            border: 1px solid var(--el-color-primary-light-5);
          }
        }
      }

      &:has(.select-content) {
        width: auto;
        height: auto;
        min-height: 40px;
        border: none;
        border-radius: 0;
        background: transparent;
        padding: 0;

        .field-content {
          padding: 5px;

          .select-content {
            font-size: 14px;
            color: var(--el-text-color-primary);
            max-width: 120px;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
          }
        }
      }
    }

    &.saved {
      width: auto;
      height: auto;
      min-height: 40px;
      border: none;
      border-radius: 0;
      background: transparent;
      padding: 0;

      .field-content {
        padding: 5px;

        .number-content {
          font-size: 14px;
          color: var(--el-color-primary);
          font-weight: 500;
          background: var(--el-color-primary-light-9);
          padding: 2px 6px;
          border-radius: 4px;
          border: 1px solid var(--el-color-primary-light-5);
        }

        .select-content {
          font-size: 14px;
          color: var(--el-text-color-primary);
          max-width: 120px;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
        }

        .image-content {
          width: 52px;
          height: 52px;
          object-fit: cover;
          border-radius: 4px;
        }

        .video-content {
          width: 120px;
          height: 52px;
          object-fit: cover;
          border-radius: 4px;
        }

        .file-content {
          display: flex;
          align-items: center;
          justify-content: center;
          font-size: 14px;
          color: var(--el-text-color-primary);
          min-width: 60px;
          min-height: 40px;
          border: 1px solid var(--el-border-color);
          border-radius: 4px;
        }

        .file-name {
          white-space: nowrap;
          overflow: hidden;
          text-overflow: ellipsis;
          max-width: 100%;
          text-align: center;
        }
      }
    }

    .delete-icon {
      position: absolute;
      top: -5px;
      right: -5px;
      width: 16px;
      height: 16px;
      background: var(--el-color-danger);
      border-radius: 50%;
      display: flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      z-index: 10;
      font-size: 12px;
      color: var(--el-color-white);
      line-height: 1;
    }
  }

  .virtual-circle {
    width: 40px;
    height: 40px;
    border: 2px dashed var(--el-border-color);
    border-radius: 50%;
    display: flex;
    align-items: center;
    justify-content: center;
    cursor: pointer;
    transition: all 0.3s;
    color: var(--el-text-color-secondary);

    &:hover {
      border-color: var(--el-color-primary);
      color: var(--el-color-primary);
    }
  }

  .field-hint {
    color: var(--el-text-color-secondary);
    font-size: 12px;
    text-align: left;
    margin-left: 8px;
    white-space: nowrap;
    align-self: center;
  }

  .content-tag {
    background: var(--el-fill-color-light);
    border: 1px solid var(--el-border-color);
    border-radius: 4px;
    padding: 2px 6px;
  }
}

.draggable-container {
  display: flex;
  flex-wrap: nowrap;
  gap: 8px;
  overflow: visible;

  &.flex-1 {
    flex: 1 1 0;
  }
}
</style>
