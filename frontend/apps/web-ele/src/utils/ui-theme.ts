import { preferences, updatePreferences } from '@vben/preferences';
import { watch } from 'vue';

/**
 * 界面风格：
 *   graphite=极光轻界（默认：近白磨砂侧栏 + 靛蓝渐变强调色 + 大圆角浮岛卡片，参考 HeroUI / 21st.dev）；
 *   shell=应用壳（浅色外壳 + 图标栏/导航面板 + 顶栏状态指示）；
 *   classic=经典（原来的网页后台样式）。
 * 只换视觉与布局骨架，不影响任何操作。
 * 注：键名沿用 graphite，避免已保存的 localStorage 失效。
 */
export type UiTheme = 'classic' | 'graphite' | 'shell';
const KEY = 'callfans.ui.theme';
/** 二级菜单是否固定展开（用户自己点过按钮 / 按过 ⌘B 之后记住，启动时不再被默认值覆盖） */
const NAV_KEY = 'callfans.ui.navExpanded';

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
  graphite: {
    // 单列侧栏：没有图标栏，导航一列到底，内容区更宽
    app: { layout: 'sidebar-nav' },
    copyright: { enable: false },
    footer: { enable: false, fixed: false },
    header: { height: 48 },
    sidebar: { extraCollapse: false, mixedWidth: 80, width: 224, collapsed: false },
    tabbar: { height: 38 },
    // 靛蓝主色（#4F46E5），大圆角（12px）
    theme: { colorPrimary: 'hsl(243 75% 59%)', radius: '0.75', semiDarkHeader: false, semiDarkSidebar: false },
  },
  shell: {
    app: { layout: 'sidebar-mixed-nav' },
    copyright: { enable: false },
    footer: { enable: false, fixed: false },
    header: { height: 44 },
    // 二级菜单默认收成图标列（悬停展开），把宽度让给页面内容
    sidebar: { extraCollapse: true, extraCollapsedWidth: 56, mixedWidth: 72 },
    tabbar: { height: 36 },
    theme: { colorPrimary: 'hsl(231 99% 62%)', radius: '0.75', semiDarkHeader: false, semiDarkSidebar: false },
  },
};

export const UI_THEME_LABEL: Record<UiTheme, string> = {
  classic: '经典',
  graphite: '极光',
  shell: '应用壳',
};

export function getUiTheme(): UiTheme {
  try {
    const saved = localStorage.getItem(KEY);
    // 旧值（soft/bento 已移除）一律按默认处理
    return saved === 'classic' || saved === 'shell' ? saved : 'graphite';
  } catch {
    return 'graphite';
  }
}

/** 桌面壳（Electron）里的平台：mac 用无边框窗口，需要给红绿灯让位 */
function desktopPlatform(): string {
  return (window as any).callfansDesktop?.platform ?? '';
}

/** 读用户上次选的二级菜单状态：'1' 展开，'0' 收起，没选过返回 null */
function savedNavExpanded(): boolean | null {
  try {
    const v = localStorage.getItem(NAV_KEY);
    return v === '1' ? true : v === '0' ? false : null;
  } catch {
    return null;
  }
}

let navWatcherInstalled = false;

/** 记住用户对二级菜单展开/收起的选择，并提供 ⌘B / Ctrl+B 快捷键 */
function installNavControls() {
  if (navWatcherInstalled) return;
  navWatcherInstalled = true;
  watch(
    () => preferences.sidebar.extraCollapse,
    (collapsed) => {
      if (document.documentElement.dataset.ui !== 'shell') return;
      try {
        localStorage.setItem(NAV_KEY, collapsed ? '0' : '1');
      } catch {
        /* 隐私模式：本次有效即可 */
      }
    },
  );
  window.addEventListener('keydown', (e) => {
    if (document.documentElement.dataset.ui !== 'shell') return;
    if (!(e.metaKey || e.ctrlKey) || e.altKey || e.shiftKey || e.key.toLowerCase() !== 'b') return;
    // 输入框里按 ⌘B（加粗等）不抢
    const t = e.target as HTMLElement | null;
    if (t && (t.isContentEditable || ['INPUT', 'SELECT', 'TEXTAREA'].includes(t.tagName))) return;
    e.preventDefault();
    updatePreferences({ sidebar: { extraCollapse: !preferences.sidebar.extraCollapse } });
  });
}

export function applyUiTheme(theme: UiTheme) {
  const el = document.documentElement;
  el.dataset.ui = theme;
  el.dataset.shell = desktopPlatform();
  const preset = JSON.parse(JSON.stringify(PRESETS[theme]));
  if (theme === 'shell') {
    const saved = savedNavExpanded();
    // 用户选过就按用户的；没选过默认收成图标列（悬停展开）
    preset.sidebar.extraCollapse = saved === null ? true : !saved;
  }
  updatePreferences(preset);
  installNavControls();
}

export function setUiTheme(theme: UiTheme) {
  try {
    localStorage.setItem(KEY, theme);
  } catch {
    /* 隐私模式等：本次生效即可 */
  }
  applyUiTheme(theme);
}

/** 顶栏按钮：极光 → 应用壳 → 经典 → 极光 */
export function nextUiTheme(t: UiTheme): UiTheme {
  return t === 'graphite' ? 'shell' : t === 'shell' ? 'classic' : 'graphite';
}
