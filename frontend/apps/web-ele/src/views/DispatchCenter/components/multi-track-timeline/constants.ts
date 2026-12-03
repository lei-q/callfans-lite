/**
 * Timeline Scheme B — 多主轴时间轴组件常量配置
 *
 * 本文件集中管理组件所有可配置项，按功能模块分组：
 *
 *   1. COLORS       — 深色主题全部 Canvas 渲染颜色（38 个字段）
 *   2. LIGHT_COLORS — 浅色主题全部 Canvas 渲染颜色（与 COLORS 一一对应）
 *   3. LAYOUT       — Canvas 几何尺寸（轨道高度、事件大小、把手宽度等）
 *   4. EVENT_TEXT   — 事件内联文字的字体大小、位置和列宽
 *   5. SCALE_MAP    — 三档缩放预设（small/medium/large）的像素密度
 *   6. 时间常量      — FIVE_MIN_MS 等毫秒单位值
 *   7. NICE_INTERVALS — 刻度间隔候选列表（自动密度选择用）
 *   8. ZOOM_MIN / MAX — 滚轮缩放极限
 *   9. 交互常量      — 鼠标/触摸检测阈值
 *
 * 修改本文件的值即可同时影响深色和浅色模式的渲染效果，
 * 无需改动绘制函数代码。
 *
 * @module multi-track-timeline/constants
 */

import type { ScaleSize } from './types';

// ========================================================================
//  1. 颜色配置 — 深色主题（画布底色 #1C1E23）
// ========================================================================
// 适用场景：html.dark class 存在时。

