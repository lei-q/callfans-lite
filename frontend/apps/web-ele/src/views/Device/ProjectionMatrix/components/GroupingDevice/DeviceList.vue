<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ArrowDown, ArrowRight } from '#/components/AppIcon/element-plus';
import { useThrottleFn } from '@vueuse/core';
import { ElMessage } from 'element-plus';
import draggable from 'vuedraggable';

import {
  getProjectionDevicePageApi,
  postProjectionSuiteDeviceSortApi,
} from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { useProjectionMatrixStore } from '#/store';

import { groupingDeviceDragKey } from './grouping-device-drag';

const props = withDefaults(
  defineProps<{
    active?: string;
    info: Record<string, any>;
  }>(),
  {
    active: '',
  },
);

const emit = defineEmits<{
  (e: 'toggle-active', value: string): void;
}>();

const projectionStore = useProjectionMatrixStore();
const dragCtx = inject(groupingDeviceDragKey);
const deviceListRef = ref<HTMLElement | null>(null);
const loading = ref(false);
const busy = ref(false);
const totalPage = ref(1);
const isAddingDevices = ref(false);
const isCancelled = ref(false);
const isDragging = ref(false);
const sorting = ref(false);
const selectingDeviceIDs = ref<Array<number | string>>([]);
/** 拖拽开始前快照，用于接口失败时回滚 */
const dragSnapshot = ref<Array<Record<string, any>>>([]);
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

const sortableDeviceList = computed({
  get: () => props.info.deviceList || [],
  set: (val) => {
    props.info.deviceList = val || [];
  },
});

const isCheckAll = computed(() => {
  const selectable = (props.info.deviceList || []).filter(
    (d: any) => d.isLock !== true,
  );
  if (selectable.length === 0) return false;
  return selectable.every(
    (device: any) =>
      checkDeviceID.value.includes(device.deviceId) ||
      selectingDeviceIDs.value.includes(device.deviceId),
  );
});

const canBeDropTarget = computed(
  () =>
    Boolean(dragCtx?.isDragging.value) &&
    dragCtx?.sourceSuiteId.value != props.info.id,
);

const isDropHover = computed(
  () =>
    canBeDropTarget.value && dragCtx?.hoverTargetSuiteId.value == props.info.id,
);

let hoverTrackRaf = 0;

const DRAG_GHOST_SELECTORS =
  '.device-drag-ghost,.device-drag-dragging,.device-drag-chosen,.sortable-fallback,.sortable-drag,.sortable-ghost';

function setDragGhostPassThrough(passThrough: boolean) {
  document.querySelectorAll(DRAG_GHOST_SELECTORS).forEach((node) => {
    (node as HTMLElement).style.pointerEvents = passThrough ? 'none' : '';
  });
}

/** 根据指针位置解析跨组放置目标（含收缩分组行矩形兜底） */
function pickSuiteDropIdFromPoint(x: number, y: number) {
  if (!dragCtx?.isDragging.value) return '';
  setDragGhostPassThrough(true);
  try {
    const elements = document.elementsFromPoint(x, y);
    for (const el of elements) {
      if (!(el instanceof Element)) continue;
      const dropEl = el.closest('[data-suite-drop-id]');
      if (!dropEl) continue;
      const id = dropEl.getAttribute('data-suite-drop-id');
      if (!id || id == dragCtx.sourceSuiteId.value) continue;
      return id;
    }
    const rows = document.querySelectorAll(
      '.grouping-device-list[data-suite-drop-id]',
    );
    for (let i = rows.length - 1; i >= 0; i -= 1) {
      const el = rows[i] as HTMLElement;
      const id = el.getAttribute('data-suite-drop-id');
      if (!id || id == dragCtx.sourceSuiteId.value) continue;
      const rect = el.getBoundingClientRect();
      if (
        x >= rect.left &&
        x <= rect.right &&
        y >= rect.top &&
        y <= rect.bottom
      ) {
        return id;
      }
    }
  } finally {
    setDragGhostPassThrough(false);
  }
  return '';
}

