<script lang="ts" setup>
/** 代理管理：为代理分配系统用户 / 为系统用户分配代理。 */
import type { AllocationConfig } from './allocation-types';

import {
  allocatePlatformNetworkApi,
  getPlatformNetworkPageApi,
  getPlatformNetworksByUsersApi,
  getPlatformUsersByNetworksApi,
  getPlatformUsersPageApi,
} from '#/api/core/platform-system';

import {
  joinText,
  listOf,
  ownerNames,
  ownerText,
  pageOf,
} from './allocation-utils';
import AllocationPanel from './AllocationPanel.vue';

const config: AllocationConfig = {
  directionLabels: ['分配系统用户至代理', '分配代理至系统用户'],
  fetchResources: async ({ current, keyword, size }) =>
    pageOf(
      await getPlatformNetworkPageApi({ condition: keyword, current, size }),
    ),
  fetchResourcesByUsers: async (userIds) =>
    listOf(await getPlatformNetworksByUsersApi({ userIds })),
  fetchUsers: async ({ current, keyword, size }) =>
    pageOf(await getPlatformUsersPageApi({ current, keyword, size })),
  fetchUsersByResources: async (networkIds) =>
    listOf(await getPlatformUsersByNetworksApi({ networkIds })),
  isUserLocked: (row, ctx) => {
    if (row?.status === '1' || row?.status === 1) return true;
    // 代理的所有者本来就拥有它，不能取消
    if (ctx.mode === 'users') {
      const name = String(row?.userName ?? '').trim();
      return (
        !!name &&
        ctx.selectedResources.some((r) => ownerNames(r).includes(name))
      );
    }
    return false;
  },
  normalizeResource: (row) => ({
    ...row,
    deviceGroup: joinText(row?.suiteName),
    expireTime: row?.expirationTime ?? row?.expireTime,
    link: row?.networkLink ?? row?.link,
    region: row?.area ?? row?.region,
  }),
  resourceColumns: [
    { formatter: ownerText, label: '所有者', minWidth: 140 },
    { label: '所属地区', minWidth: 120, prop: 'region' },
    { label: 'IP', minWidth: 120, prop: 'ip' },
    { label: '链接', minWidth: 160, prop: 'link' },
    { label: '到期时间', minWidth: 150, prop: 'expireTime' },
    { label: '设备分组', minWidth: 140, prop: 'deviceGroup' },
    { label: '备注', minWidth: 140, prop: 'remark' },
  ],
  resourceKey: (row) => String(row?.networkId ?? row?.id ?? ''),
  resourceSearchPlaceholder: '搜索所有者/所属地区/IP/链接/设备分组/备注',
  resourceUnit: '代理',
  submit: async ({ delIds, mode, resourceIds, userIds }) => {
    await allocatePlatformNetworkApi({
      bindDirection: mode === 'users',
      delIds,
      networkIds: resourceIds,
      userIds,
    });
  },
  tabs: ['分配系统用户至代理', '分配代理至系统用户'],
  userSearchPlaceholder: '搜索用户名/昵称',
};
</script>

<template><AllocationPanel :config="config" /></template>
