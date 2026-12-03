/**
 * Scrcpy WebAdb — 屏幕尺寸与比例计算工具
 *
 * 职责：宽高比转换、尺寸交换判定、容器样式计算。
 * 纯函数，不依赖 Vue 响应式，所有参数显式传入。
 */

/**
 * 将设备的宽高比（width/height）转换为始终 ≥1 的"纵向比例"。
 * 用于计算小屏/大屏容器的垂直尺寸。
 *
 * @param aspectRatio - 设备真实宽高比（width/height），null 或 ≤0 时使用 16:9 兜底
 * @returns 纵向比例（≥1），如 16:9 → 1.77
 */
export function calcTallRatio(aspectRatio: number | null): number {
  if (aspectRatio == null || aspectRatio <= 0) return 1.77;
  return aspectRatio >= 1 ? aspectRatio : 1 / aspectRatio;
}

/**
 * 根据基准宽度和纵向比例计算容器高度。
 *
 * @param baseWidth - 基准宽度（小屏 widthSmall 或大屏 widthLarge）
 * @param tallRatio - 由 calcTallRatio 计算的纵向比例
 * @returns 向上取整的高度值
 */
export function calcContainerHeight(
  baseWidth: number | string,
  tallRatio: number,
): number {
  return Math.ceil(Number(baseWidth) * tallRatio);
}

/**
 * 判定是否应交换容器宽高两个维度。
 *
 * @param deviceIsLandscape - 设备原始方向是否为横屏（aspectRatio >= 1）
 * @param shouldSwapFromRotation - 用户旋转导致的交换标记（rotation % 180 !== 0）
 * @returns true 表示应交换宽高
 */
export function resolveDimensionSwap(
  deviceIsLandscape: boolean,
  shouldSwapFromRotation: boolean,
): boolean {
  // 设备方向与用户旋转异或：仅一个为 true 时交换
  return deviceIsLandscape !== shouldSwapFromRotation;
}
