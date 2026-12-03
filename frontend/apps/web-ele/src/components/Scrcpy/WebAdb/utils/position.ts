/**
 * Scrcpy WebAdb — 弹窗位置计算工具
 *
 * 职责：根据当前已打开的大屏弹窗计算下一个弹窗的初始位置。
 * 纯 DOM 计算，不依赖 Vue 响应式。
 */

/** 默认弹窗位置（约屏幕中央偏上） */
const DEFAULT_X_RATIO = 0.4;
const DEFAULT_Y_RATIO = 0.05;
/** 每个新弹窗在已有弹窗基础上的像素偏移量 */
const STACK_OFFSET_PX = 50;

/**
 * 弹窗位置对象
 */
export interface ModalPosition {
  left: string;
  top: string;
}

/**
 * 计算下一个大屏弹窗的初始像素坐标。
 *
 * 规则：
 * - 无已存在弹窗 → 使用默认位置（屏幕 40% x, 5% y）
 * - 有已存在弹窗 → 取最后一个弹窗位置 + 50px 偏移
 *
 * @returns 弹窗 { left, top } CSS 像素值
 */
export function computeNextPosition(): ModalPosition {
  const modals = document.querySelectorAll('.gy-drag-modal.fixed');

  if (modals.length === 0) {
    return {
      left: `${Math.round(window.innerWidth * DEFAULT_X_RATIO)}px`,
      top: `${Math.round(window.innerHeight * DEFAULT_Y_RATIO)}px`,
    };
  }

  const last = modals[modals.length - 1] as HTMLElement;
  const rect = last.getBoundingClientRect();
  return {
    left: `${rect.left + STACK_OFFSET_PX}px`,
    top: `${rect.top + STACK_OFFSET_PX}px`,
  };
}

/**
 * 获取当前已存在的最后一个大屏弹窗的实际位置（不偏移）。
 * 用于替换模式（maxLargeScreens=1）下复用旧弹窗位置。
 *
 * @returns 弹窗位置；无弹窗时返回 null
 */
export function getExistingModalPosition(): ModalPosition | null {
  const existing = document.querySelector('.gy-drag-modal.fixed');
  if (!existing) return null;

  const rect = existing.getBoundingClientRect();
  return { left: `${rect.left}px`, top: `${rect.top}px` };
}

/**
 * 默认弹窗位置（静态值，用于重置和初始化）。
 *
 * @returns { left, top } CSS 像素值
 */
export function getDefaultModalPosition(): ModalPosition {
  return {
    left: `${Math.round(window.innerWidth * DEFAULT_X_RATIO)}px`,
    top: `${Math.round(window.innerHeight * DEFAULT_Y_RATIO)}px`,
  };
}
