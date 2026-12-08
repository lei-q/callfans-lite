<script lang="ts" setup>
/** 设置里的「运行环境」卡片：adb / Node.js / Appium / Python 脚本环境的检测与安装引导。 */
import { $t } from '@vben/locales';

import EnvCheckPanel from '#/components/EnvCheck/EnvCheckPanel.vue';
</script>

<template>
  <el-card class="hp-card" shadow="never" data-testid="env-card">
    <template #header>
      <div class="hp-card-head">
        <span class="hp-card-title">{{ $t('envCheck.title') }}</span>
      </div>
    </template>
    <p class="hp-desc">{{ $t('envCheck.desc') }}</p>
    <EnvCheckPanel />
  </el-card>
</template>
