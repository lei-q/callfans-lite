<script lang="ts" setup>
/**
 * TaskCenterModal — 任务中心管理弹窗
 *
 * 展示所有调度任务的列表，支持单个删除、编辑和新增任务。
 * 数据源由 Pinia store (useDispatchTaskStore) 统一管理。
 *
 * ## 主要功能
 * - 任务列表展示（名称、平台、调度状态）
 * - 单个删除（含二次确认，使用 `@vben/common-ui` 的 confirm）
 * - 跳转新增/编辑任务表单弹窗（内置 TaskFormModal 为 connectedComponent）
 *
 * @module DispatchCenter/components/task-center-modal
 */
import type { TaskFormData } from '../task-form-modal/config';

import { $t } from '@vben/locales';
import { confirm, useVbenModal } from '@vben/common-ui';
import {
  copyDispatchProjectApi,
  deleteDispatchApi,
  getDispatchDetailApi,
} from '#/api';

import { ElButton, ElEmpty, ElMessage, ElTooltip } from 'element-plus';
import { CopyDocument } from '@element-plus/icons-vue';
import { Delete, Edit } from '#/components/AppIcon/element-plus';
import { storeToRefs } from 'pinia';
import { ref } from 'vue';

import { useDispatchTaskStore } from '#/store';

import CETaskFormModal from '../task-form-modal/index.vue';

defineOptions({ name: 'TaskCenterModal' });

// ========== 从 Store 获取共享数据源 ==========
const dispatchStore = useDispatchTaskStore();
const { taskList, selectedProject } = storeToRefs(dispatchStore);

const [TaskFormModal, taskFormModalApi] = useVbenModal({
  connectedComponent: CETaskFormModal,
});

function handleAddTask() {
  taskFormModalApi
    .setData({ title: $t('dispatchCenter.taskForm.title'), values: {} })
    .open();
}

async function handleEditTask(task: TaskFormData) {
  try {
    const res = await getDispatchDetailApi({ projectId: task.projectId! });
    taskFormModalApi
      .setData({
        title: $t('dispatchCenter.taskForm.titleEdit'),
        values: {
          ...res.data,
          timeRange: [res.data.startTime, res.data.endTime],
        },
      })
      .open();
  } catch (error) {
    console.log(error);
    // ElMessage.error('编辑任务失败');
  }
}

async function handleFormSuccess({
  type,
  id,
}: {
  id: string;
  type: 'add' | 'delete' | 'edit';
  values: Record<string, any>;
}) {
  // 新建成功：刷新列表并优先选中新项目（否则 fetchTaskList 会回退到缓存的旧项目）
  await dispatchStore.fetchTaskList(
    type === 'add' && id ? { preferId: id } : {},
  );

  // 编辑后刷新当前项目详情（确保数据同步）；新建时项目切换 watcher 会自行拉取详情
  const pid = selectedProject.value;
  if (pid && type !== 'add') {
    getDispatchDetailApi({ projectId: pid })
      .then((res) => {
        if (selectedProject.value !== pid) return;
        dispatchStore.selectedProjectDetail = res.data ?? null;
      })
      .catch(() => {});
  }
}

/** 复制项目：调用 copyProject，成功后刷新列表并自动选中新项目 */
const copyingProjectId = ref<null | string>(null);
async function handleCopy(row: TaskFormData) {
  if (copyingProjectId.value) return;
  copyingProjectId.value = row.projectId!;
  try {
    const res = await copyDispatchProjectApi({
      projectId: row.projectId!,
      projectName: `${row.projectName}${$t('dispatchCenter.taskCenter.copySuffix')}`,
    });
    const newId = typeof res?.data === 'string' ? res.data : '';
    await dispatchStore.fetchTaskList(newId ? { preferId: newId } : {});
    ElMessage.success($t('dispatchCenter.taskCenter.copySuccess'));
  } catch (error) {
    console.warn('[TaskCenterModal] 复制项目失败:', error);
    ElMessage.error($t('dispatchCenter.taskCenter.copyFailed'));
  } finally {
    copyingProjectId.value = null;
  }
}

const [Modal, modalApi] = useVbenModal({
  title: $t('dispatchCenter.taskCenter.title'),
  fullscreenButton: true,
  draggable: true,
  showConfirmButton: false,
  showCancelButton: false,
  onCancel() {
    modalApi.close();
  },
});

/**
 * 删除任务
 *
 * 调用后端删除接口，成功后刷新本地任务列表。
 * 若删除的是当前选中项目，selectProject 内部已处理取消选中逻辑。
 */
function handleDelete(row: TaskFormData) {
  confirm({
    title: $t('dispatchCenter.common.confirm'),
    content: $t('dispatchCenter.taskCenter.deleteConfirm'),
    icon: 'error',
  }).then(async () => {
    try {
      await deleteDispatchApi({ projectId: row.projectId! });
      handleFormSuccess({
        type: 'delete',
        id: '',
        values: row,
      });
      // 若删除的项目 ID 与 sessionStorage 中缓存的选中项目一致，
      // 清除选中状态，store 的 watch 会自动断开 WS、清理所有关联数据
      if (
        row.projectId === sessionStorage.getItem('dispatch_selectedProject')
      ) {
        dispatchStore.selectedProject = null;
        dispatchStore.selectedProjectDetail = null;
      }
      ElMessage.success($t('dispatchCenter.taskCenter.deleteSuccess'));
    } catch (error) {
      console.log(error);
      ElMessage.error($t('dispatchCenter.taskCenter.deleteFailed'));
    }
  });
}

