<script setup lang="ts">
import { onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';

import { $t } from '@vben/locales';
import { ElMessage } from 'element-plus';

import { getTaskLogPageApi } from '#/api';
import {
  canTaskLogExecuteNow,
  getTaskLogPageTaskId,
  isTaskLogFailed,
  resolveTaskLogStatusKey,
} from '#/views/Task/task-log-nav';

type ChildTaskRow = Record<string, any>;

const props = defineProps<{
  taskId: number | string;
}>();

const emit = defineEmits<{
  (event: 'execute-now', row: ChildTaskRow): void;
}>();

const router = useRouter();

const loading = ref(false);
const rows = ref<ChildTaskRow[]>([]);
const page = ref(1);
const pageSize = ref(10);
const total = ref(0);

function getStatusClass(row: ChildTaskRow) {
  const key = resolveTaskLogStatusKey(row);
  return key ? `status-${key.toLowerCase()}` : '';
}

function canExecuteNow(row: ChildTaskRow) {
  return canTaskLogExecuteNow(row);
}

function openTaskLog(row: ChildTaskRow) {
  // if (!isTaskLogFailed(row)) return;
  const taskId = getTaskLogPageTaskId(row);
  if (taskId == null || taskId === '') {
    ElMessage.warning($t('common.noData'));
    return;
  }
  const resolved = router.resolve({
    name: 'Tasklog',
    query: { taskId: String(taskId) },
  });
  window.open(resolved.href, '_blank');
}

async function loadData() {
  if (!props.taskId) return;
  loading.value = true;
  try {
    const response: any = await getTaskLogPageApi({
      current: page.value,
      size: pageSize.value,
      systemTaskId: props.taskId as any,
    });
    const payload = response?.data || response || {};
    rows.value = payload.records || [];
    total.value = payload.total || 0;
  } finally {
    loading.value = false;
  }
}

async function onPageChange(current: number) {
  page.value = current;
  await loadData();
}

async function onPageSizeChange(size: number) {
  pageSize.value = size;
  page.value = 1;
  await loadData();
}

function onExecuteNow(row: ChildTaskRow) {
  emit('execute-now', row);
}

watch(
  () => props.taskId,
  async () => {
    page.value = 1;
    await loadData();
  },
);

onMounted(async () => {
  await loadData();
});

defineExpose({
  reload: loadData,
});
</script>

<template>
  <div class="legacy-task-log-child-wrap">
    <el-table
      v-loading="loading"
      :data="rows"
      class="legacy-task-log-child-table"
      size="small"
      table-layout="fixed"
    >
      <el-table-column :label="$t('task.accountLabel')" min-width="120" prop="account" />
      <el-table-column :label="$t('task.deviceIp')" min-width="120" prop="deviceIp" />
      <el-table-column :label="$t('task.deviceAliases')" min-width="120" prop="deviceAliases" />
      <el-table-column :label="$t('task.group')" min-width="120" prop="suiteName" />
      <el-table-column :label="$t('task.startTime')" min-width="160" prop="startTime" />
      <el-table-column :label="$t('task.endTime')" min-width="160" prop="endTime" />
      <el-table-column :label="$t('task.status')" min-width="100">
        <template #default="{ row }">
          <span :class="['cursor-pointer', getStatusClass(row)]" @click="openTaskLog(row)">
            {{ row.taskStatus || '-' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="$t('task.operation')" align="center" width="140">
        <template #default="{ row }">
          <div class="legacy-task-log-child-actions">
            <el-button
              v-if="canExecuteNow(row)"
              link
              type="primary"
              @click="onExecuteNow(row)"
            >
              {{ $t('task.executeNow') }}
            </el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <div class="legacy-task-log-child-pagination">
      <el-pagination
        :current-page="page"
        :page-size="pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="total"
        background
        layout="total, sizes, prev, pager, next"
        size="small"
        @current-change="onPageChange"
        @size-change="onPageSizeChange"
      />
    </div>
  </div>
</template>

<style scoped>
.legacy-task-log-child-wrap {
  padding: 8px 0 8px 36px;
}

.legacy-task-log-child-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 10px;
}

.legacy-task-log-child-actions {
  display: inline-flex;
  justify-content: center;
  width: 100%;
}

.status-success {
  color: #52c41a;
}

.status-fail {
  color: #da1e28;
}

.status-cancel {
  color: rgb(0 0 0 / 25%);
}
</style>
