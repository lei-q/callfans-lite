import { updatePreferences } from '@vben/preferences';

/** 界面风格：soft=柔和现代（默认），classic=经典（原来的样子）。只换视觉，不影响任何操作。 */
export type UiTheme = 'classic' | 'soft';
const KEY = 'callfans.ui.theme';

const PRESETS: Record<UiTheme, { colorPrimary: string; radius: string }> = {
  classic: { colorPrimary: 'hsl(212 100% 45%)', radius: '0.5' },
  soft: { colorPrimary: 'hsl(252 83% 58%)', radius: '0.75' },
};

export function getUiTheme(): UiTheme {
  try {
    return localStorage.getItem(KEY) === 'classic' ? 'classic' : 'soft';
  } catch {
    return 'soft';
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
