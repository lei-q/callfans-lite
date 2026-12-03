<script lang="ts" setup>
import { getDevicePageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getDevicePageApi(p as any);
  return { records: r?.data?.records || [], total: r?.data?.total || 0 };
};
const columns = [
  { formatter: (r: any) => r.deviceAliases || r.deviceName || r.deviceIp || '', label: '设备', minWidth: 150 },
  { label: '设备 IP', minWidth: 130, prop: 'deviceIp' },
  { label: '编号', minWidth: 110, prop: 'deviceIdx' },
  {
    label: '状态',
    prop: 'deviceStatus',
    tag: { OFFLINE: { text: '离线', type: 'info' as const }, ONLINE: { text: '在线', type: 'success' as const } },
    width: 90,
  },
  { label: '类型', prop: 'deviceCategory', width: 100 },
  { label: '厂商', prop: 'manufacturer', width: 100 },
  { label: '节点 IP', minWidth: 130, prop: 'nodeIp' },
  { label: '创建时间', minWidth: 160, prop: 'createTime' },
];
const search = [
  { key: 'deviceIdx', label: '设备编号' },
  { key: 'deviceStatuses', label: '状态', options: [{ label: '在线', value: 'ONLINE' }, { label: '离线', value: 'OFFLINE' }] },
];
</script>

<template><ResourceTable :columns="columns" :loader="loader" :search="search" /></template>
