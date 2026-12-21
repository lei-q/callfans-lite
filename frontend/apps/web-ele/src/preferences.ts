import { defineOverridesPreferences } from '@vben/preferences';

import logoSource from '#/assets/image/svg/callfans_icon.svg';

/**
 * @description 项目配置文件
 * 只需要覆盖项目中的一部分配置，不需要的配置不用覆盖，会自动使用默认配置
 * !!! 更改配置后请清空缓存，否则可能不生效
 */
export const overridesPreferences = defineOverridesPreferences({
  app: {
    name: import.meta.env.VITE_APP_TITLE,
    /** 登录表单靠右（Vben 默认 panel-right） */
    authPageLayout: 'panel-center',
    /** 社媒项目无 customerManage，由路由守卫按菜单注入后跳转首项 */
    defaultHomePath: '/',
    contentCompact: 'wide',
    /** 登录过期直接回登录页：平台账号登录要跳转到平台页面，不能嵌在弹窗里 */
    loginExpiredMode: 'page',
    /** 桌面版不提供偏好设置面板（见 main.ts 里的强制关闭） */
    enablePreferences: false,
  },
  theme: {
    mode: 'light',
  },
  logo: {
    enable: true,
    fit: 'contain',
    logoSize: 26,
    source: logoSource,
  },
  header: {
    enable: true,
    height: 50,
    hidden: false,
    mode: 'fixed',
    menuAlign: 'start',
  },
  sidebar: {
    enable: true,
    width: 224,
    collapseWidth: 60,
    mixedWidth: 80,
    collapsed: false,
    collapsedButton: true,
    expandOnHover: true,
  },
  tabbar: {
    enable: true,
    height: 38,
    styleType: 'chrome',
    draggable: true,
    persist: true,
    showIcon: true,
    showMaximize: true,
    showMore: true,
  },
  breadcrumb: {
    enable: true,
    showIcon: true,
    styleType: 'normal',
    hideOnlyOne: false,
    showHome: false,
  },
  navigation: {
    styleType: 'rounded',
    accordion: true,
    split: true,
  },
  widget: {
    globalSearch: false,
  },
});