export const COLORS = {
  // ========== 画布背景 ==========
  /** 画布背景色 — render() 中 fillRect(0,0,W,H) 全画布填充 */
  bg: '--el-fill-color-blank',

  // ========== 刻度尺（drawRuler） ==========
  /** 主刻度线颜色 — drawRuler 长刻度线的 strokeStyle。每格带有 HH:mm 时间标签 */
  tickMajor: '#888',
  /** 次刻度线颜色 — drawRuler 短刻度线的 strokeStyle。主刻度之间，无标签 */
  tickMinor: '#555',
  /** 刻度标签文字颜色 — drawRuler 时间标签 fillStyle */
  tickLabel: '#ccc',
  /** 选中高亮刻度线色 — 选中事件 startTime/endTime 对应刻度线的高亮色 */
  rulerHighlight: '#ffffff',
  /** 选中高亮次刻度线色 — 同上对应次刻度线（短刻度）的高亮 */
  rulerHighlightMinor: 'rgba(255,255,255,0.7)',

  // ========== 主轴轨道（drawTracks） ==========
  /** 主轴行分隔线颜色 — drawTracks 每行底部横线 strokeStyle */
  trackLine: '--el-fill-color-blank',
  /** 偶数行背景填充色 — drawTracks 偶数索引轨道行 fillRect */
  trackBgEven: '#383838',
  /** 奇数行背景填充色 — drawTracks 奇数索引轨道行 fillRect */
  trackBgAlt: '#383838',
  /** 轨道区域底部填充色 — drawTracks 轨道下方空白 fillStyle */
  trackFloor: '--el-fill-color-blank',
  /** 轨道区域底部分隔线色 — drawTracks 底部粗线 strokeStyle */
  trackFloorBorder: 'rgb(54, 54, 58)',
  /** 跨轨道目标高亮色 — drawCrossTrackHint 目标轨道 fillRect */
  trackHighlight: '#444',
  /** 悬停轨道增强高亮色 — drawCrossTrackHint hover 态边框 */
  trackHighlightHover: 'rgba(100,180,255,0.3)',

  // ========== 事件块渲染（drawOne / drawEvents） ==========
  /** 事件块默认填充色 — drawOne roundRect fillStyle。ECharts #5470c6 alpha=0.78 */
  eventDefault: 'rgba(84,112,198,0.78)',
  /** 事件块默认描边色 — drawOne roundRect strokeStyle */
  eventBorder: '#5b7fd6',
  /** 子事件默认填充色 — drawOne 嵌套事件 fillStyle。ECharts #fac858 */
  subEventDefault: 'rgba(250,200,88,0.8)',
  /** 子事件默认描边色 — drawOne 子事件 strokeStyle */
  subEventBorder: '#deae40',
  /** 标签文字颜色 — drawOne 事件块内标签 fillStyle */
  labelText: '#ffffff',
  /** 选中描边色 — isSel/isMultiSel 时 roundRect strokeStyle */
  selectionBorder: '#ffffff',
  /** 选中发光色 — isAnySelected 时 shadowColor。shadowBlur=6 */
  selectionShadow: 'rgba(255,255,255,0.7)',
  /** 冲突填充色 — isCf（冲突检测命中）时 fillStyle */
  conflictFill: 'rgba(238,102,102,0.55)',
  /** 冲突描边色 — isCf 时 strokeStyle */
  conflictBorder: '#ee6666',
  /** 拉伸把手颜色 — drawOne 左右把手 fillStyle */
  handleColor: 'rgba(255,255,255,0.6)',

  // ========== 交互辅助线（drawGuidelines / drawSelectionGuides） ==========
  /** 拖拽引导虚线色 — drawGuidelines 竖虚线 strokeStyle */
  guidelineColor: 'rgba(255,255,255,0.5)',
  /** 拖拽引导线标签色 — drawGuidelines 时间标签 fillStyle */
  guidelineText: 'rgba(255,255,255,0.8)',
  /** 选中参考虚线色 — drawSelectionGuides 竖虚线 strokeStyle */
  selectionGuideLine: 'rgba(255,255,255,0.25)',
  /** 选中参考线标签色 — drawSelectionGuides 时间标签 fillStyle */
  selectionGuideText: 'rgba(255,255,255,0.4)',
  /** 新轨道提示色 — drawCrossTrackHint 半透明区域 fillStyle */
  newTrackHint: 'rgba(255,255,255,0.15)',
  /** 幽灵轨道标签色 — drawOneGhost 方向标签 fillStyle */
  ghostTrackLabel: 'rgba(255,255,255,0.25)',

  // ========== 当前时间线（drawNowLine） ==========
  /** 当前时间线色 — drawNowLine 竖线 strokeStyle */
  nowLine: '#ff4444',
  /** 当前时间标签背景色 — drawNowLine 气泡 fillStyle */
  nowLabelBg: 'rgba(255,60,60,0.85)',
  /** 当前时间标签文字色 — drawNowLine 气泡文字 fillStyle */
  nowLabelText: '#fff',

  // ========== 已过期遮罩（drawOne） ==========
  /** 已过期遮罩色 — endTime<=now 时覆盖 fillStyle */
  expiredOverlay: 'rgba(80,80,80,0.85)',

  // ========== 主轴数量限制 ==========
  /** 主轴上限警告色 — drawTracks trackLimitReached 警告线 */
  trackLimitWarn: 'rgba(255,150,30,0.7)',
  /** 虚拟主轴拒绝色 — drawGhostTracks 达上限时幽灵轨道 fillStyle */
  ghostTrackReject: 'rgba(255,50,50,0.35)',

  // ========== 跨主轴时间对齐（drawOne） ==========
  /** 时间对齐高亮外发光 — isSameTimeHL 时 shadowColor */
  alignmentHighlight: 'rgba(100,255,180,0.7)',
  /** 时间对齐边框色 — isSameTimeHL 时 strokeStyle */
  alignmentBorder: '#64ffb4',

  // ========== Y 轴时间吸附（drawSnapHighlight） ==========
  /** 吸附目标高亮色 — drawSnapHighlight fillStyle */
  snapHighlight: 'rgba(255,200,50,0.8)',
  /** 吸附线颜色 — drawSnapHighlight strokeStyle */
  snapLine: '#ffc832',

  // ========== 右下角缩放指示器 ==========
  /** 缩放指示器背景色 — render() 百分比背景 fillStyle */
  zoomBg: 'rgba(0,0,0,0.4)',
  /** 缩放指示器文字色 — render() 百分比文字 fillStyle */
  zoomText: 'rgba(255,255,255,0.45)',

  // ========== 事件块内联文本（drawOne 双行布局第二行） ==========
  /** 第二行文字色 — drawOne 时长+数据汇总 fillStyle */
  eventDetailText: 'rgba(255,255,255,0.55)',
  /** 选中缩放百分比色 — drawOne isSel 时 zoomLevel 百分比 fillStyle */
  eventZoomText: 'rgba(255,255,255,0.5)',
} as const;

