<script lang="ts" setup>
import { computed } from 'vue';

import { Document } from '#/components/AppIcon/element-plus';

import { $t } from '@vben/locales';

import MarkdownViewer from './MarkdownViewer.vue';

const props = withDefaults(
  defineProps<{
    contentType?: 'message' | 'report';
    fileContent?: any;
    fileName?: null | string;
    markdownContent?: string;
    markdownLoading?: boolean;
    markdownTitle?: string;
    messageContent?: string;
    messageLoading?: boolean;
    selectedRowKeys?: Array<number | string>;
    tableData?: any[];
  }>(),
  {
    contentType: 'report',
    fileContent: null,
    fileName: null,
    markdownContent: '',
    markdownLoading: false,
    markdownTitle: '',
    messageContent: '',
    messageLoading: false,
    selectedRowKeys: () => [],
    tableData: () => [],
  },
);

const emit = defineEmits<{
  (e: 'analyze'): void;
  (e: 'community-download'): void;
  (e: 'merge-analysis'): void;
}>();

const hasAnalyzingStatus = computed(() =>
  props.selectedRowKeys.some((id) => {
    const row = props.tableData.find((item) => item.id === id);
    return row?.analysisStatus === 'IN_PROGRESS';
  }),
);

const canAnalyze = computed(
  () => props.selectedRowKeys.length === 1 && !hasAnalyzingStatus.value,
);

const canMergeAnalysis = computed(
  () => props.selectedRowKeys.length >= 2 && !hasAnalyzingStatus.value,
);
</script>

<template>
  <div class="reader">
    <div class="header">
      <div class="actions">
        <el-button
          class="community-action-btn"
          size="small"
          :disabled="!canAnalyze"
          @click="emit('analyze')"
        >
          {{ $t('activity.community.analyze') }}
        </el-button>
        <el-button
          class="community-action-btn"
          size="small"
          :disabled="!canMergeAnalysis"
          @click="emit('merge-analysis')"
        >
          {{ $t('activity.community.mergeAnalysis') }}
        </el-button>
        <el-button
          type="success"
          size="small"
          :disabled="!fileContent && !markdownContent && !messageContent"
          @click="emit('community-download')"
        >
          {{ $t('activity.community.download') }}
        </el-button>
      </div>
      <div class="title">
        {{
          markdownTitle ||
          (contentType === 'message'
            ? $t('activity.community.originalAnalysisMessage')
            : '')
        }}
      </div>
    </div>

    <div class="body">
      <div v-if="messageLoading || markdownLoading" class="placeholder">
        {{ $t('common.loading') }}
      </div>
      <div
        v-else-if="contentType === 'message'"
        class="message"
        v-html="messageContent || '-'"
      />
      <MarkdownViewer v-else-if="markdownContent" :md-text="markdownContent" />
      <div v-else-if="fileContent" class="file-content">
        <h3>{{ fileContent.title || '-' }}</h3>
        <div>{{ fileContent.summary || '' }}</div>
      </div>
      <div v-else class="placeholder">
        <el-icon><Document /></el-icon>
        <span>{{ $t('activity.community.noFileSelected') }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.reader {
  display: flex;
  flex-direction: column;
  height: 100%;
  border-left: 1px solid var(--el-border-color-light);
}

.header {
  padding: 12px;
  border-bottom: 1px solid var(--el-border-color-light);
}

.actions {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}

.community-action-btn:not(:disabled) {
  color: var(--el-color-primary);
  background-color: #e6f7ff;
  border-color: #91d5ff;
}

.community-action-btn:not(:disabled):hover {
  color: #096dd9;
  background-color: #bae7ff;
  border-color: #69c0ff;
}

.community-action-btn:disabled {
  color: rgb(0 0 0 / 25%);
  background-color: #f5f5f5;
  border-color: #d9d9d9;
  cursor: not-allowed;
}

.title {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.body {
  flex: 1;
  overflow: auto;
  padding: 12px;
}

.placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 100%;
  color: var(--el-text-color-secondary);
}
</style>
