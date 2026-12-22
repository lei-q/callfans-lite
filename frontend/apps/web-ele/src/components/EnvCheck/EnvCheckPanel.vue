<script lang="ts" setup>
/** 运行环境面板：列出 adb / Node.js / Appium / Python 是否就绪；缺的给「下载安装」（adb、Node.js、Appium、Python）或下载指引。 */
import type { EnvCheck, EnvItem, EnvJob } from '#/api/core/env-check';

import { onBeforeUnmount, onMounted, reactive, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage, ElMessageBox } from 'element-plus';

import { checkEnv, envInstallStatus, installEnv } from '#/api/core/env-check';

const emit = defineEmits<{ checked: [EnvCheck] }>();

const loading = ref(false);
const data = ref<EnvCheck | null>(null);
const jobs = reactive<Record<string, EnvJob>>({});
const restartNeeded = ref(false);
const timers: Record<string, ReturnType<typeof setInterval>> = {};
/** 下载源（Python / Node.js）：国内镜像（默认）/ 官方源；下载过慢可切换 */
const pythonSource = ref<'mirror' | 'official'>('mirror');

async function load() {
  loading.value = true;
  try {
    data.value = await checkEnv();
    emit('checked', data.value);
  } catch {
    data.value = null;
  } finally {
    loading.value = false;
  }
}

function poll(key: string) {
  clearInterval(timers[key]);
  timers[key] = setInterval(async () => {
    try {
      const j = await envInstallStatus(key);
      jobs[key] = j;
      if (j.state !== 'running') {
        clearInterval(timers[key]);
        if (j.state === 'done') {
          if (j.restartRequired) {
            restartNeeded.value = true;
            void ElMessageBox.alert(
              $t('envCheck.restartRequired'),
              $t('envCheck.restartTitle'),
              {
                confirmButtonText: $t('envCheck.restartConfirm'),
                type: 'warning',
              },
            ).catch(() => {});
          } else {
            ElMessage.success($t('envCheck.installed'));
          }
        }
        await load();
      }
    } catch {
      clearInterval(timers[key]);
    }
  }, 1500);
}

async function install(it: EnvItem) {
  try {
    jobs[it.key] =
      it.key === 'python' || it.key === 'node'
        ? await installEnv(it.key, pythonSource.value)
        : await installEnv(it.key);
    poll(it.key);
  } catch {
    // 业务错误由请求拦截器弹出
  }
}

function openUrl(url: string) {
  window.open(url, '_blank', 'noopener');
}

onMounted(load);
onBeforeUnmount(() => Object.values(timers).forEach((t) => clearInterval(t)));
defineExpose({ load });
</script>

<template>
  <div v-loading="loading" class="env-panel" data-testid="env-panel">
    <div
      v-for="it in data?.items ?? []"
      :key="it.key"
      class="env-row"
      :data-testid="`env-${it.key}`"
    >
      <div class="env-head">
        <strong>{{ it.name }}</strong>
        <el-tag
          :type="it.installed ? 'success' : it.required ? 'danger' : 'info'"
          size="small"
        >
          {{ it.installed ? $t('envCheck.ok') : $t('envCheck.missing') }}
        </el-tag>
        <span v-if="it.version" class="env-sub">{{ it.version }}</span>
      </div>
      <div class="env-sub">{{ it.detail }}</div>
      <template v-if="!it.installed">
        <div class="env-guide">{{ it.guide }}</div>
        <div
          v-if="(it.key === 'python' || it.key === 'node') && it.canInstall"
          class="env-source"
          data-testid="env-source"
        >
          <span class="env-source-label">{{ $t('envCheck.sourceLabel') }}</span>
          <el-radio-group v-model="pythonSource" size="small">
            <el-radio-button value="mirror">
              {{ $t('envCheck.sourceMirror') }}
            </el-radio-button>
            <el-radio-button value="official">
              {{ $t('envCheck.sourceOfficial') }}
            </el-radio-button>
          </el-radio-group>
          <span class="env-sub">{{ $t('envCheck.sourceHint') }}</span>
        </div>
        <div class="env-actions">
          <el-button
            v-if="it.canInstall"
            type="primary"
            size="small"
            :loading="jobs[it.key]?.state === 'running'"
            data-testid="env-install"
            @click="install(it)"
          >
            {{ $t('envCheck.install') }}
          </el-button>
          <el-button
            size="small"
            data-testid="env-open"
            @click="openUrl(it.url)"
          >
            {{ $t('envCheck.openSite') }}
          </el-button>
        </div>
        <el-alert
          v-if="jobs[it.key]?.state === 'failed'"
          :closable="false"
          show-icon
          type="error"
          :title="jobs[it.key]?.message"
        />
        <pre v-if="jobs[it.key]?.log?.length" class="env-log">{{
          jobs[it.key]?.log.slice(-6).join('\n')
        }}</pre>
      </template>
    </div>
    <el-alert
      v-if="restartNeeded"
      :closable="false"
      class="env-restart-alert"
      data-testid="env-restart-required"
      show-icon
      :title="$t('envCheck.restartRequired')"
      type="warning"
    />
    <div class="env-actions">
      <el-button size="small" data-testid="env-recheck" @click="load">
        {{ $t('envCheck.recheck') }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.env-row {
  padding: 10px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.env-head {
  display: flex;
  gap: 8px;
  align-items: center;
}
.env-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  word-break: break-all;
}
.env-guide {
  margin-top: 4px;
  font-size: 13px;
}
.env-actions {
  display: flex;
  gap: 8px;
  margin-top: 8px;
}
.env-restart-alert {
  margin-top: 10px;
}
.env-source {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-top: 6px;
}
.env-source-label {
  font-size: 12px;
  color: var(--el-text-color-regular);
}
.env-log {
  max-height: 110px;
  margin: 6px 0 0;
  overflow: auto;
  font-size: 12px;
  white-space: pre-wrap;
  background: var(--el-fill-color-light);
  padding: 6px 8px;
  border-radius: 6px;
}
</style>
