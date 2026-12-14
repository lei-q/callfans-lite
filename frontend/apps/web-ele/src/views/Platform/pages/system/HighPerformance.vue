<script lang="ts" setup>
/**
 * 高性能模式设置（Platform · 系统管理 · 高性能设置）。
 * 缓存（外部 Redis）、定时（XXL-JOB）可以切换，保存后点「应用并重启」由桌面应用重启内置后端生效；
 * 数据库、存储在这里只保存连接信息并测试连接；切换由「数据迁移向导」完成（数据要跟着搬）。
 * 凭据只显示「已设置」，不回显明文。
 */
import type {
  LiteSwitchStatus,
  LiteSwitchTestResult,
  SectionKey,
  TestKind,
} from '#/api/core/lite-switch';

import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';

import { Loading } from '@element-plus/icons-vue';
import { ElMessage, ElMessageBox } from 'element-plus';

import AiModelCard from './AiModelCard.vue';
import AppUpdateCard from './AppUpdateCard.vue';
import CloudPlatformCard from './CloudPlatformCard.vue';
import EnvCheckCard from './EnvCheckCard.vue';
import MigrationWizard from './MigrationWizard.vue';
import RecordingCard from './RecordingCard.vue';

import {
  applyLiteSwitchApi,
  getCallfansDesktop,
  getLiteSwitchStatusApi,
  rollbackLiteSwitchApi,
  saveLiteSwitchConfigApi,
  testLiteSwitchApi,
} from '#/api/core/lite-switch';

import {
  cacheFormFromSaved,
  cachePayload,
  canApply,
  canRollback,
  dbFormFromSaved,
  dbPayload,
  isDirty,
  jobFormFromSaved,
  jobPayload,
  needsJobConfirm,
  runModeSummary,
  storageFormFromSaved,
  storagePayload,
  validateCache,
  validateDb,
  validateJob,
  validateStorage,
  waitForBackend,
} from './highPerformance-utils';
import SecretField from './SecretField.vue';

defineOptions({ name: 'PlatformHighPerformance' });

const status = ref<LiteSwitchStatus>();
const loading = ref(false);
const forms = reactive({
  cache: cacheFormFromSaved({ configured: { password: false }, database: 2, mode: 'local', port: 6379, ssl: false }),
  db: dbFormFromSaved({ configured: { password: false }, dbNames: { gateway: 'gy_gateway', rx: 'callfans_rx', standard: 'callfans-standard' }, mode: 'sqlite', port: 3306 }),
  job: jobFormFromSaved({ configured: { accessToken: false, adminPassword: false }, executorPort: 9997, groupId: null, mode: 'local' }),
  storage: storageFormFromSaved({ configured: { secretKey: false }, mode: 'local' }),
});
const baseline = reactive({
  cache: structuredClone({ ...forms.cache }),
  db: structuredClone({ ...forms.db }),
  job: structuredClone({ ...forms.job }),
  storage: structuredClone({ ...forms.storage }),
});
const errors = reactive<Record<SectionKey, Record<string, string>>>({ cache: {}, db: {}, job: {}, storage: {} });
const testing = reactive<Record<SectionKey, boolean>>({ cache: false, db: false, job: false, storage: false });
const saving = reactive<Record<SectionKey, boolean>>({ cache: false, db: false, job: false, storage: false });
const testResult = reactive<Record<SectionKey, LiteSwitchTestResult | null>>({ cache: null, db: null, job: null, storage: null });
const jobConfirmed = ref(false);

const TEST_KIND: Record<SectionKey, TestKind> = { cache: 'redis', db: 'mysql', job: 'xxl', storage: 'minio' };

function resetSection(key: SectionKey) {
  const s = status.value!.saved;
  if (key === 'cache') forms.cache = cacheFormFromSaved(s.cache);
  if (key === 'job') forms.job = jobFormFromSaved(s.job);
  if (key === 'storage') forms.storage = storageFormFromSaved(s.storage);
  if (key === 'db') forms.db = dbFormFromSaved(s.db);
  (baseline as any)[key] = structuredClone({ ...(forms as any)[key] });
  errors[key] = {};
}

