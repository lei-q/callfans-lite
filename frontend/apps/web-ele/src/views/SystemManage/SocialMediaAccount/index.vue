<script lang="ts" setup>
import { Page } from '@vben/common-ui';

import Accounts from '#/views/Platform/pages/Accounts.vue';

defineOptions({ name: 'SystemSocialMediaAccount' });
</script>

<template><Page title="社媒账号管理"><el-card shadow="never"><Accounts /></el-card></Page></template>
