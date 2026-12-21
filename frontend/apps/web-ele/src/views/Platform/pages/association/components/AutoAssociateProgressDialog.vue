<script lang="ts" setup>
import type {
  AutoAssociateReporterState,
  AutoAssociateStepStatus,
} from '../composables/useAutoAssociateReporter';

import { computed, nextTick, ref, watch } from 'vue';

import {
  CircleCheckFilled,
  CircleCloseFilled,
  Clock,
  Loading,
  Remove,
  WarningFilled,
} from '@element-plus/icons-vue';
import { ElMessage } from 'element-plus';

const props = defineProps<{ state: AutoAssociateReporterState }>();
const visible = defineModel<boolean>('visible', { default: false });
const logBoxRef = ref<HTMLElement | null>(null);

const statusTextMap = computed<Record<AutoAssociateStepStatus, string>>(() => ({
  error: '失败',
  pending: '待执行',
  running: '执行中',
  skipped: '已跳过',
  success: '完成',
  warning: '需留意',
}));

const progressStatus = computed(() => {
  if (props.state.failed) return 'exception';
  if (props.state.cancelled) return 'warning';
  return props.state.finished ? 'success' : undefined;
});

const durationText = computed(() => {
  const { endedAt, startedAt } = props.state;
  if (!startedAt) return '';
  const seconds = Math.max(0, ((endedAt || Date.now()) - startedAt) / 1000);
  return seconds < 1 ? `${Math.round(seconds * 1000)}ms` : `${seconds.toFixed(1)}s`;
});

watch(
  () => props.state.logs.length,
  async () => {
    await nextTick();
    const box = logBoxRef.value;
    if (box) box.scrollTop = box.scrollHeight;
  },
);

async function copyLogs() {
  const text = props.state.logs
    .map((item) => `[${item.time}] ${item.level.toUpperCase()} ${item.text}`)
    .join('\n');
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    ElMessage.success('日志已复制');
  } catch {
    ElMessage.error('复制失败，请手动选择文本');
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="自动关联进度"
    width="640px"
    :close-on-click-modal="false"
  >
    <div class="progress-head">
      <el-progress :percentage="state.progress" :status="progressStatus" :stroke-width="10" />
      <div class="progress-meta">
        <span>{{ state.summary || '正在执行，请稍候…' }}</span>
        <span v-if="durationText" class="progress-duration">耗时 {{ durationText }}</span>
      </div>
    </div>

    <ul class="step-list">
      <li v-for="step in state.steps" :key="step.key" class="step-item" :class="`is-${step.status}`">
        <span class="step-icon">
          <el-icon v-if="step.status === 'running'" class="is-spin"><Loading /></el-icon>
          <el-icon v-else-if="step.status === 'success'"><CircleCheckFilled /></el-icon>
          <el-icon v-else-if="step.status === 'error'"><CircleCloseFilled /></el-icon>
          <el-icon v-else-if="step.status === 'warning'"><WarningFilled /></el-icon>
          <el-icon v-else-if="step.status === 'skipped'"><Remove /></el-icon>
          <el-icon v-else><Clock /></el-icon>
        </span>
        <span class="step-title">{{ step.title }}</span>
        <span class="step-status">{{ statusTextMap[step.status] }}</span>
        <span v-if="step.detail" class="step-detail">{{ step.detail }}</span>
      </li>
    </ul>

    <div class="log-head">
      <span>执行日志</span>
      <el-button link type="primary" :disabled="state.logs.length === 0" @click="copyLogs">
        复制日志
      </el-button>
    </div>
    <div ref="logBoxRef" class="log-box">
      <div v-if="state.logs.length === 0" class="log-empty">暂无日志</div>
      <div v-for="item in state.logs" :key="item.id" class="log-line" :class="`is-${item.level}`">
        <span class="log-time">{{ item.time }}</span>
        <span class="log-text">{{ item.text }}</span>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.progress-head { display: flex; flex-direction: column; gap: 8px; }
.progress-meta { display: flex; flex-wrap: wrap; gap: 4px 12px; font-size: 13px; color: var(--el-text-color-secondary); }
.progress-duration { color: var(--el-text-color-placeholder); }
.step-list { margin: 16px 0 0; padding: 0; list-style: none; }
.step-item { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; padding: 6px 0; font-size: 13px; border-bottom: 1px dashed var(--el-border-color-lighter); }
.step-icon { display: inline-flex; color: var(--el-text-color-placeholder); }
.step-item.is-running .step-icon { color: var(--el-color-primary); }
.step-item.is-success .step-icon { color: var(--el-color-success); }
.step-item.is-warning .step-icon { color: var(--el-color-warning); }
.step-item.is-error .step-icon { color: var(--el-color-danger); }
.step-title { font-weight: 500; color: var(--el-text-color-primary); }
.step-item.is-pending .step-title { color: var(--el-text-color-secondary); }
.step-status { font-size: 12px; color: var(--el-text-color-secondary); }
.step-detail { flex: 1 1 100%; padding-left: 26px; font-size: 12px; color: var(--el-text-color-secondary); }
.is-spin { animation: auto-associate-spin 1s linear infinite; }
@keyframes auto-associate-spin { to { transform: rotate(360deg); } }
.log-head { display: flex; align-items: center; justify-content: space-between; margin-top: 16px; font-size: 13px; color: var(--el-text-color-primary); }
.log-box { box-sizing: border-box; height: 220px; margin-top: 8px; padding: 8px 10px; overflow-y: auto; font-family: var(--el-font-family-mono, monospace); font-size: 12px; line-height: 1.7; background: var(--el-fill-color-lighter); border-radius: 6px; }
.log-empty { color: var(--el-text-color-placeholder); }
.log-line { display: flex; gap: 8px; white-space: pre-wrap; word-break: break-word; }
.log-time { flex: none; color: var(--el-text-color-placeholder); }
.log-line.is-success .log-text { color: var(--el-color-success); }
.log-line.is-warning .log-text { color: var(--el-color-warning); }
.log-line.is-error .log-text { color: var(--el-color-danger); }
</style>