async function load(initial = true) {
  loading.value = true;
  try {
    status.value = await getLiteSwitchStatusApi();
    for (const k of ['cache', 'job', 'storage', 'db'] as SectionKey[]) {
      if (initial || !isDirty(forms[k], baseline[k] as any)) resetSection(k);
    }
  } finally {
    loading.value = false;
  }
}

const summary = computed(() => (status.value ? runModeSummary(status.value.effective) : undefined));
const dirtyCacheOrJob = computed(
  () => isDirty(forms.cache, baseline.cache) || isDirty(forms.job, baseline.job),
);
const applyEnabled = computed(() => canApply(status.value, dirtyCacheOrJob.value, restarting.value));
const rollbackEnabled = computed(() => canRollback(status.value, restarting.value));
const jobNeedsConfirm = computed(() => needsJobConfirm(status.value, forms.job));
const jobWarningText = computed(() =>
  $t('highPerformance.job.dynamicWarning', { n: status.value?.localDynamicJobs ?? 0 }),
);

function validate(key: SectionKey) {
  const f = forms[key] as any;
  const e: Record<string, string> =
    key === 'cache' ? validateCache(f) : key === 'job' ? validateJob(f) : key === 'storage' ? validateStorage(f) : validateDb(f);
  errors[key] = e;
  return Object.keys(e).length === 0;
}
const err = (key: SectionKey, field: string) => (errors[key][field] ? $t(errors[key][field]) : '');

function payloadOf(key: SectionKey): Record<string, unknown> {
  if (key === 'cache') return cachePayload(forms.cache);
  if (key === 'job') return jobPayload(forms.job);
  if (key === 'storage') return storagePayload(forms.storage);
  return dbPayload(forms.db);
}

async function save(key: SectionKey) {
  if (!validate(key)) return;
  if (key === 'job' && jobNeedsConfirm.value && !jobConfirmed.value) {
    ElMessage.warning($t('highPerformance.job.confirmFirst'));
    return;
  }
  saving[key] = true;
  try {
    status.value = await saveLiteSwitchConfigApi(key, payloadOf(key));
    resetSection(key);
    testResult[key] = null;
    if (key === 'job') jobConfirmed.value = false;
    ElMessage.success($t('highPerformance.saved'));
    if (status.value.warning) ElMessage.warning({ duration: 8000, message: status.value.warning, showClose: true });
  } finally {
    saving[key] = false;
  }
}

async function testConnection(key: SectionKey) {
  // 测试连接不要求「外部模式」已选，但格式必须合法、关键字段要填
  const f = forms[key] as any;
  const e: Record<string, string> =
    key === 'cache'
      ? validateCache({ ...f, mode: 'redis' })
      : key === 'job'
        ? validateJob({ ...f, mode: 'xxl' })
        : key === 'storage'
          ? validateStorage(f)
          : validateDb(f);
  errors[key] = e;
  if (Object.keys(e).length > 0) return;
  testing[key] = true;
  testResult[key] = null;
  try {
    testResult[key] = await testLiteSwitchApi(TEST_KIND[key], payloadOf(key));
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    testing[key] = false;
  }
}

// ---------------------------------------------------------------- 应用 / 还原 / 重启

const restarting = ref(false);
const restartText = ref('');
const restartElapsed = ref(0);

async function probe() {
  try {
    const r = await fetch('/auth/cloud/identity', { cache: 'no-store' });
    return r.ok;
  } catch {
    return false;
  }
}

