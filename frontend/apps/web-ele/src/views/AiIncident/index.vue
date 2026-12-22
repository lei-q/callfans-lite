<script lang="ts" setup>
/**
 * 前台（社媒菜单）独立入口：AI 异常处理，与后台（Platform 菜单）共用同一页面组件和数据接口。
 */
import { Page } from '@vben/common-ui';

import AiIncidentPage from '#/views/Platform/pages/system/AiIncident.vue';

defineOptions({ name: 'AiIncident' });
</script>

<template>
  <Page auto-content-height>
    <AiIncidentPage />
  </Page>
</template>
