<script lang="ts" setup>
/**
 * 数据迁移向导（Platform · 系统管理 · 高性能设置 · 数据库 / 文件存储）。
 * 预检 → 备份 → 试迁移 → 停写切换 → 回滚。任务在本机后端后台运行，这里只轮询进度；
 * 连接信息取自上面「数据库」「文件存储」已保存的设置，这里不接收任何凭据。
 */
import type { MigrationKind, MigrationState } from '#/api/core/lite-switch';

import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import { getMigrationStateApi, startMigrationApi } from '#/api/core/lite-switch';

const props = defineProps<{ dbHost?: string; storageEndpoint?: string }>();
const emit = defineEmits<{ restart: [] }>();

const state = ref<MigrationState>();
const starting = ref(false);
let timer: ReturnType<typeof setTimeout> | undefined;

const job = computed(() => state.value?.job ?? null);
const running = computed(() => job.value?.status === 'running');
const highPerf = computed(() => state.value?.effectiveDb === 'mysql' || state.value?.effectiveStorage === 'minio');
const dbReady = computed(() => !!props.dbHost);
/** 本次页面打开后试迁移通过过，才允许正式切换（切换本身也会完整校验，这里是防误点） */
const trialOk = ref(false);

async function refresh() {
  try {
    state.value = await getMigrationStateApi();
    const j = state.value.job;
    if (j?.status === 'ok' && j.kind === 'trial') trialOk.value = true;
  } catch {
    /* 后端重启中，下一轮再试 */
  }
  schedule();
}

function schedule() {
  clearTimeout(timer);
  timer = setTimeout(refresh, running.value ? 1000 : 5000);
}

async function run(kind: MigrationKind) {
  if (kind === 'cutover') {
    try {
      await ElMessageBox.confirm($t('highPerformance.migration.cutoverConfirm'), $t('highPerformance.migration.cutover'), {
        cancelButtonText: $t('highPerformance.cancel'),
        confirmButtonText: $t('highPerformance.migration.cutoverGo'),
        type: 'warning',
      });
    } catch {
      return;
    }
  }
  if (kind === 'rollback') {
    try {
      await ElMessageBox.confirm($t('highPerformance.migration.rollbackConfirm'), $t('highPerformance.migration.rollback'), {
        cancelButtonText: $t('highPerformance.cancel'),
        confirmButtonText: $t('highPerformance.migration.rollbackGo'),
        type: 'warning',
      });
    } catch {
      return;
    }
  }
  starting.value = true;
  try {
    await startMigrationApi(kind);
    await refresh();
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.msg || error?.message || $t('highPerformance.migration.startFailed'));
  } finally {
    starting.value = false;
  }
}

const STEPS: Array<{ danger?: boolean; kind: MigrationKind }> = [
  { kind: 'precheck' },
  { kind: 'backup' },
  { kind: 'trial' },
  { danger: true, kind: 'cutover' },
];

function disabled(kind: MigrationKind) {
  if (running.value || starting.value || !dbReady.value) return true;
  return kind === 'cutover' && !trialOk.value;
}

