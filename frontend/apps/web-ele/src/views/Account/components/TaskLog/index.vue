<script setup lang="ts">
import { nextTick, ref } from 'vue';

import { $t } from '@vben/locales';

import LegacyTaskLog from './LegacyTaskLog.vue';

const visible = ref(false);
const legacyTaskLogRef = ref<InstanceType<typeof LegacyTaskLog>>();

function open() {
  visible.value = true;
}

function close() {
  visible.value = false;
}

async function onDrawerOpened() {
  await nextTick();
  legacyTaskLogRef.value?.recalculateLayout?.();
}

defineExpose({ open });
</script>

<template>
  <el-drawer
    v-model="visible"
    class="account-task-log-drawer"
    :title="$t('account.taskLog.title')"
    size="85%"
    destroy-on-close
    @close="close"
    @opened="onDrawerOpened"
  >
    <LegacyTaskLog ref="legacyTaskLogRef" />
  </el-drawer>
</template>

<style>
/* drawer 挂载到 body，需全局类名 */
.account-task-log-drawer.el-drawer {
  display: flex;
  flex-direction: column;
}

.account-task-log-drawer .el-drawer__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden !important;
  padding: 12px 16px;
  box-sizing: border-box;
}
</style>