/**
 * 选中项目（双击任务列表项触发）
 *
 * 调用 Pinia store 的 selectProject 方法更新 selectedProject 状态。
 * selectProject 内部实现 toggle 行为：
 * - 再次点击已选中项 → 取消选中（selectedProject = null）
 * - 点击不同项 → 切换到新项目
 *
 * 选中后自动关闭弹窗，返回主视图。
 */
function handleSelect(item: TaskFormData) {
  dispatchStore.selectProject(item.projectId!);
  modalApi.close();
}

/**
 * 格式化项目状态为 Element Plus 样式
 *
 * 用于在任务列表中展示项目状态，根据状态值返回不同的标签类型。
 */

function formatProjectStatus(status: string) {
  switch (status) {
    case 'CONFIGURING': // 配置中
      return 'primary';
    case 'EXECUTING': // 执行中
      return 'success';
    case 'FINISHED': // 已结束
      return 'danger';
    case 'PAUSED': // 暂停
      return 'danger';
    default:
      return 'primary';
  }
}
</script>

<template>
  <Modal class="w-[700px]">
    <div class="task-center-header">
      <ElButton type="primary" @click="handleAddTask" class="w-full" plain>
        {{ $t('dispatchCenter.taskCenter.newTask') }}
      </ElButton>
    </div>

    <div class="task-list-container">
      <ElEmpty
        v-if="taskList.length === 0"
        :description="$t('dispatchCenter.taskCenter.noTask')"
      />

      <div
        v-for="item in taskList"
        :key="item.projectId"
        :class="[
          'task-item',
          { 'is-selected': selectedProject === item.projectId },
        ]"
        @dblclick="handleSelect(item)"
      >
        <div class="task-content">
          <div class="task-name">
            {{ item.projectName }}
            <template v-if="selectedProject === item.projectId">
              <el-tag type="success">{{
                $t('dispatchCenter.taskCenter.currentWorkspace')
              }}</el-tag>
            </template>
          </div>
          <div class="task-info">
            <el-tag
              :type="formatProjectStatus(item.projectStatus)"
              size="small"
              >{{ item.projectStatusName }}</el-tag
            >
            <span class="task-target"
              >{{ $t('dispatchCenter.taskCenter.targetPlatform') }}:
              {{ item.appName }}</span
            >
            <span class="task-device"
              >{{ $t('dispatchCenter.taskCenter.deviceCount') }}:
              {{ item.deviceIds?.length || '--' }}</span
            >
          </div>
        </div>

        <div class="task-actions">
          <ElTooltip
            :content="$t('dispatchCenter.taskCenter.editTask')"
            placement="top"
            v-if="item.projectStatus !== 'FINISHED'"
          >
            <span class="action-icon" @click="handleEditTask(item)">
              <el-icon><Edit /></el-icon>
            </span>
          </ElTooltip>
          <ElTooltip
            :content="$t('dispatchCenter.taskCenter.copyTask')"
            placement="top"
          >
            <span
              class="action-icon"
              :class="{ 'is-loading': copyingProjectId === item.projectId }"
              @click.stop="handleCopy(item)"
            >
              <el-icon><CopyDocument /></el-icon>
            </span>
          </ElTooltip>
          <ElTooltip
            :content="$t('dispatchCenter.taskCenter.deleteTask')"
            placement="top"
          >
            <span class="action-icon delete-icon" @click="handleDelete(item)">
              <el-icon><Delete /></el-icon>
            </span>
          </ElTooltip>
        </div>
      </div>
    </div>
    <TaskFormModal @success-after="handleFormSuccess" />
  </Modal>
</template>

<style lang="scss" scoped>
.task-center-header {
  margin-bottom: 16px;
}

.task-list-container {
  max-height: 400px;
  overflow-y: auto;
}

.task-item {
  position: relative;
  display: flex;
  align-items: center;
  margin-bottom: 8px;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--el-border-radius-base);
  cursor: pointer;
  user-select: none;
  transition:
    background-color 0.2s,
    border-color 0.2s;

  &:hover {
    background-color: var(--el-fill-color-light);

    .task-actions {
      display: flex;
    }
  }

  &.is-selected {
    border-color: var(--el-color-primary);
    background-color: var(--el-color-primary-light-9);
  }

  .task-content {
    flex: 1;
    min-width: 0;

    .task-name {
      font-weight: 500;
      font-size: 14px;
      color: var(--el-text-color-primary);
      margin-bottom: 4px;
      display: flex;
      align-items: center;
      gap: 4px;
    }

    .task-info {
      display: flex;
      align-items: center;
      gap: 16px;

      .task-target,
      .task-device {
        color: var(--el-text-color-secondary);
        font-size: 12px;
      }
    }
  }

  .task-actions {
    position: absolute;
    top: 50%;
    right: 20px;
    transform: translateY(-50%);
    display: none;
    gap: 12px;
    align-items: center;

    .action-icon {
      cursor: pointer;
      display: flex;
      align-items: center;
      justify-content: center;
      width: 28px;
      height: 28px;
      border-radius: var(--el-border-radius-base);
      transition:
        background-color 0.2s,
        color 0.2s;
      color: var(--el-text-color-secondary);

      &:hover {
        background-color: var(--el-fill-color);
        color: var(--el-color-primary);
      }

      &.delete-icon:hover {
        background-color: var(--el-fill-color-danger);
        color: var(--el-color-danger);
      }
    }
  }
}
</style>
