<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { nextTick, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { accountBatchJoinApi, getSystemPlanAccountPageApi } from '#/api';

import { getFormOptions, useColumns } from './config.js';

type FormValues = {
  searchValue?: string;
};

const visible = ref(false);
const isEdit = ref(false);
const otherData = ref<Record<string, any>>({});

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    columns: useColumns(),
    checkboxConfig: {
      reserve: true,
      checkMethod: ({ row }: { row: any }) => !row?.isLock,
    },
    rowClassName: ({ row }: { row: any }) => (row?.isLock ? 'table-row-disabled' : ''),
    rowConfig: {
      keyField: 'id',
    },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: {
        result: 'items',
        total: 'total',
      },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const response: any = await getSystemPlanAccountPageApi({
            ...formValues,
            current: page.currentPage,
            planId: otherData.value.planId,
            size: page.pageSize,
          });
          const payload = response?.data || response || {};
          return {
            items: payload.records || [],
            total: payload.total || 0,
          };
        },
      },
    },
  } as VxeTableGridOptions,
});

const emit = defineEmits<{
  (event: 'success'): void;
}>();

async function recalculateLayout() {
  await nextTick();
  (gridApi as any).grid?.recalculate?.();
}

function open(params: Record<string, any>) {
  otherData.value = { ...params };
  isEdit.value = false;
  visible.value = true;
  setTimeout(() => {
    void gridApi.reload?.().then(() => recalculateLayout());
  }, 0);
}

async function onDialogOpened() {
  await recalculateLayout();
}

function close() {
  visible.value = false;
  if (isEdit.value) {
    emit('success');
  }
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as any[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as any[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number | string, any>();
  rows.forEach((row) => {
    if (row?.id != null) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function addEvent() {
  const selectedRows = getSelectedRows();
  const accountIds = selectedRows.map((item) => item.id);
  if (!accountIds.length) {
    ElMessage.warning($t('planned.bindSelectAccountDevice'));
    return;
  }
  await ElMessageBox.confirm($t('planned.bindConfirmAdd', { count: accountIds.length }), $t('common.prompt'), {
    cancelButtonText: $t('common.no'),
    confirmButtonText: $t('common.yes'),
    type: 'warning',
  });
  try {
    const response: any = await accountBatchJoinApi({
      accountIds,
      planId: otherData.value.planId,
    });
    isEdit.value = true;
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload?.();
  } catch { /* error toasted by interceptor */ }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    class="planned-add-bind-dialog"
    :title="$t('planned.addAccountDevice')"
    width="900px"
    destroy-on-close
    @close="close"
    @opened="onDialogOpened"
  >
    <div class="vxe-overlay-grid-wrap planned-add-bind-wrap">
      <Grid>
        <template #toolbar-actions>
          <el-button type="primary" @click="addEvent">
            {{ $t('common.add') }}
          </el-button>
        </template>
      </Grid>
    </div>
    <template #footer>
      <div class="planned-add-bind-footer">
        <el-button @click="close">{{ $t('common.close') }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.planned-add-bind-wrap {
  display: flex;
  flex-direction: column;
  height: min(62vh, 560px);
  min-height: 320px;
  overflow: hidden;
}

.planned-add-bind-wrap :deep(.vben-vxe-grid-root) {
  flex: 1;
  max-height: 100%;
  min-height: 0;
  overflow: hidden;
}

:deep(.table-row-disabled td.vxe-body--column) {
  background-color: var(--el-fill-color-light) !important;
}

:deep(.table-row-disabled .vxe-cell) {
  color: var(--el-text-color-placeholder) !important;
}
</style>

<style>
.planned-add-bind-dialog .el-dialog__body {
  overflow: hidden !important;
  padding-top: 8px;
  padding-bottom: 8px;
}

.planned-add-bind-dialog .el-dialog__footer {
  display: flex;
  justify-content: center;
}

.planned-add-bind-dialog .planned-add-bind-footer {
  display: flex;
  justify-content: center;
  width: 100%;
}
</style>

