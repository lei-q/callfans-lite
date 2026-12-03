<script lang="ts" setup>
import { computed } from 'vue';

import { useElementPlusDesignTokens } from '@vben/hooks';
import { ElConfigProvider } from 'element-plus';
import en from 'element-plus/es/locale/lang/en';
import th from 'element-plus/es/locale/lang/th';
import vi from 'element-plus/es/locale/lang/vi';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import zhTw from 'element-plus/es/locale/lang/zh-tw';
import { usePreferences } from '@vben/preferences';

defineOptions({ name: 'App' });

/** 与 callfans-platform-admin 一致：把 Vben 主题变量同步到 Element Plus，避免暗色模式下输入框等仍使用默认浅色填充 */
useElementPlusDesignTokens();

const { locale } = usePreferences();

/** Element Plus 组件（分页、日期等）与界面语言一致 */
const elementLocale = computed(() => {
  const l = locale.value;
  if (l === 'zh-CN') return zhCn;
  if (l === 'zh-TW') return zhTw;
  if (l === 'th-TH') return th;
  if (l === 'vi-VN') return vi;
  return en;
});
</script>

<template>
  <ElConfigProvider :locale="elementLocale">
    <RouterView />
  </ElConfigProvider>
</template>
