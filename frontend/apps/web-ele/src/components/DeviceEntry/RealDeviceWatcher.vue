<script lang="ts" setup>
/**
 * 真机接入提示：adb 检测到新手机时弹出通知，询问是否录入平台。
 * 点「录入平台」立即写入；点「暂不录入」在拔出重插前不再提示。
 * 每次打开 Lite（一个窗口会话）只提醒一次，不点也不会反复弹；重新打开后会再提醒。
 */
import { h, onMounted, onUnmounted } from 'vue';

import { $t } from '@vben/locales';

import { ElButton, ElMessage, ElNotification } from 'element-plus';

import {
  acceptRealDevices,
  fetchRealDevices,
  ignoreRealDevices,
} from '#/api/core/device-entry';

let timer: ReturnType<typeof setInterval> | undefined;
let running = false;
let stopped = false;

/** 本次打开 Lite 是否已经提醒过；sessionStorage 在窗口关闭后清空，重新打开 Lite 会再提醒一次 */
const REMINDED_KEY = 'callfans.lite.real-device-reminded';
let remindedFallback = false;

function remindedThisLaunch() {
  if (remindedFallback) return true;
  try {
    return sessionStorage.getItem(REMINDED_KEY) === '1';
  } catch {
    return false;
  }
}

function markReminded() {
  remindedFallback = true;
  try {
    sessionStorage.setItem(REMINDED_KEY, '1');
  } catch {
    // 存储不可用时退化为本次页面生命周期内只弹一次
  }
}

async function check() {
  if (running || stopped || document.visibilityState === 'hidden') return;
  running = true;
  try {
    const r = await fetchRealDevices();
    const pending = r.pending;
    if (pending.length === 0 || remindedThisLaunch()) return;
    markReminded();
    notify(
      pending.map((p) => p.serial),
      pending[0]?.name || pending[0]?.serial || '',
    );
  } catch {
    // 接口不可用（例如后端还在启动）时静默重试；401 由拦截器处理
  } finally {
    running = false;
  }
}

function notify(serials: string[], name: string) {
  const text =
    $t('deviceEntry.real.detectedDesc', {
      name: name || serials[0],
      serial: serials[0],
    }) + (serials.length > 1 ? ` (+${serials.length - 1})` : '');
  const n = ElNotification({
    // 只提醒一次，未操作时自动收起，避免长期停留
    duration: 15_000,
    message: h('div', [
      h('p', { style: 'margin:0 0 8px' }, text),
      h('div', { style: 'display:flex;gap:8px' }, [
        h(
          ElButton,
          {
            size: 'small',
            type: 'primary',
            onClick: async () => {
              n.close();
              try {
                const r = await acceptRealDevices(serials);
                ElMessage.success(
                  $t('deviceEntry.real.accepted', { count: r.recorded }),
                );
              } catch {
                // 失败不自动重复弹窗；用户可在「设备录入 · 真机」页面重试
              }
            },
          },
          () => $t('deviceEntry.real.acceptAll'),
        ),
        h(
          ElButton,
          {
            size: 'small',
            onClick: async () => {
              n.close();
              try {
                await ignoreRealDevices(serials);
              } catch {
                // 忽略失败时不再重复弹窗
              }
            },
          },
          () => $t('deviceEntry.real.later'),
        ),
      ]),
    ]),
    title: $t('deviceEntry.real.detectedTitle'),
    type: 'info',
  });
}

function onVisible() {
  if (document.visibilityState === 'visible') void check();
}

onMounted(() => {
  void check();
  timer = setInterval(() => void check(), 10_000);
  document.addEventListener('visibilitychange', onVisible);
});

onUnmounted(() => {
  stopped = true;
  if (timer) clearInterval(timer);
  document.removeEventListener('visibilitychange', onVisible);
});
</script>

<template><span style="display: none"></span></template>
