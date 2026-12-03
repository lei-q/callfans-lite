<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { nextTick, ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { accountQuitPlanApi, getSystemPlanJoinPageApi, publishSystemPlanApi } from '#/api';

import AddBindInfo from '../AddBindInfo/index.vue';
import { getFormOptions, useColumns } from './config.js';

type FormValues = {
  searchValue?: string;
};

type BindRow = {
  id: number;
  isLock?: boolean;
  state?: string;
};

const visible = ref(false);
const otherData = ref<Record<string, any>>({});
const rows = ref<Record<string, any>>({});
const addBindInfoRef = ref<InstanceType<typeof AddBindInfo>>();

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    columns: useColumns(),
    checkboxConfig: {
      reserve: true,
      checkMethod: ({ row }: { row: BindRow }) => !row?.isLock,
    },
    rowClassName: ({ row }: { row: BindRow }) => (row?.isLock ? 'planned-bind-row-locked' : ''),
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
          const response: any = await getSystemPlanJoinPageApi({
            ...formValues,
            current: page.currentPage,
            planId: otherData.value.planId,
            size: page.pageSize,
          });
          const payload = response?.data || response || {};
          return {
            items: payload.records || [],
            total: payload.total || 0
          };
        },
      },
    },
  } as VxeTableGridOptions,
});

async function recalculateLayout() {
  await nextTick();
  (gridApi as any).grid?.recalculate?.();
}

function open(params: Record<string, any>) {
  rows.value = params;
  otherData.value = { planId: params.id };
  visible.value = true;
  setTimeout(() => {
    void gridApi.reload?.().then(() => recalculateLayout());
  }, 0);
}

async function onDrawerOpened() {
  await recalculateLayout();
}

function close() {
  visible.value = false;
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as BindRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as BindRow[];
  const list = [...reserve, ...current];
  const rowMap = new Map<number, BindRow>();
  list.forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function deleteBatch() {
  const selectedRows = getSelectedRows();
  const rltIds = selectedRows.map((item) => item.id);
  if (!rltIds.length) {
    ElMessage.warning($t('planned.bindSelectAccountDevice'));
    return;
  }
  await ElMessageBox.confirm($t('planned.bindConfirmDelete'), $t('common.prompt'), {
    cancelButtonText: $t('common.no'),
    confirmButtonText: $t('common.yes'),
    type: 'warning',
  });
  try {
    const response: any = await accountQuitPlanApi({ rltIds });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload?.();
  } catch { /* error toasted by interceptor */ }
}

async function statusEvent(status: 'DISABLED' | 'ENABLE') {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('planned.bindSelectAccountDevice'));
    return;
  }
  const actionText = status === 'ENABLE' ? $t('common.enable') : $t('common.disable');
  await ElMessageBox.confirm($t('planned.bindConfirmBatch', { action: actionText }), $t('common.prompt'), {
    cancelButtonText: $t('common.no'),
    confirmButtonText: $t('common.yes'),
    type: 'warning',
  });
  const rlts = selectedRows.map((item) => ({
    ...item,
    rltId: item.id,
  }));
  try {
    const response: any = await publishSystemPlanApi({
      planAccountState: status,
      rlts,
    } as any);
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload?.();
  } catch { /* error toasted by interceptor */ }
}

function addEvent() {
  addBindInfoRef.value?.open(otherData.value);
}

function onAddBindSuccess() {
  void gridApi.reload?.();
}

function getStateStyle(state?: string) {
  if (state === 'ENABLE') {
    return { color: '#52c41a' };
  }
  if (state === 'DISABLED') {
    return { color: '#faad14' };
  }
  return {};
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    class="planned-bind-drawer"
    :title="$t('planned.accountDevice')"
    size="900px"
    destroy-on-close
    @close="close"
    @opened="onDrawerOpened"
  >
    <div class="planned-bind-wrap vxe-overlay-grid-wrap">
      <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button
            v-if="rows && ['PUBLISH'].includes(rows.planState) && rows.planScope != 'PRIVATE'"
            type="primary"
            @click="addEvent"
          >
            {{ $t('common.add') }}
          </el-button>
          <el-button v-if="rows.planScope != 'PRIVATE'" type="danger" @click="deleteBatch">
            {{ $t('common.delete') }}
          </el-button>
          <el-button
            v-if="rows && ['PUBLISH', 'EXPIRE'].includes(rows.planState)"
            type="success"
            @click="statusEvent('ENABLE')"
          >
            {{ $t('common.batchEnable') }}
          </el-button>
          <el-button
            v-if="rows && ['PUBLISH', 'EXPIRE'].includes(rows.planState)"
            type="warning"
            @click="statusEvent('DISABLED')"
          >
            {{ $t('common.batchDisable') }}
          </el-button>
        </div>
      </template>

      <template #state="{ row }">
        <span
          class="state-text"
          :class="{
            'state-enable': row.state === 'ENABLE',
            'state-disabled': row.state === 'DISABLED',
          }"
          :style="getStateStyle(row.state)"
        >
          {{ row.state === 'DISABLED' ? $t('common.disable') : row.state === 'ENABLE' ? $t('common.enable') : '' }}
        </span>
      </template>
      </Grid>
    </div>

    <template #footer>
      <div class="planned-bind-footer">
        <el-button @click="close">{{ $t('common.close') }}</el-button>
      </div>
    </template>
  </el-drawer>

  <AddBindInfo ref="addBindInfoRef" @success="onAddBindSuccess" />
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.toolbar-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

:deep(.planned-bind-drawer .el-drawer__header) {
  margin-bottom: 0;
  padding: 12px 16px 4px;
}

.planned-bind-wrap {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  height: 100%;
  overflow: hidden;
}

.planned-bind-wrap :deep(.vben-vxe-grid-root) {
  flex: 1;
  max-height: 100%;
  min-height: 0;
  overflow: hidden;
}

:deep(.planned-bind-drawer .vxe-grid--form-wrapper) {
  margin-bottom: 6px !important;
}

:deep(tr.planned-bind-row-locked td.vxe-body--column) {
  background: var(--el-fill-color-light) !important;
}

:deep(tr.planned-bind-row-locked .vxe-cell) {
  color: var(--el-text-color-placeholder);
}
</style>

<style>
.planned-bind-drawer.el-drawer {
  display: flex;
  flex-direction: column;
}

.planned-bind-drawer .el-drawer__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden !important;
  padding: 12px 16px !important;
  box-sizing: border-box;
}

.planned-bind-drawer .el-drawer__footer {
  display: flex;
  flex-shrink: 0;
  justify-content: center;
  padding: 10px 16px 16px;
}

.planned-bind-drawer .planned-bind-footer {
  display: flex;
  justify-content: center;
  width: 100%;
}
</style>

