<script lang="ts" setup>
/**
 * 云机平台设置：开放平台地址、AK/SK、ADB 通道开关。
 * 凭据只保存在本机 ~/.callfans/config/cloud.json（0600），SK 保存后不再回显；保存后需重启后端才生效。
 */
import type { CloudSettings, CloudTestResult } from '#/api/core/lite-switch';

import { onMounted, reactive, ref } from 'vue';

import { ElMessage, ElMessageBox } from 'element-plus';

import {
  getCallfansDesktop,
  getCloudSettings,
  saveCloudSettings,
  testCloudSettings,
} from '#/api/core/lite-switch';

const loading = ref(false);
const saving = ref(false);
const testing = ref(false);
const restarting = ref(false);
const settings = ref<CloudSettings | null>(null);
const testResult = ref<CloudTestResult | null>(null);

/** accessKey / secretKey 留空 = 不修改已保存的值 */
const form = reactive({ accessKey: '', adbEnabled: false, baseUrl: '', secretKey: '' });

async function load() {
  loading.value = true;
  try {
    const s = await getCloudSettings();
    settings.value = s;
    form.baseUrl = s.baseUrl;
    form.adbEnabled = s.adbEnabled;
    form.accessKey = '';
    form.secretKey = '';
  } catch {
    settings.value = null;
  } finally {
    loading.value = false;
  }
}

function payload() {
  return {
    accessKey: form.accessKey.trim(),
    adbEnabled: form.adbEnabled,
    baseUrl: form.baseUrl.trim(),
    secretKey: form.secretKey.trim(),
  };
}

async function onTest() {
  testing.value = true;
  testResult.value = null;
  try {
    testResult.value = await testCloudSettings(payload());
  } catch {
    // 业务错误由请求拦截器弹出
  } finally {
    testing.value = false;
  }
}

async function onSave() {
  saving.value = true;
  try {
    settings.value = await saveCloudSettings(payload());
    form.accessKey = '';
    form.secretKey = '';
    ElMessage.success('已保存，重启后生效');
    if (settings.value?.pendingRestart) await askRestart();
  } catch {
    // 业务错误由请求拦截器弹出
  } finally {
    saving.value = false;
  }
}

async function askRestart() {
  const desktop = getCallfansDesktop();
  if (!desktop) {
    ElMessageBox.alert('请关闭并重新打开应用，新配置才会生效。', '云机平台', { type: 'info' });
    return;
  }
  try {
    await ElMessageBox.confirm('配置要重启后端才生效（约 10～30 秒，期间页面会刷新）。现在重启吗？', '云机平台', {
      cancelButtonText: '稍后',
      confirmButtonText: '现在重启',
      type: 'warning',
    });
  } catch {
    return;
  }
  restarting.value = true;
  try {
    const r = await desktop.restartBackend();
    if (!r?.ok) throw new Error(r?.error || 'restart failed');
  } catch {
    ElMessage.error('重启失败，请关闭并重新打开应用');
  } finally {
    restarting.value = false;
  }
}

onMounted(load);
</script>

<template>
  <el-card v-loading="loading || restarting" class="hp-card" shadow="never">
    <template #header>
      <div class="hp-card-head">
        <span class="hp-card-title">云机平台</span>
        <el-tag
          v-if="settings"
          effect="plain"
          size="small"
          :type="settings.runningConfigured ? 'success' : 'info'"
        >
          {{ settings.runningConfigured ? '已接入' : '未接入' }}
        </el-tag>
      </div>
    </template>
    <p class="hp-desc">
      接入云机开放平台后，设备类型为云机的设备才能投屏、配置代理、开启 ADB 通道。凭据只保存在本机，不会出现在安装包或日志里。
    </p>
    <el-alert
      v-if="settings?.fileState === 'INSECURE'"
      :closable="false"
      show-icon
      title="配置文件权限过宽，已拒绝使用：请执行 chmod 600 ~/.callfans/config/cloud.json，或在这里重新保存。"
      type="error"
    />
    <el-alert
      v-if="settings?.fileState === 'CORRUPT'"
      :closable="false"
      show-icon
      title="配置文件无法解析，已忽略。重新填写并保存即可覆盖。"
      type="error"
    />
    <el-alert
      v-if="settings?.pendingRestart"
      :closable="false"
      show-icon
      title="已保存的配置还没生效，需要重启后端。"
      type="warning"
    />
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="开放平台地址">
        <el-input v-model="form.baseUrl" placeholder="https://openapi.vmaos.com" />
      </el-form-item>
      <el-form-item label="AK（访问密钥）">
        <el-input
          v-model="form.accessKey"
          autocomplete="off"
          :placeholder="settings?.accessKey ? `已配置：${settings.accessKey}（留空表示不修改）` : '24 位字符'"
        />
      </el-form-item>
      <el-form-item label="SK（私钥）">
        <el-input
          v-model="form.secretKey"
          autocomplete="new-password"
          :placeholder="settings?.secretConfigured ? '已配置（留空表示不修改）' : '43 位 Base64URL 字符串'"
          show-password
          type="password"
        />
      </el-form-item>
      <el-form-item label="ADB 通道">
        <el-switch v-model="form.adbEnabled" active-text="开启" inactive-text="关闭" inline-prompt />
        <span class="cp-hint">开启后，云机会通过 SSH 隧道映射成本机 adb 设备，并每分钟保活。需要先填好 AK/SK。</span>
      </el-form-item>
    </el-form>
    <el-alert
      v-if="testResult"
      :closable="false"
      show-icon
      :title="testResult.message"
      :type="testResult.ok ? 'success' : 'error'"
    />
    <div class="cp-actions">
      <el-button :loading="testing" @click="onTest">测试连接</el-button>
      <el-button :loading="saving" type="primary" @click="onSave">保存</el-button>
    </div>
  </el-card>
</template>

<style scoped>
.cp-hint {
  margin-left: 12px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.cp-actions {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
