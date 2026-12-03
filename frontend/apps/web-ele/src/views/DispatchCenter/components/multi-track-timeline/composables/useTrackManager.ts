/**
 * Timeline Scheme B — 轨道管理 Composable
 *
 * 管理时间轴主轴的创建、排序、查询和布局计算。
 * 负责动态调整容器高度、轨道上限检测和闪烁警告。
 *
 * @module multi-track-timeline/composables/useTrackManager
 */
import { ref } from 'vue';

import { LAYOUT } from '../constants';
import type { TimelineEvent, TrackInfo } from '../types';

/**
 * 轨道管理 composable
 *
 * @param events - 事件列表（ref，来自父组件 props）
 * @param maxTracks - 最大主轴数量（来自 props.maxTracks，默认 6）
 * @returns 轨道列表、容器高度和轨道操作的响应式状态与方法
 */
export function useTrackManager(
  events: Ref<TimelineEvent[]>,
  maxTracks: number | null,
  minTracks: number = 1,
) {
  // ====== 状态 ======

  /** 轨道列表（由 computeTracks 动态计算） */
  const tracks = ref<TrackInfo[]>([]);

  /** 容器动态高度（px），根据主轴数量和 maxTracks 配置自适应 */
  const initialTrackCount = maxTracks ?? Math.max(minTracks, 12);
  const containerHeight = ref(
    LAYOUT.rulerH + initialTrackCount * LAYOUT.trackRowH + LAYOUT.areaPadB,
  );

  /** 是否已达最大主轴数上限 */
  const trackLimitReached = ref(false);

  /** trackLimitReached 闪烁动画时间戳，0 表示不闪烁 */
  const trackLimitFlash = ref(0);

  // ====== 轨道面积计算 ======

  /**
   * 根据实际主轴数计算主轴区域高度
   *
   * 公式: 100px(上内边距) + max(maxTracks, count) * 70px(主轴) + 100px(下内边距)
   *
   * @param _pendingTrack - 参数保留以维持接口兼容性
   * @returns 主轴区域高度（像素）
   */
  function getTrackAreaH(_pendingTrack: boolean): number {
    const usedIds = new Set(events.value.map((e) => e.trackId));
    const count = usedIds.size;
    // 至少保留 minTracks 条轨道高度，保证 UI 稳定性
    const effectiveCount = Math.max(minTracks, count, 1);
    return LAYOUT.trackAreaPadding * 2 + effectiveCount * LAYOUT.trackRowH;
  }

  // ====== 轨道计算 ======

  /**
   * 根据当前事件数据重新计算轨道位置
   *
   * 将使用的轨道 ID 排序后垂直居中分布，动态调整容器高度。
   * 同时检测是否达到轨道上限，触发闪烁警告。
   * 虚拟主轴不计入布局高度，仅作为渲染提示线存在。
   *
   * @param _pendingTrack - 参数保留以维持接口兼容性
   * @param _crossTrackTarget - 参数保留以维持接口兼容性
   */
  function computeTracks(
    _pendingTrack: boolean,
    _crossTrackTarget: number | null,
  ): void {
    const usedIds = new Set(events.value.map((e) => e.trackId));
    let sortedIds = [...usedIds].sort((a, b) => a - b);

    // 至少保留 minTracks 条轨道，事件不足时填充占位轨道 ID
    const effectiveCount = Math.max(minTracks, sortedIds.length, 1);
    if (sortedIds.length < effectiveCount) {
      for (let i = 0; sortedIds.length < effectiveCount; i++) {
        if (!usedIds.has(i)) {
          sortedIds.push(i);
        }
      }
      sortedIds.sort((a, b) => a - b);
    }

    const trackAreaH = getTrackAreaH(false);
    const count = effectiveCount;
    const totalH = count * LAYOUT.trackRowH;
    // 上下各 30px 内边距：有效区域为 trackAreaTop+padding ~ trackAreaTop+trackAreaH-padding
    const pad = LAYOUT.trackAreaPadding;
    const effectiveTop = LAYOUT.trackAreaTop + pad;
    const effectiveH = trackAreaH - 2 * pad;
    const offsetY = effectiveTop + (effectiveH - totalH) / 2;
    tracks.value = sortedIds.map((id, idx) => ({
      id,
      y: offsetY + idx * LAYOUT.trackRowH,
    }));

    // 同步更新容器高度与上限状态
    const newHeight = LAYOUT.rulerH + trackAreaH + LAYOUT.areaPadB;
    if (containerHeight.value !== newHeight) {
      containerHeight.value = newHeight;
    }
    const newLimitReached = maxTracks !== null && usedIds.size >= maxTracks;
    if (trackLimitReached.value !== newLimitReached) {
      trackLimitReached.value = newLimitReached;
      if (newLimitReached) trackLimitFlash.value = Date.now();
    }
  }

  // ====== 轨道编号重整 ======

  /**
   * 将轨道 ID 重新编号为从 0 开始的连续整数
   *
   * 在删除事件或拖拽完成后调用，确保轨道编号紧密排列。
   * 如果编号发生变化，通过 emit 通知父组件更新事件数据。
   *
   * @param emitUpdate - emit 函数引用，用于通知父组件
   */
  function renumberTracks(
    emitUpdate: (events: TimelineEvent[]) => void,
  ): void {
    const used = new Set(events.value.map((e) => e.trackId));
    const sorted = [...used].sort((a, b) => a - b);
    const map = new Map<number, number>();
    sorted.forEach((oldId, idx) => map.set(oldId, idx));

    let changed = false;
    for (const ev of events.value) {
      const newId = map.get(ev.trackId) ?? ev.trackId;
      if (newId !== ev.trackId) {
        ev.trackId = newId;
        changed = true;
      }
    }
    if (changed) {
      // 使用跨轨道目标为 null 重新计算轨道
      computeTracks(false, null);
      emitUpdate([...events.value]);
    }
  }

  // ====== 添加轨道 ======

  /**
   * 在现有轨道列表的上方或下方插入新轨道
   *
   * 新轨道 ID 基于现有轨道 ID 的极值生成（上方插入取 min-1，下方插入取 max+1）。
   * 如果已达最大主轴数上限，拒绝创建并返回 null。
   *
   * @param insertBefore - true 表示在现有所有轨道上方插入，false 表示在下方追加
   * @returns 新创建的 TrackInfo，若达到上限则返回 null
   */
  function addTrack(insertBefore: boolean): TrackInfo | null {
    const maxT = maxTracks;
    const existingIds = new Set(tracks.value.map((t) => t.id));
    // null = 不限制轨道数，始终允许新增
    if (maxT !== null && existingIds.size >= maxT) return null;

    const trackAreaH = getTrackAreaH(true);
    const pad = LAYOUT.trackAreaPadding;
    const effectiveTop = LAYOUT.trackAreaTop + pad;
    const effectiveH = trackAreaH - 2 * pad;
    if (insertBefore) {
      // 在现有所有主轴上方插入新主轴
      const minId =
        tracks.value.length > 0
          ? Math.min(...tracks.value.map((t) => t.id))
          : 0;
      const id = minId - 1;
      const totalH = (tracks.value.length + 1) * LAYOUT.trackRowH;
      const offsetY = effectiveTop + (effectiveH - totalH) / 2;
      const track: TrackInfo = { id, y: offsetY };
      tracks.value.unshift(track);
      return track;
    }
    // 在现有所有主轴下方追加新主轴
    const maxId =
      tracks.value.length > 0
        ? Math.max(...tracks.value.map((t) => t.id))
        : -1;
    const id = maxId + 1;
    const totalH = (tracks.value.length + 1) * LAYOUT.trackRowH;
    const offsetY = effectiveTop + (effectiveH - totalH) / 2;
    const track: TrackInfo = {
      id,
      y: offsetY + tracks.value.length * LAYOUT.trackRowH,
    };
    tracks.value.push(track);
    return track;
  }

  // ====== 轨道查询 ======

  /**
   * 根据轨道 ID 获取其 Y 坐标
   *
   * 如果轨道不存在（如数据不一致），返回基于 ID 的默认计算值。
   *
   * @param tid - 轨道 ID
   * @returns 轨道 Y 坐标（Canvas 像素）
   */
  function getTrackY(tid: number): number {
    return (
      tracks.value.find((t) => t.id === tid)?.y ??
      LAYOUT.trackAreaTop + LAYOUT.trackAreaPadding + tid * LAYOUT.trackRowH
    );
  }

  /**
   * 根据鼠标 Y 坐标确定命中了哪个轨道
   *
   * 检查鼠标是否落在某个轨道的垂直范围内（±半个轨道高度）。
   *
   * @param my - 鼠标 Y 坐标（相对于 Canvas）
   * @returns 轨道 ID，如果未命中任何轨道则返回 null
   */
  function getTrackAtY(my: number): number | null {
    for (const t of tracks.value) {
      if (
        my >= t.y &&
        my <= t.y + LAYOUT.trackRowH
      )
        return t.id;
    }
    return null;
  }

  // ====== 导出 ======

  return {
    /** 轨道列表 */
    tracks,
    /** 容器高度 */
    containerHeight,
    /** 是否达到轨道上限 */
    trackLimitReached,
    /** 轨道上限闪烁时间戳 */
    trackLimitFlash,
    /** 计算轨道区域高度 */
    getTrackAreaH,
    /** 重新计算轨道位置 */
    computeTracks,
    /** 轨道编号重整 */
    renumberTracks,
    /** 添加新轨道 */
    addTrack,
    /** 获取轨道 Y 坐标 */
    getTrackY,
    /** 根据 Y 坐标获取轨道 ID */
    getTrackAtY,
  };
}

// Type-only import
import type { Ref } from 'vue';