function setDropTargetHighlight(suiteId: string | number | '') {
  if (!dragCtx?.isDragging.value) return;
  if (suiteId !== '' && dragCtx.sourceSuiteId.value == suiteId) {
    dragCtx.hoverTargetSuiteId.value = '';
    return;
  }
  dragCtx.hoverTargetSuiteId.value = suiteId;
  if (suiteId !== '') {
    dragCtx.lastDropTargetSuiteId.value = suiteId;
  }
}

function rememberDropTarget(suiteId: string | number) {
  if (!dragCtx?.isDragging.value) return;
  if (dragCtx.sourceSuiteId.value == suiteId) return;
  setDropTargetHighlight(suiteId);
}

function updateDropTargetFromPoint(x: number, y: number) {
  if (!x && !y) return;
  const id = pickSuiteDropIdFromPoint(x, y);
  setDropTargetHighlight(id || '');
}

function onHeaderDragEnter() {
  rememberDropTarget(props.info.id);
}

function syncPointerFromEvent(event: MouseEvent) {
  if (!dragCtx?.isDragging.value) return;
  dragCtx.pointer.x = event.clientX;
  dragCtx.pointer.y = event.clientY;
  updateDropTargetFromPoint(event.clientX, event.clientY);
}

function onGlobalDragPointerMove(event: MouseEvent) {
  syncPointerFromEvent(event);
}

function onGlobalDragOver(event: DragEvent) {
  event.preventDefault();
  syncPointerFromEvent(event);
}

function hoverTrackTick() {
  if (!dragCtx?.isDragging.value) {
    hoverTrackRaf = 0;
    return;
  }
  updateDropTargetFromPoint(dragCtx.pointer.x, dragCtx.pointer.y);
  hoverTrackRaf = requestAnimationFrame(hoverTrackTick);
}

function startHoverTrack() {
  stopHoverTrack();
  hoverTrackRaf = requestAnimationFrame(hoverTrackTick);
}

function stopHoverTrack() {
  if (hoverTrackRaf) {
    cancelAnimationFrame(hoverTrackRaf);
    hoverTrackRaf = 0;
  }
}

function bindGlobalDragPointer() {
  document.addEventListener('mousemove', onGlobalDragPointerMove, true);
  document.addEventListener('pointermove', onGlobalDragPointerMove, true);
  document.addEventListener('dragover', onGlobalDragOver, true);
  document.addEventListener('drag', onGlobalDragOver, true);
}

function unbindGlobalDragPointer() {
  document.removeEventListener('mousemove', onGlobalDragPointerMove, true);
  document.removeEventListener('pointermove', onGlobalDragPointerMove, true);
  document.removeEventListener('dragover', onGlobalDragOver, true);
  document.removeEventListener('drag', onGlobalDragOver, true);
}

function resolveCrossDropTarget(evt?: Record<string, any>) {
  if (!dragCtx) return '';
  const oe = evt?.originalEvent as MouseEvent | undefined;
  if (oe) {
    dragCtx.pointer.x = oe.clientX;
    dragCtx.pointer.y = oe.clientY;
    const id = pickSuiteDropIdFromPoint(oe.clientX, oe.clientY);
    if (id) return id;
  } else if (dragCtx.pointer.x || dragCtx.pointer.y) {
    const id = pickSuiteDropIdFromPoint(dragCtx.pointer.x, dragCtx.pointer.y);
    if (id) return id;
  }
  const last = dragCtx.lastDropTargetSuiteId.value;
  if (last == null || last === '') return '';
  if (last == dragCtx.sourceSuiteId.value) return '';
  return last;
}

