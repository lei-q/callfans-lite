<script lang="ts" setup>
import { computed, ref, watch } from 'vue';

import { AuthenticationLoginExpiredModal } from '@vben/common-ui';
import { useWatermark } from '@vben/hooks';
import { $t } from '@vben/locales';
import { BasicLayout, LockScreen, UserDropdown } from '@vben/layouts';
import { preferences } from '@vben/preferences';
import { useAccessStore, useUserStore } from '@vben/stores';

import AiBotFloat from '#/components/AiBot/AiBotFloat.vue';
import ErrorSolveNotifier from '#/components/AiSolve/ErrorSolveNotifier.vue';
import AppUpdateWatcher from '#/components/AppUpdate/AppUpdateWatcher.vue';
import ChangePasswordDialog from '#/components/CloudAuth/ChangePasswordDialog.vue';
import RealDeviceWatcher from '#/components/DeviceEntry/RealDeviceWatcher.vue';
import EnvWatcher from '#/components/EnvCheck/EnvWatcher.vue';
import MemberMenusDrawer from '#/components/Enterprise/MemberMenusDrawer.vue';
import CloudPhoneLink from '#/components/layout/CloudPhoneLink.vue';
import EnableTaskCenter from '#/components/layout/EnableTaskCenter.vue';
import NoticeCenter from '#/components/layout/NoticeCenter.vue';
import { useAuthStore } from '#/store';
import LoginForm from '#/views/_core/authentication/login.vue';

const userStore = useUserStore();
const authStore = useAuthStore();
const accessStore = useAccessStore();
const { destroyWatermark, updateWatermark } = useWatermark();
const pwdOpen = ref(false);
const memberMenusOpen = ref(false);
const userMenus = computed(() => {
  const items: Array<{ handler: () => void; text: string }> = [];
  if ((userStore.userInfo as any)?.enterpriseAdmin) {
    items.push({
      handler: () => {
        memberMenusOpen.value = true;
      },
      text: $t('memberMenus.entry'),
    });
  }
  items.push({
    handler: () => {
      pwdOpen.value = true;
    },
    text: '修改密码',
  });
  return items;
});

const avatar = computed(() => {
  return userStore.userInfo?.avatar ?? preferences.app.defaultAvatar;
});

async function handleLogout() {
  await authStore.logout();
}
watch(
  () => preferences.app.watermark,
  async (enable) => {
    if (enable) {
      await updateWatermark({
        content: `${userStore.userInfo?.username} - ${userStore.userInfo?.realName}`,
      });
    } else {
      destroyWatermark();
    }
  },
  {
    immediate: true,
  },
);
</script>

<template>
  <BasicLayout @clear-preferences-and-logout="handleLogout">
    <!-- 侧栏品牌名（极光风格的侧栏不收起时显示；应用壳的图标列里 VbenLogo 会按 collapsed 自动隐藏） -->
    <template #logo-text><span class="app-brand-name">CallFans Lite</span></template>
    <template #header-right-45>
      <EnableTaskCenter />
      <CloudPhoneLink />
    </template>
    <template #notification>
      <NoticeCenter />
    </template>
    <template #user-dropdown>
      <UserDropdown
        :avatar
        :text="userStore.userInfo?.realName"
        :description="userStore.userInfo?.desc || ''"
        tag-text="Pro"
        :menus="userMenus"
        @logout="handleLogout"
      />
    </template>
    <template #extra>
      <AiBotFloat />
      <ErrorSolveNotifier />
      <AppUpdateWatcher />
      <EnvWatcher />
      <RealDeviceWatcher />
      <ChangePasswordDialog v-model="pwdOpen" />
      <MemberMenusDrawer v-model="memberMenusOpen" />
      <AuthenticationLoginExpiredModal
        v-model:open="accessStore.loginExpired"
        :avatar
      >
        <LoginForm />
      </AuthenticationLoginExpiredModal>
    </template>

    <template #lock-screen>
      <LockScreen :avatar @to-login="handleLogout" />
    </template>
  </BasicLayout>
</template>

<style scoped>
.app-brand-name {
  font-weight: 600;
  letter-spacing: -0.01em;
  white-space: nowrap;
}
</style>