export interface ThemeColors {
  bg: string;
  tickMajor: string;
  tickMinor: string;
  tickLabel: string;
  rulerHighlight: string;
  rulerHighlightMinor: string;
  trackLine: string;
  trackBgEven: string;
  trackBgAlt: string;
  trackFloor: string;
  trackFloorBorder: string;
  trackHighlight: string;
  trackHighlightHover: string;
  eventDefault: string;
  eventBorder: string;
  subEventDefault: string;
  subEventBorder: string;
  labelText: string;
  selectionBorder: string;
  selectionShadow: string;
  conflictFill: string;
  conflictBorder: string;
  handleColor: string;
  guidelineColor: string;
  guidelineText: string;
  selectionGuideLine: string;
  selectionGuideText: string;
  newTrackHint: string;
  ghostTrackLabel: string;
  nowLine: string;
  nowLabelBg: string;
  nowLabelText: string;
  expiredOverlay: string;
  trackLimitWarn: string;
  ghostTrackReject: string;
  alignmentHighlight: string;
  alignmentBorder: string;
  snapHighlight: string;
  snapLine: string;
  zoomBg: string;
  zoomText: string;
  eventDetailText: string;
  eventZoomText: string;
}

// ========================================================================
//  2. 颜色配置 — 浅色主题（画布底色 #ffffff）
// ========================================================================