const statusType = (s: string) => (s === 'ok' ? 'success' : s === 'failed' ? 'danger' : s === 'running' ? 'warning' : 'info');
const seconds = (ms: number) => (ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(1)} s`);
const needRestart = computed(() => job.value?.status === 'ok' && job.value.restartRequired);

onMounted(refresh);
onBeforeUnmount(() => clearTimeout(timer));
</script>

<template>
  <el-card class="mw" shadow="never">
    <template #header>
      <div class="mw-head">
        <span class="mw-title">{{ $t('highPerformance.migration.title') }}</span>
        <el-tag v-if="highPerf" effect="dark" type="warning">{{ $t('highPerformance.migration.runningHigh') }}</el-tag>
        <el-tag v-if="state?.gateOn" effect="dark" type="danger">{{ $t('highPerformance.migration.readOnly') }}</el-tag>
      </div>
    </template>
    <p class="mw-desc">{{ $t('highPerformance.migration.desc') }}</p>
    <el-alert v-if="!dbReady && !highPerf" :closable="false" show-icon type="info" :title="$t('highPerformance.migration.needSave')" />

    <template v-if="!highPerf">
      <ol class="mw-steps">
        <li v-for="(s, i) in STEPS" :key="s.kind" class="mw-step">
          <span class="mw-num">{{ i + 1 }}</span>
          <div class="mw-step-body">
            <div class="mw-step-name">{{ $t(`highPerformance.migration.${s.kind}`) }}</div>
            <div class="mw-step-desc">{{ $t(`highPerformance.migration.${s.kind}Desc`) }}</div>
          </div>
          <el-button :disabled="disabled(s.kind)" :loading="running && job?.kind === s.kind" :type="s.danger ? 'danger' : 'default'" @click="run(s.kind)">
            {{ $t(`highPerformance.migration.${s.kind}Btn`) }}
          </el-button>
        </li>
      </ol>
      <div v-if="!trialOk" class="mw-hint">{{ $t('highPerformance.migration.trialFirst') }}</div>
    </template>
    <div v-else class="mw-rollback">
      <div class="mw-step-desc">{{ $t('highPerformance.migration.rollbackDesc') }}</div>
      <el-button :disabled="running || starting || !state?.hasBackup" type="warning" @click="run('rollback')">{{ $t('highPerformance.migration.rollbackBtn') }}</el-button>
      <span v-if="!state?.hasBackup" class="mw-hint">{{ $t('highPerformance.migration.noBackup') }}</span>
    </div>

    <!-- 当前 / 最近一次任务 -->
    <div v-if="job" class="mw-job">
      <div class="mw-job-head">
        <el-tag :type="statusType(job.status)" effect="dark">{{ $t(`highPerformance.migration.status.${job.status}`) }}</el-tag>
        <strong>{{ $t(`highPerformance.migration.${job.kind}`) }}</strong>
        <span v-if="job.status !== 'running'" class="mw-muted">{{ seconds(job.millis) }}</span>
      </div>
      <el-alert v-if="job.message && job.status !== 'running'" :closable="false" show-icon :title="job.message" :type="job.status === 'ok' ? 'success' : 'error'" />
      <div class="mw-table">
        <div class="mw-row mw-row-head">
          <span>{{ $t('highPerformance.migration.stepName') }}</span>
          <span>{{ $t('highPerformance.migration.stepStatus') }}</span>
          <span>{{ $t('highPerformance.migration.stepTime') }}</span>
          <span>{{ $t('highPerformance.migration.stepDetail') }}</span>
        </div>
        <div v-for="(row, i) in job.steps" :key="i" class="mw-row">
          <span>{{ row.name }}</span>
          <span><el-tag :type="statusType(row.status)" size="small">{{ $t(`highPerformance.migration.status.${row.status}`) }}</el-tag></span>
          <span>{{ seconds(row.millis) }}</span>
          <span class="mw-detail">{{ row.detail }}</span>
        </div>
      </div>
      <div v-if="Object.keys(job.summary || {}).length > 0" class="mw-summary">
        <span v-for="(v, k) in job.summary" :key="k"><span class="mw-muted">{{ k }}</span> {{ v }}</span>
      </div>
      <el-collapse v-if="job.log.length > 0">
        <el-collapse-item :title="$t('highPerformance.migration.log', { n: job.log.length })">
          <pre class="mw-log">{{ job.log.join('\n') }}</pre>
        </el-collapse-item>
      </el-collapse>
      <div v-if="job.reportFile" class="mw-muted">{{ $t('highPerformance.migration.report', { f: job.reportFile }) }}</div>
      <div v-if="needRestart" class="mw-restart">
        <el-button type="primary" @click="emit('restart')">{{ $t('highPerformance.migration.restartNow') }}</el-button>
      </div>
    </div>
  </el-card>
</template>

<style scoped>
.mw-head { display: flex; gap: 8px; align-items: center; }
.mw-title { font-weight: 600; }
.mw-desc { margin: 0 0 12px; color: var(--el-text-color-secondary); line-height: 1.6; }
.mw-steps { display: flex; flex-direction: column; gap: 10px; padding: 0; margin: 12px 0 0; list-style: none; }
.mw-step { display: flex; gap: 12px; align-items: center; padding: 10px 12px; border: 1px solid var(--el-border-color-lighter); border-radius: 8px; }
.mw-num { display: inline-flex; flex: none; align-items: center; justify-content: center; width: 24px; height: 24px; font-size: 12px; color: var(--el-color-primary); background: var(--el-color-primary-light-9); border-radius: 50%; }
.mw-step-body { flex: 1; min-width: 0; }
.mw-step-name { font-weight: 600; }
.mw-step-desc, .mw-hint, .mw-muted { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.6; }
.mw-hint { margin-top: 8px; }
.mw-rollback { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; }
.mw-job { display: flex; flex-direction: column; gap: 10px; padding-top: 14px; margin-top: 14px; border-top: 1px dashed var(--el-border-color); }
.mw-job-head { display: flex; gap: 8px; align-items: center; }
.mw-summary { display: flex; flex-wrap: wrap; gap: 4px 16px; font-size: 12px; }
.mw-table { display: flex; flex-direction: column; font-size: 13px; border: 1px solid var(--el-border-color-lighter); border-radius: 6px; }
.mw-row { display: grid; grid-template-columns: 160px 90px 90px 1fr; gap: 8px; align-items: center; padding: 6px 10px; border-top: 1px solid var(--el-border-color-extra-light); }
.mw-row:first-child { border-top: 0; }
.mw-row-head { font-size: 12px; color: var(--el-text-color-secondary); background: var(--el-fill-color-light); }
.mw-detail { min-width: 0; color: var(--el-text-color-secondary); word-break: break-all; }
.mw-log { max-height: 220px; padding: 8px; margin: 0; overflow: auto; font-size: 12px; background: var(--el-fill-color-light); border-radius: 6px; }
.mw-restart { display: flex; justify-content: flex-end; }
</style>