onBeforeUnmount(() => {
  stopHoverTrack();
  unbindGlobalDragPointer();
  isAddingDevices.value = false;
  isCancelled.value = true;
  selectingDeviceIDs.value = [];
  busy.value = true;
  document.body.classList.remove('grouping-device-dragging');
  document.body.classList.remove('grouping-device-dragging-batch');
});

const SCROLL_LOAD_DISTANCE = 10;

function handleInfiniteOnLoad() {
  if (!(props.info && props.info.id == props.active)) return;
  if (busy.value || loading.value || sorting.value) return;
  loading.value = true;
  if ((props.info.pageParams?.current || 1) > totalPage.value) {
    busy.value = true;
    loading.value = false;
    return;
  }
  getHttpSuitePage();
}

const onDeviceListScroll = useThrottleFn(
  (event: Event) => {
    const el = event.target as HTMLElement;
    if (!el) return;
    const nearBottom =
      el.scrollHeight - el.scrollTop - el.clientHeight <= SCROLL_LOAD_DISTANCE;
    if (!nearBottom) return;
    handleInfiniteOnLoad();
  },
  300,
  true,
);

/** 首屏条数少、不出现滚动条时，自动继续拉取直到可滚动或已无更多页 */
function tryFillScrollArea() {
  const el = deviceListRef.value;
  if (!el || props.info.id !== props.active) return;
  if (busy.value || loading.value || sorting.value) return;
  if ((props.info.pageParams?.current || 1) > totalPage.value) return;
  const loadedCount = (props.info.deviceList || []).length;
  const totalCount = props.info.amount || 0;
  if (totalCount > 0 && loadedCount >= totalCount) return;
  if (el.scrollHeight <= el.clientHeight + SCROLL_LOAD_DISTANCE) {
    handleInfiniteOnLoad();
  }
}

function resetDeviceListQuery() {
  props.info.pageParams = {
    current: 1,
    size: props.info.pageParams?.size || 10,
  };
  props.info.deviceList = [];
  totalPage.value = 1;
  busy.value = false;
}

/** 分组内设备顺序以 /device/page 返回为准（与 screen-page 的 orgDeviceIds 可能不一致） */
async function fetchSuiteDevices(suite: Record<string, any>) {
  const current = suite.pageParams?.current || 1;
  const isFirstPage = current === 1;
  const searchForm = { ...projectionStore.searchForm };
  if (searchForm.deviceStatuses) {
    searchForm.deviceStatuses = searchForm.deviceStatuses.toString();
  }
  const params = {
    ...suite.pageParams,
    ...searchForm,
    suiteId: suite.id,
  };
  const res: any = await getProjectionDevicePageApi(params);
  const list = (res?.data?.records || []).map((el: any) => ({
    ...el,
    check: false,
  }));
  if (isFirstPage) {
    suite.deviceList = list;
    suite.orgDeviceIds = getDeviceIdsFromList(list);
    if (res?.data?.total != null) {
      suite.amount = res.data.total;
    }
  } else {
    const existingIds = new Set(
      (suite.deviceList || []).map((item: any) => item.deviceId),
    );
    const appendList = list.filter(
      (item: any) => !existingIds.has(item.deviceId),
    );
    suite.deviceList = [...(suite.deviceList || []), ...appendList];
  }
  suite.pageParams.current += 1;
  suite.deviceTotalPages = res?.data?.pages || 1;
  if (suite.id === props.info.id) {
    totalPage.value = suite.deviceTotalPages;
  }
  return res;
}

async function getHttpSuitePage() {
  await fetchSuiteDevices(props.info);
  loading.value = false;
  tryFillScrollArea();
}

async function reloadSuiteData(suite: Record<string, any>) {
  suite.pageParams = {
    current: 1,
    size: suite.pageParams?.size || 10,
  };
  suite.deviceList = [];
  await fetchSuiteDevices(suite);
}

function getDeviceIdsFromList(devices: Array<Record<string, any>>) {
  return devices.map((item) => item.deviceId).filter((id) => id != null);
}

