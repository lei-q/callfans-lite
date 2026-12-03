<script lang="ts" setup>
/** 社媒账号：为社媒账号分配系统用户 / 为系统用户分配社媒账号。 */
import type { AllocationConfig } from './allocation-types';

import {
  bandPlatformAccountsApi,
  getPlatformAccountsByUsersApi,
  getPlatformAccountsPageApi,
  getPlatformApplicationPageApi,
  getPlatformUsersByAccountsApi,
  getPlatformUsersPageApi,
} from '#/api/core/platform-system';

import { joinText, listOf, pageOf } from './allocation-utils';
import AllocationPanel from './AllocationPanel.vue';

const config: AllocationConfig = {
  directionLabels: ['为社媒账号分配系统用户', '为系统用户分配社媒账号'],
  fetchApps: async () => {
    const r: any = await getPlatformApplicationPageApi({
      applicationStatus: 0,
      current: 1,
      size: 10_000,
    });
    return pageOf(r).records.map((a: any) => ({
      id: a.id,
      logo: a.logoPath,
      name: a.applicationName,
    }));
  },
  fetchResources: async ({ appId, current, keyword, size }) =>
    pageOf(await getPlatformAccountsPageApi({ appId, current, keyword, size })),
  fetchResourcesByUsers: async (userIds, appId) =>
    listOf(await getPlatformAccountsByUsersApi({ appId, userIds })),
  fetchUsers: async ({ current, keyword, size }) =>
    pageOf(await getPlatformUsersPageApi({ current, keyword, size })),
  fetchUsersByResources: async (accountIds) =>
    listOf(await getPlatformUsersByAccountsApi({ accountIds })),
  isResourceLocked: (row, ctx) => {
    if (row?.isLock === true) return true;
    // 为单个用户分配账号时，该用户自己的账号不能再取消
    if (ctx.mode === 'resources' && ctx.selectedUsers.length === 1) {
      const u = ctx.selectedUsers[0];
      const owner = String(row?.owner ?? '').trim();
      if (row?.userId && String(row.userId) === String(u?.userId)) return true;
      if (owner && (owner === u?.userName || owner === u?.nickName))
        return true;
    }
    return false;
  },
  isUserLocked: (row, ctx) => {
    if (row?.status === '1' || row?.status === 1) return true;
    // 为单个账号分配用户时，账号的创建者本来就拥有它
    if (ctx.mode === 'users' && ctx.selectedResources.length === 1) {
      const a = ctx.selectedResources[0];
      return !!a?.userId && String(a.userId) === String(row?.userId);
    }
    return false;
  },
  normalizeResource: (row) => ({
    ...row,
    group: joinText(row?.group),
    nickName: row?.nickName ?? row?.nickname,
  }),
  resourceColumns: [
    { label: '所有者', minWidth: 100, prop: 'owner' },
    { label: '账号', minWidth: 120, prop: 'account' },
    { label: '昵称', minWidth: 100, prop: 'nickName' },
    { label: '邮箱', minWidth: 140, prop: 'email' },
    { label: '分组', minWidth: 120, prop: 'group' },
  ],
  resourceKey: (row) => String(row?.accountId ?? row?.id ?? ''),
  resourceSearchPlaceholder: '搜索账号/邮箱/分组',
  resourceUnit: '账号',
  submit: async ({ appId, delIds, mode, resourceIds, userIds }) => {
    await bandPlatformAccountsApi({
      accountIds: resourceIds,
      appId,
      bindDirection: mode === 'users' ? 0 : 1,
      delIds,
      userIds,
    });
  },
  tabs: ['为社媒账号分配系统用户', '为系统用户分配社媒账号'],
  userSearchPlaceholder: '搜索用户名/昵称',
};
</script>

<template><AllocationPanel :config="config" /></template>
