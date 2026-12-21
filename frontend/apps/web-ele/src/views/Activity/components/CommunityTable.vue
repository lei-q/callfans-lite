<script setup lang="ts">
// @ts-nocheck
import { computed, ref } from 'vue';

import {
  Delete,
  Loading,
  Lock,
  Unlock,
} from '#/components/AppIcon/element-plus';
import {
  ElButton,
  ElDialog,
  ElIcon,
  ElMessage,
  ElTable,
  ElTableColumn,
  ElTag,
  ElTooltip,
} from 'element-plus';
import { $t } from '@vben/locales';

import {
  communityAnalysisListApi,
  getAnalysisProcessOrReportApi,
  getAnalysisSettingListApi,
  updateAnalysisAgentApi,
} from '#/api';

import TagCascader from '#/components/TagCascader/index.vue';

import { useElTableSelectionSync } from '../composables/useElTableSelectionSync';
import TablePagination from './TablePagination.vue';

const props = withDefaults(
  defineProps<{
    columns: any[];
    currentPlatform: string;
    loading?: boolean;
    pagination: { current: number; pageSize: number; total: number };
    selectedRowKeys?: Array<number | string>;
    tableData: any[];
  }>(),
  {
    loading: false,
    selectedRowKeys: () => [],
  },
);

const emit = defineEmits<{
  (e: 'delete'): void;
  (e: 'lock'): void;
  (e: 'refresh-list'): void;
  (
    e: 'show-markdown',
    payload: {
      content?: string;
      groupName?: string;
      processId?: number | string;
      report?: number;
      title?: string;
    },
  ): void;
  (e: 'show-markdown-loading'): void;
  (
    e: 'table-change',
    payload: {
      page?: number;
      pageSize?: number;
      prop?: string;
      sortOrder?: 'ascending' | 'descending' | null;
    },
  ): void;
  (e: 'unlock'): void;
  (
    e: 'update-agent-local',
    payload: {
      agentId: number | string;
      agentName: string;
      recordId: number | string;
    },
  ): void;
  (e: 'view-device', row: Record<string, any>): void;
  (e: 'view-message', row: Record<string, any>): void;
  (e: 'update:selectedRowKeys', ids: Array<number | string>): void;
}>();

const analysisDialogVisible = ref(false);
const analysisDialogRows = ref<any[]>([]);
const analysisDialogLoading = ref(false);
const currentAnalysisRow = ref<Record<string, any> | null>(null);

const agentDialogVisible = ref(false);
const agentDialogLoading = ref(false);
const currentAgentRow = ref<Record<string, any> | null>(null);
const agentList = ref<any[]>([]);
const tableRef = ref<InstanceType<typeof ElTable>>();

const { guardSelectionChange } = useElTableSelectionSync({
  tableRef,
  selectedRowKeys: () => props.selectedRowKeys || [],
  tableData: () => props.tableData || [],
  getRowId: (row) => row.id,
  onClearSelected: () => emit('update:selectedRowKeys', []),
  pagination: () => props.pagination,
});

const groupTagDialogVisible = ref(false);
const currentGroupTag = ref<string | number | undefined>();
const currentGroupTagPath = ref<string[]>([]);
const groupTagSaving = ref(false);
const currentGroupTagRow = ref<Record<string, any> | null>(null);

const groupedColumns = computed(() =>
  (props.columns || []).filter(
    (g: any) => g && Array.isArray(g.children) && g.children.length > 0,
  ),
);

function handleSelectionChange(rows: Record<string, any>[]) {
  guardSelectionChange(() => {
    emit(
      'update:selectedRowKeys',
      rows.map((row) => row.id).filter((id) => id != null),
    );
  });
}

function handleSortChange(payload: {
  order: 'ascending' | 'descending' | null;
  prop: string;
}) {
  emit('table-change', { prop: payload.prop, sortOrder: payload.order });
}

function statusText(value: string) {
  const map: Record<string, string> = {
    COMPLETED: $t('activity.community.statusCompleted'),
    FAILED: $t('activity.community.statusFailed'),
    IN_PROGRESS: $t('activity.community.statusInProgress'),
    NOT_STARTED: $t('activity.community.statusNotStarted'),
  };
  return map[value] || value || '-';
}

