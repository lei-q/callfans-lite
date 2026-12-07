import { updatePreferences } from '@vben/preferences';

/**
 * 界面风格：shell=应用壳（默认：深色外壳 + 图标栏/导航面板 + 底部状态栏），classic=经典（原来的网页后台样式）。
 * 只换视觉与布局骨架，不影响任何操作。
 */
export type UiTheme = 'classic' | 'shell';
const KEY = 'callfans.ui.theme';

const PRESETS: Record<UiTheme, Record<string, any>> = {
  classic: {
    app: { layout: 'sidebar-nav' },
    copyright: { enable: false },
    footer: { enable: false, fixed: false },
    header: { height: 50 },
    sidebar: { extraCollapse: false, mixedWidth: 80 },
    tabbar: { height: 38 },
    theme: { colorPrimary: 'hsl(212 100% 45%)', radius: '0.5', semiDarkHeader: false, semiDarkSidebar: false },
  },
  shell: {
    app: { layout: 'sidebar-mixed-nav' },
    copyright: { enable: false },
    footer: { enable: true, fixed: true, height: 28 },
    header: { height: 44 },
    // 二级菜单默认收成图标列（悬停展开），把宽度让给页面内容
    sidebar: { extraCollapse: true, extraCollapsedWidth: 56, mixedWidth: 72 },
    tabbar: { height: 36 },
    theme: { colorPrimary: 'hsl(231 99% 62%)', radius: '0.75', semiDarkHeader: true, semiDarkSidebar: true },
  },
};

export const UI_THEME_LABEL: Record<UiTheme, string> = { classic: '经典', shell: '应用壳' };

export function getUiTheme(): UiTheme {
  try {
    // 旧值（soft/bento 已移除）一律按默认处理
    return localStorage.getItem(KEY) === 'classic' ? 'classic' : 'shell';
  } catch {
    return 'shell';
  }
}

/** 桌面壳（Electron）里的平台：mac 用无边框窗口，需要给红绿灯让位 */
function desktopPlatform(): string {
  return (window as any).callfansDesktop?.platform ?? '';
}

export function applyUiTheme(theme: UiTheme) {
  const el = document.documentElement;
  el.dataset.ui = theme;
  el.dataset.shell = desktopPlatform();
  updatePreferences(PRESETS[theme]);
}

export function setUiTheme(theme: UiTheme) {
  try {
    localStorage.setItem(KEY, theme);
  } catch {
    /* 隐私模式等：本次生效即可 */
  }
  applyUiTheme(theme);
}

/** 顶栏按钮：应用壳 ⇄ 经典 */
export function nextUiTheme(t: UiTheme): UiTheme {
  return t === 'shell' ? 'classic' : 'shell';
}
