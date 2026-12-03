<script lang="ts" setup>
import type { TaskRow } from '../../task-table-config';

import { ref } from 'vue';

import { $t } from '@vben/locales';

const visible = ref(false);
const task = ref<null | TaskRow>(null);

function open(payload: { data: Record<string, any>; programId?: number | string }) {
  task.value = (payload?.data || null) as null | TaskRow;
  visible.value = true;
}

function close() {
  visible.value = false;
}

function onClosed() {
  task.value = null;
}

defineExpose({ open });
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('task.viewTitle')"
    width="700px"
    destroy-on-close
    @closed="onClosed"
  >
    <div v-if="task" class="task-view-list">
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.createUserName') }}</span>
        <span class="task-view-value">：{{ task.createUserName || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.appName') }}</span>
        <span class="task-view-value">：{{ task.appName || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.taskType') }}</span>
        <span class="task-view-value">：{{ task.taskType || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.taskName') }}</span>
        <span class="task-view-value">：{{ task.title || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.group') }}</span>
        <span class="task-view-value">：{{ task.cellGroup || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.status') }}</span>
        <span class="task-view-value">：{{ task.taskStatus || '-' }}</span>
      </div>
      <div class="task-view-item">
        <span class="task-view-label">{{ $t('task.createTime') }}</span>
        <span class="task-view-value">：{{ task.createTime || '-' }}</span>
      </div>
    </div>
    <template #footer>
      <div class="task-view-footer">
        <el-button @click="close">{{ $t('task.close') }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.task-view-list {
  padding: 8px 12px;
}

.task-view-item {
  display: grid;
  grid-template-columns: 120px 1fr;
  margin-bottom: 20px;
}

.task-view-label {
  color: var(--el-text-color-primary);
  text-align: right;
}

.task-view-value {
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
}

.task-view-footer {
  display: flex;
  justify-content: center;
}
</style>
