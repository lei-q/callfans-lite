<script lang="ts" setup>
import { getAccountPageApi } from '#/api';
import ResourceTable from '#/components/ResourceTable/index.vue';

const loader = async (p: Record<string, any>) => {
  const r: any = await getAccountPageApi(p as any);
  return { records: r?.data?.records || [], total: r?.data?.total || 0 };
};
const columns = [
  { label: '账号', minWidth: 160, prop: 'appAccount' },
  { label: '昵称', minWidth: 120, prop: 'nickName' },
  { label: '社媒平台', minWidth: 110, prop: 'appName' },
  { label: '地区', prop: 'area', width: 90 },
  {
    label: '登录状态',
    prop: 'loginStatus',
    tag: {
      BE_LOGIN: { text: '登录中', type: 'warning' as const },
      LOGIN_FAILE: { text: '登录失败', type: 'danger' as const },
      LOGINED: { text: '已登录', type: 'success' as const },
      NOT_LOGIN: { text: '未登录', type: 'info' as const },
    },
    width: 100,
  },
  { label: '绑定设备', minWidth: 130, prop: 'deviceAliases' },
  { label: '备注', minWidth: 140, prop: 'remark' },
  { label: '创建时间', minWidth: 160, prop: 'createTime' },
];
const search = [
  { key: 'appAccount', label: '账号' },
  {
    key: 'loginStatus',
    label: '登录状态',
    options: [{ label: '已登录', value: 'LOGINED' }, { label: '未登录', value: 'NOT_LOGIN' }, { label: '登录中', value: 'BE_LOGIN' }, { label: '登录失败', value: 'LOGIN_FAILE' }],
  },
];
</script>

<template><ResourceTable :columns="columns" :loader="loader" :search="search" /></template>
