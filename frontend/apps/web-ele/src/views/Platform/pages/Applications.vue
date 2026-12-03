<script lang="ts" setup>
import { getApplicationManagementPageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getApplicationManagementPageApi(p as any);
  return { records: r?.data?.records || [], total: r?.data?.total || 0 };
};
const columns = [
  { label: '应用名称', minWidth: 160, prop: 'applicationName' },
  { label: '状态', prop: 'applicationStatus', tag: { '0': { text: '启用', type: 'success' as const }, '1': { text: '停用', type: 'info' as const } }, width: 90 },
  { label: '包名', minWidth: 180, prop: 'packageName' },
  { label: '版本', prop: 'version', width: 100 },
  { label: '区域', prop: 'appArea', width: 90 },
  { label: '排序', prop: 'orderNum', width: 80 },
  { label: '创建时间', minWidth: 160, prop: 'createTime' },
];
const search = [{ key: 'applicationStatus', label: '状态', options: [{ label: '启用', value: '0' }, { label: '停用', value: '1' }] }];
</script>

<template><ResourceTable :columns="columns" :loader="loader" :search="search" /></template>
