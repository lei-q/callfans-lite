import type { SupportedLanguagesType } from '@vben/locales';

import { createApp, watch } from 'vue';

import { setupI18n } from '@vben/locales';
import { preferences } from '@vben/preferences';
import { initStores, useAccessStore, useTabbarStore } from '@vben/stores';
import '@vben/styles';
import '@vben/styles/ele';

import ElementPlus from 'element-plus';

import {
  restoreAccessTokenFromCloudCookie,
  syncCloudTokenFromAccessStore,
} from '#/utils/cloud-token';
import { bindAppRouter } from '#/utils/app-router';

import { initComponentAdapter } from './adapter/component';
import { initSetupVbenForm } from './adapter/form';
import App from './app.vue';
import { onAppLocaleChange } from '#/locale/app-locale';

import { preloadDynamicRoutes, router } from './router';

import '#/assets/iconfont/iconfont.js';

import 'element-plus/dist/index.css';
import '#/assets/iconfont/iconfont.css';
import '#/styles/layout-unified.css';
import '#/styles/theme-shell.css';
import '#/styles/theme-graphite.css';

const localeModules = import.meta.glob('./locales/*/*.json');

function isPlainObject(value: unknown): value is Record<string, any> {
  return Object.prototype.toString.call(value) === '[object Object]';
}

function deepMerge(
  target: Record<string, any>,
  source: Record<string, any>,
): Record<string, any> {
  const result = { ...target };
  for (const [key, sourceValue] of Object.entries(source)) {
    const targetValue = result[key];
    result[key] =
      isPlainObject(targetValue) && isPlainObject(sourceValue)
        ? deepMerge(targetValue, sourceValue)
        : sourceValue;
  }
  return result;
}

async function loadAppLocaleMessages(lang: string) {
  let messages: Record<string, any> = {};

  const prefix = `./locales/${lang}/`;
  const entries = Object.entries(localeModules).filter(([path]) =>
    path.startsWith(prefix),
  );
  for (const [, loader] of entries) {
    const mod = (await loader()) as { default?: Record<string, any> };
    messages = deepMerge(messages, mod?.default || {});
  }
  return messages;
}

async function bootstrap(namespace: string) {
  // 初始化组件适配器（注册 Input/Select 等表单组件）
  await initComponentAdapter();
  // 初始化表单规则与表单适配器
  await initSetupVbenForm();

  const app = createApp(App);

  // 配置 pinia-tore
  await initStores(app, { namespace });

  // 云手机与社媒共享 cloud-token：无 localStorage 时从 cookie 免登，已登录时同步给云手机
  const accessStore = useAccessStore();
  restoreAccessTokenFromCloudCookie(accessStore);
  syncCloudTokenFromAccessStore(accessStore.accessToken);

  const { setupAppTabSession } = await import('#/router/tab-cache');
  setupAppTabSession(namespace);

  // BasicLayout 依赖 i18n，上层应用必须先安装
  await setupI18n(app, {
    defaultLocale: preferences.app.locale as SupportedLanguagesType,
    loadMessages: loadAppLocaleMessages,
  });

  // 先注入动态路由再启用 router，避免刷新时 No match found 警告
  await preloadDynamicRoutes();

  app.use(router);
  bindAppRouter(router);
  app.use(ElementPlus);

  // Dev uses CDN alicdn icon CSS (injected by vite transformIndexHtml plugin).
  // Prod bundles local iconfont from src/assets/iconfont/.
  if (!import.meta.env.DEV) {
    await import('#/assets/iconfont/iconfont.css');
  }

  await router.isReady();

  // 整页刷新（如切换语言）后，tabbar.tabs 从 sessionStorage 恢复为旧语言标题，
  // 需用刚加载的新菜单（新语言 title）同步一次，避免 tab 标题与侧边栏菜单语言不一致。
  useTabbarStore().syncTabsMetaFromRouter(router);

  /** 切换语言：重拉菜单（Accept-Language）+ 同步标签标题 */
  let prevLocale = preferences.app.locale;
  watch(
    () => preferences.app.locale,
    async (locale) => {
      if (!useAccessStore().accessToken) return;
      if (locale === prevLocale) return;
      prevLocale = locale;
      await onAppLocaleChange();
    },
  );

  app.mount('#app');
}

export { bootstrap };
