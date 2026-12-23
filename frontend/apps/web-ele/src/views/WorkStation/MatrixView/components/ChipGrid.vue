<script setup lang="ts">
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  onUnmounted,
  ref,
  watch,
} from 'vue';

import ChipInfoCell from './ChipInfoCell.vue';
import DeviceCard from './DeviceCard.vue';
import type { MatrixViewContext } from '../composables/useMatrixView';

const ctx = inject<MatrixViewContext>('matrixView')!;
const {
  chipRows,
  matrixLoading,
  matrixLoadingMore,
  matrixHasMore,
  toggleChipCollapse,
  toggleChipSelect,
  isChipSelected,
  handleGridBlankClick,
  isDeviceShownInGrid,
  boxSelectMode,
  applyMarqueeSelection,
  loadMoreMatrixPage,
  deviceKey,
  cardsPerRow,
  projectFocusRequest,
} = ctx;

const gridRef = ref<HTMLElement | null>(null);

watch(projectFocusRequest, async (request) => {
  if (!request) return;
  // 右侧详情展开会改变列数，等矩阵重新换行后再定位设备。
  await new Promise<void>((resolve) => requestAnimationFrame(() => {
    requestAnimationFrame(() => resolve());
  }));

  const grid = gridRef.value;
  if (request !== projectFocusRequest.value || !grid) return;

  const card = grid.querySelector<HTMLElement>(
    `[data-device-key="${CSS.escape(`id-${request.deviceId}`)}"]`,
  );
  if (!card) return;

  const cardRect = card.getBoundingClientRect();
  const gridRect = grid.getBoundingClientRect();
  if (cardRect.top < gridRect.top || cardRect.bottom > gridRect.bottom) {
    grid.scrollTop += cardRect.top - gridRect.top - 8;
  }
}, { flush: 'post' });

/** 视口坐标下的框选矩形 */
const marquee = ref<{
  left: number;
  top: number;
  width: number;
  height: number;
} | null>(null);

const dragging = ref(false);
const suppressClick = ref(false);
let startClient = { x: 0, y: 0 };
let pointerId: number | null = null;
let scrollDebounceTimer: ReturnType<typeof setTimeout> | null = null;
/** 首屏自动续载：记录上次触发时的行数，无增长则停止 */
let lastAutoFillChipCount = -1;

const marqueeStyle = computed(() => {
  const m = marquee.value;
  if (!m) return {};
  return {
    left: `${m.left}px`,
    top: `${m.top}px`,
    width: `${m.width}px`,
    height: `${m.height}px`,
  };
});

function rectsIntersect(
  a: { left: number; top: number; right: number; bottom: number },
  b: DOMRect,
) {
  return !(
    a.right < b.left ||
    a.left > b.right ||
    a.bottom < b.top ||
    a.top > b.bottom
  );
}

function onPointerDown(e: PointerEvent) {
  // 框选：Alt + 左键拖拽触发（与 Ctrl 追加、Shift 区间选一样走修饰键，无需先开模式）
  if (e.button !== 0 || !e.altKey) return;
  const el = gridRef.value;
  if (!el) return;

  // 折叠占位等交互仍可点，不从卡片按钮开始也可框选
  dragging.value = true;
  suppressClick.value = false;
  pointerId = e.pointerId;
  startClient = { x: e.clientX, y: e.clientY };
  marquee.value = {
    left: e.clientX,
    top: e.clientY,
    width: 0,
    height: 0,
  };
  el.setPointerCapture(e.pointerId);
}

function onPointerMove(e: PointerEvent) {
  if (!dragging.value) return;
  const x1 = startClient.x;
  const y1 = startClient.y;
  const x2 = e.clientX;
  const y2 = e.clientY;
  marquee.value = {
    left: Math.min(x1, x2),
    top: Math.min(y1, y2),
    width: Math.abs(x2 - x1),
    height: Math.abs(y2 - y1),
  };
  if (Math.abs(x2 - x1) > 3 || Math.abs(y2 - y1) > 3) {
    suppressClick.value = true;
  }
}

function finishMarquee(e: PointerEvent) {
  if (!dragging.value) return;
  dragging.value = false;

  const el = gridRef.value;
  if (el && pointerId != null) {
    try {
      el.releasePointerCapture(pointerId);
    } catch {
      /* ignore */
    }
  }
  pointerId = null;

  const m = marquee.value;
  marquee.value = null;

  if (!m || (m.width < 4 && m.height < 4)) {
    suppressClick.value = false;
    return;
  }

  const box = {
    left: m.left,
    top: m.top,
    right: m.left + m.width,
    bottom: m.top + m.height,
  };

  const keys: string[] = [];
  el?.querySelectorAll<HTMLElement>('[data-device-key]').forEach((card) => {
    const key = card.dataset.deviceKey;
    if (!key) return;
    if (rectsIntersect(box, card.getBoundingClientRect())) {
      keys.push(key);
    }
  });

  applyMarqueeSelection(keys, e.shiftKey);
}

