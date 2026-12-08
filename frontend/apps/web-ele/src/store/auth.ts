import type { Recordable, UserInfo } from '@vben/types';

import { ref } from 'vue';

import { APP_LOGIN_PATH } from '#/constants/auth';
import { clearDynamicRoutes, resolvePostLoginPath } from '#/router/guard';
import { resetAllStores, useAccessStore, useUserStore } from '@vben/stores';

import { ElNotification } from 'element-plus';
import { defineStore } from 'pinia';

import { getUserInfoApi, loginApi } from '#/api';
import { $t } from '@vben/locales';
import { resetProjectionMatrixSession } from '#/router/tab-cache';
import { getAppRouter } from '#/utils/app-router';
import { clearAllCloudTokenCookies, setCloudTokenCookie } from '#/utils/cloud-token';

export const useAuthStore = defineStore('auth', () => {
  const accessStore = useAccessStore();
  const userStore = useUserStore();

  const loginLoading = ref(false);

  async function authLogin(params: Recordable<any>) {
    let userInfo: null | UserInfo = null;
    const { username, password } = params;

    try {
      loginLoading.value = true;
      // 平台账号登录：回调页已用一次性票据换到本机会话令牌，直接带进来；否则走本机密码登录（默认已关闭）
      const accessToken = params.accessToken ?? (await loginApi({ username, password })).accessToken;
      if (!accessToken) return { userInfo };

      accessStore.setAccessToken(accessToken);
      setCloudTokenCookie(accessToken);
      userInfo = await getUserInfoApi().catch(() => null);
      if (userInfo) userStore.setUserInfo(userInfo);
      accessStore.setAccessCodes([]);

      const wasLoginExpired = accessStore.loginExpired;
      if (wasLoginExpired) {
        accessStore.setLoginExpired(false);
      }

      const router = await getAppRouter();
      const onLoginPage = router.currentRoute.value.path === APP_LOGIN_PATH;

      // 弹窗内过期重登：关闭弹窗后留在当前页；登录页重登则跳进首页
      if (!wasLoginExpired || onLoginPage) {
        const target = await resolvePostLoginPath();
        await router.replace(target);
      }

      if (userInfo?.realName) {
        ElNotification({
          message: `${$t('authentication.loginSuccessDesc')}: ${userInfo.realName}`,
          position: 'bottom-right',
          title: $t('authentication.loginSuccess'),
          type: 'success',
        });
      }
    } finally {
      loginLoading.value = false;
    }

    return { userInfo };
  }

  async function logout(redirect: boolean = true) {
    try {
      const { useNotifyStore } = await import('#/store/notify');
      useNotifyStore().stop();
    } catch {
      // ignore
    }
    clearAllCloudTokenCookies();
    // 先清登录态，再导航；否则路由守卫看到旧 token 会把登录页重定向回首页。
    // 此时动态路由仍保留，避免 RouterView/TabsView 读到已删除的菜单组件。
    accessStore.setAccessToken(null);
    accessStore.setAccessCodes([]);
    if (redirect) {
      const router = await getAppRouter();
      await router.replace({ path: APP_LOGIN_PATH });
    }
    clearDynamicRoutes();
    resetProjectionMatrixSession();
    resetAllStores();
    useAccessStore().setLoginExpired(false);
  }

  async function fetchUserInfo() {
    const userInfo = await getUserInfoApi();
    userStore.setUserInfo(userInfo);
    return userInfo;
  }

  function $reset() {
    loginLoading.value = false;
  }

  return {
    $reset,
    authLogin,
    fetchUserInfo,
    loginLoading,
    logout,
  };
});
