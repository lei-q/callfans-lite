<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';

import { useProjectionMatrixStore } from '#/store';

import {
  deviceKey,
  isDeviceSelectable,
  slotToLegacyRow,
} from '../deviceAll/matrix-slot-adapter';
import type { DeviceSlot } from '#/views/WorkStation/MatrixView/data';
import {
  MATRIX_PAGE_SIZE,
  RUNTIME_STATUS,
} from '#/views/WorkStation/MatrixView/data';

const projectionStore = useProjectionMatrixStore();

const contentRef = ref<HTMLElement | null>(null);
const isStart = ref(false);
const hasLoaded = ref(false);
const isAddingDevices = ref(false);
const sequenceId = ref(0);
const startIndex = ref(0);
const lastValidIndex = ref(0);
/** 本次按下后是否真的移动过：用于区分单击与拖拽，并决定何时让上一次框选退场 */
const hasDragged = ref(false);
/** 本次拖拽的实时草稿：只属于「按下 → 松开」这一段，按下即重置 */
const selectingDeviceKeys = ref<string[]>([]);
/** 上一次框选最终落地的设备 key：本次框选会整体替换它（跨分页一并清除） */
const lastDragKeys = ref<string[]>([]);

const matrixChips = computed(() => projectionStore.matrixChips);
const matrixChipPagination = computed({
  get: () => projectionStore.matrixChipPagination,
  set: (val) => {
    projectionStore.matrixChipPagination = val || {
      pageNum: 1,
      pageSize: MATRIX_PAGE_SIZE,
      total: 0,
    };
  },
});
const checkDeviceID = computed({
  get: () => projectionStore.checkDeviceID,
  set: (val) => {
    projectionStore.checkDeviceID = val || [];
  },
});
const checkDeviceList = computed({
  get: () => projectionStore.checkDeviceList,
  set: (val) => {
    projectionStore.checkDeviceList = val || [];
  },
});
const currentOperationId = computed(() => projectionStore.currentOperationId);

/** 当前页所有槽位（按芯片行顺序扁平化），含空槽/不可选槽位，用于索引定位 */
const flatSlots = computed<DeviceSlot[]>(() =>
  matrixChips.value.flatMap((chip) => chip.slots || []),
);

/** 完整网格线性化（含 empty 填充格），作为拖拽框选的坐标系；empty 与设备格共享同一线性索引 */
const fullCells = computed<Array<DeviceSlot | null>>(() => {
  const cells: Array<DeviceSlot | null> = [];
  for (const chip of matrixChips.value) {
    cells.push(...gridCells(chip));
  }
  return cells;
});

/** 每个 chip 在 fullCells 里的起始索引（chip.id -> offset），用于模板计算格子的全局索引 */
const chipStartOffset = computed<Record<string, number>>(() => {
  const map: Record<string, number> = {};
  let offset = 0;
  for (const chip of matrixChips.value) {
    map[chip.id] = offset;
    offset += gridCells(chip).length;
  }
  return map;
});

/** 跨芯片有序可选设备列表（用于框选提交） */
function getOrderedSelectable(): DeviceSlot[] {
  return flatSlots.value.filter((slot) => isDeviceSelectable(slot));
}

/** 拖拽进行中需要先隐藏的上一次框选结果，避免两个范围同时显示为选中。
 * 必须同时要求 isStart：松开后本次结果已提交，此时再抑制就会把刚写入的选中态压掉 */
const replacedKeysWhileDragging = computed(() => {
  if (!isStart.value || !hasDragged.value) return new Set<string>();
  return new Set(lastDragKeys.value);
});

onMounted(() => {
  getDataList();
});

onBeforeUnmount(() => {
  isStart.value = false;
  isAddingDevices.value = false;
  // 代次递增让在途的串联写入在下一轮检查时自行退出
  sequenceId.value += 1;
  selectingDeviceKeys.value = [];
});