function onPointerUp(e: PointerEvent) {
  finishMarquee(e);
}

function onPointerCancel(e: PointerEvent) {
  finishMarquee(e);
}

function onGridClick(e: MouseEvent) {
  if (suppressClick.value) {
    e.stopPropagation();
    e.preventDefault();
    suppressClick.value = false;
    return;
  }
  if (e.target === gridRef.value) {
    handleGridBlankClick();
  }
}

function onGridScroll(e: Event) {
  if (scrollDebounceTimer) clearTimeout(scrollDebounceTimer);
  scrollDebounceTimer = setTimeout(() => {
    const target = e.target as HTMLElement;
    const distance =
      target.scrollHeight - target.scrollTop - target.clientHeight;
    if (
      distance < 120 &&
      matrixHasMore.value &&
      !matrixLoading.value &&
      !matrixLoadingMore.value
    ) {
      loadMoreMatrixPage();
    }
  }, 50);
}

/** 重新搜索/刷新时滚回顶部 */
watch(matrixLoading, (loading) => {
  if (loading && gridRef.value) {
    gridRef.value.scrollTop = 0;
    lastAutoFillChipCount = -1;
  }
});

/** 首屏内容不足一屏时自动续载；无增长则停，避免 total 不准时死循环 */
watch(
  [chipRows, matrixHasMore, matrixLoading, matrixLoadingMore],
  async () => {
    await nextTick();
    const el = gridRef.value;
    if (!el) return;
    if (
      !matrixHasMore.value ||
      matrixLoading.value ||
      matrixLoadingMore.value ||
      el.scrollHeight > el.clientHeight + 8
    ) {
      if (!matrixHasMore.value) lastAutoFillChipCount = -1;
      return;
    }
    const count = chipRows.value.length;
    if (count === lastAutoFillChipCount) return;
    lastAutoFillChipCount = count;
    loadMoreMatrixPage();
  },
);

/** 按住 Alt：网格切十字光标提示可框选；松开或窗口失焦即恢复 */
function onAltKeydown(e: KeyboardEvent) {
  if (e.key === 'Alt') boxSelectMode.value = true;
}
function onAltKeyup(e: KeyboardEvent) {
  if (e.key === 'Alt') boxSelectMode.value = false;
}
function onWindowBlur() {
  boxSelectMode.value = false;
}

onMounted(() => {
  window.addEventListener('keydown', onAltKeydown);
  window.addEventListener('keyup', onAltKeyup);
  window.addEventListener('blur', onWindowBlur);
});

onUnmounted(() => {
  window.removeEventListener('keydown', onAltKeydown);
  window.removeEventListener('keyup', onAltKeyup);
  window.removeEventListener('blur', onWindowBlur);
});

onBeforeUnmount(() => {
  dragging.value = false;
  marquee.value = null;
  boxSelectMode.value = false;
  if (scrollDebounceTimer) clearTimeout(scrollDebounceTimer);
});
</script>

<template>
  <div
    ref="gridRef"
    v-loading="matrixLoading"
    class="chip-grid"
    :class="{ 'box-select-mode': boxSelectMode, dragging }"
    :style="
      cardsPerRow === 'auto'
        ? undefined
        : { '--matrix-cards-per-row': cardsPerRow }
    "
    @pointerdown="onPointerDown"
    @pointermove="onPointerMove"
    @pointerup="onPointerUp"
    @pointercancel="onPointerCancel"
    @scroll.passive="onGridScroll"
    @click.capture="onGridClick"
  >
    <div v-if="!matrixLoading && !chipRows.length" class="grid-empty">
      <el-empty :description="$t('matrixView.grid.noData')" />
    </div>

    <template v-for="block in chipRows" :key="block.key">
      <!-- 有匹配设备：正常一行 -->
      <div v-if="block.kind === 'open'" class="chip-row">
        <ChipInfoCell
          :chip="block.row.chip"
          :selected="isChipSelected(block.row.chip.id)"
          @click="
            (e: MouseEvent) =>
              toggleChipSelect(block.row.chip.id, {
                ctrl: e.ctrlKey || e.metaKey,
              })
          "
        />
        <div class="slot-row" :class="{ 'is-fixed': cardsPerRow !== 'auto' }">
          <DeviceCard
            v-for="device in block.row.slots.filter((d) => isDeviceShownInGrid(d))"
            :key="deviceKey(device)"
            :device="device"
          />
        </div>
      </div>

      <!-- 智能折叠的 0 匹配行：整行渲染占位条，点击展开 -->
      <div
        v-else
        class="collapse-placeholder"
        @click="toggleChipCollapse(block.row.chip.id)"
      >
        {{ $t('matrixView.grid.zeroMatchExpand') }}
      </div>
    </template>

    <div
      v-if="chipRows.length && (matrixLoadingMore || !matrixHasMore)"
      class="grid-load-more"
      :class="{ muted: !matrixLoadingMore }"
    >
      {{
        matrixLoadingMore
          ? $t('matrixView.grid.loadingMore')
          : $t('matrixView.grid.noMore')
      }}
    </div>

    <div v-if="marquee" class="marquee-rect" :style="marqueeStyle" />
  </div>