function isAnalyzing(row: Record<string, any>) {
  return row?.analysisStatus === 'IN_PROGRESS';
}

function statusClass(value: string) {
  const map: Record<string, string> = {
    COMPLETED: 'status-success',
    FAILED: 'status-failed',
    IN_PROGRESS: 'status-progress',
    NOT_STARTED: 'status-default',
  };
  return map[value] || 'status-default';
}

async function openAnalysisDialog(row: Record<string, any>) {
  currentAnalysisRow.value = row;
  analysisDialogVisible.value = true;
  analysisDialogLoading.value = true;
  try {
    const res: any = await communityAnalysisListApi({
      analysisId: row.id,
      appId: props.currentPlatform,
      current: 1,
      size: 200,
    });
    analysisDialogRows.value = res?.data?.records || [];
  } catch {
    analysisDialogRows.value = [];
  } finally {
    analysisDialogLoading.value = false;
  }
}

async function handleProcessOrReportClick(
  row: Record<string, any>,
  report: number,
) {
  emit('show-markdown-loading');
  try {
    const res: any = await getAnalysisProcessOrReportApi(row.id, report);
    emit('show-markdown', {
      content: res?.data || '',
      groupName: currentAnalysisRow.value?.groupName || '',
      processId: row.id,
      report,
      title: report === 1 ? row.reportName : row.processName,
    });
  } finally {
    analysisDialogVisible.value = false;
  }
}

async function openAgentDialog(row: Record<string, any>) {
  currentAgentRow.value = row;
  agentDialogVisible.value = true;
  agentDialogLoading.value = true;
  try {
    const res: any = await getAnalysisSettingListApi();
    agentList.value = res?.data ?? [];
  } catch {
    agentList.value = [];
  } finally {
    agentDialogLoading.value = false;
  }
}

async function selectAgent(item: Record<string, any>) {
  if (!currentAgentRow.value) return;
  try {
    const res: any = await updateAnalysisAgentApi({
      analysisId: currentAgentRow.value.id,
      settingId: item.id,
    });
    emit('update-agent-local', {
      agentId: item.id,
      agentName: item.settingName,
      recordId: currentAgentRow.value.id,
    });
    agentDialogVisible.value = false;
    ElMessage.success($t('activity.community.updateSuccess'));
    emit('refresh-list');
  } catch {
    // 网络异常由拦截器提示
  }
}

function openGroupTagDialog(row: Record<string, any>) {
  currentGroupTagRow.value = row;
  currentGroupTag.value = row.groupTags;
  currentGroupTagPath.value =
    typeof row.groupTags === 'string' && row.groupTags.includes('/')
      ? row.groupTags.split('/').filter((item: string) => item?.trim())
      : [];
  groupTagDialogVisible.value = true;
}

async function saveGroupTag() {
  if (!currentGroupTagRow.value) return;
  const groupTag = currentGroupTagPath.value.length
    ? currentGroupTagPath.value.join('/')
    : currentGroupTag.value
      ? String(currentGroupTag.value)
      : '';
  groupTagSaving.value = true;
  try {
    const res: any = await updateAnalysisAgentApi({
      analysisId: currentGroupTagRow.value.id,
      groupTag,
    });
    groupTagDialogVisible.value = false;
    ElMessage.success($t('activity.community.updateSuccess'));
    emit('refresh-list');
  } catch {
    // 网络异常由拦截器提示
  } finally {
    groupTagSaving.value = false;
  }
}

function handlePageChange(page: number) {
  emit('table-change', { page });
}

function handlePageSizeChange(pageSize: number) {
  emit('table-change', { page: 1, pageSize });
}

function getRowClassName({ row }: { row: Record<string, any> }) {
  return row?.locked === true ? 'locked-row' : 'unlocked-row';
}
</script>