async function getDataList() {
  try {
    await projectionStore.getMatrixChipList();
  } catch {
    // store 内部已处理错误并重置数据
  } finally {
    hasLoaded.value = true;
  }
}

function onCurrentPageChange(page: number) {
  // 切页作废进行中的串联写入：页码已变，旧页设备的逐个建流没有视觉意义
  cancelSequence();
  selectingDeviceKeys.value = [];
  matrixChipPagination.value = {
    ...matrixChipPagination.value,
    pageNum: page,
  };
  getDataList();
}

function handleDeviceClick(slot: DeviceSlot) {
  const row = slotToLegacyRow(slot);
  if (row.isLock === true) {
    ElMessage.warning(String($t('projectionMatrix.deviceList.deviceLocked')));
    return;
  }
  if (row.deviceId == currentOperationId.value) {
    return;
  }
  const index = checkDeviceID.value.indexOf(row.deviceId);
  if (index === -1) {
    checkDeviceID.value.push(row.deviceId);
    checkDeviceList.value.push({ ...row });
  } else {
    checkDeviceID.value.splice(index, 1);
    checkDeviceList.value.splice(index, 1);
  }
  projectionStore.pruneLargeScreenIfNotSelected();
}

function startSelection(
  _cell: DeviceSlot | null,
  index: number,
  event: MouseEvent,
) {
  // 只响应左键，避免右键菜单/中键误触发框选
  if (event.button !== 0) return;
  // 每次按下都是一次全新的选择过程：清掉上一轮草稿，避免与上次结果同时高亮
  selectingDeviceKeys.value = [];
  hasDragged.value = false;
  isStart.value = true;
  startIndex.value = index;
  lastValidIndex.value = index;
}

/**
 * 空白处按下时，用坐标吸附最近的设备格作为拖拽起点。
 * 网格列间距、行间距、芯片名与网格之间、内容区 padding 都不属于任何格子，
 * 这些位置没有 mousedown 处理，会直接丢掉整段拖拽，所以在这里统一兜底。
 */
function resolveIndexByPoint(x: number, y: number): null | number {
  const contentEl = contentRef.value;
  if (!contentEl) return null;
  const cells = [...contentEl.querySelectorAll<HTMLElement>('[data-idx]')];
  if (cells.length === 0) return null;

  let nearest: null | number = null;
  let nearestWidth = 0;
  let minDistance = Number.POSITIVE_INFINITY;

  for (const el of cells) {
    const rect = el.getBoundingClientRect();
    const dx = x - (rect.left + rect.width / 2);
    const dy = y - (rect.top + rect.height / 2);
    const distance = dx * dx + dy * dy;
    if (distance < minDistance) {
      minDistance = distance;
      nearest = Number(el.dataset.idx);
      nearestWidth = rect.width;
    }
  }

  if (nearest === null) return null;
  // 距离超过约两个格子视为误触（例如按在内容区底部的大片空白），不接管拖拽
  const maxDistance = Math.max(nearestWidth, 24) * 2;
  return minDistance <= maxDistance ** 2 ? nearest : null;
}

/** 内容区 mousedown 兜底：格子本身已经处理过时直接让位 */
function onContentMouseDown(event: MouseEvent) {
  if (event.button !== 0) return;
  if (isStart.value) return;
  const index = resolveIndexByPoint(event.clientX, event.clientY);
  if (index === null) return;
  startSelection(null, index, event);
}

