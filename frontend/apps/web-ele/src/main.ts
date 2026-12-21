import { initPreferences, updatePreferences } from '@vben/preferences';
import { unmountGlobalLoading } from '@vben/utils';

import logoSource from '#/assets/image/svg/callfans_icon.svg';
import { applyUiTheme, getUiTheme } from '#/utils/ui-theme';

import { overridesPreferences } from './preferences';

const unifiedLayoutPreferences = {
  /**
   * 桌面版不提供偏好设置面板（主题/语言/布局都随系统与产品定好，改错还得清缓存），
   * 右下角那个悬浮按钮一起去掉。本地缓存优先级高于 overrides，如果只在 preferences.ts
   * 里关，老用户缓存里留着的 true 还会把按钮带回来，所以这里再强制一次。
   */
  app: { enablePreferences: false },
  logo: {
    enable: true,
    fit: 'contain' as const,
    logoSize: 26,
    source: logoSource,
  },
  header: { enable: true, height: 50 },
  sidebar: { width: 224, collapseWidth: 60 },
  tabbar: { enable: true, height: 38, styleType: 'chrome' as const },
  breadcrumb: {
    enable: true,
    showIcon: true,
    styleType: 'normal' as const,
    hideOnlyOne: false,
    showHome: false,
  },
  navigation: { styleType: 'rounded' as const, accordion: true, split: true },
  widget: { globalSearch: false },
  shortcutKeys: { globalSearch: false },
  theme: { mode: 'light' as const },
};

/**
 * 应用初始化完成之后再进行页面加载渲染
 */
async function initApplication() {
  // name用于指定项目唯一标识
  // 用于区分不同项目的偏好设置以及存储数据的key前缀以及其他一些需要隔离的数据
  const env = import.meta.env.PROD ? 'prod' : 'dev';
  const appVersion = import.meta.env.VITE_APP_VERSION;
  const namespace = `${import.meta.env.VITE_APP_NAMESPACE}-${appVersion}-${env}`;

  // app偏好设置初始化
  await initPreferences({
    namespace,
    overrides: overridesPreferences,
  });

  // 本地缓存优先级高于 overrides，强制统一前后台布局关键尺寸
  updatePreferences(unifiedLayoutPreferences);

  // 界面风格（默认柔和现代，可在顶栏切回经典）
  applyUiTheme(getUiTheme());

  // 启动应用并挂载
  // vue应用主要逻辑及视图
  try {
    const { bootstrap } = await import('./bootstrap');
    await bootstrap(namespace);
  } finally {
    // 菜单 tree 等接口失败时也要关掉首屏 loading，避免一直卡在 social_media_web
    unmountGlobalLoading();
  }
}

initApplication();