/** 同组排序：已加载部分按拖拽后顺序，未加载部分接在末尾（保持原 org 顺序） */
function buildSameGroupSortDeviceIds(
  reorderedList: Array<Record<string, any>>,
) {
  const orderedIds = getDeviceIdsFromList(reorderedList);
  const orderedSet = new Set(orderedIds.map((id) => String(id)));
  const orgIds = (props.info.orgDeviceIds || orderedIds).filter(
    (id: unknown) => id != null,
  );
  const restIds = orgIds.filter(
    (id: string | number) => !orderedSet.has(String(id)),
  );
  return [...orderedIds, ...restIds];
}

async function reloadSuiteDevices() {
  props.info.pageParams = {
    current: 1,
    size: props.info.pageParams?.size || 10,
  };
  totalPage.value = 1;
  busy.value = false;
  loading.value = true;
  try {
    await fetchSuiteDevices(props.info);
    tryFillScrollArea();
  } finally {
    loading.value = false;
  }
}

async function saveDeviceSort(
  deviceIds: Array<number | string>,
  options: { sourceSuiteId: number | string; suiteId?: number | string },
) {
  const { sourceSuiteId, suiteId: targetSuiteId } = options;
  const ids = deviceIds.filter((id) => id != null);
  if (!ids.length) return;
  const isCrossGroup =
    targetSuiteId != null &&
    targetSuiteId !== '' &&
    targetSuiteId != sourceSuiteId;
  return postProjectionSuiteDeviceSortApi(
    isCrossGroup
      ? { suiteId: targetSuiteId, sourceSuiteId, deviceIds: ids }
      : { sourceSuiteId, deviceIds: ids },
  );
}

function findSuiteById(suiteId: string | number) {
  return projectionStore.treeDeviceList.find(
    (suite: any) => suite.id == suiteId,
  );
}

/** 跨组成功后按接口刷新分组（已展开拉列表+数量，未展开只更新标题数量） */
async function refreshSuiteAfterDrop(suiteId: string | number) {
  const suite = findSuiteById(suiteId);
  if (!suite) return;
  if (suiteId == props.info.id) {
    await reloadSuiteDevices();
    return;
  }
  const loaded =
    props.active == suite.id ||
    (suite.deviceList && suite.deviceList.length > 0);
  if (loaded) {
    await reloadSuiteData(suite);
    return;
  }
  const searchForm = { ...projectionStore.searchForm };
  if (searchForm.deviceStatuses) {
    searchForm.deviceStatuses = searchForm.deviceStatuses.toString();
  }
  const res: any = await getProjectionDevicePageApi({
    current: 1,
    size: 1,
    ...searchForm,
    suiteId: suite.id,
  });
  if (res?.data?.total != null) {
    suite.amount = res.data.total;
  }
}

function isMultiSelectKey(event?: MouseEvent) {
  return Boolean(event?.ctrlKey || event?.metaKey);
}

function clearDragSelect() {
  if (!dragCtx) return;
  dragCtx.dragSelectDevices.value = [];
  dragCtx.dragSelectSuiteId.value = '';
}

function isDragSelected(row: Record<string, any>) {
  return (dragCtx?.dragSelectDevices.value || []).some(
    (item) => item.deviceId === row.deviceId,
  );
}

function toggleDragSelect(row: Record<string, any>) {
  if (!dragCtx || row.isLock === true) {
    if (row.isLock === true) {
      ElMessage.warning(String($t('projectionMatrix.deviceList.deviceLocked')));
    }
    return;
  }
  if (
    dragCtx.dragSelectSuiteId.value &&
    dragCtx.dragSelectSuiteId.value != props.info.id
  ) {
    clearDragSelect();
  }
  dragCtx.dragSelectSuiteId.value = props.info.id;
  const list = dragCtx.dragSelectDevices.value;
  const index = list.findIndex((item) => item.deviceId === row.deviceId);
  if (index === -1) {
    dragCtx.dragSelectDevices.value = [...list, { ...row }];
  } else {
    dragCtx.dragSelectDevices.value = list.filter((_, i) => i !== index);
  }
}

