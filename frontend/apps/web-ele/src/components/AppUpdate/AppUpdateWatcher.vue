<script lang="ts" setup>
/**
 * 全局的更新提示：桌面外壳检测到新版本时弹一个通知（下载 / 忽略此版本 / 稍后）；
 * 下载完成后提示「将在没有任务执行时安装」。浏览器里打开（没有桌面外壳）时什么也不做。
 */
import type { AppUpdateState } from '#/api/core/app-update';

import { h, onBeforeUnmount, onMounted } from 'vue';

import { $t } from '@vben/locales';

import { ElButton, ElNotification } from 'element-plus';

import { getUpdateBridge } from '#/api/core/app-update';

let off: (() => void) | undefined;
let lastNotified = '';
let handle: undefined | { close: () => void };

function onState(s: AppUpdateState) {
  const bridge = getUpdateBridge();
  if (!bridge) return;
  if (s.status === 'available' && lastNotified !== `a:${s.latest}`) {
    lastNotified = `a:${s.latest}`;
    handle?.close();
    handle = ElNotification({
      duration: 0,
      title: $t('appUpdate.availableTitle', { version: s.latest }),
      message: h('div', [
        h(
          'p',
          { style: 'margin:0 0 8px' },
          $t('appUpdate.availableDesc', { current: s.current }),
        ),
        h('div', { style: 'display:flex;gap:8px' }, [
          h(
            ElButton,
            {
              size: 'small',
              type: 'primary',
              onClick: () => {
                handle?.close();
                void bridge.downloadUpdate();
              },
            },
            () => $t('appUpdate.download'),
          ),
          h(
            ElButton,
            {
              size: 'small',
              onClick: () => {
                handle?.close();
                void bridge.skipUpdate();
              },
            },
            () => $t('appUpdate.skip'),
          ),
        ]),
      ]),
      type: 'info',
    });
  } else if (s.status === 'downloaded' && lastNotified !== `d:${s.latest}`) {
    lastNotified = `d:${s.latest}`;
    ElNotification({
      duration: 8000,
      message: $t('appUpdate.downloadedDesc'),
      title: $t('appUpdate.downloadedTitle', { version: s.latest }),
      type: 'success',
    });
  } else if (
    s.status === 'error' &&
    s.error &&
    lastNotified !== `e:${s.error}`
  ) {
    lastNotified = `e:${s.error}`;
    ElNotification({
      duration: 6000,
      message: s.error,
      title: $t('appUpdate.title'),
      type: 'warning',
    });
  }
}

onMounted(async () => {
  const bridge = getUpdateBridge();
  if (!bridge) return;
  off = bridge.onUpdateState(onState);
  const s = await bridge.getUpdateState().catch(() => null);
  if (s) onState(s);
});
onBeforeUnmount(() => off?.());
</script>

<template><span v-show="false"></span></template>
