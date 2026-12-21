<script setup lang="ts">
import type { Ref } from 'vue';

import { inject, nextTick, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';

import { $t } from '@vben/locales';
import {
  ArrowLeft,
  ArrowRight,
  Delete,
} from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import {
  deleteExecutionRecord,
  getExecutionRecordDetail,
  getExecutionRecords,
  getWcmTemplateExecutionNowApi,
} from '#/api';

const props = withDefaults(
  defineProps<{
    isExecuting?: boolean;
  }>(),
  {
    isExecuting: false,
  },
);

const emit = defineEmits<{
  (e: 'taskSelected', data: Record<string, any>): void;
}>();

const route = useRoute();

const graphConfigContainerRef = inject<
  Ref<{ isDataModified?: () => boolean } | null>
>('graphConfigContainer');

const isCollapsed = ref(true);
const loading = ref(false);
const currentPage = ref(1);
const total = ref(0);
const pageSize = ref(5);
const totalPages = ref(1);
const taskList = ref<Array<Record<string, any>>>([]);
const currentExecution = ref<Record<string, any> | null>(null);
const executionTimer = ref<ReturnType<typeof setInterval> | null>(null);
const selectedTaskId = ref<number | string | null>(null);
const pendingSelectedId = ref<number | string | null>(null);
const isPageChanging = ref(false);

const queryParams = reactive({
  current: 1,
  size: 5,
  templateLibraryId: route.params.id as string,
});

watch(
  queryParams,
  () => {
    loadTaskList();
  },
  { deep: true },
);

onMounted(() => {
  if (route.params.id) {
    loadTaskList();
  }
});

function getGraphConfigContainer() {
  return graphConfigContainerRef?.value ?? null;
}

async function loadTaskList() {
  try {
    loading.value = true;
    const response: any = await getExecutionRecords(queryParams);
    if (response?.data) {
      taskList.value = response.data.records || [];
      currentPage.value = response.data.current || 1;
      totalPages.value = response.data.pages || 1;
      total.value = response.data.total || 0;
    } else {
      taskList.value = [];
      total.value = 0;
      totalPages.value = 1;
    }
  } catch {
    taskList.value = [];
    total.value = 0;
    totalPages.value = 1;
  } finally {
    loading.value = false;
    checkAndRestoreSelection();
  }
}

function toggleCollapse() {
  isCollapsed.value = !isCollapsed.value;
  if (!isCollapsed.value) {
    loadTaskList();
  }
}

async function selectTask(task: Record<string, any>) {
  if (props.isExecuting) {
    ElMessage.warning($t('wcm.cannotSwitchTaskDuringExecution'));
    return;
  }

  const graphConfigContainer = getGraphConfigContainer();
  if (graphConfigContainer) {
    if (isPageChanging.value) {
      isPageChanging.value = false;
      return;
    }
    if (
      !selectedTaskId.value &&
      !pendingSelectedId.value &&
      graphConfigContainer.isDataModified?.()
    ) {
      ElMessage.error($t('wcm.unsavedChanges'));
      return;
    }
  }

  try {
    selectedTaskId.value = task.id;
    const response: any = await getExecutionRecordDetail(task.id);
    if (response?.data) {
      emit('taskSelected', response.data);
    }
  } catch {
    // ignore
  }
}

function getStatusClass(status: string) {
  return {
    'status-in-execution': status === 'IN_EXECUTION' || status === '执行中',
    'status-success': status === 'SUCCESS' || status === '执行成功',
    'status-fail': status === 'FAIL' || status === '执行失败',
    'status-cancel': status === 'CANCEL' || status === '已取消',
  };
}

function getStatusBadgeClass(status: string) {
  return {
    'badge-in-execution': status === 'IN_EXECUTION' || status === '执行中',
    'badge-success': status === 'SUCCESS' || status === '执行成功',
    'badge-fail': status === 'FAIL' || status === '执行失败',
    'badge-cancel': status === 'CANCEL' || status === '已取消',
  };
}

function getStatusText(status: string) {
  const statusMap: Record<string, string> = {
    IN_EXECUTION: $t('wcm.statusInExecution'),
    SUCCESS: $t('wcm.statusSuccess'),
    FAIL: $t('wcm.statusFail'),
    CANCEL: $t('wcm.statusCancel'),
  };
  return statusMap[status] || status || $t('wcm.unknownStatus');
}

function handlePageChange(page: number) {
  isPageChanging.value = true;
  currentPage.value = page;
  queryParams.current = page;
  pendingSelectedId.value = selectedTaskId.value;
  selectedTaskId.value = null;
  nextTick(() => {
    const container = document.querySelector('.task-list-content');
    if (container) container.scrollTop = 0;
  });
}

function handlePageSizeChange(size: number) {
  currentPage.value = 1;
  pageSize.value = size;
  queryParams.current = 1;
  queryParams.size = size;
  selectedTaskId.value = null;
  pendingSelectedId.value = null;
}

function refreshTaskList() {
  queryParams.current = 1;
  currentPage.value = 1;
  selectedTaskId.value = null;
  pendingSelectedId.value = null;
  loadTaskList();
}

async function getCurrentExecution() {
  try {
    const tempId = route.params.id;
    if (!tempId) return;
    const response: any = await getWcmTemplateExecutionNowApi(tempId);
    if (response?.data) {
      currentExecution.value = response.data;
    }
  } catch {
    // ignore
  }
}

function clearExecutionTimer() {
  if (executionTimer.value) {
    clearInterval(executionTimer.value);
    executionTimer.value = null;
  }
}

async function deleteTask(id: number | string) {
  try {
    await deleteExecutionRecord(id);
    await loadTaskList();
    ElMessage.success($t('wcm.taskDeleted'));
  } catch {
    ElMessage.error($t('wcm.deleteTaskFailed'));
  }
}

function isTaskExecuting(status: string) {
  return status === 'IN_EXECUTION' || status === '执行中';
}

function checkAndRestoreSelection() {
  if (pendingSelectedId.value && taskList.value.length > 0) {
    const index = taskList.value.findIndex(
      (task) => task.id === pendingSelectedId.value,
    );
    if (index > -1) {
      selectedTaskId.value = pendingSelectedId.value;
      pendingSelectedId.value = null;
      isPageChanging.value = true;
    }
  }
}

defineExpose({
  isCollapsed,
  selectedTaskId,
  refreshTaskList,
  getCurrentExecution,
  clearExecutionTimer,
});
</script>

<template>
  <div class="task-list-container" :class="{ collapsed: isCollapsed }">
    <div class="collapse-button" @click="toggleCollapse">
      <span v-if="!isCollapsed">{{ $t('wcm.taskList') }}</span>
      <el-icon>
        <ArrowLeft v-if="isCollapsed" />
        <ArrowRight v-else />
      </el-icon>
    </div>

    <div v-show="!isCollapsed" class="task-list-content">
      <div class="task-list-header">
        <div class="header-item">{{ $t('wcm.batchNo') }}</div>
        <div class="header-item">{{ $t('wcm.estimatedExecutionTime') }}</div>
        <div class="header-item">{{ $t('wcm.actualExecutionTime') }}</div>
        <div class="header-item">{{ $t('wcm.endTime') }}</div>
        <div class="header-item">{{ $t('wcm.status') }}</div>
        <div class="header-item">{{ $t('wcm.operation') }}</div>
      </div>

      <div v-loading="loading" class="task-list-body">
        <div
          v-for="task in taskList"
          :key="task.id"
          class="task-item"
          :class="[
            getStatusClass(task.executionStatus),
            { 'task-selected': selectedTaskId === task.id },
          ]"
        >
          <div class="task-batch-no" @click="selectTask(task)">
            {{ task.bp || '-' }}
          </div>
          <div class="task-estimated-time" @click="selectTask(task)">
            {{ task.startTime || '-' }}
          </div>
          <div class="task-actual-time" @click="selectTask(task)">
            {{ task.actualFinishTime || '-' }}
          </div>
          <div class="task-end-time" @click="selectTask(task)">
            {{ task.endTime || '-' }}
          </div>
          <div class="task-status" @click="selectTask(task)">
            <span
              class="status-badge"
              :class="getStatusBadgeClass(task.executionStatus)"
            >
              {{ getStatusText(task.executionStatus) }}
            </span>
          </div>
          <div class="task-actions">
            <el-popconfirm
              v-if="!isTaskExecuting(task.executionStatus) && !isExecuting"
              width="260"
              placement="top-end"
              popper-class="flow-task-delete-popconfirm"
              :title="$t('wcm.confirmDeleteTask')"
              :confirm-button-text="$t('wcm.confirm')"
              :cancel-button-text="$t('wcm.cancel')"
              @confirm="deleteTask(task.id)"
            >
              <template #reference>
                <el-icon class="delete-icon" :title="$t('wcm.deleteTask')">
                  <Delete />
                </el-icon>
              </template>
            </el-popconfirm>
            <el-icon v-else class="delete-icon-disabled">
              <Delete />
            </el-icon>
          </div>
        </div>

        <div v-if="taskList.length === 0 && !loading" class="empty-tasks">
          <el-empty :description="$t('wcm.noTasks')" />
        </div>
      </div>

      <div v-if="total > 0" class="pagination-container">
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          :total="total"
          :page-sizes="[5, 10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          size="small"
          @current-change="handlePageChange"
          @size-change="handlePageSizeChange"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.task-list-container {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 1000;
  min-width: 60px;
  background: white;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgb(0 0 0 / 15%);
  transition: all 0.3s ease;
}

