<script lang="ts" setup>
import { ref } from 'vue';

import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';

import { getImportTaskPageApi, importTaskDownloadApi } from '#/api';
import {
  resolveBlobDownloadResponse,
  triggerBrowserFileDownload,
} from '#/utils/file-download';

const BUSINESS_TYPE = 'NETWORK_IMPORT';

const visible = ref(false);
const loading = ref(false);
const tableData = ref<any[]>([]);
const total = ref(0);
const currentPage = ref(1);
const pageSize = ref(10);

async function loadList() {
  loading.value = true;
  try {
    const response: any = await getImportTaskPageApi({
      businessType: BUSINESS_TYPE,
      current: currentPage.value,
      size: pageSize.value,
    });
    const payload = response?.data ?? response ?? {};
    tableData.value = payload.records || [];
    total.value = Number(payload.total) || 0;
  } catch {
    tableData.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function onSizeChange(size: number) {
  pageSize.value = size;
  currentPage.value = 1;
  void loadList();
}

function onCurrentChange(page: number) {
  currentPage.value = page;
  void loadList();
}

function open() {
  visible.value = true;
  currentPage.value = 1;
  void loadList();
}

function cancelFn() {
  visible.value = false;
  loading.value = false;
  tableData.value = [];
  total.value = 0;
}

function safeDownloadName(name: unknown, taskId: number | string) {
  const raw = typeof name === 'string' ? name.trim() : '';
  if (raw && !raw.includes('/') && !raw.includes('\\')) return raw;
  return `import-task-${taskId}.xlsx`;
}

async function exportLogFn(record: any) {
  if (!record?.id) return;
  try {
    await ElMessageBox.confirm(
      $t('importLog.confirmExport'),
      $t('common.tip'),
      {
        type: 'warning',
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
      },
    );
  } catch {
    return;
  }
  try {
    const response = await importTaskDownloadApi(record.id);
    const { blob, filename } = resolveBlobDownloadResponse(
      response,
      safeDownloadName(record.reportFileName, record.id),
    );
    triggerBrowserFileDownload(
      blob,
      filename || safeDownloadName(record.reportFileName, record.id),
    );
    ElMessage.success($t('common.operationSuccess'));
  } catch {
    ElMessage.error($t('common.operationFailed'));
  }
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('importLog.importLogTitle')"
    width="800px"
    destroy-on-close
    :close-on-click-modal="false"
    @close="cancelFn"
  >
    <el-table v-loading="loading" :data="tableData" border stripe style="width: 100%">
      <el-table-column
        prop="createTime"
        :label="$t('common.createTime')"
        align="center"
        min-width="160"
        show-overflow-tooltip
      />
      <el-table-column
        prop="userName"
        :label="$t('importLog.userName')"
        align="center"
        min-width="120"
        show-overflow-tooltip
      />
      <el-table-column :label="$t('common.status')" align="center" min-width="120">
        <template #default="{ row }">
          <el-tooltip
            v-if="row.status === 'FAILED' && row.failedReason"
            placement="top"
            :content="`${$t('importLog.failedReason')}: ${row.failedReason}`"
          >
            <span :class="row.status === 'FAILED' ? 'status-text status-text--fail' : 'status-text status-text--ok'">
              {{ row.statusName || row.status }}
            </span>
          </el-tooltip>
          <span
            v-else
            :class="row.status === 'FAILED' ? 'status-text status-text--fail' : 'status-text status-text--ok'"
          >
            {{ row.statusName || row.status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="$t('importLog.result')" align="center" min-width="200">
        <template #default="{ row }">
          <el-button
            v-if="row.reportFileName"
            type="primary"
            link
            @click="exportLogFn(row)"
          >
            {{ row.reportFileName }}
          </el-button>
          <span v-else>-</span>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager-wrap">
      <el-pagination
        :current-page="currentPage"
        :page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @size-change="onSizeChange"
        @current-change="onCurrentChange"
      />
    </div>

    <template #footer>
      <div class="import-log-dialog__footer">
        <el-button @click="cancelFn">{{ $t('common.close') }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
:deep(.el-dialog__footer) {
  display: flex;
  justify-content: center;
  padding-top: 8px;
}

.import-log-dialog__footer {
  display: flex;
  justify-content: center;
  width: 100%;
}

.pager-wrap {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.status-text {
  cursor: default;
}

.status-text--ok {
  color: var(--el-color-success);
}

.status-text--fail {
  color: var(--el-color-danger);
}
</style>
