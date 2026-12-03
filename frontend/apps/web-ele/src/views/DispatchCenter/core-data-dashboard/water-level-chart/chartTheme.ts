/**
 * 水位图 echarts 文字 / UI 颜色（按明暗主题切换）
 *
 * @module water-level-chart/chartTheme
 */

export interface ChartUi {
  /** X 轴线 */
  axisLine: string;
  /** X 轴标签（普通） */
  axisLabel: string;
  /** X 轴标签（未来区域） */
  axisLabelMuted: string;
  /** legend 文字 */
  legendText: string;
  /** tooltip 背景 */
  tooltipBg: string;
  /** tooltip 边框 */
  tooltipBorder: string;
  /** tooltip 文字 */
  tooltipText: string;
  /** dataZoom 背景 */
  zoomBg: string;
  /** dataZoom 边框 */
  zoomBorder: string;
  /** dataZoom 文字 */
  zoomText: string;
}

export const DARK_CHART_UI: ChartUi = {
  tooltipBg: 'rgba(10, 22, 40, 0.85)',
  tooltipBorder: 'rgba(255,255,255,0.15)',
  tooltipText: '#ffffff',
  legendText: 'rgba(255,255,255,0.8)',
  axisLine: 'rgba(255,255,255,0.2)',
  axisLabel: 'rgba(255,255,255,0.6)',
  axisLabelMuted: 'rgba(255,255,255,0.25)',
  zoomBorder: 'rgba(255,255,255,0.15)',
  zoomBg: 'rgba(10, 22, 40, 0.6)',
  zoomText: 'rgba(255,255,255,0.6)',
};

export const LIGHT_CHART_UI: ChartUi = {
  tooltipBg: 'rgba(255, 255, 255, 0.95)',
  tooltipBorder: 'rgba(0, 0, 0, 0.1)',
  tooltipText: '#333333',
  legendText: 'rgba(0, 0, 0, 0.65)',
  axisLine: 'rgba(0, 0, 0, 0.15)',
  axisLabel: 'rgba(0, 0, 0, 0.45)',
  axisLabelMuted: 'rgba(0, 0, 0, 0.2)',
  zoomBorder: 'rgba(0, 0, 0, 0.1)',
  zoomBg: 'rgba(0, 0, 0, 0.05)',
  zoomText: 'rgba(0, 0, 0, 0.45)',
};

export function getChartUi(isDark: boolean): ChartUi {
  return isDark ? DARK_CHART_UI : LIGHT_CHART_UI;
}
