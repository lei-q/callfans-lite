<script lang="ts" setup>
/** 容器资源管理：为容器分配系统用户 / 为系统用户分配容器。 */
import type { AllocationConfig } from './allocation-types';

import {
  allocatePlatformContainerApi,
  getPlatformContainerPageApi,
  getPlatformContainersByUsersApi,
  getPlatformUsersByContainersApi,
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
  directionLabels: ['分配系统用户至容器', '分配容器至系统用户'],
  fetchResources: async ({ current, keyword, size }) =>
    pageOf(
      await getPlatformContainerPageApi({ condition: keyword, current, size }),
    ),
  fetchResourcesByUsers: async (userIds) =>
    listOf(await getPlatformContainersByUsersApi({ userIds })),
  fetchUsers: async ({ current, keyword, size }) =>
    pageOf(await getPlatformUsersPageApi({ current, keyword, size })),
  fetchUsersByResources: async (deviceIds) =>
    listOf(await getPlatformUsersByContainersApi({ deviceIds })),
  isUserLocked: (row, ctx) => {
    if (row?.status === '1' || row?.status === 1) return true;
    // 容器的所有者本来就拥有它，不能取消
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
    suiteNames: joinText(row?.suiteNames),
  }),
  resourceColumns: [
    { formatter: ownerText, label: '所有者', minWidth: 140 },
    { label: '所属服务器', minWidth: 140, prop: 'server' },
    { label: '设备IP', minWidth: 120, prop: 'deviceIp' },
    { label: '设备版本', minWidth: 140, prop: 'deviceVersion' },
    { label: '设备分组', minWidth: 140, prop: 'suiteNames' },
    { label: '备注', minWidth: 140, prop: 'remark' },
  ],
  resourceKey: (row) => String(row?.deviceId ?? row?.id ?? ''),
  resourceSearchPlaceholder:
    '搜索所有者/所属服务器/设备IP/设备版本/设备分组/备注',
  resourceUnit: '容器',
  submit: async ({ delIds, mode, resourceIds, userIds }) => {
    await allocatePlatformContainerApi({
      bindDirection: mode === 'users',
      delIds,
      deviceIds: resourceIds,
      userIds,
    });
  },
  tabs: ['分配系统用户至容器', '分配容器至系统用户'],
  userSearchPlaceholder: '搜索用户名/昵称',
};
</script>

<template><AllocationPanel :config="config" /></template>
