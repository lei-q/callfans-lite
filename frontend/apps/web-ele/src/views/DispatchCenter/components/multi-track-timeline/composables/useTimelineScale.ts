/**
 * Timeline Scheme B — 缩放与坐标映射 Composable
 *
 * 管理时间轴的缩放级别、刻度计算和像素 ↔ 时间坐标双向映射。
 * 包含滚轮缩放事件处理，以鼠标位置为锚点进行缩放。
 *
 * @module multi-track-timeline/composables/useTimelineScale
 */
import { computed, ref } from 'vue';

import {
  FIVE_MIN_MS,
  NICE_INTERVALS,
  SCALE_MAP,
  ZOOM_MAX,
  ZOOM_MIN,
} from '../constants';
import type { ScaleConfig, ScaleSize } from '../types';

/**
 * 缩放与坐标映射 composable
 *
 * @param size - 当前缩放预设级别（来自父组件 props）
 * @returns 缩放级别、刻度计算和坐标映射的响应式状态与方法
 */
export function useTimelineScale(size: Ref<ScaleSize>) {
  // ====== 状态 ======

  /** 当前缩放倍数（1.0 = 100%，范围 ZOOM_MIN ~ ZOOM_MAX） */
  const zoomLevel = ref(1.0);

  /**
   * 当前缩放配置（computed）
   *
   * 由 size 和 zoomLevel 动态计算，包含 pixelsPerMs 和 msPerPixel。
   * 所有坐标映射函数依赖此配置。
   */
  const scaleConfig = computed<ScaleConfig>(() => {
    const ppx = (SCALE_MAP[size.value] / FIVE_MIN_MS) * zoomLevel.value;
    return { pixelsPerMs: ppx, msPerPixel: 1 / ppx };
  });

  // ====== 刻度计算 ======

  /**
   * 根据当前缩放比例自动选择最佳的主/次刻度间隔
   *
   * 优先使用预定义的刻度对，通过检查次级刻度在屏幕上的像素宽度
   * （18~100px）来选择最合适的间隔。
   * 若无匹配的预定义间隔，则从 NICE_INTERVALS 中按最接近原则选择。
   *
   * @returns 包含 majorMs（主刻度间隔）和 minorMs（次刻度间隔）的对象
   */
  function getTickIntervals(): { majorMs: number; minorMs: number } {
    const sc = scaleConfig.value;
    // 密集的刻度级别列表 — 缩小相邻级别的跳跃幅度，使刻度切换更丝滑
    const PREFERRED = [
      { major: 1_000, minor: 1_000 },            // 1s / 1s
      { major: 2_000, minor: 1_000 },            // 2s / 1s
      { major: 5_000, minor: 1_000 },            // 5s / 1s
      { major: 10_000, minor: 2_000 },           // 10s / 2s
      { major: 15_000, minor: 5_000 },           // 15s / 5s
      { major: 30_000, minor: 5_000 },           // 30s / 5s
      { major: 60_000, minor: 10_000 },          // 1min / 10s
      { major: 120_000, minor: 20_000 },         // 2min / 20s
      { major: 180_000, minor: 30_000 },         // 3min / 30s
      { major: 300_000, minor: 60_000 },         // 5min / 1min
      { major: 450_000, minor: 150_000 },        // 7.5min / 2.5min
      { major: 600_000, minor: 150_000 },        // 10min / 2.5min
      { major: 900_000, minor: 300_000 },        // 15min / 5min
      // { major: 1_200_000, minor: 300_000 },      // 20min / 5min
      { major: 1_800_000, minor: 600_000 },      // 30min / 10min
      // { major: 2_700_000, minor: 900_000 },      // 45min / 15min
      { major: 3_600_000, minor: 900_000 },      // 1h / 15min
      // { major: 5_400_000, minor: 1_800_000 },    // 1.5h / 30min
      { major: 7_200_000, minor: 1_800_000 },    // 2h / 30min
      // { major: 10_800_000, minor: 3_600_000 },   // 3h / 1h
      { major: 14_400_000, minor: 3_600_000 },   // 4h / 1h
      { major: 21_600_000, minor: 7_200_000 },   // 6h / 2h
      { major: 43_200_000, minor: 7_200_000 },   // 12h / 2h
      { major: 86_400_000, minor: 14_400_000 },  // 24h / 4h
    ];
    for (const { minor, major } of PREFERRED) {
      const px = minor * sc.pixelsPerMs;
      // 动态最小像素阈值：1s 需要 ≥8px，5s 需要 ≥4px，其他 ≥18px
      const minPx = major <= 1_000 ? 8 : major <= 5_000 ? 4 : 18;
      if (px >= minPx && px <= 100) return { majorMs: major, minorMs: minor };
    }
    // fallback: 从 NICE_INTERVALS 中找最接近理想间隔的值
    const ideal = 50 / sc.pixelsPerMs;
    let m = NICE_INTERVALS[0]!;
    let bd = Infinity;
    for (const iv of NICE_INTERVALS) {
      const d = Math.abs(iv - ideal);
      if (d < bd) { bd = d; m = iv; }
    }
    const M = m * 4;
    return { majorMs: M, minorMs: m };
  }

  // ====== 坐标映射 ======

  /**
   * 将时间戳转换为 Canvas X 像素坐标
   *
   * @param t - Unix 时间戳（毫秒）
   * @param panOffset - 当前平移偏移量（像素）
   * @param startTime - 时间轴起始时间戳
   * @param sc - 可选缩放配置，默认使用当前 scaleConfig
   * @returns Canvas X 像素坐标（受 panOffset 影响）
   */
  function timeToX(t: number, panOffset: number, startTime: number, sc?: ScaleConfig): number {
    const s = sc ?? scaleConfig.value;
    return (t - startTime) * s.pixelsPerMs - panOffset;
  }

  /**
   * 将 Canvas X 像素坐标转换为时间戳
   *
   * @param x - Canvas X 像素坐标
   * @param panOffset - 当前平移偏移量（像素）
   * @param startTime - 时间轴起始时间戳
   * @param sc - 可选缩放配置，默认使用当前 scaleConfig
   * @returns Unix 时间戳（毫秒）
   */
  function xToTime(x: number, panOffset: number, startTime: number, sc?: ScaleConfig): number {
    const s = sc ?? scaleConfig.value;
    return startTime + (x + panOffset) / s.pixelsPerMs;
  }

  /**
   * 将像素位移转换为毫秒时间差
   *
   * @param dx - 像素位移量
   * @returns 对应的时间差（毫秒），正数表示时间前进
   */
  function dxToMs(dx: number): number {
    return Math.round(dx * scaleConfig.value.msPerPixel);
  }

  // ====== 滚轮缩放 ======

  /**
   * 滚轮缩放事件处理
   *
   * 以鼠标位置为锚点缩放时间轴。向上滚轮放大，向下滚轮缩小。
   *
   * @param e - WheelEvent 事件对象
   * @param canvasRect - Canvas 元素的 getBoundingClientRect()
   * @param panOffset - 当前平移偏移量（ref，会被更新）
   * @param startTime - 时间轴起始时间戳
   */
  function onWheel(
    e: WheelEvent,
    canvasRect: DOMRect,
    panOffset: Ref<number>,
    startTime: number,
  ): void {
    e.preventDefault();

    // 归一化 delta
    let delta = e.deltaY;
    if (e.deltaMode === 1) delta *= 16;
    else if (e.deltaMode === 2) delta *= 800;
    const d = delta / 120;
    if (Math.abs(d) < 0.005) return;

    const mx = e.clientX - canvasRect.left;
    const mt = xToTime(mx, panOffset.value, startTime);
    const factor = Math.exp(-d * 0.1);
    const nz = Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, zoomLevel.value * factor));
    if (Math.abs(nz - zoomLevel.value) < 1e-9) return;

    zoomLevel.value = nz;
    panOffset.value = (mt - startTime) * scaleConfig.value.pixelsPerMs - mx;
  }

  // ====== 导出 ======

  return {
    /** 当前缩放倍数 */
    zoomLevel,
    /** 当前缩放配置（computed） */
    scaleConfig,
    /** 自动选择最佳刻度间隔 */
    getTickIntervals,
    /** 时间戳 → Canvas X 像素坐标 */
    timeToX,
    /** Canvas X 像素坐标 → 时间戳 */
    xToTime,
    /** 像素位移 → 毫秒时间差 */
    dxToMs,
    /** 滚轮缩放事件处理 */
    onWheel,
  };
}

// Type-only import for Vue ref, not used at runtime
import type { Ref } from 'vue';
