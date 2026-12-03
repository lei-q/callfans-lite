<script lang="ts" setup>
import { getSuitePageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getSuitePageApi(p as any);
  return { records: r?.data?.records || [], total: r?.data?.total || 0 };
};
const typeText: Record<string, string> = { ACC: '账号分组', PRODUCT: '产品分组', Proxy: '代理分组', USER: '设备分组' };
const columns = [
  { label: '分组名称', minWidth: 160, prop: 'suiteName' },
  { label: '分组编号', minWidth: 120, prop: 'suiteIdx' },
  { formatter: (r: any) => typeText[r.suiteType] || r.suiteType || '', label: '类型', width: 110 },
  { label: '数量', prop: 'amount', width: 80 },
  { label: '描述', minWidth: 180, prop: 'suiteDesc' },
  { label: '创建时间', minWidth: 160, prop: 'createTime' },
];
</script>

<template><ResourceTable :columns="columns" :loader="loader" /></template>
