<script lang="ts" setup>
import type { FeishuExportProgress } from '#/api';

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';
import { preferences } from '@vben/preferences';
import { ElMessage } from 'element-plus';

import {
  clearFeishuAuthApi,
  createFeishuAuthSessionApi,
  getFeishuAuthStatusApi,
  getFeishuExportProgressApi,
  startFeishuExportApi,
} from '#/api';

const props = defineProps<{
  modelValue: boolean;
  taskIds: Array<number | string>;
}>();

const emit = defineEmits<{
  'update:modelValue': [value: boolean];
}>();

type Stage = 'AUTHORIZED' | 'AUTH' | 'DONE' | 'ERROR' | 'EXPORT';

/** 单次导出任务数上限，与后端保持一致 */
const MAX_TASK_COUNT = 500;

/** 导出任务持久化 key：刷新页面后可继续跟踪进度 */
const JOB_STORAGE_KEY = 'feishu-export-job';
/** 后端导出任务有效期 30 分钟，超过该时长不再尝试恢复 */
const JOB_RESUME_MAX_AGE = 29 * 60 * 1000;

/** 恢复任务时避免触发 watch 里的重新授权 */
let skipNextAutoStart = false;

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
});

const stage = ref<Stage>('AUTH');
const authLoading = ref(false);
const authError = ref('');
const authExpired = ref(false);
/** 飞书授权页地址，用于在新窗口打开 */
const authUrl = ref('');
/** 新窗口被浏览器拦截时置为 true，引导用户手动打开 */
const authWindowBlocked = ref(false);
const remainingSeconds = ref(0);
const progress = ref<Partial<FeishuExportProgress>>({});
const errorMessage = ref('');
const jobId = ref('');
const feishuUrl = ref('');
/** 免扫码时展示当前已授权的飞书账号 */
const authorizedUserName = ref('');
/** 授权会话 state，同时作为导出接口的 sessionId */
const sessionState = ref('');
const sessionExpireAt = ref(0);

let countdownTimer: null | ReturnType<typeof setInterval> = null;
let authPollTimer: null | ReturnType<typeof setInterval> = null;
let progressPollTimer: null | ReturnType<typeof setInterval> = null;

const countdownText = computed(() => {
  const minutes = String(Math.floor(remainingSeconds.value / 60)).padStart(
    2,
    '0',
  );
  const seconds = String(remainingSeconds.value % 60).padStart(2, '0');
  return `${minutes}:${seconds}`;
});

/** 完成后展示的统计摘要，让记录/附件/跳过/失败数量真正参与结果展示 */
const resultSummary = computed(() =>
  $t('task.feishuExportSummary', {
    records: progress.value.recordCount ?? 0,
    attachments: progress.value.attachmentCount ?? 0,
    skipped: progress.value.skippedFiles ?? 0,
    failed: progress.value.failedFiles ?? 0,
  }),
);

/** 失败弹窗的副标题：错误原因 + 统计摘要 */
const errorSummary = computed(() =>
  errorMessage.value
    ? `${errorMessage.value} · ${resultSummary.value}`
    : resultSummary.value,
);

/** 导出过程中的统计项，模板统一循环渲染 */
const statItems = computed(() => [
  {
    label: $t('task.feishuExportRecordCount'),
    value: progress.value.recordCount ?? 0,
  },
  {
    label: $t('task.feishuExportAttachmentCount'),
    value: progress.value.attachmentCount ?? 0,
  },
  {
    label: $t('task.feishuExportSkippedFiles'),
    value: progress.value.skippedFiles ?? 0,
  },
  {
    label: $t('task.feishuExportFailedFiles'),
    value: progress.value.failedFiles ?? 0,
  },
]);

/** 保存 jobId，刷新页面后可恢复进度轮询 */
function persistJob(currentJobId: string) {
  try {
    sessionStorage.setItem(
      JOB_STORAGE_KEY,
      JSON.stringify({ jobId: currentJobId, savedAt: Date.now() }),
    );
  } catch {
    // sessionStorage 不可用时忽略
  }
}

