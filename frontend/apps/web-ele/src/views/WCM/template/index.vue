<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  deleteWcmTemplateApi,
  postWcmTemplateDisableApi,
  postWcmTemplateEnableApi,
  postWcmTemplateExecuteApi,
  postWcmTemplatePageApi,
} from '#/api';

import ExecutionRecord from './ExecutionRecord/index.vue';
import { getFormOptions, useColumns } from './config';

type TemplateRow = {
  id: number;
  lastEndTime?: string;
  templateName?: string;
  templateStatus?: number;
};

type FormValues = {
  lastEndTime?: string[];
  templateName?: string;
  templateStatus?: number;
};

const router = useRouter();
const executionRecordRef = ref<InstanceType<typeof ExecutionRecord>>();

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    id: 'WcmTemplate',
    columns: useColumns(),
    checkboxConfig: { reserve: true },
    rowConfig: { keyField: 'id' },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: { result: 'items', total: 'total' },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const params: Record<string, any> = {
            ...formValues,
            current: page.currentPage,
            size: page.pageSize,
          };
          // 与旧项目 TablePage + changeFn 一致：lastEndTime 为 [开始, 结束] 时间字符串数组
          if (params.lastEndTime?.length === 2) {
            const [start, end] = params.lastEndTime;
            const startDay = String(start).trim().slice(0, 10);
            const endDay = String(end).trim().slice(0, 10);
            params.lastEndTime = [`${startDay} 00:00:00`, `${endDay} 23:59:59`];
          } else {
            delete params.lastEndTime;
          }
          const response: any = await postWcmTemplatePageApi(params);
          const payload = response?.data || {};
          return {
            items: payload.records || [],
            total: payload.total || 0,
          };
        },
      },
    },
    customConfig: { storage: true },
    toolbarConfig: {
      custom: true,
      refresh: true,
      resizable: true,
      search: true,
      zoom: true,
    },
  } as VxeTableGridOptions,
});

function getSelectedIds() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as TemplateRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as TemplateRow[];
  const map = new Map<number, TemplateRow>();
  [...reserve, ...current].forEach((row) => {
    if (row?.id) map.set(row.id, row);
  });
  return [...map.keys()];
}

async function refreshList() {
  await (gridApi.reload?.() || gridApi.query?.());
}

function edit(row?: TemplateRow) {
  if (row?.id) {
    router.push({ name: 'WCMTemplateDetail', params: { id: String(row.id) } });
  } else {
    router.push({ name: 'WCMTemplateDetail' });
  }
}

async function statusHttp(
  templateStatus: number,
  templateLibraryIds: number[],
) {
  try {
    const params = { templateLibraryIds };
    const response: any =
      templateStatus === 1
        ? await postWcmTemplateEnableApi(params)
        : await postWcmTemplateDisableApi(params);
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function statusBatchEvent(templateStatus: number) {
  const ids = getSelectedIds();
  if (!ids.length) {
    ElMessage.warning($t('wcm.pleaseSelectTemplate'));
    return;
  }
  const actionName =
    templateStatus === 1 ? $t('common.enable') : $t('common.disable');
  await ElMessageBox.confirm(
    $t('wcm.confirmAction', { action: actionName }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  await statusHttp(templateStatus, ids);
}

async function statusEvent(row: TemplateRow, templateStatus: number) {
  const actionName =
    templateStatus === 1 ? $t('common.enable') : $t('common.disable');
  await ElMessageBox.confirm(
    $t('wcm.confirmActionTemplate', {
      action: actionName,
      name: row.templateName,
    }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  await statusHttp(templateStatus, [row.id]);
}

async function executeEvent(row: TemplateRow) {
  try {
    await ElMessageBox.confirm(
      $t('wcm.confirmExecuteTemplate', { name: row.templateName }),
      $t('common.prompt'),
      {
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
        type: 'warning',
      },
    );
    const response: any = await postWcmTemplateExecuteApi({
      templateId: row.id,
    });
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function delHttp(templateLibraryIds: number[]) {
  try {
    const response: any = await deleteWcmTemplateApi({ templateLibraryIds });
    ElMessage.success($t('common.operationSuccess'));
    await refreshList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function delFn(row: TemplateRow) {
  await ElMessageBox.confirm(
    $t('wcm.confirmDeleteTemplate', { name: row.templateName }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  await delHttp([row.id]);
}

async function delBatchFn() {
  try {
    const ids = getSelectedIds();
    if (!ids.length) {
      ElMessage.warning($t('wcm.pleaseSelectTemplate'));
      return;
    }
    await ElMessageBox.confirm(
      $t('wcm.confirmDeleteBatch'),
      $t('common.prompt'),
      {
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
        type: 'warning',
      },
    );
    await delHttp(ids);
  } catch {
    /* error toasted by interceptor */
  }
}

function viewBindInfo(row: TemplateRow) {
  executionRecordRef.value?.open(row);
}

onMounted(() => {
  void refreshList();
});
</script>

<template>
  <Page auto-content-height>
    <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button type="primary" @click="edit()">{{
            $t('common.add')
          }}</el-button>
          <el-button type="success" @click="statusBatchEvent(1)">
            {{ $t('common.batchEnable') }}
          </el-button>
          <el-button type="warning" @click="statusBatchEvent(0)">
            {{ $t('common.batchDisable') }}
          </el-button>
          <el-button type="danger" plain @click="delBatchFn()">
            {{ $t('common.batchDelete') }}
          </el-button>
        </div>
      </template>

      <template #log="{ row }">
        <el-button link type="primary" @click="viewBindInfo(row)">
          {{ $t('common.more') }}
        </el-button>
      </template>

      <template #templateStatus="{ row }">
        {{
          row.templateStatus === 1
            ? $t('common.enable')
            : row.templateStatus === 0
              ? $t('common.disable')
              : ''
        }}
      </template>

      <template #action="{ row }">
        <div class="action-cell table-action-cell">
          <template v-if="row.templateStatus === 1">
            <el-button link type="warning" @click="statusEvent(row, 0)">
              {{ $t('common.disable') }}
            </el-button>
            <el-button link type="primary" @click="executeEvent(row)">
              {{ $t('wcm.execute') }}
            </el-button>
          </template>
          <template v-else>
            <el-button link type="success" @click="statusEvent(row, 1)">
              {{ $t('common.enable') }}
            </el-button>
          </template>
          <el-button link type="primary" @click="edit(row)">
            {{ $t('common.edit') }}
          </el-button>
          <el-button
            v-if="row.templateStatus !== 1"
            link
            type="danger"
            @click="delFn(row)"
          >
            {{ $t('common.delete') }}
          </el-button>
        </div>
      </template>
    </Grid>

    <ExecutionRecord ref="executionRecordRef" />
  </Page>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.toolbar-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.action-cell {
  justify-content: center;
}
</style>