export const LIGHT_COLORS: ThemeColors = {
  // ---- 画布 ----
  /** 画布背景色 — render() fillRect 全画布填充。白色底让 #eeeeee 主轴行产生"面板内嵌"的层次感 */
  bg: '#ffffff',

  // ---- 刻度尺（drawRuler） ----
  /** 主刻度线颜色 — drawRuler 长刻度线 strokeStyle。深灰在白底上清晰可见（深色模式用亮灰 #888） */
  tickMajor: '#999',
  /** 次刻度线颜色 — drawRuler 短刻度线 strokeStyle。比主刻度更浅，形成次要视觉层次 */
  tickMinor: '#d0d0d0',
  /** 刻度标签文字颜色 — drawRuler 时间标签 fillStyle。深灰确保在白底上读得清 */
  tickLabel: '#555',
  /** 选中高亮刻度线色 — 选中事件 startTime/endTime 刻度线高亮。深灰替代白色，在白底上形成对比 */
  rulerHighlight: '#333333',
  /** 选中高亮次刻度线色 — 同上对应短刻度。半透明深灰叠加在浅灰次刻度线上 */
  rulerHighlightMinor: 'rgba(51,51,51,0.5)',

  // ---- 主轴轨道（drawTracks） ----
  /** 主轴行分隔线颜色 — drawTracks 每行底部横线。白色与画布同色，弱化分割感 */
  trackLine: '#fff',
  /** 偶数行背景色 — drawTracks 偶数索引轨道 fillRect。统一浅灰 #eeeeee 与白底画布形成面板层次 */
  trackBgEven: '#eeeeee',
  /** 奇数行背景色 — drawTracks 奇数索引轨道 fillRect。与偶数行同色保持一致性 */
  trackBgAlt: '#eeeeee',
  /** 轨道区域底部填充色 — drawTracks 轨道下方空白区域 fillRect。与画布同色 */
  trackFloor: '#ffffff',
  /** 轨道区域底部分隔线 — drawTracks 底部粗线 strokeStyle。浅灰标记轨道区下边界 */
  trackFloorBorder: '#dddddd',
  /** 跨轨道目标高亮色 — drawCrossTrackHint 目标轨道 fillRect。淡蓝 #e6f4ff 在白底上可见 */
  trackHighlight: '#e6f4ff',
  /** 悬停轨道增强高亮色 — drawCrossTrackHint hover 态半透明蓝边框。叠加在 trackHighlight 上 */
  trackHighlightHover: 'rgba(24,144,255,0.15)',

  // ---- 事件块渲染（drawOne / drawEvents） ----
  /** 事件默认填充色 — drawOne roundRect fillStyle。与深色一致，事件本身颜色不区分主题 */
  eventDefault: 'rgba(84,112,198,0.78)',
  /** 事件默认描边色 — drawOne roundRect strokeStyle。浅色用 transparent 去除边框，更简洁 */
  eventBorder: 'transparent',
  /** 子事件默认填充色 — drawOne 嵌套事件 fillStyle。金色调 */
  subEventDefault: 'rgba(250,200,88,0.8)',
  /** 子事件默认描边色 — drawOne 子事件 strokeStyle */
  subEventBorder: '#c99825',
  /** 标签文字颜色 — drawOne 事件块内标签 fillStyle。深色 #1a1a1a 在白/蓝事件上可读 */
  labelText: '#1a1a1a',
  /** 选中描边色 — isSel/isMultiSel 时 roundRect strokeStyle。Ant Design 主色蓝代替深色的白框 */
  selectionBorder: '#1677ff',
  /** 选中发光色 — isAnySelected 时 shadowColor。淡蓝外发光形成选中反馈 */
  selectionShadow: 'rgba(22,119,255,0.25)',
  /** 冲突填充色 — isCf 时 fillStyle。红色半透明标记时间重叠 */
  conflictFill: 'rgba(238,102,102,0.4)',
  /** 冲突描边色 — isCf 时 strokeStyle */
  conflictBorder: '#ee6666',
  /** 拉伸把手颜色 — drawOne 左右把手 fillStyle。半透明深色在白底事件上可见 */
  handleColor: 'rgba(0,0,0,0.15)',

  // ---- 交互辅助线 ----
  /** 拖拽引导虚线色 — drawGuidelines 竖虚线 strokeStyle。半透明深色在白底可见 */
  guidelineColor: 'rgba(0,0,0,0.3)',
  /** 拖拽引导线标签色 — drawGuidelines 时间标签 fillStyle */
  guidelineText: 'rgba(0,0,0,0.7)',
  /** 选中参考虚线色 — drawSelectionGuides 竖虚线 strokeStyle */
  selectionGuideLine: 'rgba(0,0,0,0.15)',
  /** 选中参考线标签色 — drawSelectionGuides 时间标签 fillStyle */
  selectionGuideText: 'rgba(0,0,0,0.3)',
  /** 新轨道提示色 — drawCrossTrackHint 半透明区域 fillStyle */
  newTrackHint: 'rgba(0,0,0,0.06)',
  /** 幽灵轨道标签色 — drawOneGhost 方向标签 fillStyle */
  ghostTrackLabel: 'rgba(0,0,0,0.12)',

  // ---- 当前时间线（drawNowLine） ----
  /** 当前时间线色 — drawNowLine 竖线 strokeStyle。红色保持醒目 */
  nowLine: '#cf1322',
  /** 当前时间标签背景色 — drawNowLine 气泡 fillStyle */
  nowLabelBg: 'rgba(207,19,34,0.85)',
  /** 当前时间标签文字色 — drawNowLine 气泡文字 fillStyle */
  nowLabelText: '#fff',

  // ---- 已过期遮罩 ----
  /** 已过期遮罩色 — endTime<=now 时覆盖 fillStyle。浅灰在白底上形成柔和对比 */
  expiredOverlay: 'rgba(220,220,220,0.9)',

  // ---- 主轴数量限制 ----
  /** 主轴上限警告色 — drawTracks trackLimitReached 警告线 */
  trackLimitWarn: 'rgba(250,84,28,0.7)',
  /** 虚拟主轴拒绝色 — drawGhostTracks 达上限时幽灵轨道 fillStyle。红色表示操作被拒绝 */
  ghostTrackReject: 'rgba(207,19,34,0.25)',

  // ---- 跨主轴时间对齐 ----
  /** 时间对齐高亮外发光 — isSameTimeHL 时 shadowColor。绿色外发光标记跨主轴时间对齐 */
  alignmentHighlight: 'rgba(82,196,26,0.5)',
  /** 时间对齐边框色 — isSameTimeHL 时 strokeStyle */
  alignmentBorder: '#52c41a',

  // ---- Y 轴时间吸附 ----
  /** 吸附目标高亮色 — drawSnapHighlight fillStyle。金色标记吸附预览 */
  snapHighlight: 'rgba(255,180,30,0.6)',
  /** 吸附线颜色 — drawSnapHighlight strokeStyle */
  snapLine: '#d48806',

  // ---- 缩放指示器 ----
  /** 缩放指示器背景色 — render() 百分比 bar 背景 fillStyle */
  zoomBg: 'rgba(0,0,0,0.08)',
  /** 缩放指示器文字色 — render() 百分比文字 fillStyle */
  zoomText: 'rgba(0,0,0,0.55)',

  // ---- 事件内联文本 ----
  /** 第二行文字色 — drawOne 时长+数据汇总 fillStyle。比标签浅，形成信息层次 */
  eventDetailText: 'rgba(0,0,0,0.45)',
  /** 选中缩放百分比色 — drawOne isSel 时 zoomLevel 百分比 fillStyle */
  eventZoomText: 'rgba(0,0,0,0.35)',
};