function resolveDragBatch(oldIndex: number) {
  const dragged = dragSnapshot.value[oldIndex];
  if (!dragged) return [];
  const selected = dragCtx?.dragSelectDevices.value || [];
  const selectedIds = new Set(selected.map((item) => item.deviceId));
  if (selectedIds.has(dragged.deviceId) && selected.length > 1) {
    return selected.map((item) => ({ ...item }));
  }
  return [{ ...dragged }];
}

function clearDragSession() {
  stopHoverTrack();
  unbindGlobalDragPointer();
  setDragGhostPassThrough(false);
  isDragging.value = false;
  if (dragCtx) {
    dragCtx.isDragging.value = false;
    dragCtx.sourceSuiteId.value = '';
    dragCtx.draggedDevices.value = [];
    dragCtx.hoverTargetSuiteId.value = '';
    dragCtx.lastDropTargetSuiteId.value = '';
    dragCtx.pointer.x = 0;
    dragCtx.pointer.y = 0;
  }
  document.body.classList.remove('grouping-device-dragging');
  document.body.classList.remove('grouping-device-dragging-batch');
}

function onDragStart(evt: Record<string, any>) {
  isDragging.value = true;
  dragSnapshot.value = [...sortableDeviceList.value];
  const batch = resolveDragBatch(evt?.oldIndex ?? -1);
  const originalEvent = evt?.originalEvent as MouseEvent | undefined;
  if (dragCtx) {
    dragCtx.isDragging.value = true;
    dragCtx.sourceSuiteId.value = props.info.id;
    dragCtx.draggedDevices.value = batch;
    dragCtx.hoverTargetSuiteId.value = '';
    dragCtx.lastDropTargetSuiteId.value = '';
    if (originalEvent) {
      dragCtx.pointer.x = originalEvent.clientX;
      dragCtx.pointer.y = originalEvent.clientY;
    }
  }
  document.body.classList.add('grouping-device-dragging');
  if (batch.length > 1) {
    document.body.classList.add('grouping-device-dragging-batch');
  }
  bindGlobalDragPointer();
  startHoverTrack();
}

function onDragMove(evt: Record<string, any>) {
  const originalEvent = evt?.originalEvent as MouseEvent | undefined;
  if (originalEvent && dragCtx?.isDragging.value) {
    dragCtx.pointer.x = originalEvent.clientX;
    dragCtx.pointer.y = originalEvent.clientY;
    updateDropTargetFromPoint(originalEvent.clientX, originalEvent.clientY);
  }
  return evt?.draggedContext?.element?.isLock !== true;
}

async function performCrossGroupDrop(
  devices: Array<Record<string, any>>,
  sourceSuiteId: string | number,
  targetSuiteId: string | number,
  snapshot: Array<Record<string, any>>,
) {
  const deviceIds = devices
    .map((item) => item.deviceId)
    .filter((id) => id != null);
  if (!deviceIds.length) return;

  sorting.value = true;
  try {
    const res: any = await saveDeviceSort(deviceIds, {
      sourceSuiteId,
      suiteId: targetSuiteId,
    });
    clearDragSelect();
    await refreshSuiteAfterDrop(sourceSuiteId);
    if (targetSuiteId != sourceSuiteId) {
      await refreshSuiteAfterDrop(targetSuiteId);
    }
  } catch {
    sortableDeviceList.value = [...snapshot];
  } finally {
    sorting.value = false;
  }
}

