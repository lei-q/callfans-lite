<template>
  <div class="task_box">
    <div class="header">
      <span>{{ $t('projectionMatrix.taskList.title') }}</span>
      <div>
        <span class="active del" @click="clearTaskList">{{ $t('projectionMatrix.taskList.clearTaskList') }}</span>
        <span class="active" @click="getCacheQuery">{{ $t('projectionMatrix.taskList.refresh') }}</span>
      </div>
    </div>

    <el-table class="grid_box" :data="taskLogs" row-key="randomId" height="225" v-loading="loading">
      <el-table-column v-for="item in tableColumns" :key="item.dataIndex" :prop="item.dataIndex" :label="item.title" />
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';
import { useProjectionMatrixStore } from '#/store';

import { columns } from './config.js';

const loading = ref(false);
const projectionStore = useProjectionMatrixStore();

const taskLogs = computed(() => projectionStore.taskLogs);
const tableColumns = computed(() => columns((...args: any[]) => $t(...args)));

onMounted(() => {
  getCacheQuery();
});

async function getCacheQuery() {
  loading.value = true;
  await projectionStore.getCacheQuery();
  loading.value = false;
}

async function clearTaskList() {
  loading.value = true;
  await projectionStore.delCacheQuery();
  loading.value = false;
}
</script>

<style lang="less" scoped>
.task_box {
  .header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: 5px;
    .active {
      color: #1890ff;
      cursor: pointer;
      &.del {
        color: #da1e28;
      }
    }
    .active + .active {
      margin-left: 20px;
    }
  }
}
</style>
