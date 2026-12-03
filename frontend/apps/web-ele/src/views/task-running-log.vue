<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';

import { $t } from '@vben/locales';

import TaskLogViewer from './Task/component/TaskLogViewer/index.vue';

const route = useRoute();
const taskId = computed(() => {
  const q = route.query.taskId;
  if (typeof q === 'string' && q) return q;
  if (Array.isArray(q) && q[0]) return String(q[0]);
  return '';
});
</script>

<template>
  <div class="task-running-log">
    <h1 class="task-running-log__title">{{ $t('task.runningLogTitle') }}</h1>
    <TaskLogViewer :task-id="taskId" />
  </div>
</template>

<style scoped>
.task-running-log {
  box-sizing: border-box;
  min-height: 100vh;
  padding: 24px 40px 40px;
  background: var(--el-bg-color-page);
}

.task-running-log__title {
  margin: 0 0 16px;
  font-size: 16px;
  font-weight: 500;
  line-height: 22px;
  color: var(--el-text-color-primary);
}
</style>