</template>

<style lang="scss" scoped>
.chip-grid {
  position: relative;
  height: 100%;
  container-type: inline-size;
  /* 与上方筛选/按钮左缘对齐，不再额外缩进 */
  padding: 4px 0 8px;
  overflow: auto;
  scrollbar-width: thin;
  scrollbar-color: var(--el-border-color) transparent;

  &.box-select-mode {
    cursor: crosshair;
    user-select: none;

    :deep(.device-card) {
      cursor: crosshair;
    }
  }

  &.dragging {
    cursor: crosshair;
  }

  &::-webkit-scrollbar {
    width: 5px;
    height: 5px;
  }

  &::-webkit-scrollbar-thumb {
    background: var(--el-border-color);
    border-radius: 999px;

    &:hover {
      background: var(--el-border-color-darker, #c0c4cc);
    }
  }

  &::-webkit-scrollbar-track {
    background: transparent;
  }
}

.marquee-rect {
  position: fixed;
  z-index: 50;
  pointer-events: none;
  border: 1px solid var(--el-color-primary);
  border-radius: 2px;
  background: color-mix(in srgb, var(--el-color-primary) 18%, transparent);
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--el-color-primary) 30%, transparent);
}

.grid-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: min(420px, 100%);
  padding: 48px 16px;
}

.chip-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: flex-start;
  margin-bottom: 8px;
  padding: 10px;
  border-radius: 16px;
}

/* 托盘行：浅灰渐变 + 发丝线，和白色设备卡片拉开层次 */
:global(html:not(.dark)) .chip-row {
  border: 1px solid var(--line, #e7ebf0);
  background: linear-gradient(180deg, #f7f9fc, #f1f5f9);
}

:global(html.dark) .chip-row {
  border: 1px solid var(--line, #232a36);
  background: #10151e;
}

.slot-row {
  /* 自适应：宽度足够时与芯片信息卡并排；右侧详情栏打开导致网格变窄时自动换到芯片卡下方 */
  display: flex;
  flex: 1 1 280px;
  flex-wrap: wrap;
  gap: 8px;
  min-width: min(280px, 100%);
  align-content: flex-start;
}

/* 选了固定列数：列数锁死，右侧详情面板开合时卡片不会重新换行 */
.slot-row.is-fixed {
  display: grid;
  grid-template-columns:
    repeat(var(--matrix-cards-per-row, 5), minmax(120px, 188px));
  justify-content: start;
}

/* 固定列数模式下卡片按列宽自适应（自适应模式保持卡片原本的 188px） */
.slot-row.is-fixed :deep(.device-card) {
  width: 100%;
  min-width: 0;
  max-width: none;
}

/* 右侧详情栏打开后网格可用宽度变窄：固定列数也改为换行布局，避免卡片被裁掉/遮挡 */
@container (max-width: 560px) {
  .slot-row.is-fixed {
    display: flex;
    flex-wrap: wrap;
  }

  .slot-row.is-fixed :deep(.device-card) {
    flex: 0 0 auto;
    width: min(188px, 100%);
    min-width: 0;
    max-width: 100%;
  }

  .slot-row:not(.is-fixed) :deep(.device-card) {
    width: min(188px, 100%);
    min-width: 0;
    max-width: 100%;
  }
}

.collapse-placeholder {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  min-height: 36px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  cursor: pointer;
  background: var(--el-fill-color);
  border: 1px dashed var(--el-border-color);
  border-radius: var(--el-border-radius-base);

  &:hover {
    color: var(--el-color-primary);
    background: var(--el-color-primary-light-9);
  }
}

.grid-load-more {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 12px 0 4px;
  color: var(--el-text-color-regular);
  font-size: 12px;

  &.muted {
    color: var(--el-text-color-placeholder);
  }
}
</style>