async function restartViaShell() {
  const desktop = getCallfansDesktop();
  if (!desktop) {
    ElMessageBox.alert($t('highPerformance.manualRestart'), $t('highPerformance.title'), { type: 'info' });
    await load(false);
    return;
  }
  restarting.value = true;
  restartText.value = $t('highPerformance.restarting.stopping');
  restartElapsed.value = 0;
  try {
    const r = await desktop.restartBackend();
    if (!r?.ok) throw new Error(r?.error || 'restart failed');
    restartText.value = $t('highPerformance.restarting.waiting');
    const result = await waitForBackend({
      onTick: ({ elapsedMs }) => {
        restartElapsed.value = Math.round(elapsedMs / 1000);
      },
      probe,
      timeoutMs: 150_000,
    });
    if (result === 'timeout') {
      await ElMessageBox.alert($t('highPerformance.restarting.timeout'), $t('highPerformance.title'), { type: 'warning' });
    } else {
      ElMessage.success($t('highPerformance.restarting.done'));
      await load(false);
    }
  } catch {
    ElMessage.error($t('highPerformance.restarting.failed'));
  } finally {
    restarting.value = false;
  }
}

async function applyAndRestart() {
  if (!status.value) return;
  const desktop = !!getCallfansDesktop();
  const lines = [
    $t('highPerformance.apply.confirmIntro'),
    `• ${$t('highPerformance.apply.interrupt')}`,
    `• ${$t('highPerformance.apply.noMigrate')}`,
    `• ${$t('highPerformance.apply.relogin')}`,
  ];
  if (status.value.saved.job.mode === 'xxl' && status.value.localDynamicJobs > 0) lines.push(`• ${jobWarningText.value}`);
  if (!desktop) lines.push(`• ${$t('highPerformance.apply.manual')}`);
  try {
    await ElMessageBox.confirm(lines.join('\n'), $t('highPerformance.apply.title'), {
      cancelButtonText: $t('highPerformance.cancel'),
      confirmButtonText: $t('highPerformance.apply.confirmBtn'),
      customStyle: { whiteSpace: 'pre-line' },
      type: 'warning',
    });
  } catch {
    return;
  }
  await applyLiteSwitchApi();
  await restartViaShell();
}

async function rollbackToStandard() {
  try {
    await ElMessageBox.confirm($t('highPerformance.rollback.confirm'), $t('highPerformance.rollback.title'), {
      cancelButtonText: $t('highPerformance.cancel'),
      confirmButtonText: $t('highPerformance.rollback.confirmBtn'),
      type: 'warning',
    });
  } catch {
    return;
  }
  await rollbackLiteSwitchApi('standard');
  await restartViaShell();
}

// ---------------------------------------------------------------- 桌面壳事件

const unsubs: Array<() => void> = [];
onMounted(async () => {
  await load(true);
  const d = getCallfansDesktop();
  const u1 = d?.onConfigRolledBack?.(() => {
    ElMessageBox.alert($t('highPerformance.rolledBack'), $t('highPerformance.title'), { type: 'warning' });
    load(false);
  });
  const u2 = d?.onPortChanged?.(() => ElMessage.warning({ duration: 8000, message: $t('highPerformance.portChanged') }));
  for (const u of [u1, u2]) if (u) unsubs.push(u);
});
onBeforeUnmount(() => unsubs.forEach((u) => u()));

const modeLabel = (v: string | undefined) => (v === 'redis' ? 'Redis' : v === 'xxl' ? 'XXL-JOB' : $t('highPerformance.standard'));
</script>