async function onDragEnd(evt: Record<string, any>) {
  await nextTick();

  const snapshot = [...dragSnapshot.value];
  // 先恢复列表，避免 Sortable 改 DOM 后列表被清空
  sortableDeviceList.value = [...snapshot];

  const batch = (dragCtx?.draggedDevices.value || []).map((item) => ({
    ...item,
  }));
  const sourceSuiteId = props.info.id;
  const targetSuiteId = resolveCrossDropTarget(evt);

  if (
    batch.length > 0 &&
    targetSuiteId &&
    targetSuiteId != sourceSuiteId &&
    dragCtx?.sourceSuiteId.value == sourceSuiteId
  ) {
    clearDragSession();
    await performCrossGroupDrop(batch, sourceSuiteId, targetSuiteId, snapshot);
    return;
  }

  clearDragSession();

  if (batch.length > 1) {
    return;
  }

  const { oldIndex, newIndex } = evt || {};
  if (oldIndex == null || newIndex == null || oldIndex === newIndex) {
    return;
  }

  // 应用拖拽后的新顺序（基于快照重排，不依赖 Sortable 已改动的 v-model）
  const reordered = [...snapshot];
  const [moved] = reordered.splice(oldIndex, 1);
  if (!moved) return;
  reordered.splice(newIndex, 0, moved);
  sortableDeviceList.value = reordered;

  const deviceIds = buildSameGroupSortDeviceIds(reordered);
  if (!deviceIds.length) return;

  sorting.value = true;
  try {
    const res: any = await saveDeviceSort(deviceIds, { sourceSuiteId });
    await reloadSuiteDevices();
  } catch {
    sortableDeviceList.value = [...snapshot];
  } finally {
    sorting.value = false;
  }
}

function suiteClick(row: any) {
  if (dragCtx?.isDragging.value) return;
  const nextActive = props.active == row.id ? '' : row.id;
  if (nextActive) {
    resetDeviceListQuery();
    loading.value = true;
    getHttpSuitePage();
  } else {
    props.info.deviceList = [];
  }
  emit('toggle-active', nextActive);
}

async function checkChangeFn() {
  // 如果正在插入设备，立即取消并清空该分组已选中的设备
  if (isAddingDevices.value) {
    isCancelled.value = true;
    isAddingDevices.value = false;
    selectingDeviceIDs.value = [];

    // 清空当前分组已插入的设备
    const currentGroupDeviceIds = new Set(
      (props.info.deviceList || []).map((el: any) => el.deviceId),
    );
    checkDeviceID.value = checkDeviceID.value.filter(
      (id: any) => !currentGroupDeviceIds.has(id),
    );
    checkDeviceList.value = checkDeviceList.value.filter(
      (el: any) => !currentGroupDeviceIds.has(el.deviceId),
    );
    // 被取消选中的设备同步移出大屏，否则再次选中时会直接沿用旧的大屏状态
    projectionStore.pruneLargeScreenIfNotSelected();
    return;
  }

  // 基于 isCheckAll 判断当前是否全选状态
  const currentlyCheckedAll = isCheckAll.value;

  // 清空之前的选择状态
  selectingDeviceIDs.value = [];

  if (currentlyCheckedAll) {
    // 取消全选
    const currentGroupDeviceIds = new Set(
      (props.info.deviceList || []).map((el: any) => el.deviceId),
    );
    checkDeviceID.value = checkDeviceID.value.filter(
      (id: any) => !currentGroupDeviceIds.has(id),
    );
    checkDeviceList.value = checkDeviceList.value.filter(
      (el: any) => !currentGroupDeviceIds.has(el.deviceId),
    );
    projectionStore.pruneLargeScreenIfNotSelected();
    return;
  }

  // 执行全选：实时更新选择状态（用于UI显示）
  selectingDeviceIDs.value = (props.info.deviceList || []).map(
    (el: any) => el.deviceId,
  );

  // 选择时延迟插入
  isAddingDevices.value = true;
  isCancelled.value = false;

  // 过滤出需要添加的设备（去重、排除锁定）
  const devicesToAdd = (props.info.deviceList || []).filter((el: any) => {
    return !checkDeviceID.value.includes(el.deviceId) && el.isLock !== true;
  });

  // 一个一个延迟添加（300ms间隔），每次迭代前检查取消标志
  for (const el of devicesToAdd) {
    if (isCancelled.value || !isAddingDevices.value) break;

    await new Promise((resolve) => setTimeout(resolve, 300));

    if (isCancelled.value || !isAddingDevices.value) break;

    checkDeviceID.value.push(el.deviceId);
    checkDeviceList.value.push({ ...el });

    // 从选择状态数组中移除已添加的设备
    const idx = selectingDeviceIDs.value.indexOf(el.deviceId);
    if (idx !== -1) selectingDeviceIDs.value.splice(idx, 1);
  }

  selectingDeviceIDs.value = [];
  isAddingDevices.value = false;
}

