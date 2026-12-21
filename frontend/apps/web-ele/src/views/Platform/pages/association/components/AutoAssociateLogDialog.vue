<script lang="ts" setup>
import type {
  AutoAssociateLogDetailItem,
  AutoAssociateLogQuery,
  AutoAssociateLogRecordItem,
} from '#/api/core/platform-asset';

import { reactive, ref, watch } from 'vue';

import { ElMessage } from 'element-plus';

import {
  getAutoAssociateLogDetailApi,
  getAutoAssociateLogPageApi,
} from '#/api/core/platform-asset';

const visible = defineModel<boolean>('visible', { default: false });

type LogStatus = 'FAILED' | 'PARTIAL' | 'SUCCESS';

const STATUS_TAG_TYPE: Record<LogStatus, 'danger' | 'success' | 'warning'> = {
  FAILED: 'danger',
  PARTIAL: 'warning',
  SUCCESS: 'success',
};

const statusOptions = [
  { label: '成功', value: 'SUCCESS' },
  { label: '部分成功', value: 'PARTIAL' },
  { label: '失败', value: 'FAILED' },
];

const actionOptions = [
  { label: '自动关联', value: 'AUTO_ASSOCIATE' },
  { label: '正式启用', value: 'OFFICIAL_ENABLE' },
];

const actionLabel = (action?: string) =>
  action === 'OFFICIAL_ENABLE' ? '正式启用' : '自动关联';

const statusLabel = (status?: string) => {
  if (status === 'SUCCESS') return '成功';
  if (status === 'PARTIAL') return '部分成功';
  if (status === 'FAILED') return '失败';
  return status || '-';
};

const loading = ref(false);
const rows = ref<AutoAssociateLogRecordItem[]>([]);
const pagination = reactive({ current: 1, size: 20, total: 0 });
const query = reactive<{
  action: string;
  keyword: string;
  range: [string, string] | [];
  status: string;
}>({ action: '', keyword: '', range: [], status: '' });

const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<AutoAssociateLogDetailItem | null>(null);

function formatCost(costMs?: number) {
  if (costMs === null || costMs === undefined) return '-';
  return costMs < 1000 ? `${costMs}ms` : `${(costMs / 1000).toFixed(1)}s`;
}

function buildQuery(): AutoAssociateLogQuery {
  const params: AutoAssociateLogQuery = {
    current: pagination.current,
    size: pagination.size,
  };
  if (query.status) params.status = query.status;
  if (query.action) params.action = query.action;
  if (query.keyword.trim()) params.keyword = query.keyword.trim();
  if (query.range.length === 2) {
    params.startTime = query.range[0];
    params.endTime = query.range[1];
  }
  return params;
}

async function loadPage() {
  loading.value = true;
  try {
    const page = await getAutoAssociateLogPageApi(buildQuery());
    rows.value = page.records;
    pagination.total = page.total;
  } catch (error) {
    console.error('[association] 执行记录加载失败:', error);
    ElMessage.error('执行记录加载失败');
  } finally {
    loading.value = false;
  }
}

function onSearch() {
  pagination.current = 1;
  void loadPage();
}

function onReset() {
  query.keyword = '';
  query.status = '';
  query.action = '';
  query.range = [];
  pagination.current = 1;
  void loadPage();
}

async function openDetail(row: AutoAssociateLogRecordItem) {
  if (!row.id) return;
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    const response = await getAutoAssociateLogDetailApi(row.id);
    detail.value = response?.data ?? null;
  } catch (error) {
    console.error('[association] 执行记录详情加载失败:', error);
    ElMessage.error('执行记录详情加载失败');
    detailVisible.value = false;
  } finally {
    detailLoading.value = false;
  }
}

watch(
  visible,
  (value) => {
    if (value) void loadPage();
  },
  { immediate: true },
);
</script>

