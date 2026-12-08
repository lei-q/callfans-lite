<script lang="ts" setup>
/** 应用更新：显示当前版本，手动检测、下载；下载后会在没有任务执行时安装。每天自动检测一次。 */
import type { AppUpdateState } from '#/api/core/app-update';

import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { getUpdateBridge } from '#/api/core/app-update';

const bridge = getUpdateBridge();
const st = ref<AppUpdateState | null>(null);
let off: (() => void) | undefined;

const lastCheck = computed(() =>
  st.value?.lastCheck ? new Date(st.value.lastCheck).toLocaleString() : '—',
);
const busy = computed(() =>
  ['checking', 'downloading', 'installing'].includes(st.value?.status ?? ''),
);

async function check() {
  st.value = (await bridge?.checkUpdate()) ?? st.value;
  if (st.value?.status === 'idle') ElMessage.success($t('appUpdate.upToDate'));
}

async function download() {
  st.value = (await bridge?.downloadUpdate()) ?? st.value;
}

async function installNow() {
  const r = await bridge?.installUpdateNow();
  if (r && !r.ok)
    ElMessage.warning(
      r.reason === 'busy'
        ? $t('appUpdate.busy')
        : $t('appUpdate.installFailed'),
    );
}

onMounted(async () => {
  if (!bridge) return;
  off = bridge.onUpdateState((s) => (st.value = s));
  st.value = await bridge.getUpdateState().catch(() => null);
});
onBeforeUnmount(() => off?.());
</script>

<template>
  <el-card
    v-if="bridge"
    class="hp-card"
    shadow="never"
    data-testid="app-update-card"
  >
    <template #header>
      <div class="hp-card-head">
        <span class="hp-card-title">{{ $t('appUpdate.title') }}</span>
        <el-tag v-if="st?.status === 'available'" type="warning" size="small">
          {{ $t('appUpdate.hasNew', { version: st.latest }) }}
        </el-tag>
      </div>
    </template>
    <p class="hp-desc">{{ $t('appUpdate.desc') }}</p>
    <el-descriptions :column="1" size="small" border>
      <el-descriptions-item :label="$t('appUpdate.current')">
        {{ st?.current }}
      </el-descriptions-item>
      <el-descriptions-item :label="$t('appUpdate.lastCheck')">
        {{ lastCheck }}
      </el-descriptions-item>
    </el-descriptions>
    <el-alert
      v-if="st?.status === 'error'"
      :closable="false"
      show-icon
      type="error"
      :title="st.error"
      style="margin-top: 8px"
    />
    <el-alert
      v-if="st && !st.supported"
      :closable="false"
      show-icon
      type="info"
      :title="$t('appUpdate.unsupported')"
      style="margin-top: 8px"
    />
    <div v-if="st?.status === 'available'" class="au-notes">
      <strong>{{ $t('appUpdate.notes') }}</strong>
      <pre>{{ st.notes || '—' }}</pre>
    </div>
    <el-progress
      v-if="st?.status === 'downloading'"
      :percentage="st.progress"
      style="margin-top: 8px"
    />
    <el-alert
      v-if="st?.status === 'downloaded'"
      :closable="false"
      show-icon
      type="success"
      :title="$t('appUpdate.downloadedWaiting', { version: st.latest })"
      style="margin-top: 8px"
    />
    <div class="au-actions">
      <el-button
        :loading="st?.status === 'checking'"
        :disabled="busy"
        data-testid="au-check"
        @click="check"
      >
        {{ $t('appUpdate.check') }}
      </el-button>
      <el-button
        v-if="st?.status === 'available'"
        type="primary"
        data-testid="au-download"
        @click="download"
      >
        {{ $t('appUpdate.download') }}
      </el-button>
      <el-button
        v-if="st?.status === 'downloaded'"
        type="primary"
        data-testid="au-install"
        @click="installNow"
      >
        {{ $t('appUpdate.installNow') }}
      </el-button>
    </div>
  </el-card>
</template>

<style scoped>
.au-actions {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}
.au-notes {
  margin-top: 8px;
  font-size: 13px;
}
.au-notes pre {
  max-height: 140px;
  margin: 4px 0 0;
  overflow: auto;
  white-space: pre-wrap;
}
</style>