/** 更新拖拽范围（基于 fullCells 线性区间），选中范围内所有有设备的格子，同时刷新即时高亮 */
function updateSelectionRange(index: number) {
  if (!isStart.value) return;
  lastValidIndex.value = index;

  // 仍在起点格＝尚未移动，不产生草稿（单击不应闪出高亮，拖出去又拖回也按单击处理）
  if (index === startIndex.value) {
    hasDragged.value = false;
    selectingDeviceKeys.value = [];
    return;
  }

  if (!hasDragged.value) {
    hasDragged.value = true;
    // 首次确认这是拖拽：上一次框选必然被本次替换，作废它尚未跑完的串联写入
    cancelSequence();
  }

  const [minIndex, maxIndex] = ([startIndex.value, index] as number[]).sort(
    (a, b) => a - b,
  ) as [number, number];
  selectingDeviceKeys.value = fullCells.value
    .filter(
      (_cell, cellIndex) => cellIndex >= minIndex && cellIndex <= maxIndex,
    )
    .filter((cell): cell is DeviceSlot => hasDevice(cell))
    .filter((cell) => isDeviceSelectable(cell))
    .map((cell) => deviceKey(cell));
}

/**
 * 提交拖拽框选：每次框选都是一次「整体替换」。
 * 先清空全部已选（含其他分页、单击选中的设备），再写入本次范围，
 * 避免旧页面的选择残留到本次框选结果里。
 */
async function commitMultiSelection() {
  const selectedSlots = getOrderedSelectable().filter((slot) =>
    selectingDeviceKeys.value.includes(deviceKey(slot)),
  );

  // 框选以本次范围为准：其他分页与单击选中的设备一并清除
  checkDeviceList.value = [];
  checkDeviceID.value = [];
  // 被清除的设备同步移出大屏
  projectionStore.pruneLargeScreenIfNotSelected();

  lastDragKeys.value = selectedSlots.map((slot) => deviceKey(slot));

  // 空框选等价于「清空全部选择」
  if (selectedSlots.length === 0) {
    isAddingDevices.value = false;
    selectingDeviceKeys.value = [];
    return;
  }

  isAddingDevices.value = true;
  await addDevicesSequentially(selectedSlots);
}

/** 串联写入：300ms 间隔只为让右侧大屏逐个建流，不参与选择判定 */
async function addDevicesSequentially(selectedSlots: DeviceSlot[]) {
  const currentSeq = ++sequenceId.value;
  try {
    for (const slot of selectedSlots) {
      // 已被新序列取代（下一次框选/切页/卸载），立即让位
      if (sequenceId.value !== currentSeq) return;
      const row = slotToLegacyRow(slot);
      if (!checkDeviceID.value.includes(row.deviceId)) {
        checkDeviceID.value.push(row.deviceId);
        checkDeviceList.value.push({ ...row });
        await new Promise((resolve) => setTimeout(resolve, 300));
      }
    }
  } finally {
    // 只有仍是当前代次才收尾，避免清掉新一轮拖拽正在使用的草稿
    if (sequenceId.value === currentSeq) {
      isAddingDevices.value = false;
      selectingDeviceKeys.value = [];
    }
  }
}

/** 作废进行中的串联写入（不启动新序列） */
function cancelSequence() {
  if (!isAddingDevices.value) return;
  sequenceId.value += 1;
  isAddingDevices.value = false;
}

async function endSelection(
  cell: DeviceSlot | null,
  index: number,
  _event: MouseEvent,
) {
  // 快速拖动时浏览器可能漏发中间格子的 mouseover，导致 lastValidIndex 停在起点、
  // 整段拖拽被误判为单击。这里用 mouseup 的落点索引补齐区间。
  if (isStart.value && index !== lastValidIndex.value) {
    updateSelectionRange(index);
  }
  await finalizeSelection(cell);
}

/**
 * 统一收口「格子松开 / 列表松开 / 移出组件」三种结束方式。
 * 起止索引相同视为单击（切换单台），否则视为拖拽（整体替换上一次框选结果）。
 */
async function finalizeSelection(cell: DeviceSlot | null | undefined) {
  if (!isStart.value) return;
  isStart.value = false;

  if (startIndex.value === lastValidIndex.value) {
    // 单击：仅处理真实设备，点到空槽不产生任何选择
    hasDragged.value = false;
    if (hasDevice(cell)) {
      handleDeviceClick(cell);
    }
    selectingDeviceKeys.value = [];
    return;
  }

  try {
    await commitMultiSelection();
  } finally {
    // 提交完成后复位：hasDragged 只描述「本次按下是否移动过」，不可滴到下一次
    hasDragged.value = false;
  }
}

