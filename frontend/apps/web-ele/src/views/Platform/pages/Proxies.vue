<script lang="ts" setup>
import { getNetworkConfigPageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getNetworkConfigPageApi(p as any);
  return { records: r?.data?.records || [], total: r?.data?.total || 0 };
};
const status: Record<string, string> = { BINDING: '已绑定', LEISURE: '空闲' };
const columns = [
  { label: '代理 IP', minWidth: 130, prop: 'proxyIp' },
  { label: '端口', prop: 'proxyPort', width: 80 },
  { label: '协议', prop: 'agreement', width: 90 },
  { label: '地区', prop: 'area', width: 90 },
  { formatter: (r: any) => status[r.networkStatus] || r.networkStatus || '', label: '状态', width: 90 },
  { formatter: (r: any) => (r.phones || []).map((x: any) => x.phoneIp).join('、'), label: '绑定设备', minWidth: 160 },
  { label: '到期时间', minWidth: 150, prop: 'expirationTime' },
  { label: '备注', minWidth: 120, prop: 'remark' },
];
const search = [
  { key: 'ip', label: '代理 IP' },
  { key: 'phoneIp', label: '设备 IP' },
  { key: 'networkStatus', label: '状态', options: [{ label: '已绑定', value: 'BINDING' }, { label: '空闲', value: 'LEISURE' }] },
];
</script>

<template><ResourceTable :columns="columns" :loader="loader" :search="search" /></template>
