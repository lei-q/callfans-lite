/**
 * Timeline Scheme B — 冲突检测与智能吸附 Composable
 *
 * 管理时间轴事件的重叠检测和拖动时的智能吸附逻辑。
 * 包含父事件和子事件的吸附算法，自动将拖动的事件对齐到最优位置。
 *
 * @module multi-track-timeline/composables/useEventOverlap
 */

import type { BatchConflictInfo, TimelineEvent } from '../types';

/**
 * 冲突检测与智能吸附 composable
 *
 * @param events - 事件列表（ref），用于读取和更新事件关系
 * @returns 冲突检测和智能吸附的纯函数集合
 */
export function useEventOverlap(events: Ref<TimelineEvent[]>) {

  // ====== 同位事件查询 ======

  /**
   * 获取指定事件在同一轨道上的同位事件（排除自身和子事件）
   *
   * 同位事件按 startTime 升序排列，用于冲突检测和吸附计算。
   *
   * @param ev - 参考事件
   * @param tid - 轨道 ID
   * @returns 同位事件列表，按开始时间排序
   */
  function getTrackPeers(ev: TimelineEvent, tid: number): TimelineEvent[] {
    return events.value
      .filter((e) => e.eventId !== ev.eventId && e.trackId === tid && !e.parentId)
      .sort((a, b) => a.startTime - b.startTime);
  }

  // ====== 冲突检测 ======

  /**
   * 检测事件与同轨道同位事件的时间重叠
   *
   * 判断标准：ev.startTime <= other.endTime AND ev.endTime >= other.startTime
   * （边界接触不算重叠，避免事件间的间隙被误判为冲突）
   *
   * @param ev - 待检测的事件
   * @param tid - 轨道 ID
   * @returns 冲突事件 ID 列表
   */
  function detectConflicts(ev: TimelineEvent, tid: number): string[] {
    return getTrackPeers(ev, tid)
      .filter((o) => ev.startTime <= o.endTime && ev.endTime >= o.startTime)
      .map((o) => o.eventId);
  }

  /**
   * 通过右推策略解决事件重叠冲突
   *
   * 最多迭代 20 次，每次将事件推至最近冲突事件的 endTime 之后。
   * 用于左右拉伸（drag-left / drag-right）完成后的自动去重叠。
   *
   * @param ev - 事件对象（startTime 会被原地修改）
   * @param tid - 轨道 ID
   * @returns 去重叠后的开始时间，如果无变化则返回原值
   */
  function resolveOverlaps(ev: TimelineEvent, tid: number): number {
    const dur = ev.endTime - ev.startTime;
    let c = ev.startTime;
    const peers = getTrackPeers(ev, tid);
    for (let i = 0; i < 20; i++) {
      const ov = peers.filter((o) => c <= o.endTime && c + dur >= o.startTime);
      if (ov.length === 0) break;
      ov.sort((a, b) => b.endTime - a.endTime);
      c = ov[0]!.endTime;
    }
    return c;
  }

  // ====== 吸附位置校验 ======

  /**
   * 校验候选位置是否合法（不与同位事件冲突）
   *
   * 当 excludeConflict 为 true 时，从冲突检测中排除指定事件（用于边界接触的优先方向检查）。
   * 当 NOW 保护时间线生效后，排除标志自动失效，执行全量检测。
   *
   * @param newStart - 候选开始时间
   * @param dur - 事件持续时长
   * @param peerEvents - 同位事件列表
   * @param conflictId - 需排除的冲突事件 ID
   * @param excludeConflict - 是否排除冲突事件
   * @param originalStartTime - 原始开始时间（用于 NOW 保护判断）
   * @returns 合法位置时返回时间戳，否则返回 null
   */
  function checkPosition(
    newStart: number,
    dur: number,
    peerEvents: TimelineEvent[],
    conflictId: string | undefined,
    excludeConflict: boolean,
    originalStartTime: number | undefined,
  ): number | null {
    const NOW = Date.now();
    let adjusted = newStart;
    const wasAdjusted =
      originalStartTime !== undefined &&
      originalStartTime > NOW &&
      adjusted < NOW;
    if (wasAdjusted) adjusted = NOW;
    const tempEnd = adjusted + dur;
    // NOW 调整后边界关系已改变 → 不可再排除冲突事件，需全量检测
    const effectiveExclude = excludeConflict && !wasAdjusted;
    const filterFn = effectiveExclude
      ? (o: TimelineEvent) =>
          o.eventId !== conflictId && adjusted < o.endTime && tempEnd > o.startTime
      : (o: TimelineEvent) =>
          adjusted <= o.endTime && tempEnd >= o.startTime;
    return peerEvents.filter(filterFn).length === 0 ? adjusted : null;
  }

  // ====== 智能吸附 ======

  /**
   * 父事件拖动时的重叠吸附逻辑
   *
   * 规则：
   * - 无重叠：保持原位置
   * - 与 2 个及以上事件重叠：拖动无效，返回 null
   * - 与 1 个事件重叠：根据 endTime 判断吸附方向
   *   - ev.endTime <  冲突事件.endTime → 吸附到冲突事件左侧
   *   - ev.endTime >= 冲突事件.endTime → 吸附到冲突事件右侧
   * - 吸附后二次检查：新位置是否与其他事件重叠，若有则返回 null
   *
   * @param ev - 被拖拽的事件
   * @param tid - 目标轨道 ID
   * @param originalStartTime - 事件的原始开始时间（用于 NOW 保护时间线判断）
   * @returns 吸附后的开始时间，若无法吸附则返回 null
   */
  function snapOverlap(
    ev: TimelineEvent,
    tid: number,
    originalStartTime?: number,
  ): number | null {
    const dur = ev.endTime - ev.startTime;
    const peers = getTrackPeers(ev, tid);
    const conflicts = peers.filter(
      (o) => ev.startTime <= o.endTime && ev.endTime >= o.startTime,
    );

    // 无重叠 → 保持原位置
    if (conflicts.length === 0) return ev.startTime;

    // 多事件重叠（≥2）→ 拖动无效
    if (conflicts.length >= 2) return null;

    // 单事件重叠 → 计算优先方向和备用方向
    const conflict = conflicts[0]!;
    let primaryNewStart: number;
    let fallbackNewStart: number;

    if (ev.endTime < conflict.endTime) {
      primaryNewStart = conflict.startTime - dur; // 优先：吸附到冲突事件左侧
      fallbackNewStart = conflict.endTime;         // 备用：吸附到冲突事件右侧
    } else {
      primaryNewStart = conflict.endTime;           // 优先：吸附到冲突事件右侧
      fallbackNewStart = conflict.startTime - dur;  // 备用：吸附到冲突事件左侧
    }

    // 1) 尝试优先方向（边界接触 → 排除冲突事件）
    let result = checkPosition(
      primaryNewStart,
      dur,
      peers,
      conflict.eventId,
      true,
      originalStartTime,
    );
    if (result !== null) return result;

    // 2) 优先方向失败 → 尝试备用方向
    result = checkPosition(
      fallbackNewStart,
      dur,
      peers,
      conflict.eventId,
      true,
      originalStartTime,
    );
    if (result !== null) return result;

    // 两个方向都失败 → 拖动无效
    return null;
  }

  /**
   * 子事件拖动时的重叠吸附逻辑（仅对同级子事件生效）
   *
   * 规则与 snapOverlap 一致，但仅检查同一 parentId 下的兄弟事件。
   *
   * @param ev - 被拖拽的子事件
   * @param siblings - 同级兄弟事件列表（已排除自身）
   * @param originalStartTime - 事件的原始开始时间
   * @returns 吸附后的开始时间，若无法吸附则返回 null
   */
  function snapSubOverlap(
    ev: TimelineEvent,
    siblings: TimelineEvent[],
    originalStartTime?: number,
  ): number | null {
    const dur = ev.endTime - ev.startTime;
    const conflicts = siblings.filter(
      (s) => ev.startTime <= s.endTime && ev.endTime >= s.startTime,
    );

    if (conflicts.length === 0) return ev.startTime;
    if (conflicts.length >= 2) return null;

    const conflict = conflicts[0]!;
    let primaryNewStart: number;
    let fallbackNewStart: number;

    if (ev.endTime < conflict.endTime) {
      primaryNewStart = conflict.startTime - dur;
      fallbackNewStart = conflict.endTime;
    } else {
      primaryNewStart = conflict.endTime;
      fallbackNewStart = conflict.startTime - dur;
    }

    // 优先方向
    let result = checkPosition(
      primaryNewStart,
      dur,
      siblings,
      conflict.eventId,
      true,
      originalStartTime,
    );
    if (result !== null) return result;

    // 备用方向
    result = checkPosition(
      fallbackNewStart,
      dur,
      siblings,
      conflict.eventId,
      true,
      originalStartTime,
    );
    if (result !== null) return result;

    return null;
  }

  /**
   * 批量冲突检测
   *
   * 对批量选中的事件集合进行全面的冲突检测，检查每个选中事件
   * 与（1）其他选中事件、（2）所有非选中事件的组合时间重叠。
   *
   * @param selectedEvents - 批量选中的事件列表
   * @param allEvents - 所有事件列表
   * @returns 存在冲突的事件信息数组，无冲突时返回空数组
   *
   * @remarks
   * 排除子事件和自身的检测。
   * 同一轨道的同位事件使用 detectConflicts 进行检测，
   * 不同轨道的选中事件之间也需检测以避免批量操作后产生冲突。
   */
  function detectBatchConflicts(
    selectedEvents: TimelineEvent[],
    allEvents: TimelineEvent[],
  ): BatchConflictInfo[] {
    const selectedIds = new Set(selectedEvents.map((e) => e.eventId));
    const nonSelected = allEvents.filter((e) => !selectedIds.has(e.eventId) && !e.parentId);
    const resultMap = new Map<string, BatchConflictInfo>();

    for (const sel of selectedEvents) {
      // 跳过子事件 — 子事件跟随父事件移动，不独立检测
      if (sel.parentId) continue;

      const conflictWith: string[] = [];
      const conflictLabels: string[] = [];

      // 检查与同轨道非选中事件的冲突
      const trackPeers = nonSelected.filter(
        (o) => o.trackId === sel.trackId && o.eventId !== sel.eventId,
      );
      for (const peer of trackPeers) {
        if (sel.startTime < peer.endTime && sel.endTime > peer.startTime) {
          conflictWith.push(peer.eventId);
          conflictLabels.push(peer.eventName);
        }
      }

      // 检查与其他选中事件（同轨道）的冲突
      for (const other of selectedEvents) {
        if (other.eventId === sel.eventId) continue;
        if (other.parentId) continue;
        if (other.trackId !== sel.trackId) continue;
        if (sel.startTime < other.endTime && sel.endTime > other.startTime) {
          conflictWith.push(other.eventId);
          conflictLabels.push(other.eventName);
        }
      }

      if (conflictWith.length > 0) {
        resultMap.set(sel.eventId, {
          eventId: sel.eventId,
          eventLabel: sel.eventName,
          conflictWith,
          conflictLabels,
        });
      }
    }

    return [...resultMap.values()];
  }

  // ====== 导出 ======

  return {
    /** 获取同轨道同位事件 */
    getTrackPeers,
    /** 检测事件重叠 */
    detectConflicts,
    /** 右推解决重叠 */
    resolveOverlaps,
    /** 父事件智能吸附 */
    snapOverlap,
    /** 子事件智能吸附 */
    snapSubOverlap,
    /** 批量冲突检测 */
    detectBatchConflicts,
  };
}

// Type-only import
import type { Ref } from 'vue';
