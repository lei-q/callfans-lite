/**
 * Timeline Scheme B — Operation History Composable
 *
 * Manages undo/redo history for the multi-track-timeline component.
 * Uses a dual-stack (past/future) approach with deep-cloned TimelineEvent[] snapshots.
 *
 * @module multi-track-timeline/composables/useOperationHistory
 */
import { computed, ref } from 'vue';

import type { TimelineEvent } from '../types';

/** Maximum number of history entries before oldest are trimmed */
const MAX_HISTORY_SIZE = 50;

export function useOperationHistory() {
  /** Undo stack: snapshots of previous states (oldest first, newest last) */
  const past = ref<TimelineEvent[][]>([]);
  /** Redo stack: snapshots of states after undo (oldest first, newest last) */
  const future = ref<TimelineEvent[][]>([]);

  /** Whether undo is available */
  const canUndo = computed(() => past.value.length > 0);
  /** Whether redo is available */
  const canRedo = computed(() => future.value.length > 0);

  /**
   * Push current state onto the undo stack.
   * Deep-clones the events array to ensure immutability.
   * Clearing future stack (new action invalidates redo).
   * Trims to MAX_HISTORY_SIZE.
   */
  function pushSnapshot(events: TimelineEvent[]): void {
    // 使用 JSON 深拷贝代替 structuredClone：Vue reactive Proxy 无法被 structuredClone 克隆
    const clone = JSON.parse(JSON.stringify(events)) as TimelineEvent[];
    past.value = [...past.value, clone];
    future.value = []; // new action invalidates redo
    // Trim oldest entries if exceeds max
    if (past.value.length > MAX_HISTORY_SIZE) {
      past.value = past.value.slice(past.value.length - MAX_HISTORY_SIZE);
    }
  }

  /**
   * Undo: pop the most recent snapshot from past, push current state to future.
   * Returns null if past stack is empty.
   */
  function undo(currentEvents: TimelineEvent[]): TimelineEvent[] | null {
    if (past.value.length === 0) return null;

    const snapshot = past.value.pop()!;
    // Push current state to future for redo
    future.value = [...future.value, JSON.parse(JSON.stringify(currentEvents)) as TimelineEvent[]];
    // Update past ref to trigger reactivity
    past.value = [...past.value];
    return snapshot;
  }

  /**
   * Redo: pop the most recent snapshot from future, push current state to past.
   * Returns null if future stack is empty.
   */
  function redo(currentEvents: TimelineEvent[]): TimelineEvent[] | null {
    if (future.value.length === 0) return null;

    const snapshot = future.value.pop()!;
    // Push current state to past for re-undo
    past.value = [...past.value, JSON.parse(JSON.stringify(currentEvents)) as TimelineEvent[]];
    // Update future ref to trigger reactivity
    future.value = [...future.value];
    return snapshot;
  }

  /** Clear all history stacks */
  function clear(): void {
    past.value = [];
    future.value = [];
  }

  return {
    pushSnapshot,
    undo,
    redo,
    canUndo,
    canRedo,
    clear,
  };
}
