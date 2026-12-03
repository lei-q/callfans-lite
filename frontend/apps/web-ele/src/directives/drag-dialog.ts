import type { Directive } from 'vue';

export interface DragDialogStore {
  getDragPosition(index: number): { left: string; top: string } | null;
  setDragPosition(index: number, left: string, top: string): void;
}

/**
 * 拖拽对话框指令。
 * 使用方式：v-drag-dialog 或 v-drag-dialog="{ drag: false }"
 *
 * @param store - Pinia store 实例，提供 getDragPosition/setDragPosition
 * @param getIndex - 返回当前设备在 scrcpyRows 中的索引
 */
export function createDragDialogDirective(
  store: DragDialogStore,
  getIndex?: () => number,
): Directive<
  HTMLElement,
  undefined | { drag?: boolean }
> {
  function resolveIndex(): number {
    return getIndex?.() ?? -1;
  }

  function bindDragDialog(
    el: HTMLElement,
    binding?: { value?: { drag?: boolean } },
  ) {
    const params = {
      drag: true,
      ...binding?.value,
    };
    if (!params.drag) return;

    const dragDom = el.classList.contains('gy-drag-modal')
      ? el
      : (el.querySelector('.gy-drag-modal') as HTMLElement | null);
    if (!dragDom) return;

    const idx = resolveIndex();

    // 仅大屏 fixed 模式恢复历史拖拽位置
    if (dragDom.classList.contains('fixed')) {
      const saved = idx >= 0 ? store.getDragPosition(idx) : null;
      if (saved?.left && saved?.top) {
        const rawLeft = Number.parseFloat(saved.left);
        const rawTop = Number.parseFloat(saved.top);
        if (Number.isFinite(rawLeft) && Number.isFinite(rawTop)) {
          const rect = dragDom.getBoundingClientRect();
          const maxLeft = Math.max(0, window.innerWidth - rect.width);
          const maxTop = Math.max(0, window.innerHeight - rect.height);
          const left = Math.min(Math.max(rawLeft, 0), maxLeft);
          const top = Math.min(Math.max(rawTop, 0), maxTop);
          dragDom.style.left = `${left}px`;
          dragDom.style.top = `${top}px`;
        }
        dragDom.style.transform = 'none';
      }
    } else {
      dragDom.style.left = '';
      dragDom.style.top = '';
      dragDom.style.transform = '';
    }

    const dialogHeaderEl = dragDom.querySelector(
      '.gy-drag-modal-drag',
    ) as HTMLElement | null;
    if (!dialogHeaderEl) return;

    (el as any).__dragCleanup__?.();

    dialogHeaderEl.addEventListener('selectstart', () => false);
    dialogHeaderEl.style.cursor = 'move';

    const clampPosition = (left: number, top: number) => {
      const rect = dragDom.getBoundingClientRect();
      const maxLeft = Math.max(0, window.innerWidth - rect.width);
      const maxTop = Math.max(0, window.innerHeight - rect.height);
      return {
        left: Math.min(Math.max(left, 0), maxLeft),
        top: Math.min(Math.max(top, 0), maxTop),
      };
    };

    const moveDown = (event: MouseEvent) => {
      if (!dragDom.classList.contains('fixed')) return;
      const rect = dragDom.getBoundingClientRect();
      const disX = event.clientX - rect.left;
      const disY = event.clientY - rect.top;

      const onMove = (e: MouseEvent) => {
        const nextLeft = e.clientX - disX;
        const nextTop = e.clientY - disY;
        const { left, top } = clampPosition(nextLeft, nextTop);
        dragDom.style.left = `${left}px`;
        dragDom.style.top = `${top}px`;
        dragDom.style.transform = 'none';
        const currentIdx = resolveIndex();
        if (currentIdx >= 0) {
          store.setDragPosition(currentIdx, `${left}px`, `${top}px`);
        }
      };

      const onUp = () => {
        document.removeEventListener('mousemove', onMove);
        document.removeEventListener('mouseup', onUp);
      };

      document.addEventListener('mousemove', onMove);
      document.addEventListener('mouseup', onUp);
    };

    const onWindowResize = () => {
      if (!dragDom.classList.contains('fixed')) return;
      const currentLeft = Number.parseFloat(dragDom.style.left || '0');
      const currentTop = Number.parseFloat(dragDom.style.top || '0');
      const { left, top } = clampPosition(
        Number.isFinite(currentLeft) ? currentLeft : 0,
        Number.isFinite(currentTop) ? currentTop : 0,
      );
      dragDom.style.left = `${left}px`;
      dragDom.style.top = `${top}px`;
      dragDom.style.transform = 'none';
      const currentIdx = resolveIndex();
      if (currentIdx >= 0) {
        store.setDragPosition(currentIdx, `${left}px`, `${top}px`);
      }
    };

    dialogHeaderEl.addEventListener('mousedown', moveDown);
    window.addEventListener('resize', onWindowResize);
    (el as any).__dragCleanup__ = () => {
      dialogHeaderEl.removeEventListener('mousedown', moveDown);
      window.removeEventListener('resize', onWindowResize);
    };
  }

  return {
    mounted(el, binding) {
      bindDragDialog(el, binding as any);
    },
    updated(el, binding) {
      bindDragDialog(el, binding as any);
    },
    unmounted(el) {
      (el as any).__dragCleanup__?.();
    },
  };
}
