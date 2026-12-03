<script setup lang="ts">
import { onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import {
  getWcmTextLibraryFieldsApi,
  getWcmTextLibraryListByIdApi,
} from '#/api';

const props = withDefaults(
  defineProps<{
    currentRowId?: string;
    onlyTextLibrary?: boolean;
  }>(),
  {
    currentRowId: '',
    onlyTextLibrary: false,
  },
);

const emit = defineEmits<{
  (e: 'select', variableText: string, data: Record<string, any>): void;
}>();

const selectedId = ref<string | undefined>(undefined);
const idList = ref<Array<Record<string, any>>>([]);
const selectedData = ref<Record<string, any> | null>(null);
const allFields = ref<Record<string, any>[]>([]);
const fieldsLoading = ref(false);

function toIdString(value: unknown): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'object') {
    const record = value as Record<string, unknown>;
    if (record.id !== undefined && record.id !== null) {
      return toIdString(record.id);
    }
    return '';
  }
  return String(value);
}

function toTextString(value: unknown): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'object') return '';
  return String(value);
}

function normalizeIdListItem(item: unknown): Record<string, any> | null {
  if (item === null || item === undefined) return null;
  if (typeof item === 'string' || typeof item === 'number') {
    const id = toIdString(item);
    return id ? { id } : null;
  }
  if (typeof item === 'object') {
    const record = item as Record<string, unknown>;
    const id = toIdString(record.id ?? record);
    return id ? { ...record, id } : null;
  }
  return null;
}

async function loadAllFields() {
  try {
    fieldsLoading.value = true;
    const response: any = await getWcmTextLibraryFieldsApi();
    allFields.value = response.data || [];
  } catch {
    allFields.value = [];
  } finally {
    fieldsLoading.value = false;
  }
}

async function handleSearch(value: string) {
  if (!value?.trim()) {
    idList.value = [];
    return;
  }
  try {
    fieldsLoading.value = true;
    const response: any = await getWcmTextLibraryListByIdApi(value);
    idList.value = (response.data || [])
        .map((item: unknown) => normalizeIdListItem(item))
        .filter(Boolean) as Array<Record<string, any>>;
  } catch {
    idList.value = [];
  } finally {
    fieldsLoading.value = false;
  }
}

async function loadSelectedData() {
  const id = selectedId.value;
  if (!id) {
    selectedData.value = null;
    return;
  }
  try {
    fieldsLoading.value = true;
    const response: any = await getWcmTextLibraryListByIdApi(id);
    if (response.data?.length > 0) {
      const first = response.data[0];
      selectedData.value =
        typeof first === 'object' && first !== null
          ? { ...first, id: toIdString((first as Record<string, unknown>).id ?? id) }
          : { id };
    } else {
      selectedData.value = null;
    }
  } catch {
    selectedData.value = null;
  } finally {
    fieldsLoading.value = false;
  }
}

async function handleIdSelect(id: string | null | undefined) {
  if (!id) {
    handleClear();
    return;
  }
  selectedId.value = toIdString(id);
  await loadSelectedData();
}

function handleClear() {
  selectedId.value = undefined;
  selectedData.value = null;
  idList.value = [];
}

function selectField(
  field: Record<string, any>,
  fieldName: unknown,
  fieldValue: unknown,
) {
  const name = toTextString(fieldName);
  const value = toTextString(fieldValue);
  let variableText = '';
  let displayText = '';

  if (selectedId.value) {
    const recordId = toIdString(field.id ?? selectedId.value);
    variableText = `${recordId}.${name}`;
    const fieldNameMap: Record<string, string> = {
      topic: $t('wcm.topic'),
      title: $t('wcm.title'),
      hashTags: $t('wcm.hashTags'),
      mainText: $t('wcm.mainText'),
      keyWords: $t('wcm.keyWords'),
      coverText: $t('wcm.coverText'),
      id: 'ID',
    };
    const chineseFieldName = fieldNameMap[name] || name;
    displayText = `${recordId}.${chineseFieldName}`;
  } else {
    variableText = name;
    displayText = value;
  }

  emit('select', variableText, {
    ...field,
    variableText,
    displayText,
    fieldName: name,
    fieldValue: value,
    fieldEn: toTextString(field.fieldEn),
    fieldCh: toTextString(field.fieldCh),
    type: 'textLibrary',
  });
}

onMounted(() => {
  loadAllFields();
  if (props.currentRowId) {
    selectedId.value = toIdString(props.currentRowId);
    loadSelectedData();
  }
});
</script>

