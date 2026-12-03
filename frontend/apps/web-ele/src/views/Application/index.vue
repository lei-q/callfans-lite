<script lang="ts" setup>
import { Page } from '@vben/common-ui';

import Applications from '#/views/Platform/pages/Applications.vue';

defineOptions({ name: 'ApplicationList' });
</script>

<template><Page title="应用管理"><el-card shadow="never"><Applications /></el-card></Page></template>