.task-list-container.collapsed {
  width: 60px;
}

.task-list-container:not(.collapsed) {
  width: 800px;
}

.collapse-button {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 40px;
  padding: 0 12px;
  font-size: 14px;
  font-weight: 500;
  color: white;
  cursor: pointer;
  background: #91d5ff;
  border-radius: 8px 8px 0 0;
}

.collapse-button:hover {
  background: #40a9ff;
}

.task-list-content {
  max-height: 400px;
  padding: 16px;
  overflow-y: auto;
}

.task-list-header {
  display: grid;
  grid-template-columns: 1.6fr 1.7fr 1.7fr 1.5fr 0.8fr 0.6fr;
  gap: 12px;
  padding: 8px 0;
  font-size: 13px;
  font-weight: 600;
  color: #333;
  border-bottom: 1px solid #f0f0f0;
}

.task-list-header .header-item {
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
}

.task-list-body {
  margin: 12px 0;
}

.task-item {
  display: grid;
  grid-template-columns: 1.6fr 1.7fr 1.7fr 1.5fr 0.8fr 0.6fr;
  gap: 12px;
  padding: 12px 0;
  font-size: 12px;
  font-family: 'Courier New', monospace;
  color: #666;
  cursor: pointer;
  border-bottom: 1px solid #f5f5f5;
  transition: background-color 0.2s ease;
}

