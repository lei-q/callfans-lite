<script lang="ts" setup>
/** 顶栏的 AI 机器人入口：点击打开右侧抽屉里的聊天面板（全局可用）。 */
import { ref } from 'vue';
import { useRouter } from 'vue-router';

import { $t } from '@vben/locales';

import { ChatDotRound } from '@element-plus/icons-vue';

import AiBotChat from './AiBotChat.vue';

const open = ref(false);
const router = useRouter();

function openSettings() {
  open.value = false;
  // 模型配置在「设置 → 高性能设置」页面里（AI 模型卡片）
  void router
    .push({ path: '/applicationSystem/highPerformance' })
    .catch(() => {});
}
</script>

<template>
  <el-tooltip :content="$t('aiBot.title')" placement="bottom">
    <button
      type="button"
      class="ai-bot-entry"
      :aria-label="$t('aiBot.title')"
      data-testid="ai-bot-entry"
      @click="open = true"
    >
      <el-icon :size="16"><ChatDotRound /></el-icon>
    </button>
  </el-tooltip>
  <el-drawer
    v-model="open"
    :title="$t('aiBot.title')"
    direction="rtl"
    size="420px"
    append-to-body
    destroy-on-close
  >
    <AiBotChat @open-settings="openSettings" />
  </el-drawer>
</template>

<style scoped>
.ai-bot-entry {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 2rem;
  height: 2rem;
  margin-right: 0.25rem;
  padding: 0;
  border: 0;
  border-radius: 9999px;
  background: transparent;
  cursor: pointer;
  color: inherit;
}
.ai-bot-entry:hover {
  background: var(--el-fill-color-light);
}
</style>
