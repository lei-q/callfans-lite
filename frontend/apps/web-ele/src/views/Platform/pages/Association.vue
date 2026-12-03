<script lang="ts" setup>
/** 关联配置：代理与设备的绑定关系（一条代理可以绑定多台设备）。 */
import { getNetworkConfigPageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getNetworkConfigPageApi(p as any);
  const list = (r?.data?.records || []).flatMap((n: any) =>
    (n.phones && n.phones.length ? n.phones : [{}]).map((ph: any, i: number) => ({ ...n, id: `${n.id}-${i}`, phoneIp: ph.phoneIp || '', phoneId: ph.phoneId || '' })),
  );
  return { records: list, total: r?.data?.total || 0 };
};
const columns = [
  { label: '代理 IP', minWidth: 130, prop: 'proxyIp' },
  { label: '协议', prop: 'agreement', width: 90 },
  { label: '地区', prop: 'area', width: 90 },
  { formatter: (r: any) => r.phoneIp || '未绑定', label: '绑定设备 IP', minWidth: 140 },
  { label: '到期时间', minWidth: 150, prop: 'expirationTime' },
];
const search = [{ key: 'phoneIp', label: '设备 IP' }, { key: 'ip', label: '代理 IP' }];
</script>

<template><ResourceTable :columns="columns" :loader="loader" :search="search" tip="展示代理与设备的绑定关系；绑定与解绑请在「设备管理 → 网络配置」里操作。" /></template>
