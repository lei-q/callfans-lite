<script lang="ts" setup>
import { Page } from '@vben/common-ui';

import Groups from '#/views/Platform/pages/Groups.vue';

defineOptions({ name: 'DeviceGroupManage' });
</script>

<template><Page title="分组管理"><el-card shadow="never"><Groups /></el-card></Page></template>
