/**
 * Timeline Scheme B — 主题颜色适配 Composable
 *
 * 根据应用主题（深色/浅色）动态切换 Canvas 渲染颜色。
 *
 * 支持 CSS 变量引用（如 `--el-fill-color-blank`）：
 * - COLORS 中直接写 CSS 变量名即可，本 composable 会自动解析为实际颜色值
 * - 解析通过 getComputedStyle 实时获取，确保主题切换时颜色同步更新
 *
 * @module multi-track-timeline/composables/useThemeColors
 */
import { computed, ref } from 'vue';

import type { ThemeColors } from '../constants';
import { COLORS as DARK_COLORS, LIGHT_COLORS } from '../constants';

/** 是否为深色模式（响应式） */
const isDark = ref(document.documentElement.classList.contains('dark'));

let observerRafId: number | null = null;
const observer = new MutationObserver(() => {
  if (observerRafId !== null) return;
  observerRafId = requestAnimationFrame(() => {
    observerRafId = null;
    isDark.value = document.documentElement.classList.contains('dark');
  });
});
observer.observe(document.documentElement, {
  attributes: true,
  attributeFilter: ['class'],
});

/**
 * 解析颜色值：若为 CSS 变量名（以 -- 开头），通过 getComputedStyle 获取计算值；
 * 否则直接返回原值（如 rgba / #hex 等 Canvas 原生支持的格式）。
 */
function resolveColor(value: string): string {
  if (typeof value !== 'string' || !value.startsWith('--')) return value;
  const resolved = getComputedStyle(document.documentElement)
    .getPropertyValue(value)
    .trim();
  return resolved || '#000';
}

/**
 * 根据主题动态返回颜色配置
 *
 * 在 computed 中解析 CSS 变量引用（--xxx 格式），
 * 确保 Canvas ctx.fillStyle 能获得有效色值。
 */
export function useThemeColors() {
  /** 响应式颜色：isDark 变化时重新解析 CSS 变量 */
  const colors = computed<ThemeColors>(() => {
    const source = isDark.value
      ? (DARK_COLORS as unknown as ThemeColors)
      : LIGHT_COLORS;
    const out = {} as Record<string, string>;
    for (const [key, value] of Object.entries(source)) {
      out[key] = resolveColor(value as string);
    }
    return out as ThemeColors;
  });

  function getEventColor(isSub: boolean): string {
    return isSub ? colors.value.subEventDefault : colors.value.eventDefault;
  }

  function getEventBorder(isSub: boolean, isSel: boolean): string {
    return isSel
      ? colors.value.selectionBorder
      : isSub
        ? colors.value.subEventBorder
        : colors.value.eventBorder;
  }

  return {
    /** 当前主题的颜色配置（CSS 变量已解析为实际色值） */
    colors,
    isDark,
    getEventColor,
    getEventBorder,
  };
}