function toggleCheckInfo(row: any, event?: MouseEvent) {
  if (isDragging.value) return;
  if (isMultiSelectKey(event)) {
    toggleDragSelect(row);
    return;
  }
  if (row.isLock === true) {
    ElMessage.warning(String($t('projectionMatrix.deviceList.deviceLocked')));
    return;
  }
  const index = checkDeviceID.value.indexOf(row.deviceId);
  if (index === -1) {
    checkDeviceID.value.push(row.deviceId);
    checkDeviceList.value.push({ ...row });
  } else {
    checkDeviceID.value.splice(index, 1);
    checkDeviceList.value.splice(index, 1);

    // 如果该设备是大屏设备，则从数组移除
    if (projectionStore.largeDeviceIds.has(row.deviceId)) {
      projectionStore.scrcpyRows = projectionStore.scrcpyRows.filter(
        (r) => r.deviceId !== row.deviceId,
      );
    }
  }
  projectionStore.pruneLargeScreenIfNotSelected();
}

watch(
  () => props.active,
  (suiteId) => {
    if (
      dragCtx?.dragSelectSuiteId.value &&
      suiteId !== dragCtx.dragSelectSuiteId.value
    ) {
      clearDragSelect();
    }
  },
);
</script>

<template>
  <div
    class="grouping-device-list"
    :class="{ 'grouping-device-list--drop-hover': isDropHover }"
    :data-suite-drop-id="canBeDropTarget ? info.id : undefined"
  >
    <div class="header" @mouseenter="onHeaderDragEnter">
      <div>
        <AppIcon
          v-show="info.id == active"
          class="icon iconfont check"
          :name="isCheckAll ? 'icon-checkbox' : 'icon-checkbox1'"
          :title="$t('projectionMatrix.deviceList.selectAllOrNone')"
          @click="checkChangeFn"
        />
      </div>
      <div class="label" @click="suiteClick(info)">
        <el-icon v-show="info.id == active" class="suite-arrow"
          ><ArrowDown
        /></el-icon>
        <el-icon v-show="info.id != active" class="suite-arrow"
          ><ArrowRight
        /></el-icon>
        <span class="suite-name">{{ info && info.suiteName }}</span>
        <span class="amount">({{ info.amount }})</span>
      </div>
    </div>

    <div
      ref="deviceListRef"
      v-show="info.id == active"
      class="device_list"
      @scroll.passive="onDeviceListScroll"
    >
      <draggable
        v-model="sortableDeviceList"
        item-key="deviceId"
        tag="div"
        :animation="150"
        handle=".device_item"
        filter=".device_item--locked"
        ghost-class="device-drag-ghost"
        chosen-class="device-drag-chosen"
        drag-class="device-drag-dragging"
        :move="onDragMove"
        :disabled="sorting"
        @start="onDragStart"
        @end="onDragEnd"
      >
        <template #item="{ element: item }">
          <div
            class="device_item"
            :class="{
              'device_item--locked': item.isLock === true,
              'device_item--drag-selected': isDragSelected(item),
            }"
            @click="toggleCheckInfo(item, $event)"
          >
            <AppIcon
              class="icon iconfont check"
              :name="
                checkDeviceID.includes(item.deviceId) ||
                selectingDeviceIDs.includes(item.deviceId)
                  ? 'icon-checkbox'
                  : 'icon-checkbox1'
              "
            />
            <span class="num">{{ item.chipName }}-</span>
            <span class="deviceIdx">{{ item.conIdx }}</span>
            <span class="ip">{{ item.deviceIp }}</span>
            <span v-if="item.deviceAliases" class="aliases">{{
              item.deviceAliases
            }}</span>
          </div>
        </template>
      </draggable>
      <div v-if="loading && !busy" class="loading_box">
        {{ $t('projectionMatrix.deviceList.loadingMore') }}
      </div>
    </div>
  </div>
