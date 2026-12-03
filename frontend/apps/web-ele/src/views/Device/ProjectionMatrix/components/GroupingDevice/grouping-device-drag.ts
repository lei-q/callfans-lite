import type { InjectionKey, Ref } from 'vue';

export interface GroupingDeviceDragContext {
  isDragging: Ref<boolean>;
  sourceSuiteId: Ref<string | number>;
  /** 当前拖动批次（含 Ctrl 多选） */
  draggedDevices: Ref<Array<Record<string, any>>>;
  /** Ctrl+多选：不加入右侧投屏 */
  dragSelectDevices: Ref<Array<Record<string, any>>>;
  dragSelectSuiteId: Ref<string | number>;
  /** 当前指针下的目标分组（用于高亮） */
  hoverTargetSuiteId: Ref<string | number>;
  /** 松手前最后一次悬停的目标分组 */
  lastDropTargetSuiteId: Ref<string | number>;
  pointer: { x: number; y: number };
}

export const groupingDeviceDragKey: InjectionKey<GroupingDeviceDragContext> =
  Symbol('groupingDeviceDrag');
