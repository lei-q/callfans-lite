/**
 * Timeline Scheme B — 点击交互状态管理 Composable
 *
 * 管理三种点击交互模式的状态与转换：
 * - 左键单击：进入 single 模式，选中单个事件
 * - Ctrl+左键单击：进入 batch 模式，toggle 批量选中
 * - 右键单击：根据 OperationMode 智能决策
 *
 * 此 composable 确保单事件操作与批量事件操作的逻辑完全隔离。
 * 进入一种模式时，另一种模式的相关判断状态和临时变量会被重置。
 *
 * @module multi-track-timeline/composables/useClickInteraction
 */
import { ref } from 'vue';
import type { Ref } from 'vue';

import type { OperationMode } from '../types';

/**
 * 点击交互状态管理 composable
 *
 * @param selectedEventId - 当前选中的事件 ID（与 useDragInteraction 共享引用）
 * @param selectedEventIds - 批量选中的事件 ID 集合（与 useDragInteraction 共享引用）
 * @param emitSelect - 触发父组件 select 事件的回调
 */
export function useClickInteraction(
  selectedEventId: Ref<string | null>,
  selectedEventIds: Ref<Set<string>>,
  emitSelect: (id: string | null) => void,
) {
  /** 当前操作模式：single（单选）或 batch（批量多选） */
  const operationMode = ref<OperationMode>('single');

  /** 上一次点击是否为 Ctrl+点击（用于区分首次和连续 Ctrl 多选） */
  const lastClickWasCtrl = ref(false);

  // ====== 模式转换函数 ======

  /**
   * 重置到单事件模式
   *
   * 清除所有批量选中状态，仅保留指定事件（或清空）。
   * 同时重置 lastClickWasCtrl 标志，避免影响后续 Ctrl+点击行为。
   *
   * @param eventId - 要选中的事件 ID，传 null 则清空所有选中
   */
  function resetToSingleMode(eventId: string | null): void {
    operationMode.value = 'single';
    selectedEventId.value = eventId;
    selectedEventIds.value = eventId ? new Set([eventId]) : new Set();
    lastClickWasCtrl.value = false;
    emitSelect(eventId);
  }

  /**
   * 重置到批量事件模式
   *
   * 直接设置批量选中集合，通常由拖拽或外部操作触发。
   * 保留 lastClickWasCtrl 的当前值以维持 Ctrl 连续性。
   *
   * @param eventIds - 要批量选中的事件 ID 集合
   * @param lastSelectedId - 最后选中的事件 ID（用作 selectedEventId）
   */
  function resetToBatchMode(eventIds: Set<string>, lastSelectedId: string): void {
    operationMode.value = 'batch';
    selectedEventIds.value = eventIds;
    selectedEventId.value = lastSelectedId;
  }

  /**
   * 从 single 模式进入 batch 模式（首次 Ctrl+点击）
   *
   * 这是 single → batch 的正式转换点。
   * 仅包含当前点击的事件，不保留之前的单选状态。
   *
   * @param eventId - 被 Ctrl+点击的事件 ID
   */
  function enterBatchMode(eventId: string): void {
    operationMode.value = 'batch';
    selectedEventIds.value = new Set([eventId]);
    selectedEventId.value = eventId;
    lastClickWasCtrl.value = true;
    emitSelect(eventId);
  }

  /**
   * 在 batch 模式下 toggle 一个事件的选中状态
   *
   * - 已在集合中 → 移除
   * - 不在集合中 → 添加
   *
   * 如果 toggle 后集合为空，不自动切回 single 模式（由调用方决定）。
   * 调用方可在 toggle 后检查并自行处理空集合场景。
   *
   * @param eventId - 被 Ctrl+点击的事件 ID
   */
  function toggleBatchSelection(eventId: string): void {
    const newSet = new Set(selectedEventIds.value);
    if (newSet.has(eventId)) {
      newSet.delete(eventId);
    } else {
      newSet.add(eventId);
    }
    selectedEventIds.value = newSet;
    selectedEventId.value = newSet.size > 0 ? eventId : null;
    lastClickWasCtrl.value = true;
    if (newSet.size === 0) {
      emitSelect(null);
    } else {
      emitSelect(eventId);
    }
  }

  // ====== 查询函数 ======

  /** 获取当前操作模式 */
  function getOperationMode(): OperationMode {
    return operationMode.value;
  }

  /** 当前是否处于批量多选模式 */
  function isInBatchMode(): boolean {
    return operationMode.value === 'batch';
  }

  /** 获取批量选中的事件 ID 集合（只读副本） */
  function getBatchEventIds(): Set<string> {
    return new Set(selectedEventIds.value);
  }

  // ====== 导出 ======

  return {
    /** 当前操作模式 */
    operationMode,
    /** 上一次点击是否为 Ctrl+点击 */
    lastClickWasCtrl,
    /** 重置到单事件模式 */
    resetToSingleMode,
    /** 重置到批量事件模式 */
    resetToBatchMode,
    /** 进入批量模式（首次 Ctrl+点击） */
    enterBatchMode,
    /** 在批量模式下 toggle 事件选中状态 */
    toggleBatchSelection,
    /** 获取当前操作模式 */
    getOperationMode,
    /** 是否处于批量多选模式 */
    isInBatchMode,
    /** 获取批量选中事件 ID 集合 */
    getBatchEventIds,
  };
}