.task-item > div {
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
}

.task-item:last-child {
  border-bottom: none;
}

.task-selected {
  background-color: #e6f7ff !important;
  border-left: 3px solid #bae7ff !important;
}

.task-batch-no,
.task-estimated-time,
.task-actual-time,
.task-end-time {
  white-space: nowrap;
}

.task-estimated-time,
.task-actual-time,
.task-end-time {
  color: #666;
  font-size: 11px;
}

.task-status {
  display: flex;
  align-items: center;
}

.status-badge {
  display: inline-block;
  min-width: 60px;
  padding: 2px 8px;
  font-size: 11px;
  font-weight: 500;
  text-align: center;
  border-radius: 12px;
}

.badge-in-execution {
  color: #fa8c16;
  background-color: #fff7e6;
  border: 1px solid #ffd591;
}

.badge-success {
  color: #52c41a;
  background-color: #f6ffed;
  border: 1px solid #b7eb8f;
}

.badge-fail {
  color: #ff4d4f;
  background-color: #fff2f0;
  border: 1px solid #ffccc7;
}

.badge-cancel {
  color: #555;
  background-color: #f0f0f0;
  border: 1px solid #e0e0e0;
}

.task-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
}

.delete-icon {
  font-size: 16px;
  color: #ff4d4f;
  cursor: pointer;
  transition: opacity 0.2s ease;
}

.delete-icon:hover {
  opacity: 0.8;
}

.delete-icon-disabled {
  font-size: 16px;
  color: #ccc;
  cursor: not-allowed;
}

.empty-tasks {
  padding: 40px 0;
  text-align: center;
}

.pagination-container {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  margin-top: 16px;
  padding: 16px 0 8px;
  border-top: 1px solid #f0f0f0;
}

@media (max-width: 768px) {
  .task-list-container:not(.collapsed) {
    right: 5vw;
    width: 90vw;
  }

  .task-list-header,
  .task-item {
    grid-template-columns: 1.5fr 1fr 1fr 1fr 0.5fr;
    gap: 8px;
  }

  .task-batch-no {
    font-size: 11px;
  }

  .pagination-container {
    padding: 12px 0 6px;
  }
}
</style>

<!-- 删除确认框挂到 body，避免被任务列表窄列挤压宽度 -->
<style>
.flow-task-delete-popconfirm.el-popper {
  box-sizing: border-box;
  min-width: 260px !important;
  max-width: 320px !important;
  padding: 12px 16px !important;
}

.flow-task-delete-popconfirm .el-popconfirm__main {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  margin: 0 0 12px;
}

.flow-task-delete-popconfirm .el-popconfirm__icon {
  flex-shrink: 0;
  margin-top: 2px;
  font-size: 16px;
}

.flow-task-delete-popconfirm .el-popconfirm__title {
  flex: 1;
  min-width: 0;
  font-size: 14px;
  line-height: 1.5;
  word-break: break-word;
}

.flow-task-delete-popconfirm .el-popconfirm__action {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin: 0;
}

.flow-task-delete-popconfirm .el-popconfirm__action .el-button {
  min-width: 64px;
  margin: 0 !important;
}
</style>