// ========================================================================
//  3. 布局尺寸 — Canvas 几何常量（单位：CSS px）
// ========================================================================
// 所有尺寸均为逻辑像素，DPR 处理在 render() 中统一进行。

export const LAYOUT = {
  /** 刻度尺底部 Y 坐标 — drawRuler 中刻度线终点（刻度线从 axisY-14 到 axisY+6）。也是主轴区域起始参考线 */
  axisY: 72,
  /** 单条主轴轨道行高度 — drawTracks 每行 fillRect 高度。事件块在行内垂直居中：(trackRowH-eventH)/2 */
  trackRowH: 58,
  /** 主轴区域顶部 Y = axisY + 18px（刻度尺底部到第一条轨道的间距） */
  trackAreaTop: 72 + 18,
  /** 刻度尺总高度 — 等同 trackAreaTop，ruler 区域从 y=0 到 y=90 */
  rulerH: 90,
  /** 容器底部最小边距 — 防止最后一条主轴贴容器底部 */
  areaPadB: 14,
  /** 主轴区域上下内边距 — computeTracks 中用于轨道集垂直居中的 padding 值 */
  trackAreaPadding: 68,
  /** 主事件块高度 — drawOne 中 roundRect 的 eh。在 trackRowH=58 行内垂直居中 */
  eventH: 38,
  /** 子事件块高度 — drawOne 子事件 roundRect 的 eh。嵌套在父事件底部区域显示 */
  subEventH: 18,
  /** 事件块圆角半径 — roundRect 圆角。子事件固定使用 2px */
  eventRadius: 3,
  /** 拉伸把手显示宽度 — drawOne 事件块左右两侧把手的可视宽度 */
  handleW: 5,
  /** 拉伸把手命中热区宽度 — htl() 中用于命中检测，大于显示宽度提升交互体验 */
  handleHitW: 7,
  /** 事件块最小显示宽度 — drawOne 中 Math.max(rawW, minEventW)。防止极短事件（如 10s）不可见 */
  minEventW: 110,
  /** 跨轨道拖拽死区 — updateCT 中鼠标需偏离原轨道中心超过此值才触发跨轨道迁移 */
  crossTrackDeadZone: 5,
  /** 跨主轴时间对齐高亮边框线宽 — drawOne isSameTimeHL 时的 lineWidth */
  alignmentBorderWidth: 3,
  /** 悬停轨道高亮边框线宽 — drawCrossTrackHint trackHighlightHover 边框 */
  trackHighlightBorderWidth: 2,
} as const;

