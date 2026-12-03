<script setup lang="ts">
import { onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { postWcmTemplatePageApi } from '#/api';

const props = withDefaults(
  defineProps<{
    componentId?: number | string;
  }>(),
  {
    componentId: '',
  },
);

const emit = defineEmits<{
  (e: 'select', variableText: string, data: Record<string, any>): void;
}>();

const templateLoading = ref(false);
const searchKeyword = ref('');
const templateList = ref<Array<Record<string, any>>>([]);
const currentPage = ref(1);
const pageSize = ref(10);
const total = ref(0);

onMounted(() => {
  loadTemplateList();
});

async function loadTemplateList() {
  try {
    templateLoading.value = true;
    const params: Record<string, any> = {
      current: currentPage.value,
      size: pageSize.value,
    };
    if (searchKeyword.value) {
      params.templateName = searchKeyword.value;
    }
    const response: any = await postWcmTemplatePageApi(params);
    let records: Array<Record<string, any>> = [];
      if (response.data?.records) {
        records = response.data.records;
        total.value = response.data.total || 0;
      } else if (response.data?.list) {
        records = response.data.list;
        total.value = response.data.total || 0;
      } else if (Array.isArray(response.data)) {
        records = response.data;
        total.value = response.data.length;
      }
      templateList.value = records || [];
  } catch {
    templateList.value = [];
    total.value = 0;
  } finally {
    templateLoading.value = false;
  }
}

function handleSearch() {
  currentPage.value = 1;
  loadTemplateList();
}

function handlePageChange(page: number) {
  currentPage.value = page;
  loadTemplateList();
}

function selectTemplate(template: Record<string, any>) {
  const templateId =
    template.id || template.templateLibraryId || template.templateId;
  const templateName = template.templateName;
  if (templateId && templateName) {
    const variableText = templateName;
    emit('select', variableText, {
      ...template,
      variableText,
      type: 'template',
      templateId,
      templateName,
    });
  } else {
    console.warn('无法获取模板ID或名称:', template);
  }
}
</script>

<template>
  <div class="template-variable-list">
    <div class="section-title">
      {{ $t('wcm.templateLibraryVariables') }}
      <span v-if="templateLoading" class="loading-hint">
        {{ $t('wcm.loading') }}
      </span>
    </div>

    <div class="template-search">
      <el-input
        v-model="searchKeyword"
        :placeholder="$t('wcm.searchTemplate')"
        size="small"
        clearable
        class="beautiful-search-input"
        @change="handleSearch"
        @clear="handleSearch"
      >
        <template #suffix>🔍</template>
      </el-input>
    </div>

    <div class="template-list">
      <div class="template-items">
        <div
          v-for="(template, index) in templateList"
          :key="`template-${index}`"
          class="template-item"
          @click="selectTemplate(template)"
        >
          <div class="template-info">
            <div class="template-name">{{ template.templateName }}</div>
          </div>
        </div>
      </div>

      <div v-if="total > 0" class="template-pagination">
        <el-pagination
          v-model:current-page="currentPage"
          :page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="handlePageChange"
        />
      </div>
    </div>

    <div
      v-if="templateList.length === 0 && !templateLoading"
      class="empty-state"
    >
      <el-empty :description="$t('wcm.noMatchingTemplates')" />
    </div>
  </div>
</template>

<style scoped>
.template-variable-list {
  margin-bottom: 20px;
}

.section-title {
  margin-bottom: 8px;
  padding-bottom: 4px;
  font-size: 14px;
  font-weight: 600;
  color: #262626;
  border-bottom: 1px solid #f0f0f0;
}

.loading-hint {
  margin-left: 8px;
  color: #1890ff;
}

.template-search {
  margin-bottom: 12px;
}

.beautiful-search-input :deep(.el-input__wrapper) {
  background: #fafafa;
  border-radius: 6px;
  box-shadow: 0 0 0 1px #e8e8e8 inset;
  transition: all 0.3s ease;
}

.beautiful-search-input :deep(.el-input__wrapper:hover) {
  background: #fff;
  box-shadow:
    0 0 0 1px #40a9ff inset,
    0 1px 3px rgb(0 0 0 / 10%);
}

.beautiful-search-input :deep(.el-input__wrapper.is-focus) {
  background: #fff;
  box-shadow:
    0 0 0 1px #40a9ff inset,
    0 0 0 2px rgb(24 144 255 / 10%);
}

.template-list {
  max-height: none;
  overflow: visible;
}

.template-items {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-height: none;
  margin-bottom: 12px;
  overflow: visible;
}

.template-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 32px;
  padding: 6px 12px;
  cursor: pointer;
  border: 1px solid #f0f0f0;
  border-radius: 6px;
  transition: all 0.2s ease;
}

.template-item:hover {
  background-color: #f6ffed;
  border-color: #b7eb8f;
}

.template-info {
  flex: 1;
}

.template-name {
  font-size: 14px;
  font-weight: 500;
  color: #262626;
}

.template-pagination {
  display: flex;
  justify-content: center;
  margin-top: 8px;
  padding: 12px 0 8px;
  border-top: 1px solid #f0f0f0;
}

.empty-state {
  padding: 40px 0;
  text-align: center;
}
</style>
