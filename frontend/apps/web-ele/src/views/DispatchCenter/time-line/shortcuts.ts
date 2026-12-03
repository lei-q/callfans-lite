/**
 * 时间轴页面键盘快捷键解析（纯函数）
 *
 * Ctrl/Cmd+Z → 撤销；Ctrl/Cmd+Y 或 Ctrl/Cmd+Shift+Z → 重做。
 */
export type TimelineShortcut = 'redo' | 'undo' | null;

export function resolveUndoRedoShortcut(
  e: Pick<KeyboardEvent, 'ctrlKey' | 'key' | 'metaKey' | 'shiftKey'>,
): TimelineShortcut {
  const mod = e.ctrlKey || e.metaKey;
  // Shift 按下时浏览器上报的是大写 'Z'，需忽略大小写
  const k = (e.key ?? '').toLowerCase();
  if (mod && k === 'z' && !e.shiftKey) return 'undo';
  if (mod && (k === 'y' || (k === 'z' && e.shiftKey))) return 'redo';
  return null;
}

/** 事件目标是否为可编辑控件（输入框内的 Ctrl+Z 应交给浏览器原生撤销，不触发时间轴撤销） */
export function isEditableTarget(
  target: null | Pick<HTMLElement, 'isContentEditable' | 'tagName'> | unknown,
): boolean {
  const t = target as null | Partial<HTMLElement>;
  if (!t || typeof t.tagName !== 'string') return false;
  const tag = t.tagName.toUpperCase();
  return (
    tag === 'INPUT' ||
    tag === 'TEXTAREA' ||
    tag === 'SELECT' ||
    t.isContentEditable === true
  );
}