// ========================================================================
//  4. 事件内联文本渲染
// ========================================================================
//  4. 事件内联文本渲染
// ========================================================================

export const EVENT_TEXT = {
  /** 主事件第一行名称字号 — drawOne Row1 ctx.font。12px 在 38px 高事件块内舒适可读 */
  nameFontSize: 11,
  /** 主事件第二行时长/数据字号 — drawOne Row2 ctx.font。10px 比名称小一号形成层次 */
  detailFontSize: 10,
  /** 子事件单行字号 — drawOne 子事件 ctx.font。10px 适配 18px 高的窄事件块 */
  subFontSize: 10,
  /** 第一行距事件顶部偏移 — Row1 baseline = ey + row1OffsetY */
  row1OffsetY: 13,
  /** 第二行距事件底部偏移 — Row2 baseline = ey + eventH - row2OffsetFromBottom */
  row2OffsetFromBottom: 4,
  /** 时长文本最大像素宽度 — 超出则 truncateText() 截断加省略号 */
  durationMaxW: 32,
  /** 时长列与数据汇总列间距 — summaryX = labelX + durationColW */
  durationGap: 6,
  /** 时长列总宽度 = durationMaxW + durationGap */
  durationColW: 36,
} as const;

// ========================================================================
//  5. 缩放级别
// ========================================================================

/** 缩放级别 → 每 5 分钟像素数。实际 pxPerMs = (SCALE_MAP[size]/300000)*zoomLevel */
export const SCALE_MAP: Record<ScaleSize, number> = {
  small: 30, // 紧凑：5min=30px，适合数小时跨度
  medium: 40, // 默认：5min=40px，密度与可读性平衡
  large: 60, // 宽松：5min=60px，适合精细查看密集事件
};

// ========================================================================
//  6. 时间常量（ms）
// ========================================================================

export const FIVE_MIN_MS = 300_000; // 刻度计算基础单位（5分钟）
export const ONE_MIN_MS = 60_000; // 凌晨日期判断：hh=00&&mm=00 时显示完整日期
export const MIN_EVENT_MS = 10_000; // 事件最短持续时间约束（10s）
export const TEN_SEC_MS = 10_000; // NICE_INTERVALS 候选值
export const FIVE_SEC_MS = 5_000; // NICE_INTERVALS 候选值
export const ONE_SEC_MS = 1_000; // NICE_INTERVALS 候选值（需高倍缩放）

// ========================================================================
//  7. 刻度间隔候选列表（ms）
// ========================================================================

/** getTickIntervals() 遍历此列表选择最佳刻度密度。从 1s 到 24h 覆盖全精度范围 */
export const NICE_INTERVALS: number[] = [
  1_000, 5_000, 10_000, 15_000, 30_000, 60_000, 100_000, 300_000, 600_000,
  900_000, 1_200_000, 1_800_000, 3_600_000, 7_200_000, 14_400_000, 86_400_000,
];

// ========================================================================
//  8. 缩放极限
// ========================================================================

export const ZOOM_MIN = 0.1; // 10% — 可查看数天跨度
export const ZOOM_MAX = 30.0; // 3000% — 可显示秒级精度

// ========================================================================
//  9. 交互阈值
// ========================================================================

export const NLHW = 6; // 当前时间线悬停检测宽度（px）
export const TRACK_ADD_MAX_MARGIN = 100; // 新增主轴最大 Y 方向边距（px）

// ========================================================================
//  10. 事件状态颜色映射（根据 EventStatus 驱动事件块渲染颜色）
// ========================================================================

/** 事件状态（eventStatus）→ 填充颜色（rgba 格式） */
export const STATUS_COLOR_MAP: Record<string, string> = {
  NOT_STARTED: 'rgba(64,158,255,0.85)', // 蓝色 — 未开始
  STARTED: 'rgba(103,194,58,0.85)', // 绿色 — 已开始（运行中）
  PAUSED: 'rgba(230,162,60,0.85)', // 黄色 — 已暂停
  FINISHED: 'rgba(144,147,153,0.85)', // 灰色 — 已完成
  FAILED: 'rgba(245,108,108,0.85)', // 红色 — 已失败
  CANCELLED: 'rgba(184,146,124,0.85)',
  CANCELED: 'rgba(184,146,124,0.85)',
};