async function mouseleave() {
  await finalizeSelection(fullCells.value[lastValidIndex.value]);
}

async function handleListMouseUp() {
  await finalizeSelection(fullCells.value[lastValidIndex.value]);
}

/** 是否为有设备的真实槽位（空槽位 id 为空、null 为填充格，均为无设备占位） */
function hasDevice(slot: DeviceSlot | null | undefined): slot is DeviceSlot {
  return !!slot && !!slot.id;
}

function slotClass(slot: DeviceSlot): Record<string, boolean> {
  const row = slotToLegacyRow(slot);
  const key = deviceKey(slot);
  const isDraft = selectingDeviceKeys.value.includes(key);
  // 拖拽期间先隐藏「上一次框选」的选中态，避免上一次结果与本次范围同时高亮
  const beingReplaced = !isDraft && replacedKeysWhileDragging.value.has(key);
  const isCommitted =
    row.deviceId !== undefined &&
    row.deviceId !== '' &&
    checkDeviceID.value.includes(row.deviceId);
  // 实心态只由「已落库」决定：草稿仅控制虚线预览，提交后自然转为实心
  const selected = !beingReplaced && isCommitted;
  return {
    offLine: row.deviceStatus === RUNTIME_STATUS.OFFLINE,
    locked: row.isLock === true,
    empty: !row.deviceId,
    preview: isDraft && !selected && !!row.deviceId,
    active: selected && !!row.deviceId,
  };
}

const SLOT_COLUMNS = 10;

/** 芯片内设备格用 null 补齐到 10 的整数倍（不足 10 补到 10，11~20 补到 20，21~30 补到 30，以此类推），
 * 空 slots（脏数据长度为 0）同样补齐 10 个，保证 chip-row 网格每行固定 10 格、各行数量一致 */
function gridCells(
  chip: (typeof matrixChips.value)[number],
): Array<DeviceSlot | null> {
  const cells: Array<DeviceSlot | null> = [...(chip.slots || [])];
  const targetCount = Math.max(
    SLOT_COLUMNS,
    Math.ceil(cells.length / SLOT_COLUMNS) * SLOT_COLUMNS,
  );
  while (cells.length < targetCount) {
    cells.push(null);
  }
  return cells;
}

/** 设备格展示内容：conIdx（全局设备编号），共享设备缺编号时用槽位号兜底，不足两位补零 */
function slotText(slot: DeviceSlot): string {
  const conIdx = slot.conIdx !== null && slot.conIdx !== undefined ? String(slot.conIdx).trim() : '';
  const slotNo = slot.slotNumber !== null && slot.slotNumber !== undefined ? String(slot.slotNumber).trim() : '';
  const raw = conIdx !== '' ? conIdx : slotNo;
  const num = Number(raw);
  return raw !== '' && !Number.isNaN(num) && num < 10 ? `0${num}` : raw;
}
</script>

