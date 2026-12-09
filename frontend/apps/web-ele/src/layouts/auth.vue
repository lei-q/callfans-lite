<script lang="ts" setup>
import { AuthPageLayout } from '@vben/layouts';

import logo from '#/assets/image/svg/callfans_icon.svg';
</script>

<template>
  <AuthPageLayout
    app-name="CallFans Lite"
    :copyright="false"
    :logo="logo"
    :toolbar-list="['color', 'layout', 'theme']"
    :page-description="$t('authentication.pageDesc')"
    page-title=""
  >
    <!-- 自定义工具栏 -->
    <!-- <template #toolbar></template> -->
  </AuthPageLayout>
</template>
