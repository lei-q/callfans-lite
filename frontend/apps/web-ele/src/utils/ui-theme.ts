import { updatePreferences } from '@vben/preferences';

/** 界面风格：bento=便当青（默认），classic=经典（原来的样子）。只换视觉，不影响任何操作。 */
export type UiTheme = 'bento' | 'classic';
const KEY = 'callfans.ui.theme';

const PRESETS: Record<UiTheme, { colorPrimary: string; radius: string }> = {
  classic: { colorPrimary: 'hsl(212 100% 45%)', radius: '0.5' },
  bento: { colorPrimary: 'hsl(186 82% 28%)', radius: '1' },
};

export function getUiTheme(): UiTheme {
  try {
    // 旧值 soft（已移除的柔和风格）按默认处理
    return localStorage.getItem(KEY) === 'classic' ? 'classic' : 'bento';
  } catch {
    return 'bento';
  }
}

/** 应用风格：给 <html> 打标记（样式文件按它生效），并把主色与圆角交给偏好设置（会生成整套主色色阶）。 */
export function applyUiTheme(theme: UiTheme) {
  document.documentElement.dataset.ui = theme;
  updatePreferences({ theme: PRESETS[theme] });
}

export function setUiTheme(theme: UiTheme) {
  try {
    localStorage.setItem(KEY, theme);
  } catch {
    /* 隐私模式等：本次生效即可 */
  }
  applyUiTheme(theme);
}

export const UI_THEME_LABEL: Record<UiTheme, string> = { bento: '便当青', classic: '经典' };
/** 顶栏按钮：便当青 ⇄ 经典 */
export function nextUiTheme(t: UiTheme): UiTheme {
  return t === 'bento' ? 'classic' : 'bento';
}