/** 事件状态（eventStatus）→ i18n key（展示时用 $t 翻译，随语言切换） */
export const STATUS_LABEL_KEY_MAP: Record<string, string> = {
  NOT_STARTED: 'dispatchCenter.tooltip.status.notStarted',
  STARTED: 'dispatchCenter.tooltip.status.started',
  PAUSED: 'dispatchCenter.tooltip.status.paused',
  FINISHED: 'dispatchCenter.tooltip.status.finished',
  FAILED: 'dispatchCenter.tooltip.status.failed',
  CANCELLED: 'dispatchCenter.tooltip.status.cancelled',
  CANCELED: 'dispatchCenter.tooltip.status.cancelled',
};

// ========================================================================
//  11. 时间轴视口 / 右键菜单 / 结束线拖动等魔法数字集中定义
// ========================================================================

/** 12 小时（ms）— 未选中项目时时间轴起点往前推的时长 */
export const HALF_DAY_MS = 12 * 60 * 60 * 1000;
/** 24 小时（ms）— 项目仅有开始时间时的结束时间兜底跨度 */
export const ONE_DAY_MS = 24 * 60 * 60 * 1000;
/** 结束线拖动：鼠标距边缘多少 px 内触发自动滚动 */
export const AUTO_PAN_ZONE = 60;
/** 结束线拖动：自动滚动速度（px/frame） */
export const AUTO_PAN_SPEED = 8;
/** 结束线命中判定宽度（px） */
export const END_LINE_HIT_PX = 8;
/** 结束线/起始线超出可视区多少 px 内仍视为可见 */
export const BOUNDARY_VISIBLE_MARGIN = 10;
/** goToProjectStart：项目开始线距可视区左右边缘的最小可见偏移（px） */
export const MIN_VISIBLE_OFFSET = 100;
/** goToNow / goToProjectStart：目标时间默认落在视口宽度的 1/N 处 */
export const PAN_TARGET_RATIO = 5;
/** 右键菜单预估尺寸（px）：单项高度、上下内边距、宽度、新增菜单高度 */
export const CONTEXT_MENU = {
  itemH: 36,
  padding: 8,
  width: 160,
  createModeH: 120,
} as const;
/** 项目起止边界线颜色 */
export const BOUNDARY_COLORS = {
  start: '#52c41a',
  startLabelBg: 'rgba(82,196,26,0.85)',
  end: '#fa8c16',
  endLabelBg: 'rgba(250,140,22,0.85)',
  endInvalid: '#ff4d4f',
  endInvalidLabelBg: 'rgba(255,77,79,0.85)',
} as const;
/** 刻度间隔小于该值（1 分钟）时标签显示到秒 */
export const SHOW_SECONDS_BELOW_MS = 60_000;

// ========================================================================
//  12. 拖拽交互阈值
// ========================================================================

/** Y 轴吸附检测阈值（px）：拖拽事件起止与其它事件起止距离在此范围内显示吸附线 */
export const SNAP_PX = 8;
/** pointerdown 后水平位移超过该值（px）才进入 drag-body */
export const DRAG_START_THRESHOLD_PX = 3;
/** 多选模式下 Y 方向拖动超过该值（px）视为尝试跨轨道（被阻止） */
export const Y_BLOCK_THRESHOLD_PX = 8;
/** pan 位移不足该值（px）视为点击空白区域 */
export const PAN_CLICK_THRESHOLD_PX = 3;
/** 拖拽结束时起止时间任一变化超过该值（ms）才视为"发生了移动" */
export const DRAG_MOVED_MIN_MS = 1000;
/** 鼠标距项目起止边界线多少 px 内视为悬停 */
export const BOUNDARY_HOVER_PX = 8;
