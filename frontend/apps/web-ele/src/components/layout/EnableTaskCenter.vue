<script lang="ts" setup>
import type { EnableTaskSummaryVO } from '#/api/core/platform-asset';

import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { Clock, Refresh } from '#/components/AppIcon/element-plus';
import EnableTaskDialog from '#/views/Platform/pages/association/components/EnableTaskDialog.vue';
import {
  formatEnableDuration,
  getEnableStageLabel,
  getEnableTaskStatusLabel,
  getEnableTaskStatusTagType,
  isEnableTaskTerminal,
} from '#/views/Platform/pages/association/composables/enableTaskFormat';
import { useEnableTaskCenter } from '#/views/Platform/pages/association/composables/useEnableTaskCenter';

const center = useEnableTaskCenter();
const drawerVisible = ref(false);

const taskList = computed(() => {
  const result: EnableTaskSummaryVO[] = [];
  for (const taskId of center.state.order) {
    const summary = center.state.summaries[taskId];
    if (summary) result.push(summary);
  }
  return result;
});

function openDrawer() {
  drawerVisible.value = true;
  void center.refreshTaskList();
}

function selectTask(taskId: string) {
  drawerVisible.value = false;
  center.openTask(taskId);
}

function taskPercent(task: EnableTaskSummaryVO) {
  return center.displayPercent(task);
}

function isRunningTask(task: EnableTaskSummaryVO) {
  return !isEnableTaskTerminal(task.status);
}

onMounted(() => {
  void center.initialize();
});

onBeforeUnmount(() => {
  center.dispose();
});
</script>

<template>
  <div class="mr-4 flex items-center">
    <el-badge
      :hidden="center.badgeCount.value === 0"
      :max="99"
      :value="center.badgeCount.value"
      class="enable-task-badge"
    >
      <el-button link type="primary" @click="openDrawer">
        <el-icon class="enable-task-icon"><Clock /></el-icon>
        <span>启用任务</span>
      </el-button>
    </el-badge>

    <el-drawer
      v-model="drawerVisible"
      title="正式启用任务"
      class="enable-task-drawer"
      size="440px"
    >
      <div class="drawer-toolbar">
        <el-button
          :loading="center.state.loadingList"
          link
          type="primary"
          @click="center.refreshTaskList()"
        >
          <el-icon><Refresh /></el-icon>
          <span>刷新</span>
        </el-button>
      </div>

      <div
        v-if="center.state.loadingList && taskList.length === 0"
        class="drawer-empty"
      >
        加载中...
      </div>
      <el-empty
        v-else-if="taskList.length === 0"
        description="暂无正式启用任务"
        :image-size="80"
      />
      <div v-else class="task-list">
        <div
          v-for="task in taskList"
          :key="task.taskId"
          :class="{ 'is-unread': center.isTaskUnread(task.taskId) }"
          class="task-card"
          @click="selectTask(task.taskId)"
        >
          <div class="task-card__header">
            <div class="task-card__status">
              <el-tag
                :type="getEnableTaskStatusTagType(task.status)"
                effect="light"
                size="small"
              >
                {{ getEnableTaskStatusLabel(task.status) }}
              </el-tag>
              <span
                v-if="center.isTaskUnread(task.taskId)"
                class="task-card__unread"
              >
                未读
              </span>
            </div>
            <span class="task-card__time">{{ task.createTime }}</span>
          </div>

          <div v-if="isRunningTask(task)" class="task-card__progress">
            <div class="task-card__progress-track">
              <div
                :style="{ width: `${taskPercent(task)}%` }"
                class="task-card__progress-fill"
              ></div>
            </div>
            <span class="task-card__progress-text">
              {{ taskPercent(task) }}%
            </span>
          </div>

          <div class="task-card__meta">
            <span>
              {{ task.processedCount }}/{{ task.totalCount }} 台设备
            </span>
            <span v-if="task.stage">{{ getEnableStageLabel(task.stage) }}</span>
            <span v-if="task.costMs != null">
              {{ formatEnableDuration(task.costMs) }}
            </span>
          </div>
        </div>
      </div>
    </el-drawer>

    <EnableTaskDialog />
  </div>
</template>

<style scoped>
.enable-task-icon {
  margin-right: 4px;
}

.drawer-toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 8px;
}

.drawer-empty {
  padding: 40px 0;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.task-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.task-card {
  padding: 12px;
  cursor: pointer;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  transition:
    border-color 0.2s ease,
    box-shadow 0.2s ease;
}

.task-card:hover {
  border-color: var(--el-color-primary-light-5);
  box-shadow: 0 2px 8px rgb(0 0 0 / 6%);
}

.task-card.is-unread {
  border-color: var(--el-color-primary-light-3);
}

.task-card__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.task-card__status {
  display: flex;
  gap: 6px;
  align-items: center;
}

.task-card__unread {
  width: 8px;
  height: 8px;
  overflow: hidden;
  font-size: 0;
  background: var(--el-color-danger);
  border-radius: 50%;
}

.task-card__time {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.task-card__progress {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

.task-card__progress-track {
  flex: 1;
  height: 6px;
  overflow: hidden;
  background: var(--el-fill-color-light);
  border-radius: 999px;
}

.task-card__progress-fill {
  height: 100%;
  background: var(--el-color-primary);
  border-radius: 999px;
  transition: width 0.3s ease;
}

.task-card__progress-text {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.task-card__meta {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
