<script setup lang="ts">
import { $t } from '@vben/locales';

/** 与 Vben VxeGrid 列表页分页一致：左 prev/pager/next/sizes，右 total */
const PAGE_SIZES = [10, 20, 50, 100] as const;

defineProps<{
  currentPage: number;
  pageSize: number;
  total: number;
}>();

const emit = defineEmits<{
  (e: 'current-change', page: number): void;
  (e: 'size-change', size: number): void;
}>();
</script>

<template>
  <div class="activity-table-pagination">
    <el-pagination
      size="small"
      background
      layout="prev, pager, next, sizes"
      :total="total"
      :page-size="pageSize"
      :current-page="currentPage"
      :page-sizes="[...PAGE_SIZES]"
      @current-change="emit('current-change', $event)"
      @size-change="emit('size-change', $event)"
    />
    <span class="activity-table-pagination__total">
      {{ $t('activity.pagination.total', { total }) }}
    </span>
  </div>
</template>

<style scoped>
.activity-table-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  margin-top: 8px;
  padding: 0 4px;
  flex-shrink: 0;
}

.activity-table-pagination :deep(.el-pagination) {
  flex-wrap: wrap;
  gap: 4px;
}

.activity-table-pagination__total {
  flex-shrink: 0;
  margin-left: 12px;
  font-size: var(--el-font-size-base);
  color: var(--el-text-color-regular);
  white-space: nowrap;
}
</style>