function clearPersistedJob() {
  try {
    sessionStorage.removeItem(JOB_STORAGE_KEY);
  } catch {
    // sessionStorage 不可用时忽略
  }
}

function readPersistedJob(): null | { jobId: string; savedAt: number } {
  try {
    const raw = sessionStorage.getItem(JOB_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    const parsed = JSON.parse(raw);
    if (!parsed?.jobId) {
      return null;
    }
    return { jobId: String(parsed.jobId), savedAt: Number(parsed.savedAt) || 0 };
  } catch {
    return null;
  }
}

/** 同步进度数据，表格地址一旦回传即可提前打开 */
function syncProgress(data: Partial<FeishuExportProgress>) {
  progress.value = data;
  if (data.url) {
    feishuUrl.value = data.url;
  }
}

/** 页面刷新/重新进入时恢复未完成的导出进度 */
async function resumePersistedJob() {
  const persisted = readPersistedJob();
  if (!persisted) {
    return;
  }
  if (Date.now() - persisted.savedAt > JOB_RESUME_MAX_AGE) {
    clearPersistedJob();
    return;
  }
  try {
    const response: any = await getFeishuExportProgressApi(persisted.jobId);
    const data = response?.data;
    if (!data) {
      clearPersistedJob();
      return;
    }
    jobId.value = persisted.jobId;
    syncProgress(data);
    if (data.status === 'RUNNING') {
      stage.value = 'EXPORT';
      skipNextAutoStart = true;
      visible.value = true;
      startProgressPolling();
    } else if (data.status === 'SUCCESS') {
      stage.value = 'DONE';
      feishuUrl.value = data.url || '';
      skipNextAutoStart = true;
      visible.value = true;
    } else if (data.status === 'FAILED') {
      stage.value = 'ERROR';
      errorMessage.value = data.message || $t('task.feishuExportError');
      feishuUrl.value = data.url || '';
      skipNextAutoStart = true;
      visible.value = true;
    }
  } catch (error: any) {
    // 登录失效时保留记录，其它错误（任务不存在/已过期）直接清理
    if (!error?.isBusiness401) {
      clearPersistedJob();
    }
  }
}

function clearTimers() {
  if (countdownTimer) {
    clearInterval(countdownTimer);
    countdownTimer = null;
  }
  stopAuthPolling();
  stopProgressPolling();
}

function stopAuthPolling() {
  if (authPollTimer) {
    clearInterval(authPollTimer);
    authPollTimer = null;
  }
}

function stopProgressPolling() {
  if (progressPollTimer) {
    clearInterval(progressPollTimer);
    progressPollTimer = null;
  }
}

function updateCountdown() {
  remainingSeconds.value = Math.max(
    0,
    Math.floor((sessionExpireAt.value - Date.now()) / 1000),
  );
  if (remainingSeconds.value <= 0 && !authExpired.value) {
    authExpired.value = true;
    stopAuthPolling();
    if (countdownTimer) {
      clearInterval(countdownTimer);
      countdownTimer = null;
    }
  }
}

/** 创建授权会话并在新窗口打开飞书授权页 */
async function startAuth() {
  clearTimers();
  stage.value = 'AUTH';
  authError.value = '';
  authExpired.value = false;
  authUrl.value = '';
  authWindowBlocked.value = false;
  remainingSeconds.value = 0;
  progress.value = {};
  jobId.value = '';
  feishuUrl.value = '';
  errorMessage.value = '';
  sessionState.value = '';
  authorizedUserName.value = '';
  authLoading.value = true;
  try {
    const response: any = await createFeishuAuthSessionApi();
    const data = response?.data;
    if (!data?.state) {
      throw new Error($t('task.feishuExportAuthFailed'));
    }
    sessionState.value = data.state;
    sessionExpireAt.value = Number(data.expireAt) || Date.now() + 300_000;
    // 短时间内授权过：展示当前授权账号，由用户确认直接导出或切换账号
    if (data.authorized) {
      authorizedUserName.value = data.userName || '';
      stage.value = 'AUTHORIZED';
      return;
    }
    if (!data.authUrl) {
      throw new Error($t('task.feishuExportAuthFailed'));
    }
    authUrl.value = data.authUrl;
    openAuthWindow();
    updateCountdown();
    countdownTimer = setInterval(updateCountdown, 1000);
    startAuthPolling();
  } catch (error: any) {
    authError.value = error?.message || $t('task.feishuExportAuthFailed');
  } finally {
    authLoading.value = false;
  }
}

/** 在新窗口打开飞书授权页；被浏览器拦截时提示用户手动打开 */
function openAuthWindow() {
  if (!authUrl.value) {
    return;
  }
  const authWindow = window.open(authUrl.value, '_blank');
  if (!authWindow) {
    authWindowBlocked.value = true;
    return;
  }
  authWindowBlocked.value = false;
  try {
    authWindow.opener = null;
  } catch {
    // 跨域时可能无法设置 opener，忽略即可
  }
}

/** 轮询授权状态，授权成功后自动开始导出 */
function startAuthPolling() {
  stopAuthPolling();
  authPollTimer = setInterval(async () => {
    if (
      !sessionState.value ||
      authExpired.value ||
      stage.value !== 'AUTH'
    ) {
      return;
    }
    try {
      const response: any = await getFeishuAuthStatusApi(sessionState.value);
      const data = response?.data;
      if (!data) {
        return;
      }
      if (data.status === 'AUTHORIZED') {
        stopAuthPolling();
        ElMessage.success($t('task.feishuExportAuthorized'));
        await startExport();
      } else if (data.status === 'EXPIRED') {
        authExpired.value = true;
        stopAuthPolling();
      } else if (data.status === 'FAILED') {
        authError.value = data.message || $t('task.feishuExportAuthFailed');
        stopAuthPolling();
      }
    } catch {
      // 轮询接口异常由请求拦截器提示，这里继续等待下一次轮询
    }
  }, 2000);
}

/** 启动导出任务 */
async function startExport() {
  if (!props.taskIds?.length) {
    errorMessage.value = $t('task.pleaseSelectTask');
    stage.value = 'ERROR';
    return;
  }
  if (props.taskIds.length > MAX_TASK_COUNT) {
    errorMessage.value = $t('task.feishuExportTaskLimit', {
      count: MAX_TASK_COUNT,
    });
    stage.value = 'ERROR';
    return;
  }
  stage.value = 'EXPORT';
  progress.value = { percent: 0, stage: $t('task.feishuExportPreparing') };
  try {
    const response: any = await startFeishuExportApi({
      sessionId: sessionState.value,
      taskIds: props.taskIds,
      // 传给后端用于提示语与多维表格/数据表命名的国际化
      locale: preferences.app.locale,
    });
    const data = response?.data;
    if (!data) {
      throw new Error($t('task.feishuExportStartFailed'));
    }
    jobId.value = data;
    persistJob(data);
    startProgressPolling();
  } catch (error: any) {
    stage.value = 'ERROR';
    errorMessage.value = error?.message || $t('task.feishuExportStartFailed');
  }
}

/** 轮询导出进度 */
function startProgressPolling() {
  stopProgressPolling();
  void pollProgress();
  progressPollTimer = setInterval(() => void pollProgress(), 1500);
}

async function pollProgress() {
  if (!jobId.value) {
    return;
  }
  try {
    const response: any = await getFeishuExportProgressApi(jobId.value);
    const data = response?.data;
    if (!data) {
      return;
    }
    syncProgress(data);
    if (data.status === 'SUCCESS') {
      stopProgressPolling();
      stage.value = 'DONE';
      // 有跳过/失败文件时给出明确警示，而不是只提示成功
      const skipped = data.skippedFiles ?? 0;
      const failed = data.failedFiles ?? 0;
      if (skipped > 0 || failed > 0) {
        ElMessage.warning(
          $t('task.feishuExportDoneWithIssues', { failed, skipped }),
        );
      } else {
        ElMessage.success($t('task.feishuExportSuccess'));
      }
    } else if (data.status === 'FAILED') {
      stopProgressPolling();
      stage.value = 'ERROR';
      // 多维表格可能已创建成功，保留地址供用户核对
      feishuUrl.value = data.url || '';
      errorMessage.value = data.message || $t('task.feishuExportError');
    }
  } catch {
    stopProgressPolling();
    stage.value = 'ERROR';
    errorMessage.value = $t('task.feishuExportError');
  }
}

/** 失败重试：授权仍在有效期时直接重试导出，否则重新扫码 */
function retryExport() {
  if (sessionState.value && !authExpired.value) {
    void startExport();
  } else {
    void startAuth();
  }
}

/** 切换飞书账号：清除后端授权缓存后重新扫码 */
async function switchAccount() {
  authLoading.value = true;
  try {
    await clearFeishuAuthApi();
    ElMessage.success($t('task.feishuSwitchAccountDone'));
    await startAuth();
  } catch {
    // 接口异常已由请求拦截器提示
  } finally {
    authLoading.value = false;
  }
}

function openDocument() {
  if (feishuUrl.value) {
    window.open(feishuUrl.value, '_blank');
  }
}

function handleClose() {
  // 结果已展示，关闭后不再恢复
  if (stage.value === 'DONE' || stage.value === 'ERROR') {
    clearPersistedJob();
  }
  visible.value = false;
}

watch(
  () => props.modelValue,
  (value) => {
    if (value) {
      // 恢复任务时已经填好阶段，跳过重新授权
      if (skipNextAutoStart) {
        skipNextAutoStart = false;
        return;
      }
      void startAuth();
    } else {
      clearTimers();
    }
  },
  { immediate: true },
);

onMounted(() => {
  void resumePersistedJob();
});

onBeforeUnmount(clearTimers);
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="$t('task.feishuExportTitle')"
    width="480px"
    :close-on-click-modal="false"
    append-to-body
  >
    <!-- 授权阶段：已在新窗口打开飞书授权页，这里等待授权结果 -->
    <div v-if="stage === 'AUTH'" class="feishu-auth">
      <div v-loading="authLoading" class="feishu-auth-body">
        <p class="feishu-tip">{{ $t('task.feishuExportAuthTip') }}</p>
        <el-alert
          v-if="authWindowBlocked"
          :title="$t('task.feishuExportPopupBlocked')"
          type="warning"
          :closable="false"
          show-icon
        />
        <el-button
          v-if="authUrl && !authLoading"
          :type="authWindowBlocked ? 'primary' : 'default'"
          @click="openAuthWindow"
        >
          {{ $t('task.feishuExportOpenAuthPage') }}
        </el-button>
        <p v-if="remainingSeconds > 0 && !authExpired" class="feishu-countdown">
          {{ $t('task.feishuExportQrExpire', { time: countdownText }) }}
        </p>
        <el-alert
          v-if="authExpired"
          :title="$t('task.feishuExportAuthExpired')"
          type="warning"
          :closable="false"
          show-icon
        />
        <el-alert
          v-if="authError"
          :title="authError"
          type="error"
          :closable="false"
          show-icon
        />
      </div>
    </div>

    <!-- 已授权：展示当前飞书账号，确认是否直接导出或切换账号 -->
    <div v-else-if="stage === 'AUTHORIZED'" class="feishu-auth">
      <p class="feishu-authorized-name">
        {{ $t('task.feishuExportAuthorizedAs', { name: authorizedUserName }) }}
      </p>
      <p class="feishu-tip">{{ $t('task.feishuExportAuthorizedTip') }}</p>
    </div>

    <!-- 导出阶段：进度条与统计信息 -->
    <div v-else-if="stage === 'EXPORT'" class="feishu-export">
      <p class="feishu-tip">{{ $t('task.feishuExportRunningTip') }}</p>
      <!-- 表格初始化完成即可提前打开，无需等待数据全部写完 -->
      <div v-if="feishuUrl" class="feishu-early-link">
        <span>{{ $t('task.feishuExportCreatedTip') }}</span>
        <el-button link type="primary" @click="openDocument">
          {{ $t('task.feishuExportOpenDoc') }}
        </el-button>
      </div>
      <el-progress
        :percentage="progress.percent ?? 0"
        :stroke-width="14"
        text-inside
      />
      <p class="feishu-stage">
        {{ progress.stage || $t('task.feishuExportPreparing') }}
      </p>
      <div class="feishu-stats">
        <div
          v-for="item in statItems"
          :key="item.label"
          class="feishu-stat"
        >
          <span>{{ item.value }}</span>
          <em>{{ item.label }}</em>
        </div>
      </div>
    </div>

    <!-- 成功 -->
    <el-result
      v-else-if="stage === 'DONE'"
      icon="success"
      :title="$t('task.feishuExportSuccess')"
      :sub-title="resultSummary"
    >
      <template #extra>
        <el-button v-if="feishuUrl" type="primary" @click="openDocument">
          {{ $t('task.feishuExportOpenDoc') }}
        </el-button>
        <el-button @click="handleClose">{{ $t('task.close') }}</el-button>
      </template>
    </el-result>

    <!-- 失败 -->
    <el-result
      v-else
      icon="error"
      :title="$t('task.feishuExportError')"
      :sub-title="errorSummary"
    >
      <template #extra>
        <el-button v-if="feishuUrl" type="primary" @click="openDocument">
          {{ $t('task.feishuExportOpenDoc') }}
        </el-button>
        <el-button type="primary" @click="retryExport">
          {{ $t('task.feishuExportRetry') }}
        </el-button>
        <el-button @click="startAuth">
          {{ $t('task.feishuExportRefreshQr') }}
        </el-button>
        <el-button @click="handleClose">{{ $t('task.close') }}</el-button>
      </template>
    </el-result>

    <template v-if="stage === 'AUTHORIZED'" #footer>
      <el-button :loading="authLoading" @click="switchAccount">
        {{ $t('task.feishuSwitchAccount') }}
      </el-button>
      <el-button type="primary" @click="startExport">
        {{ $t('task.feishuExportStart') }}
      </el-button>
      <el-button @click="handleClose">{{ $t('task.close') }}</el-button>
    </template>

    <template v-if="stage === 'AUTH'" #footer>
      <el-button :loading="authLoading" @click="startAuth">
        {{ $t('task.feishuExportRefreshQr') }}
      </el-button>
      <el-button @click="handleClose">{{ $t('task.close') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.feishu-auth,
.feishu-export {
  display: flex;
  flex-direction: column;
  align-items: center;
}

.feishu-tip {
  margin: 0 0 16px;
  font-size: 14px;
  color: #4e5969;
  text-align: center;
}

.feishu-authorized-name {
  margin: 0 0 8px;
  font-size: 15px;
  font-weight: 600;
  color: #1d2129;
  text-align: center;
}

.feishu-auth-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  align-items: center;
  width: 100%;
  min-height: 160px;
}

.feishu-countdown {
  margin: 0;
  font-size: 13px;
  color: #86909c;
}

.feishu-early-link {
  display: flex;
  align-items: center;
  gap: 4px;
  width: 100%;
  padding: 8px 12px;
  margin-bottom: 12px;
  font-size: 13px;
  color: #00b42a;
  background: #e8ffea;
  border-radius: 6px;
}

.feishu-stage {
  width: 100%;
  margin: 12px 0;
  font-size: 13px;
  color: #4e5969;
  text-align: center;
}

.feishu-stats {
  display: flex;
  gap: 12px;
  width: 100%;
  margin-top: 4px;
}

.feishu-stat {
  flex: 1;
  padding: 10px 0;
  text-align: center;
  background: #f7f8fa;
  border-radius: 6px;
}

.feishu-stat span {
  display: block;
  font-size: 18px;
  font-weight: 600;
  color: #1d2129;
}

.feishu-stat em {
  font-size: 12px;
  font-style: normal;
  color: #86909c;
}

.feishu-export :deep(.el-alert),
.feishu-auth :deep(.el-alert) {
  width: 100%;
  margin-top: 12px;
}
</style>