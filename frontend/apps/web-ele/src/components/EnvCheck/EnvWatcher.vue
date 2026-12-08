<script lang="ts" setup>
/**
 * 登录进应用后检测一次运行环境：安装包里不带 adb / Appium，缺必需项时弹出提示并引导安装。
 * 同一组缺失项选了「不再提醒」就不再弹（缺失项变化后会再提醒）；设置里的「运行环境」卡片随时可查看。
 */
import type { EnvCheck } from '#/api/core/env-check';

import { h, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElButton, ElNotification } from 'element-plus';

import { checkEnv } from '#/api/core/env-check';

import EnvCheckPanel from './EnvCheckPanel.vue';

const SNOOZE_KEY = 'callfans.env.snoozed';
const open = ref(false);

onMounted(async () => {
  let r: EnvCheck;
  try {
    r = await checkEnv();
  } catch {
    return;
  }
  const missing = r.missingRequired;
  if (missing.length === 0) return;
  const sig = [...missing].sort().join(',');
  if (localStorage.getItem(SNOOZE_KEY) === sig) return;
  const names = r.items
    .filter((i) => missing.includes(i.key))
    .map((i) => i.name)
    .join('、');
  const n = ElNotification({
    duration: 0,
    message: h('div', [
      h(
        'p',
        { style: 'margin:0 0 8px' },
        $t('envCheck.missingDesc', { names }),
      ),
      h('div', { style: 'display:flex;gap:8px' }, [
        h(
          ElButton,
          {
            size: 'small',
            type: 'primary',
            onClick: () => {
              n.close();
              open.value = true;
            },
          },
          () => $t('envCheck.goInstall'),
        ),
        h(
          ElButton,
          {
            size: 'small',
            onClick: () => {
              n.close();
              localStorage.setItem(SNOOZE_KEY, sig);
            },
          },
          () => $t('envCheck.snooze'),
        ),
      ]),
    ]),
    title: $t('envCheck.missingTitle'),
    type: 'warning',
  });
});
</script>

<template>
  <el-dialog
    v-model="open"
    :title="$t('envCheck.title')"
    width="560px"
    append-to-body
    destroy-on-close
  >
    <EnvCheckPanel />
  </el-dialog>
</template>
