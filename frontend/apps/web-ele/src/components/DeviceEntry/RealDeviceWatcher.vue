<script lang="ts" setup>
/**
 * 真机接入提示：adb 检测到新手机时弹出通知，询问是否录入平台。
 * 点「录入平台」立即写入；点「暂不录入」在拔出重插前不再提示。同一批设备只弹一次。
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
/** 已经提示过的设备集合；设备变化（新增/拔掉）后重新提示 */
let prompted = '';
let running = false;
let stopped = false;

async function check() {
  if (running || stopped || document.visibilityState === 'hidden') return;
  running = true;
  try {
    const r = await fetchRealDevices();
    const pending = r.pending;
    if (pending.length === 0) {
      prompted = '';
      return;
    }
    const serials = pending.map((p) => p.serial).sort();
    const sig = serials.join(',');
    if (sig === prompted) return;
    prompted = sig;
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
    duration: 0,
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
                prompted = '';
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
                prompted = '';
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
