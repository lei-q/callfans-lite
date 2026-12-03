<script setup lang="ts">
import { ref } from 'vue';

import { $t } from '@vben/locales';

const visible = ref(false);
const options = ref<Record<string, any>[]>([]);
const list = ref<Record<string, any>[]>([]);
const allInfoList = ref<Record<string, any>[]>([]);
const tempVariable = ref('');

function open(params: Record<string, any>) {
  const relationships = params.relationships || [];
  const parsed = relationships.map((el: Record<string, any>) => {
    const parts = String(el.targetValue || '').split('/');
    return {
      ...el,
      account: parts[0] || '',
      ip: parts[1] || '',
    };
  });
  allInfoList.value = parsed;
  list.value = parsed;
  options.value = parsed;
  tempVariable.value = '';
  visible.value = true;
}

function changeEvent(value?: string) {
  if (!value) {
    list.value = allInfoList.value;
    return;
  }
  const row = allInfoList.value.find((item) => item.targetValue === value);
  list.value = row ? [{ ...row }] : [];
}

function handleSearch(value?: string) {
  const keyword = String(value || '').toLowerCase();
  options.value = allInfoList.value.filter((item) =>
    String(item.targetValue || '').toLowerCase().includes(keyword),
  );
}

function handleVisibleChange(isVisible: boolean) {
  if (isVisible) handleSearch('');
}

function close() {
  visible.value = false;
  options.value = [];
  list.value = [];
  allInfoList.value = [];
  tempVariable.value = '';
}

defineExpose({ open });
</script>

<template>
  <el-dialog v-model="visible" width="600px" destroy-on-close @closed="close">
    <div class="header-box">
      <el-select
        v-model="tempVariable"
        class="filter-select"
        clearable
        filterable
        :filter-method="handleSearch"
        :placeholder="$t('account.planManage.filterPlaceholder')"
        @change="changeEvent"
        @clear="changeEvent()"
        @visible-change="handleVisibleChange"
      >
        <el-option
          v-for="item in options"
          :key="item.id || item.targetValue"
          :label="`${item.account}（${item.ip}）`"
          :value="item.targetValue"
        />
      </el-select>
    </div>
    <div class="bind-info-table">
      <el-table :data="list" class="bind-info-el-table">
        <el-table-column :label="$t('account.planManage.account')" prop="account" />
        <el-table-column :label="$t('account.planManage.deviceIp')" prop="ip" />
      </el-table>
    </div>
  </el-dialog>
</template>

<style scoped>
.header-box {
  display: flex;
  margin-bottom: 12px;
}

.filter-select {
  width: 400px;
}

.bind-info-table :deep(.el-table__body tr:hover > td.el-table__cell) {
  background-color: #ff4d4f !important;
}

.bind-info-table :deep(.el-table__body tr:hover > td.el-table__cell .cell) {
  color: #fff !important;
}

.bind-info-table :deep(.el-table__body tr.hover-row > td.el-table__cell) {
  background-color: #ff4d4f !important;
}

.bind-info-table :deep(.el-table__body tr.hover-row > td.el-table__cell .cell) {
  color: #fff !important;
}
</style>