</template>

<style lang="less" scoped>
.check {
  cursor: pointer;
  margin-right: 5px;
  line-height: 1;
  &.icon-checkbox {
    color: hsl(var(--primary));
  }
}

/* 跨组放置目标：虚线框示意「可放入」，避免与侧栏/勾选选中（实心浅底）混淆 */
.grouping-device-list--drop-hover {
  > .header {
    background-color: hsl(var(--primary) / 5%);
    border-radius: 4px;
    outline: 2px dashed hsl(var(--primary) / 70%);
    outline-offset: -2px;
    transition: outline-color 0.12s ease;
  }
}

.header {
  position: relative;
  padding: 5px 10px;
  display: grid;
  grid-column-gap: 3px;
  grid-template-columns: 16px 1fr;
  align-items: center;
  width: 100%;
  color: var(--el-text-color-primary);

  > div:first-child {
    display: flex;
    align-items: center;
    justify-content: center;
  }

  .label {
    display: flex;
    align-items: center;
    min-width: 0;
    overflow: hidden;
    cursor: pointer;
    gap: 2px;

    .suite-arrow {
      flex-shrink: 0;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      font-size: 12px;
    }

    .suite-name {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      white-space: nowrap;
      text-overflow: ellipsis;
    }

    .amount {
      flex-shrink: 0;
      margin-left: 4px;
      color: var(--el-text-color-secondary);
    }
  }
}

.device_list {
  width: 100%;
  max-height: 260px;
  background-color: var(--el-bg-color);
  min-height: 102px;
  overflow: auto;
  border-top: 1px solid var(--el-border-color-lighter);
  padding: 0;
  border: none;

  .device_item {
    padding: 3px 20px;
    width: 100%;
    display: flex;
    align-items: center;
    cursor: pointer;
    color: var(--el-text-color-primary);
    &:hover {
      background-color: var(--el-fill-color-light);
    }
    &.device_item--locked {
      cursor: not-allowed;
      opacity: 0.65;
      background: var(--el-fill-color-darker, rgba(0, 0, 0, 0.03));
      &:hover {
        background: var(--el-fill-color-dark, rgba(0, 0, 0, 0.05));
      }
    }
    /* Ctrl 多选待拖：橙色描边，与勾选(仅图标)和跨组目标(虚线)区分 */
    &.device_item--drag-selected {
      background-color: var(--el-color-warning-light-9);
      outline: 1px dashed var(--el-color-warning);
      outline-offset: -1px;
    }

    & > span {
      flex-shrink: 0;
    }
    .num {
      display: inline-block;
    }
    .deviceIdx {
      min-width: 80px;
    }
    .aliases {
      margin-left: 10px;
    }
  }

  .loading_box {
    text-align: center;
    color: var(--el-text-color-secondary);
    padding: 8px 0;
  }
}

:deep(.device-drag-ghost) {
  opacity: 0.96;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.12);
}

:deep(.device-drag-chosen) {
  opacity: 0.45;
}

:deep(.device-drag-dragging) {
  opacity: 0.9;
}
</style>
