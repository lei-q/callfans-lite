<script lang="ts" setup>
import { AuthPageLayout } from '@vben/layouts';
</script>

<template>
  <AuthPageLayout
    app-name=""
    :copyright="false"
    logo=""
    :toolbarList="['color',  'layout', 'theme']"
    :page-description="$t('authentication.pageDesc')"
    page-title=""
  >
    <!-- 自定义工具栏 -->
    <!-- <template #toolbar></template> -->
  </AuthPageLayout>
</template>