<template>
  <div class="text-library-variable-list">
    <div class="section-title">
      {{ $t('wcm.textLibraryVariables') }}
      <span v-if="fieldsLoading" style="color: #1890ff; margin-left: 8px">
        {{ $t('wcm.loading') }}
      </span>
    </div>
    <div class="text-library-search">
      <el-input
        v-if="onlyTextLibrary"
        :model-value="currentRowId || $t('wcm.noRowSelected')"
        :placeholder="$t('wcm.searchTextLibraryVariables')"
        size="small"
        disabled
      />
      <el-select
        v-else
        v-model="selectedId"
        filterable
        remote
        clearable
        value-key="id"
        popper-class="wcm-variable-selector-select-popper"
        :placeholder="$t('wcm.pleaseEnterTextLibraryId')"
        :remote-method="handleSearch"
        :loading="fieldsLoading"
        style="width: 100%"
        @change="handleIdSelect"
        @clear="handleClear"
      >
        <el-option
          v-for="item in idList"
          :key="toIdString(item.id)"
          :label="toIdString(item.id)"
          :value="toIdString(item.id)"
        />
      </el-select>
    </div>
    <div class="variable-list">
      <div v-if="fieldsLoading" class="loading-state">
        <div v-for="n in 6" :key="n" class="loading-item" />
      </div>
      <div v-else-if="!selectedId">
        <div
          v-for="(field, index) in allFields"
          :key="`field-${index}`"
          class="field-item clickable-field"
          @click.stop="selectField(field, field.fieldCh, field.fieldEn)"
        >
          {{ field.fieldEn }}
        </div>
      </div>
      <div v-else-if="selectedId && selectedData">
        <div class="variable-item">
          <div class="variable-info">
            <div
              v-if="selectedData.topic"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'topic', selectedData.topic)
              "
            >
              {{ $t('wcm.topic') }}: {{ selectedData.topic }}
            </div>
            <div
              v-if="selectedData.title"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'title', selectedData.title)
              "
            >
              {{ $t('wcm.title') }}: {{ selectedData.title }}
            </div>
            <div
              v-if="selectedData.hashTags"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'hashTags', selectedData.hashTags)
              "
            >
              {{ $t('wcm.hashTags') }}: {{ selectedData.hashTags }}
            </div>
            <div
              v-if="selectedData.mainText"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'mainText', selectedData.mainText)
              "
            >
              {{ $t('wcm.mainText') }}: {{ selectedData.mainText }}
            </div>
            <div
              v-if="selectedData.keyWords"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'keyWords', selectedData.keyWords)
              "
            >
              {{ $t('wcm.keyWords') }}: {{ selectedData.keyWords }}
            </div>
            <div
              v-if="selectedData.coverText"
              class="variable-field clickable-field"
              @click.stop="
                selectField(selectedData, 'coverText', selectedData.coverText)
              "
            >
              {{ $t('wcm.coverText') }}: {{ selectedData.coverText }}
            </div>
          </div>
        </div>
      </div>
      <div
        v-else-if="selectedId && !selectedData && !fieldsLoading"
        class="empty-state"
      >
        <div class="empty-tip">
          <div class="tip-icon">🔍</div>
          <div class="tip-text">{{ $t('wcm.noDataFoundForId') }}</div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.text-library-variable-list {
  margin-bottom: 20px;
}

.section-title {
  padding-bottom: 4px;
  margin-bottom: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #262626;
  border-bottom: 1px solid #f0f0f0;
}

.text-library-search {
  margin-bottom: 8px;
}

.text-library-search :deep(.el-input__wrapper) {
  min-height: 36px;
  padding: 8px 12px;
}

.variable-list {
  max-height: 200px;
  overflow: hidden auto;
}

.loading-state {
  padding: 8px 0;
}

.loading-item {
  height: 32px;
  margin-bottom: 8px;
  background: linear-gradient(90deg, #f0f0f0 25%, #e0e0e0 50%, #f0f0f0 75%);
  background-size: 200% 100%;
  border-radius: 4px;
  animation: loading 1.5s infinite;
}

@keyframes loading {
  0% {
    background-position: 200% 0;
  }

  100% {
    background-position: -200% 0;
  }
}

.field-item {
  box-sizing: border-box;
  width: 100%;
  padding: 6px 12px;
  overflow: hidden;
  font-size: 14px;
  color: #262626;
  text-overflow: ellipsis;
  white-space: nowrap;
  background-color: #fafafa;
  border: 1px solid #d9d9d9;
  border-radius: 4px;
  transition: all 0.2s ease;
}

.variable-item {
  box-sizing: border-box;
  width: 100%;
  padding: 8px 12px;
  margin-bottom: 6px;
  overflow: hidden;
  background-color: #fff;
  border: 1px solid #f0f0f0;
  border-radius: 6px;
}

.variable-field {
  display: block;
  margin: 4px 0;
  font-size: 13px;
  line-height: 1.4;
  color: #333;
}

.clickable-field {
  max-width: 100%;
  padding: 2px 8px;
  margin: 2px 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
  border-radius: 3px;
  transition: all 0.2s ease;
}

.clickable-field:hover {
  color: #1890ff !important;
  background-color: #e6f7ff !important;
  transform: scale(1.02);
}

.clickable-field:active {
  background-color: #bae7ff;
  transform: scale(0.98);
}

.empty-state {
  padding: 40px 0;
  text-align: center;
}

.empty-tip {
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: center;
}

.tip-icon {
  font-size: 24px;
  opacity: 0.6;
}

.tip-text {
  font-size: 14px;
  color: #999;
}
</style>