<template>
  <div v-loading="loading" class="hp">
    <!-- 顶部状态条 -->
    <div class="hp-status">
      <div class="hp-status-main">
        <span class="hp-status-title">{{ $t('highPerformance.currentMode') }}</span>
        <el-tag v-if="summary" :type="summary.mode === 'high' ? 'warning' : 'success'" effect="dark">
          {{ summary.mode === 'high' ? $t('highPerformance.modeHigh') : $t('highPerformance.modeStandard') }}
        </el-tag>
        <template v-if="status">
          <el-tag effect="plain">
            {{ $t('highPerformance.cache.title') }}：{{ summary?.cacheExternal ? $t('highPerformance.cache.external') : $t('highPerformance.cache.internal') }}
          </el-tag>
          <el-tag effect="plain">
            {{ $t('highPerformance.job.title') }}：{{ summary?.jobExternal ? 'XXL-JOB' : $t('highPerformance.job.internal') }}
          </el-tag>
          <el-tag effect="plain">{{ $t('highPerformance.storage.title') }}：{{ status.effective.storage === 'minio' ? $t('highPerformance.storage.external') : $t('highPerformance.storage.internal') }}</el-tag>
          <el-tag effect="plain">{{ $t('highPerformance.db.title') }}：{{ status.effective.db === 'mysql' ? $t('highPerformance.db.external') : $t('highPerformance.db.internal') }}</el-tag>
        </template>
      </div>
      <el-alert v-if="status?.pendingRestart" :closable="false" show-icon type="warning" :title="$t('highPerformance.pendingRestart')" />
      <el-alert v-if="status && status.configState === 'INSECURE'" :closable="false" show-icon type="error" :title="$t('highPerformance.insecure')" />
      <el-alert v-if="status && status.configState === 'CORRUPT'" :closable="false" show-icon type="error" :title="$t('highPerformance.corrupt')" />
      <el-alert v-if="status && !status.desktopShell" :closable="false" show-icon type="info" :title="$t('highPerformance.noShell')" />
    </div>

    <AppUpdateCard />

    <EnvCheckCard />

    <CloudPlatformCard />

    <AiModelCard />

    <RecordingCard />

    <div class="hp-grid">
      <!-- 缓存 -->
      <el-card class="hp-card" shadow="never">
        <template #header>
          <div class="hp-card-head">
            <span class="hp-card-title">{{ $t('highPerformance.cache.title') }}</span>
            <el-tag size="small" effect="plain">{{ modeLabel(status?.effective.cache) }}</el-tag>
          </div>
        </template>
        <p class="hp-desc">{{ $t('highPerformance.cache.desc') }}</p>
        <el-form label-position="top" :model="forms.cache" @submit.prevent>
          <el-form-item :label="$t('highPerformance.mode')">
            <el-radio-group v-model="forms.cache.mode">
              <el-radio-button value="local">{{ $t('highPerformance.cache.internal') }}</el-radio-button>
              <el-radio-button value="redis">{{ $t('highPerformance.cache.external') }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <template v-if="forms.cache.mode === 'redis'">
            <div class="hp-row">
              <el-form-item :error="err('cache', 'host')" :label="$t('highPerformance.cache.host')" :required="forms.cache.mode === 'redis'">
                <el-input v-model="forms.cache.host" placeholder="redis.example.com" />
              </el-form-item>
              <el-form-item :error="err('cache', 'port')" :label="$t('highPerformance.cache.port')" :required="forms.cache.mode === 'redis'">
                <el-input-number v-model="forms.cache.port" controls-position="right" :max="65535" :min="1" />
              </el-form-item>
              <el-form-item :error="err('cache', 'database')" :label="$t('highPerformance.cache.database')">
                <el-input-number v-model="forms.cache.database" controls-position="right" :max="255" :min="0" />
              </el-form-item>
            </div>
            <el-form-item :error="err('cache', 'password')" :label="$t('highPerformance.cache.password')">
              <SecretField v-model="forms.cache.password" :configured="!!status?.saved.cache.configured.password" />
            </el-form-item>
            <el-form-item :label="$t('highPerformance.cache.ssl')">
              <el-switch v-model="forms.cache.ssl" />
            </el-form-item>
          </template>
          <el-alert v-if="status?.saved.cache.mode === 'local' && status.embeddedRedisRunning" :closable="false" :title="$t('highPerformance.cache.embeddedRunning')" type="info" />
          <div v-if="testResult.cache" class="hp-test">
            <el-alert :closable="false" show-icon :title="`${testResult.cache.message}（${testResult.cache.elapsedMs} ms）`" :type="testResult.cache.ok ? 'success' : 'error'">
              {{ testResult.cache.detail }}
            </el-alert>
          </div>
          <div class="hp-actions">
            <el-button :disabled="!forms.cache.host" :loading="testing.cache" @click="testConnection('cache')">{{ $t('highPerformance.test') }}</el-button>
            <el-button :loading="saving.cache" type="primary" @click="save('cache')">{{ $t('highPerformance.save') }}</el-button>
          </div>
        </el-form>
      </el-card>

      <!-- 定时 -->
      <el-card class="hp-card" shadow="never">
        <template #header>
          <div class="hp-card-head">
            <span class="hp-card-title">{{ $t('highPerformance.job.title') }}</span>
            <el-tag size="small" effect="plain">{{ modeLabel(status?.effective.job) }}</el-tag>
          </div>
        </template>
        <p class="hp-desc">{{ $t('highPerformance.job.desc') }}</p>
        <el-form label-position="top" :model="forms.job" @submit.prevent>
          <el-form-item :label="$t('highPerformance.mode')">
            <el-radio-group v-model="forms.job.mode">
              <el-radio-button value="local">{{ $t('highPerformance.job.internal') }}</el-radio-button>
              <el-radio-button value="xxl">XXL-JOB</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <template v-if="forms.job.mode === 'xxl'">
            <el-form-item :error="err('job', 'adminAddresses')" :label="$t('highPerformance.job.adminAddresses')" :required="forms.job.mode === 'xxl'">
              <el-input v-model="forms.job.adminAddresses" placeholder="http://xxl-job.example.com:8080/xxl-job-admin" />
            </el-form-item>
            <div class="hp-row">
              <el-form-item :error="err('job', 'adminUser')" :label="$t('highPerformance.job.adminUser')">
                <el-input v-model="forms.job.adminUser" autocomplete="off" />
              </el-form-item>
              <el-form-item :error="err('job', 'adminPassword')" :label="$t('highPerformance.job.adminPassword')">
                <SecretField v-model="forms.job.adminPassword" :configured="!!status?.saved.job.configured.adminPassword" />
              </el-form-item>
            </div>
            <el-form-item :error="err('job', 'accessToken')" label="AccessToken">
              <SecretField v-model="forms.job.accessToken" :configured="!!status?.saved.job.configured.accessToken" />
            </el-form-item>
            <div class="hp-row">
              <el-form-item :error="err('job', 'executorIp')" :label="$t('highPerformance.job.executorIp')">
                <el-input v-model="forms.job.executorIp" :placeholder="$t('highPerformance.job.executorIpHint')" />
              </el-form-item>
              <el-form-item :error="err('job', 'executorPort')" :label="$t('highPerformance.job.executorPort')">
                <el-input-number v-model="forms.job.executorPort" controls-position="right" :max="65535" :min="1" />
              </el-form-item>
              <el-form-item :error="err('job', 'groupId')" label="groupId">
                <el-input-number v-model="forms.job.groupId" controls-position="right" :min="1" />
              </el-form-item>
              <el-form-item :error="err('job', 'appname')" label="appname">
                <el-input v-model="forms.job.appname" placeholder="callfans-lite" />
              </el-form-item>
            </div>
            <el-alert v-if="jobNeedsConfirm" class="hp-warn" :closable="false" show-icon type="warning" :title="jobWarningText" />
            <el-checkbox v-if="jobNeedsConfirm" v-model="jobConfirmed" class="hp-confirm">{{ $t('highPerformance.job.confirmCheck') }}</el-checkbox>
            <el-alert v-else-if="status?.saved.job.warning" class="hp-warn" :closable="false" show-icon type="warning" :title="status.saved.job.warning" />
          </template>
          <div v-if="testResult.job" class="hp-test">
            <el-alert :closable="false" show-icon :title="`${testResult.job.message}（${testResult.job.elapsedMs} ms）`" :type="testResult.job.ok ? 'success' : 'error'">
              {{ testResult.job.detail }}
            </el-alert>
          </div>
          <div class="hp-actions">
            <el-button :disabled="!forms.job.adminAddresses" :loading="testing.job" @click="testConnection('job')">{{ $t('highPerformance.test') }}</el-button>
            <el-button :disabled="jobNeedsConfirm && !jobConfirmed" :loading="saving.job" type="primary" @click="save('job')">{{ $t('highPerformance.save') }}</el-button>
          </div>
        </el-form>
      </el-card>

      <!-- 存储 -->
      <el-card class="hp-card" shadow="never">
        <template #header>
          <div class="hp-card-head">
            <span class="hp-card-title">{{ $t('highPerformance.storage.title') }}</span>
          </div>
        </template>
        <p class="hp-desc">{{ $t('highPerformance.storage.desc') }}</p>
        <el-form label-position="top" :model="forms.storage" @submit.prevent>
          <el-form-item :label="$t('highPerformance.mode')">
            <el-radio-group disabled :model-value="status?.saved.storage.mode ?? 'local'">
              <el-radio-button value="local">{{ $t('highPerformance.storage.internal') }}</el-radio-button>
              <el-radio-button value="minio">{{ $t('highPerformance.storage.external') }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :error="err('storage', 'endpoint')" :label="$t('highPerformance.storage.endpoint')">
            <el-input v-model="forms.storage.endpoint" placeholder="http://minio.example.com:9000" />
          </el-form-item>
          <div class="hp-row">
            <el-form-item :error="err('storage', 'accessKey')" label="accessKey">
              <el-input v-model="forms.storage.accessKey" autocomplete="off" />
            </el-form-item>
            <el-form-item :error="err('storage', 'secretKey')" label="secretKey">
              <SecretField v-model="forms.storage.secretKey" :configured="!!status?.saved.storage.configured.secretKey" />
            </el-form-item>
            <el-form-item :error="err('storage', 'bucketPrefix')" :label="$t('highPerformance.storage.bucketPrefix')">
              <el-input v-model="forms.storage.bucketPrefix" placeholder="callfans" />
            </el-form-item>
          </div>
          <div v-if="testResult.storage" class="hp-test">
            <el-alert :closable="false" show-icon :title="`${testResult.storage.message}（${testResult.storage.elapsedMs} ms）`" :type="testResult.storage.ok ? 'success' : 'error'">
              {{ testResult.storage.detail }}
            </el-alert>
          </div>
          <div class="hp-actions">
            <el-button :loading="testing.storage" @click="testConnection('storage')">{{ $t('highPerformance.test') }}</el-button>
            <el-button :loading="saving.storage" type="primary" @click="save('storage')">{{ $t('highPerformance.saveInfoOnly') }}</el-button>
          </div>
        </el-form>
      </el-card>

      <!-- 数据库 -->
      <el-card class="hp-card" shadow="never">
        <template #header>
          <div class="hp-card-head">
            <span class="hp-card-title">{{ $t('highPerformance.db.title') }}</span>
          </div>
        </template>
        <p class="hp-desc">{{ $t('highPerformance.db.desc') }}</p>
        <el-form label-position="top" :model="forms.db" @submit.prevent>
          <el-form-item :label="$t('highPerformance.mode')">
            <el-radio-group disabled :model-value="status?.saved.db.mode ?? 'sqlite'">
              <el-radio-button value="sqlite">{{ $t('highPerformance.db.internal') }}</el-radio-button>
              <el-radio-button value="mysql">{{ $t('highPerformance.db.external') }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <div class="hp-row">
            <el-form-item :error="err('db', 'host')" :label="$t('highPerformance.db.host')">
              <el-input v-model="forms.db.host" placeholder="mysql.example.com" />
            </el-form-item>
            <el-form-item :error="err('db', 'port')" :label="$t('highPerformance.db.port')">
              <el-input-number v-model="forms.db.port" controls-position="right" :max="65535" :min="1" />
            </el-form-item>
          </div>
          <div class="hp-row">
            <el-form-item :error="err('db', 'username')" :label="$t('highPerformance.db.username')">
              <el-input v-model="forms.db.username" autocomplete="off" />
            </el-form-item>
            <el-form-item :error="err('db', 'password')" :label="$t('highPerformance.db.password')">
              <SecretField v-model="forms.db.password" :configured="!!status?.saved.db.configured.password" />
            </el-form-item>
          </div>
          <div class="hp-row">
            <el-form-item :error="err('db', 'dbStandard')" label="standard">
              <el-input v-model="forms.db.dbStandard" />
            </el-form-item>
            <el-form-item :error="err('db', 'dbGateway')" label="gateway">
              <el-input v-model="forms.db.dbGateway" />
            </el-form-item>
            <el-form-item :error="err('db', 'dbRx')" label="rx">
              <el-input v-model="forms.db.dbRx" />
            </el-form-item>
          </div>
          <div v-if="testResult.db" class="hp-test">
            <el-alert :closable="false" show-icon :title="`${testResult.db.message}（${testResult.db.elapsedMs} ms）`" :type="testResult.db.ok ? 'success' : 'error'">
              {{ testResult.db.detail }}
            </el-alert>
          </div>
          <div class="hp-actions">
            <el-button :loading="testing.db" @click="testConnection('db')">{{ $t('highPerformance.test') }}</el-button>
            <el-button :loading="saving.db" type="primary" @click="save('db')">{{ $t('highPerformance.saveInfoOnly') }}</el-button>
          </div>
        </el-form>
      </el-card>
    </div>

    <!-- 数据迁移向导 -->
    <MigrationWizard :db-host="status?.saved.db.host" :storage-endpoint="status?.saved.storage.endpoint" @restart="restartViaShell" />

    <!-- 底部操作 -->
    <div class="hp-footer">
      <span v-if="dirtyCacheOrJob" class="hp-footer-hint">{{ $t('highPerformance.unsaved') }}</span>
      <el-button :disabled="!rollbackEnabled" @click="rollbackToStandard">{{ $t('highPerformance.rollback.btn') }}</el-button>
      <el-button :disabled="!applyEnabled" type="primary" @click="applyAndRestart">{{ $t('highPerformance.apply.btn') }}</el-button>
    </div>

    <!-- 重启遮罩 -->
    <div v-if="restarting" class="hp-mask">
      <div class="hp-mask-box">
        <el-icon class="is-loading" :size="32"><Loading /></el-icon>
        <div class="hp-mask-text">{{ restartText }}</div>
        <div class="hp-mask-sub">{{ $t('highPerformance.restarting.elapsed', { n: restartElapsed }) }}</div>
        <el-progress :indeterminate="true" :percentage="100" :show-text="false" :stroke-width="6" />
      </div>
    </div>
  </div>
</template>

<style scoped>
.hp {
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 100%;
  min-width: 0;
}
.hp-status {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.hp-status-main {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.hp-status-title {
  font-weight: 600;
}
.hp-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 460px), 1fr));
  gap: 12px;
  align-items: start;
  min-width: 0;
}
.hp-card {
  min-width: 0;
}
.hp-card-head {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}
.hp-card-title {
  font-weight: 600;
}
.hp-desc {
  margin: 0 0 12px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.hp-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 0 12px;
}
.hp-row :deep(.el-input-number) {
  width: 100%;
}
.hp-actions {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 12px;
}
.hp-test,
.hp-warn,
.hp-confirm {
  margin-top: 8px;
}
.hp-switch-btn {
  margin-left: 12px;
}
.hp-footer {
  position: sticky;
  bottom: 0;
  z-index: 5;
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: flex-end;
  padding: 12px 16px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}
.hp-footer-hint {
  margin-right: auto;
  font-size: 12px;
  color: var(--el-color-warning);
}
.hp-mask {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: grid;
  place-items: center;
  background: rgb(0 0 0 / 45%);
}
.hp-mask-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
  align-items: center;
  width: min(90vw, 360px);
  padding: 24px;
  background: var(--el-bg-color);
  border-radius: 10px;
}
.hp-mask-box :deep(.el-progress) {
  width: 100%;
}
.hp-mask-text {
  font-weight: 600;
}
.hp-mask-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