<template>
  <el-dialog v-model="visible" title="自动关联执行记录" width="1040px" append-to-body>
    <div class="log-toolbar">
      <el-select
        v-model="query.status"
        placeholder="全部结果"
        clearable
        class="toolbar-status"
        @change="onSearch"
      >
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select
        v-model="query.action"
        placeholder="全部类型"
        clearable
        class="toolbar-status"
        @change="onSearch"
      >
        <el-option v-for="item in actionOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-date-picker
        v-model="query.range"
        type="datetimerange"
        value-format="YYYY-MM-DD HH:mm:ss"
        start-placeholder="开始时间"
        end-placeholder="结束时间"
        class="toolbar-range"
        @change="onSearch"
      />
      <el-input
        v-model="query.keyword"
        placeholder="设备 IP / 批次号 / 原因"
        clearable
        class="toolbar-keyword"
        @keyup.enter="onSearch"
        @clear="onSearch"
      />
      <el-button type="primary" @click="onSearch">查询</el-button>
      <el-button @click="onReset">重置</el-button>
    </div>

    <el-table v-loading="loading" :data="rows" border size="small" empty-text="暂无执行记录">
      <el-table-column label="执行时间" prop="createTime" width="160" />
      <el-table-column label="类型" width="110">
        <template #default="{ row }">
          <el-tag :type="row.action === 'OFFICIAL_ENABLE' ? 'warning' : 'info'" size="small" effect="plain">
            {{ actionLabel(row.action) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="结果" width="96">
        <template #default="{ row }">
          <el-tag v-if="row.status" :type="STATUS_TAG_TYPE[row.status as LogStatus]" size="small">
            {{ statusLabel(row.status) }}
          </el-tag>
          <span v-else>-</span>
        </template>
      </el-table-column>
      <el-table-column label="操作人" prop="operatorName" width="110">
        <template #default="{ row }">{{ row.operatorName || '-' }}</template>
      </el-table-column>
      <el-table-column label="设备/绑定" width="110">
        <template #default="{ row }">{{ row.deviceCount ?? 0 }} / {{ row.bindCount ?? 0 }}</template>
      </el-table-column>
      <el-table-column label="账号/代理" width="110">
        <template #default="{ row }">{{ row.accountCount ?? 0 }} / {{ row.proxyCount ?? 0 }}</template>
      </el-table-column>
      <el-table-column label="耗时" width="90">
        <template #default="{ row }">{{ formatCost(row.costMs) }}</template>
      </el-table-column>
      <el-table-column label="中止原因" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.status === 'SUCCESS'">-</span>
          <span v-else>
            <span v-if="row.failStage" class="fail-stage">[{{ row.failStage }}]</span>
            {{ row.failReason || '-' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="90" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="pagination.current"
      v-model:page-size="pagination.size"
      :total="pagination.total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      class="log-pagination"
      @current-change="loadPage"
      @size-change="onSearch"
    />

    <el-dialog v-model="detailVisible" title="执行记录详情" width="880px" append-to-body>
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail">
          <el-descriptions :column="3" border size="small">
            <el-descriptions-item label="执行时间">{{ detail.createTime || '-' }}</el-descriptions-item>
            <el-descriptions-item label="结果">{{ statusLabel(detail.status) }}</el-descriptions-item>
            <el-descriptions-item label="操作人">{{ detail.operatorName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="设备/绑定">
              {{ detail.deviceCount ?? 0 }} / {{ detail.bindCount ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="账号/代理">
              {{ detail.accountCount ?? 0 }} / {{ detail.proxyCount ?? 0 }}
            </el-descriptions-item>
            <el-descriptions-item label="耗时">{{ formatCost(detail.costMs) }}</el-descriptions-item>
            <el-descriptions-item label="批次号" :span="3">{{ detail.batchId || '-' }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.failReason" label="中止原因" :span="3">
              <span v-if="detail.failStage" class="fail-stage">[{{ detail.failStage }}]</span>
              {{ detail.failReason }}
            </el-descriptions-item>
          </el-descriptions>

          <div class="detail-section-title">设备绑定明细</div>
          <el-table :data="detail.details || []" border size="small" empty-text="暂无执行记录">
            <el-table-column label="设备" min-width="150">
              <template #default="{ row }">{{ row.deviceIp || row.deviceId || '-' }}</template>
            </el-table-column>
            <el-table-column label="账号" min-width="200">
              <template #default="{ row }">{{ (row.accountNames || []).join('、') || '-' }}</template>
            </el-table-column>
            <el-table-column label="代理" min-width="160">
              <template #default="{ row }">{{ row.proxyText || '-' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.status === 'SUCCESS' ? 'success' : 'danger'" size="small">
                  {{ statusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>

          <div class="detail-section-title">执行日志</div>
          <div class="detail-log-box">
            <div v-if="!detail.logs || detail.logs.length === 0" class="detail-log-empty">暂无日志</div>
            <div
              v-for="(item, index) in detail.logs || []"
              :key="index"
              class="detail-log-line"
              :class="`is-${item.level || 'info'}`"
            >
              <span class="detail-log-time">{{ item.time }}</span>
              <span>{{ item.text }}</span>
            </div>
          </div>
        </template>
      </div>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.log-toolbar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin-bottom: 12px; }
.toolbar-status { width: 140px; }
.toolbar-range { width: 360px; }
.toolbar-keyword { width: 220px; }
.log-pagination { justify-content: flex-end; margin-top: 12px; }
.fail-stage { color: var(--el-color-danger); }
.detail-body { max-height: 62vh; overflow-y: auto; }
.detail-section-title { margin: 14px 0 8px; font-weight: 600; }
.detail-log-box { padding: 8px 10px; font-family: Menlo, Consolas, monospace; font-size: 12px; line-height: 1.7; background: var(--el-fill-color-light); border-radius: 4px; }
.detail-log-empty { color: var(--el-text-color-secondary); }
.detail-log-line { display: flex; gap: 8px; white-space: pre-wrap; word-break: break-all; }
.detail-log-time { flex-shrink: 0; color: var(--el-text-color-secondary); }
.detail-log-line.is-error { color: var(--el-color-danger); }
.detail-log-line.is-warning { color: var(--el-color-warning); }
.detail-log-line.is-success { color: var(--el-color-success); }
</style>