<template>
  <div class="chip_device_list">
    <div class="tips legend">
      <span class="legend-title">
        {{ $t('projectionMatrix.deviceList.legendTitle') }}
      </span>
      <span class="legend-item">
        <i class="legend-swatch legend-swatch--online"></i>
        {{ $t('projectionMatrix.deviceList.legendOnline') }}
      </span>
      <span class="legend-item">
        <i class="legend-swatch legend-swatch--offline"></i>
        {{ $t('projectionMatrix.deviceList.legendOffline') }}
      </span>
      <span class="legend-item">
        <i class="legend-swatch legend-swatch--empty"></i>
        {{ $t('projectionMatrix.deviceList.legendEmpty') }}
      </span>
    </div>
    <div
      ref="contentRef"
      class="content"
      @mousedown="onContentMouseDown"
      @mouseleave="mouseleave"
      @mouseup="handleListMouseUp"
    >
      <div v-for="chip in matrixChips" :key="chip.id" class="chip-row">
        <div
          class="chip-label"
          :title="chip.chipName || chip.chipCode || chip.id"
        >
          <span class="chip-label__text">{{
            chip.chipName || chip.chipCode || chip.id
          }}</span>
        </div>
        <div class="slot-grid">
          <div
            v-for="(slot, sIdx) in gridCells(chip)"
            :key="`${chip.id}-${sIdx}`"
            :data-idx="(chipStartOffset[chip.id] ?? 0) + sIdx"
            :class="hasDevice(slot) ? slotClass(slot) : { empty: true }"
            :title="hasDevice(slot) ? slot.deviceIp || slotText(slot) : ''"
            @mousedown="
              startSelection(
                slot,
                (chipStartOffset[chip.id] ?? 0) + sIdx,
                $event,
              )
            "
            @mouseover="
              updateSelectionRange((chipStartOffset[chip.id] ?? 0) + sIdx)
            "
            @mouseup="
              endSelection(slot, (chipStartOffset[chip.id] ?? 0) + sIdx, $event)
            "
          >
            {{ hasDevice(slot) ? slotText(slot) : '' }}
          </div>
        </div>
      </div>
      <div v-if="hasLoaded && matrixChips.length === 0" class="empty-text">
        {{ $t('projectionMatrix.deviceList.noData') }}
      </div>
    </div>

    <div v-if="matrixChipPagination.total > 0" class="pagination-row">
      <span class="pagination-total">{{
        $t('projectionMatrix.deviceList.paginationTotal', {
          total: matrixChipPagination.total,
        })
      }}</span>
      <el-pagination
        class="pagination"
        size="small"
        background
        :current-page="matrixChipPagination.pageNum"
        :page-size="matrixChipPagination.pageSize"
        :pager-count="5"
        layout="prev, pager, next"
        :total="matrixChipPagination.total"
        @current-change="onCurrentPageChange"
      />
    </div>

    </div>
</template>

