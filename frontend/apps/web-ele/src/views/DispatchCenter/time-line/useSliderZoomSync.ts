/**
 * 缩放 Slider 与时间轴组件 zoomLevel 的双向同步
 *
 * 由 index.vue 抽出，逻辑保持不变：
 * - Slider → 时间轴：sliderZoom 变化时写入 timelineRef.zoomLevel（差异 > 0.01 才写，并持久化到 localStorage）
 * - 时间轴 → Slider：300ms 轮询读取 zoomLevel（滚轮缩放不会触发事件），差异 > 1% 才回写
 * - 时间轴组件因 :key 重挂载时，立即把缓存的缩放比例应用到新实例，并跳过一次同步周期
 *
 * @module time-line/useSliderZoomSync
 */

import type { Ref } from 'vue';

import { ref, watch } from 'vue';

export const SLIDER_ZOOM_KEY = 'dispatch_timeline_slider_zoom';
const SYNC_INTERVAL_MS = 300;

/** 时间轴组件对外暴露的 zoomLevel（defineExpose 已解包 ref） */
export interface ZoomExposed {
  zoomLevel?: number;
}

/** slider 百分比 → zoomLevel；仅当差异 > 0.01 才需要写入 */
export function shouldWriteZoomLevel(
  oldZl: number,
  sliderValue: number,
): boolean {
  return Math.abs(oldZl - sliderValue / 100) > 0.01;
}

/** zoomLevel → slider 百分比；仅当与当前 slider 差异 > 1 才需要回写 */
export function sliderValueFromZoom(
  zoomLevel: number,
  currentSlider: number,
): null | number {
  const sv = Math.round(zoomLevel * 100);
  return Math.abs(currentSlider - sv) > 1 ? sv : null;
}

export function useSliderZoomSync(
  timelineRef: Ref<null | undefined | ZoomExposed>,
) {
  const sliderZoom = ref(Number(localStorage.getItem(SLIDER_ZOOM_KEY)) || 100);

  watch(
    sliderZoom,
    (val) => {
      localStorage.setItem(SLIDER_ZOOM_KEY, String(val));
      if (timelineRef.value?.zoomLevel !== undefined) {
        const oldZl = timelineRef.value.zoomLevel;
        if (shouldWriteZoomLevel(oldZl, val)) {
          timelineRef.value.zoomLevel = val / 100;
        }
      }
    },
    { immediate: true },
  );

  let syncTimer: null | ReturnType<typeof setInterval> = null;
  /** 标记正在进行 zoom 恢复操作，跳过一次同步防止缓存被覆盖 */
  let skipSyncOnce = false;

  function startSliderSync() {
    if (syncTimer) return;
    syncTimer = setInterval(() => {
      if (skipSyncOnce) {
        skipSyncOnce = false;
        return;
      }
      if (timelineRef.value?.zoomLevel !== undefined) {
        const sv = sliderValueFromZoom(
          timelineRef.value.zoomLevel,
          sliderZoom.value,
        );
        if (sv !== null) sliderZoom.value = sv;
      }
    }, SYNC_INTERVAL_MS);
  }

  function stopSliderSync() {
    if (syncTimer) {
      clearInterval(syncTimer);
      syncTimer = null;
    }
  }

  /**
   * 当时间轴组件因 :key 变化重挂载时，重新应用缓存的缩放比例。
   *
   * 重挂载后 zoomLevel 恢复默认值 1.0，sync 定时器会读到默认值并反向覆盖
   * sliderZoom 和 localStorage；此处监听模板 ref，立即写入缓存值并跳过一次同步。
   */
  watch(timelineRef, (instance) => {
    if (instance?.zoomLevel !== undefined) {
      skipSyncOnce = true;
      instance.zoomLevel = sliderZoom.value / 100;
    }
  });

  /** 首次挂载：把 localStorage 恢复的缩放比例写入时间轴（需在 startSliderSync 之前调用） */
  function applyInitialZoom() {
    if (timelineRef.value?.zoomLevel !== undefined) {
      timelineRef.value.zoomLevel = sliderZoom.value / 100;
    }
  }

  return { applyInitialZoom, sliderZoom, startSliderSync, stopSliderSync };
}
