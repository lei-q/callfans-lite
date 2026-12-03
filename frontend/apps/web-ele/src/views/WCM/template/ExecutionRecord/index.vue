<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { nextTick, ref } from 'vue';

import { $t } from '@vben/locales';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { postWcmTemplateExecutionRecordPageApi } from '#/api';

import { useExecutionRecordColumns } from './config';

type TemplateRow = { id: number; templateName?: string };

const visible = ref(false);
const templateLibraryId = ref<number>();

const [Grid, gridApi] = useVbenVxeGrid({
  gridOptions: {
    columns: useExecutionRecordColumns(),
    pagerConfig: {
      enabled: true,
      pageSize: 10,
      pageSizes: [10, 20, 50],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: { result: 'items', total: 'total' },
      ajax: {
        query: async ({ page }) => {
          if (!templateLibraryId.value) {
            return { items: [], total: 0 };
          }
          const response: any = await postWcmTemplateExecutionRecordPageApi({
            templateLibraryId: templateLibraryId.value,
            current: page.currentPage,
            size: page.pageSize,
          });
          const payload = response?.data || {};
          return {
            items: payload.records || [],
            total: payload.total || 0,
          };
        },
      },
    },
  } as VxeTableGridOptions,
});

function onClose() {
  visible.value = false;
}

async function recalculateLayout() {
  await nextTick();
  (gridApi as any).grid?.recalculate?.();
}

async function open(row: TemplateRow) {
  templateLibraryId.value = row.id;
  visible.value = true;
  await nextTick();
  await (gridApi.reload?.() || gridApi.query?.());
  await recalculateLayout();
}

async function onDialogOpened() {
  await recalculateLayout();
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('wcm.executionLog')"
    width="800px"
    destroy-on-close
    @close="onClose"
    @opened="onDialogOpened"
  >
    <div class="vxe-overlay-grid-wrap">
      <Grid>
      <template #executionStatus="{ row }">
        <el-tooltip
          v-if="row.failureReason"
          placement="right"
          :content="row.failureReason"
        >
          <span :class="row.executionStatus">{{ row.executionStatus }}</span>
        </el-tooltip>
        <span v-else :class="row.executionStatus">{{ row.executionStatus }}</span>
      </template>
      </Grid>
    </div>
    <template #footer>
      <el-button @click="onClose">{{ $t('common.close') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.SUCCESS {
  color: #52c41a;
}

.FAIL {
  color: #da1e28;
}

.IN_EXECUTION {
  color: #1890ff;
}
</style>