<template>
  <div class="community-table">
    <div class="actions">
      <ElTooltip :content="$t('activity.table.lockTooltip')">
        <ElButton text @click="emit('lock')">
          <ElIcon :size="16"><Lock /></ElIcon>
          <span class="action-label">{{
            $t('activity.table.lockTooltip')
          }}</span>
        </ElButton>
      </ElTooltip>
      <ElTooltip :content="$t('activity.table.unlockTooltip')">
        <ElButton text @click="emit('unlock')">
          <ElIcon :size="16"><Unlock /></ElIcon>
          <span class="action-label">{{
            $t('activity.table.unlockTooltip')
          }}</span>
        </ElButton>
      </ElTooltip>
      <ElTooltip :content="$t('activity.table.deleteTooltip')">
        <ElButton text type="danger" @click="emit('delete')">
          <ElIcon :size="16"><Delete /></ElIcon>
          <span class="action-label">{{
            $t('activity.table.deleteTooltip')
          }}</span>
        </ElButton>
      </ElTooltip>
    </div>

    <ElTable
      ref="tableRef"
      v-loading="loading"
      :data="tableData"
      row-key="id"
      border
      :row-class-name="getRowClassName"
      @selection-change="handleSelectionChange"
      @sort-change="handleSortChange"
    >
      <ElTableColumn
        type="selection"
        width="48"
        align="center"
        header-align="center"
      />
      <ElTableColumn
        v-for="group in groupedColumns"
        :key="group.key"
        :label="group.label"
        align="center"
        header-align="center"
      >
        <ElTableColumn
          v-for="column in group.children"
          :key="column.key"
          :label="column.label"
          :prop="column.key"
          align="center"
          header-align="center"
          :width="column.width || 100"
          :show-overflow-tooltip="!!column.ellipsis"
          :sortable="column.isSort ? 'custom' : false"
        >
          <template #default="{ row }">
            <template v-if="column.key === 'analysisReport'">
              <span v-if="isAnalyzing(row)" class="status-loading">
                <ElIcon class="is-loading" :size="16"><Loading /></ElIcon>
              </span>
              <a v-else class="link" @click="openAnalysisDialog(row)">{{
                row.analysisReport || '-'
              }}</a>
            </template>
            <template v-else-if="column.key === 'analysisStatus'">
              <ElTooltip
                v-if="row.analysisStatus === 'FAILED' && row.failMsg"
                :content="String(row.failMsg)"
                placement="top"
              >
                <span class="status-cell status-failed">{{
                  statusText(row.analysisStatus)
                }}</span>
              </ElTooltip>
              <span
                v-else
                class="status-cell"
                :class="statusClass(row.analysisStatus)"
              >
                <ElIcon v-if="isAnalyzing(row)" class="is-loading status-icon"
                  ><Loading
                /></ElIcon>
                {{ statusText(row.analysisStatus) }}
              </span>
            </template>
            <template v-else-if="column.key === 'messageVolume'">
              <a class="link" @click="emit('view-message', row)">{{
                row.messageVolume || '-'
              }}</a>
            </template>
            <template v-else-if="column.key === 'analysisAgent'">
              <a class="link" @click="openAgentDialog(row)">{{
                row.analysisAgent || $t('activity.community.notSet')
              }}</a>
            </template>
            <template v-else-if="column.key === 'groupTags'">
              <a class="link" @click="openGroupTagDialog(row)">{{
                row.groupTags || $t('activity.community.notSet')
              }}</a>
            </template>
            <template v-else-if="column.key === 'deviceIp'">
              <a class="link" @click="emit('view-device', row)">{{
                row.deviceIp || '-'
              }}</a>
            </template>
            <template v-else>
              <span>{{ row[column.key] || '-' }}</span>
            </template>
          </template>
        </ElTableColumn>
      </ElTableColumn>
    </ElTable>

    <TablePagination
      :total="pagination.total"
      :page-size="pagination.pageSize"
      :current-page="pagination.current"
      @current-change="handlePageChange"
      @size-change="handlePageSizeChange"
    />

    <ElDialog
      v-model="analysisDialogVisible"
      :title="$t('activity.community.analysisReport')"
      width="720px"
      destroy-on-close
    >
      <ElTable
        v-loading="analysisDialogLoading"
        :data="analysisDialogRows"
        border
        max-height="420"
      >
        <ElTableColumn
          :label="$t('activity.community.analysisReport')"
          prop="reportName"
        >
          <template #default="{ row }">
            <a class="link" @click="handleProcessOrReportClick(row, 1)">{{
              row.reportName || '-'
            }}</a>
          </template>
        </ElTableColumn>
        <ElTableColumn
          :label="$t('activity.community.analysisProcess')"
          prop="processName"
        >
          <template #default="{ row }">
            <a class="link" @click="handleProcessOrReportClick(row, 0)">{{
              row.processName || '-'
            }}</a>
          </template>
        </ElTableColumn>
      </ElTable>
    </ElDialog>

    <ElDialog
      v-model="agentDialogVisible"
      :title="$t('activity.community.selectAgent')"
      width="420px"
      destroy-on-close
    >
      <div v-loading="agentDialogLoading" class="agent-list">
        <div
          v-for="item in agentList"
          :key="item.id"
          class="agent-item"
          @click="selectAgent(item)"
        >
          {{ item.settingName || '-' }}
        </div>
      </div>
    </ElDialog>

    <ElDialog
      v-model="groupTagDialogVisible"
      :title="$t('activity.community.groupTags')"
      width="420px"
      destroy-on-close
    >
      <TagCascader
        v-model="currentGroupTag"
        @change-path="
          (path) => (currentGroupTagPath = path?.length ? [...path] : [])
        "
      />
      <template #footer>
        <ElButton @click="groupTagDialogVisible = false">{{
          $t('common.cancel')
        }}</ElButton>
        <ElButton
          type="primary"
          :loading="groupTagSaving"
          @click="saveGroupTag"
        >
          {{ $t('common.save') }}
        </ElButton>
      </template>
    </ElDialog>
  </div>