<style lang="less" scoped>
.chip_device_list {
  display: flex;
  flex-direction: column;
  padding: 0 0 10px;
  /* 设备格边框：浅色下近黑（--el-text-color-primary），深色下由文件末尾 html.dark 覆盖压暗 */
  --cell-border: var(--el-text-color-primary);

  .content {
    box-sizing: border-box;
    flex: 1;
    padding: 3px;
    margin-bottom: 8px;
    user-select: none;
    /* 浅灰底衬托白色芯片卡片，形成设计图的层次对比 */
    background-color: var(--el-fill-color-light);
    border-radius: var(--el-border-radius-base);
  }

  /* 行容器只负责排布，不铺背景：标签与设备格各自成块，间隔透出列表底色 */
  .chip-row {
    display: flex;
    /* 标签背景拉伸至整个芯片行高度，文字由 __text 对齐第一行 */
    align-items: stretch;
    /* 作为尺寸容器，供 __text 用 cqw 按行宽计算单格高度 */
    container-type: inline-size;
    width: 100%;
    margin-bottom: 4px;
    gap: 4px;
    &:last-child {
      margin-bottom: 0;
    }
  }

  .chip-label {
    box-sizing: border-box;
    flex: 0 0 80px;
    min-width: 0;
    display: flex;
    /* 文字块顶对齐，高度与 slot-grid 第一行一致（多行芯片时不居中） */
    align-items: flex-start;
    padding: 0 6px;
    font-size: 12px;
    color: var(--el-text-color-regular);
    text-align: left;
    background-color: var(--el-bg-color);
    border-radius: var(--el-border-radius-base);

    &__text {
      /* 单格高度（= 列宽，格子为 aspect-ratio:1）：110 = 80(label) + 3(row gap) + 27(9×cell gap)；
         百分比 height 会相对父高度解析，故用 cqw 相对 chip-row 宽度计算 */
      --cell-h: calc((100cqw - 110px) / 10);
      height: var(--cell-h);
      line-height: var(--cell-h);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  .slot-grid {
    display: grid;
    flex: 1;
    min-width: 0;
    grid-template-columns: repeat(10, minmax(0, 1fr));
    gap: 3px;
    font-size: 12px;
  }

  .slot-grid > div {
    box-sizing: border-box;
    display: flex;
    align-items: center;
    justify-content: center;
    /* 正方形随列宽自适应，无需硬编码高度 */
    aspect-ratio: 1;
    min-width: 0;
    font-size: 12px;
    color: var(--el-text-color-primary);
    cursor: pointer;
    background-color: var(--el-bg-color);
    /* 在线：实线边框（浅色近黑、深色压暗，见 --cell-border）；离线仅去掉边框，背景与文字保持一致 */
    border: 1px solid var(--cell-border);
    border-radius: var(--el-border-radius-base);
    transition: all 0.2s ease;

    &:hover:not(.active):not(.preview):not(.locked):not(.empty) {
      background-color: var(--el-fill-color-light);
    }

    /* 离线：无边框 + 浅灰底 + 灰字，与设计稿一致 */
    &.offLine {
      // color: var(--el-text-color-secondary);
      // background-color: var(--el-bg-color);
      border-color: transparent;
    }

    /* 无权限：无边框 + 文字置灰提示不可选，背景仍为白色 */
    &.locked {
      color: var(--el-text-color-disabled);
      cursor: not-allowed;
      border-color: transparent;
    }

    /* 空槽：与离线同色系的浅灰底占位，无文字无边框（保证每行 10 格全部可见） */
    &.empty {
      color: transparent;
      cursor: default;
      background-color: var(--el-fill-color-lighter);
      border-color: transparent;
    }

    /* 拖拽预览：本次框选范围尚未提交，浅主色底 + 虚线边框，与已落库的选中态区分 */
    &.preview {
      color: var(--el-color-primary);
      background-color: var(--el-color-primary-light-8);
      border-color: var(--el-color-primary-light-5);
      border-style: dashed;
    }

    /* 选中：主题蓝底白字，统一覆盖在线/离线/锁定 */
    &.active {
      color: var(--el-bg-color);
      background-color: var(--el-color-primary);
      border-color: var(--el-color-primary);
    }
  }

  .empty-text {
    box-sizing: border-box;
    display: flex;
    align-items: center;
    justify-content: center;
    min-height: 102px;
    margin-bottom: 10px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  .tips {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 16px;
    margin-bottom: 8px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
    user-select: none;

    .legend-title {
      color: var(--el-text-color-regular);
      font-weight: 500;
    }

    .legend-item {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      white-space: nowrap;
      cursor: default;
    }

    .legend-swatch {
      box-sizing: border-box;
      display: inline-block;
      width: 11px;
      height: 11px;
      pointer-events: none;
      background: var(--el-bg-color);
      border: 1px solid var(--cell-border);
      border-radius: 2px;
    }

    .legend-swatch--offline {
      border-color: transparent;
      background: var(--el-bg-color);
    }

    .legend-swatch--empty {
      border-color: transparent;
      background: var(--el-fill-color-lighter);
    }
  }

  .pagination-row {
    align-items: center;
    display: flex;
    justify-content: space-between;
    margin-bottom: 10px;
    padding: 0 ;
  }

  .pagination-total {
    color: var(--el-text-color-regular);
    flex-shrink: 0;
    font-size: 12px;
    margin-right: 12px;
  }

  .pagination {
    margin: 0;
  }
}

/* 明暗主题由 Element Plus 设计变量自动适配；唯一例外：深色下 --el-text-color-primary 近白，
   直接用作边框会过于刺眼，这里将设备格边框压暗为深灰（文字仍保持主文字色不变） */
:global(html.dark) .chip_device_list {
  --cell-border: var(--el-border-color-darker);
}
</style>