</template>

<style scoped>
.community-table {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.community-table :deep(> .el-table) {
  flex: 0 1 auto;
  width: 100%;
}

.community-table :deep(.el-table__header .el-table__cell) {
  padding-left: 0;
  padding-right: 0;
}

.community-table :deep(.el-table__header .el-table__cell .cell) {
  padding-left: 0;
  padding-right: 0;
  overflow: visible;
  text-overflow: clip;
  white-space: nowrap;
  word-break: keep-all;
}

.action-label {
  margin-left: 4px;
  font-size: 12px;
}

.actions {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-bottom: 0;
}

.actions :deep(.el-button.is-text) {
  padding: 4px 6px;
  min-width: auto;
}

.link {
  color: var(--el-color-primary);
  cursor: pointer;
}

.status-loading {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--el-color-primary);
}

.status-cell {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  line-height: 1.5;
}

.status-icon {
  color: var(--el-color-primary);
}

.status-success {
  color: var(--el-color-success);
}

.status-failed {
  color: var(--el-color-danger);
  cursor: default;
}

.status-progress {
  color: var(--el-color-primary);
}

.status-default {
  color: var(--el-text-color-secondary);
}

/* 锁定行：使用主题灰阶，避免黑底场景发白 */
.community-table :deep(.el-table__body tr.locked-row > .el-table__cell) {
  background-color: var(--el-fill-color-light, #e8e8e8) !important;
  color: var(--el-text-color-secondary);
}

.community-table :deep(.el-table__body tr.locked-row) {
  background-color: var(--el-fill-color, #f5f5f5);
}

.community-table :deep(.el-table__body tr.locked-row > .el-table__cell .cell) {
  color: var(--el-text-color-secondary);
}

.community-table :deep(.el-table__body tr.locked-row .link) {
  color: var(--el-text-color-secondary);
}

.community-table :deep(.el-table__body tr.locked-row .el-tag) {
  filter: grayscale(0.35);
  opacity: 0.9;
}

.community-table :deep(.el-table__body tr.unlocked-row > .el-table__cell) {
  background-color: var(--el-bg-color) !important;
  color: var(--el-text-color-regular) !important;
}

.agent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 300px;
  overflow: auto;
}

.agent-item {
  padding: 8px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  cursor: pointer;
}

.agent-item:hover {
  border-color: var(--el-color-primary);
  background: color-mix(in srgb, var(--el-color-primary) 12%, white);
}
</style>
