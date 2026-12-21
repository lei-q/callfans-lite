<script setup lang="ts">
import {
  computed,
  inject,
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import {
  ArrowDown,
  CircleCloseFilled,
  QuestionFilled,
  RefreshRight,
} from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';
import { storeToRefs } from 'pinia';

import {
  postMaterialSearchTagListApi,
  putMaterialBatchCallbackApi,
  putMaterialScoreApi,
} from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import MediaPreview from '#/components/MediaPreview/MediaPreview.vue';
import { useSourceMaterialStore } from '#/store';
import { formatProcessUrl, toProxyUrl } from '#/utils/asset-url';
import { mediaManager } from '#/utils/mediaResourceManager';
import { trailingThrottle } from '#/utils/throttle';

import DetailWrap from '../Detail/index.vue';
import SplitPane from '../SplitPane/index.vue';
import VideoThumbnail from '../VideoThumbnail/index.vue';
import { getMaterialVideoCoverUrl, isMaterialVideo } from '../utils';

const handleDragItem = inject<(ids: Array<number | string>) => void>(
  'handleDragItem',
  () => {},
);

const store = useSourceMaterialStore();
const {
  activeMaterialClassify,
  materialList,
  currentPage,
  pageSize,
  folderTree,
  totalCount,
  folderActive,
  splitPaneDefaultPercent,
  selectedTags: storeSelectedTagIds,
  selectedFolders,
  selectedScores,
  searchQuery,
  materialSliderWidth,
  checkMaterials,
  checkMaterialIds,
} = storeToRefs(store);

const popTag = ref(false);
const popFolder = ref(false);
const popScore = ref(false);
const loading = ref(false);
const tagSearchKeyword = ref('');
const folderSearchKeyword = ref('');
const hoveredItem = ref<null | number | string>(null);
const clickTimeout = ref<ReturnType<typeof setTimeout>>();
const lastSelectedIndex = ref(-1);
const isBoxSelecting = ref(false);
const isBoxDragged = ref(false);
const boxDragThreshold = 5;
const boxSelectStart = ref({ x: 0, y: 0 });
const boxSelectEnd = ref({ x: 0, y: 0 });
const boxSelectRect = ref({ left: 0, top: 0, width: 0, height: 0 });
const isAltPressed = ref(false);
const materialScores = [5, 4, 3, 2, 1, 0];
const materialTagList = ref<Array<Record<string, any>>>([]);
const materialSliderMax = 1000;
const materialSliderMin = 150;
const contentBoxRef = ref<HTMLElement>();
const folderTreeRef = ref();
const mediaPreviewRef = ref<InstanceType<typeof MediaPreview>>();
const previewMaterials = computed(() =>
  materialList.value.map((item) => ({
    ...item,
    videoCoverUrl: getMaterialVideoCoverUrl(item.fileUrl, item.fileType),
  })),
);
/** 图片对象缺失时记录 id，避免只显示浏览器默认的破图图标 */
const failedImageIds = ref<Set<string>>(new Set());

function markImageFailed(id: number | string) {
  const next = new Set(failedImageIds.value);
  next.add(String(id));
  failedImageIds.value = next;
}

function openMaterialPreview(materialId: number | string) {
  const index = materialList.value.findIndex((item) => item.id === materialId);
  if (index >= 0) mediaPreviewRef.value?.open(index);
}

provide('openMaterialPreview', openMaterialPreview);

const isTypeOrFolderTree = computed(
  () => `${activeMaterialClassify.value}-${folderActive.value?.id || ''}`,
);

const selectedTags = computed({
  get() {
    return (storeSelectedTagIds.value || [])
      .map((tagId) => {
        const tagObj = materialTagList.value.find((tag) => tag?.id === tagId);
        return tagObj ? tagObj.labelName : '';
      })
      .filter(Boolean) as string[];
  },
  set(val: string[]) {
    const tagIds = val
      .map((labelName) => {
        const tagObj = materialTagList.value.find(
          (tag) => tag?.labelName === labelName,
        );
        return tagObj ? tagObj.id : '';
      })
      .filter(Boolean);
    store.setSelectedTags(tagIds);
  },
});

const getFolderMap = computed(() => {
  const folderMap = new Map<number | string, Record<string, any>>();
  const traverse = (nodes?: Array<Record<string, any>>) => {
    nodes?.forEach((node) => {
      folderMap.set(node.id, node);
      if (node.children?.length) traverse(node.children);
    });
  };
  traverse(folderTree.value);
  return folderMap;
});

const filteredFolderTree = computed(() => {
  let filteredTree: Array<Record<string, any>> = [];
  if (!folderActive.value?.id) {
    filteredTree = folderTree.value;
  } else {
    const findNodeById = (
      nodes: Array<Record<string, any>>,
      targetId: number | string,
    ): Array<Record<string, any>> | null => {
      for (const node of nodes) {
        if (node.id === targetId) return [node];
        if (node.children?.length) {
          const result = findNodeById(node.children, targetId);
          if (result) return result;
        }
      }
      return null;
    };
    filteredTree = findNodeById(folderTree.value, folderActive.value.id) || [];
  }
  if (folderSearchKeyword.value.trim()) {
    const keyword = folderSearchKeyword.value.toLowerCase().trim();
    const filterTreeByKeyword = (
      nodes: Array<Record<string, any>>,
    ): Array<Record<string, any>> =>
      nodes
        .map((node) => {
          if (node.folderName?.toLowerCase().includes(keyword)) {
            return {
              ...node,
              children: node.children ? [...node.children] : [],
            };
          }
          if (node.children?.length) {
            const filteredChildren = filterTreeByKeyword(node.children);
            if (filteredChildren.length) {
              return { ...node, children: filteredChildren };
            }
          }
          return null;
        })
        .filter(Boolean) as Array<Record<string, any>>;
    filteredTree = filterTreeByKeyword(filteredTree);
  }
  return filteredTree;
});

const filteredMaterialTagList = computed(() => {
  if (!tagSearchKeyword.value.trim()) return materialTagList.value;
  const keyword = tagSearchKeyword.value.toLowerCase().trim();
  return materialTagList.value.filter(
    (tag) => tag?.labelName && tag.labelName.toLowerCase().includes(keyword),
  );
});

const displaySelectedTags = computed(() => {
  if (!selectedTags.value.length) {
    return $t('sourceMaterial.body.tagsPlaceholder');
  }
  return selectedTags.value.length <= 2
    ? selectedTags.value.join('、')
    : selectedTags.value.slice(0, 2).join('、');
});

const selectedFolderNames = computed(() =>
  selectedFolders.value
    .map((id) => getFolderMap.value.get(id)?.folderName || '')
    .filter(Boolean),
);

const displaySelectedFolders = computed(() => {
  if (!selectedFolderNames.value.length) {
    return $t('sourceMaterial.body.foldersPlaceholder');
  }
  return selectedFolderNames.value.length <= 2
    ? selectedFolderNames.value.join('、')
    : selectedFolderNames.value.slice(0, 2).join('、');
});

const displaySelectedScores = computed(() => {
  const noScoreText = $t('sourceMaterial.body.noScore');
  return selectedScores.value.length
    ? selectedScores.value
        .map((score) => (score === 0 ? noScoreText : score))
        .join('、')
    : $t('sourceMaterial.body.scoresPlaceholder');
});

const formatText = computed(() => {
  const text: Record<string, string> = {
    UNCLASSIFIED: $t('sourceMaterial.body.unclassifiedText'),
    UNLABELED: $t('sourceMaterial.body.unlabeledText'),
    UNSCORED: $t('sourceMaterial.body.unscoredText'),
  };
  return (
    text[activeMaterialClassify.value] ||
    $t('sourceMaterial.body.defaultEmptyText')
  );
});

function formatNow() {
  return new Date().toLocaleString('zh-CN', { hour12: false });
}

function setupLazyLoad(el: HTMLElement) {
  const observer = new IntersectionObserver((entries, obs) => {
    entries.forEach((entry) => {
      if (!entry.isIntersecting) return;
      const img = entry.target.querySelector('img');
      if (img?.dataset.src) {
        const url = img.dataset.src;
        img.src = url; // 代理路径 → Vite → 素材
        mediaManager.preload(url); // 同一 URL → HTTP 缓存去重
        img.removeAttribute('data-src');
      }
      obs.unobserve(entry.target);
    });
  });
  observer.observe(el);
  return () => observer.disconnect();
}

const lazyObservers: Array<() => void> = [];

function observeLazyItems() {
  lazyObservers.forEach((disconnect) => disconnect());
  lazyObservers.length = 0;
  nextTick(() => {
    contentBoxRef.value
      ?.querySelectorAll('.file_url_box[data-lazy]')
      .forEach((el) => {
        lazyObservers.push(setupLazyLoad(el as HTMLElement));
      });
  });
}

async function getHttpTagList() {
  try {
    const res: any = await postMaterialSearchTagListApi({
      materialLabelEnum: 'ALL',
    });
    materialTagList.value = res?.data || [];
  } catch (error) {
    console.log(error);
  }
}

function initSearchQuery() {
  tagSearchKeyword.value = '';
  folderSearchKeyword.value = '';
  store.resetFilterConditions();
  nextTick(() => folderTreeRef.value?.setCheckedKeys?.([]));
}

function clearSelection() {
  store.setCheckMaterialIds([]);
  store.setCheckMaterials([]);
  lastSelectedIndex.value = -1;
}

const filterMaterial = trailingThrottle(async () => {
  try {
    clearSelection();
    store.resetMaterialList();
    await store.getMaterialTotalNum();
    await store.getMaterialList();
    observeLazyItems();
  } catch (error) {
    console.log(error);
  }
}, 300);

function onScroll(event: Event) {
  const target = event.target as HTMLElement;
  const threshold = 120;
  const bottom =
    target.scrollHeight - target.scrollTop - target.clientHeight <= threshold;
  if (bottom && !loading.value) {
    const hasMore = currentPage.value * pageSize.value < totalCount.value;
    if (hasMore) loadMoreData();
  }
}

async function loadMoreData() {
  loading.value = true;
  try {
    store.setCurrentPage(currentPage.value + 1);
    await store.getMaterialList();
    observeLazyItems();
  } catch (error) {
    console.error($t('sourceMaterial.body.loadMoreFailed'), error);
    store.setCurrentPage(currentPage.value - 1);
  } finally {
    loading.value = false;
  }
}

function handleContentBoxClick(e: MouseEvent) {
  const target = e.target as HTMLElement;
  if (target.nodeType !== 1) return;
  const closestMaterialItem = target.closest('.gutter_row');
  if (!closestMaterialItem && !isBoxSelecting.value && !e.altKey) {
    clearSelection();
  }
}

function handleKeyDown(e: KeyboardEvent) {
  if (e.key === 'Alt') isAltPressed.value = true;
  const target = e.target as HTMLElement;
  if (['INPUT', 'TEXTAREA'].includes(target.tagName)) return;
  const score = +e.key;
  if (
    activeMaterialClassify.value !== 'RECYCLE_BIN' &&
    score >= 1 &&
    score <= 5
  ) {
    if (checkMaterialIds.value.length) {
      materialList.value.forEach((item) => {
        if (checkMaterialIds.value.includes(item.id)) {
          item.fileScore = score;
        }
      });
      setFileScoreAllFn(score);
    } else if (hoveredItem.value) {
      const item = materialList.value.find((el) => el.id === hoveredItem.value);
      if (item) {
        item.fileScore = score;
        if (!item.addDate) item.addDate = formatNow();
        setFileScoreFn(score, item);
      }
    }
  }
}

function handleKeyUp(e: KeyboardEvent) {
  if (e.key === 'Alt') {
    isAltPressed.value = false;
    isBoxSelecting.value = false;
  }
}

function handleMouseDown(e: MouseEvent) {
  if (e.button !== 0) return;
  if (e.shiftKey || e.ctrlKey || e.metaKey) {
    e.preventDefault();
    return;
  }

  if (isAltPressed.value && !isBoxSelecting.value) {
    e.preventDefault();
    isBoxSelecting.value = true;
    const contentBox = contentBoxRef.value;
    if (contentBox) {
      const rect = contentBox.getBoundingClientRect();
      boxSelectStart.value = {
        x: e.clientX - rect.left + contentBox.scrollLeft,
        y: e.clientY - rect.top + contentBox.scrollTop,
      };
      boxSelectEnd.value = { ...boxSelectStart.value };
      updateBoxSelectRect();
    }
  }
}

function handleMouseMove(e: MouseEvent) {
  if (isBoxSelecting.value && isAltPressed.value) {
    const contentBox = contentBoxRef.value;
    if (contentBox) {
      const rect = contentBox.getBoundingClientRect();
      boxSelectEnd.value = {
        x: e.clientX - rect.left + contentBox.scrollLeft,
        y: e.clientY - rect.top + contentBox.scrollTop,
      };
      updateBoxSelectRect();
    }
  }
}

function handleMouseUp(e: MouseEvent) {
  if (e.button !== 0) return;
  if (isBoxSelecting.value && isAltPressed.value) {
    e.preventDefault();
    isBoxSelecting.value = false;
    const dragged =
      boxSelectRect.value.width > boxDragThreshold ||
      boxSelectRect.value.height > boxDragThreshold;
    if (dragged) {
      isBoxDragged.value = true;
      performBoxSelection(e);
      setTimeout(() => {
        isBoxDragged.value = false;
        boxSelectRect.value = { left: 0, top: 0, width: 0, height: 0 };
      }, 100);
    } else {
      boxSelectRect.value = { left: 0, top: 0, width: 0, height: 0 };
    }
  }
}

function updateBoxSelectRect() {
  boxSelectRect.value = {
    left: Math.min(boxSelectStart.value.x, boxSelectEnd.value.x),
    top: Math.min(boxSelectStart.value.y, boxSelectEnd.value.y),
    width: Math.abs(boxSelectEnd.value.x - boxSelectStart.value.x),
    height: Math.abs(boxSelectEnd.value.y - boxSelectStart.value.y),
  };
}

function isOverlapping(
  rect1: { bottom: number; left: number; right: number; top: number },
  rect2: { height: number; left: number; top: number; width: number },
) {
  return !(
    rect1.left > rect2.left + rect2.width ||
    rect1.right < rect2.left ||
    rect1.top > rect2.top + rect2.height ||
    rect1.bottom < rect2.top
  );
}

function getItemsInBoxSelection() {
  const contentBox = contentBoxRef.value;
  if (!contentBox) return [] as Array<Record<string, any>>;
  const scrollLeft = contentBox.scrollLeft;
  const scrollTop = contentBox.scrollTop;
  const contentRect = contentBox.getBoundingClientRect();
  const inBoxItems: Array<Record<string, any>> = [];
  materialList.value.forEach((item) => {
    const element = contentBox.querySelector(`[data-id="${item.id}"]`);
    if (element) {
      const rect = element.getBoundingClientRect();
      const elemRect = {
        left: rect.left - contentRect.left + scrollLeft,
        top: rect.top - contentRect.top + scrollTop,
        right: rect.right - contentRect.left + scrollLeft,
        bottom: rect.bottom - contentRect.top + scrollTop,
      };
      if (isOverlapping(elemRect, boxSelectRect.value)) inBoxItems.push(item);
    }
  });
  return inBoxItems;
}

function performBoxSelection(e: MouseEvent) {
  const closestMaterialItem = (e.target as HTMLElement).closest('.gutter_row');
  if (!closestMaterialItem) clearSelection();
  const inBoxItems = getItemsInBoxSelection();
  if (inBoxItems.length) {
    store.setCheckMaterialIds(inBoxItems.map((item) => item.id));
    store.setCheckMaterials([...inBoxItems]);
    const lastItem = inBoxItems[inBoxItems.length - 1]!;
    lastSelectedIndex.value = materialList.value.indexOf(lastItem);
  }
}

function clickMaterial(
  row: Record<string, any>,
  event: MouseEvent,
  index: number,
) {
  if (isBoxSelecting.value || isBoxDragged.value) {
    return;
  }
  if (event.shiftKey || event.ctrlKey || event.metaKey) {
    event.preventDefault();
    event.stopPropagation();
  }
  if (clickTimeout.value) {
    clearTimeout(clickTimeout.value);
    clickTimeout.value = undefined;
  }
  clickTimeout.value = setTimeout(() => {
    if (!clickTimeout.value) return;
    if (event.shiftKey && lastSelectedIndex.value !== -1) {
      handleShiftClick(index);
    } else if (event.ctrlKey || event.metaKey) {
      handleCtrlClick(row, index);
    } else {
      handleNormalClick(row, index);
    }
    clickTimeout.value = undefined;
  }, 300);
}

function handleNormalClick(row: Record<string, any>, index: number) {
  if (checkMaterialIds.value.includes(row.id)) {
    const idIndex = checkMaterialIds.value.indexOf(row.id);
    const ids = [...checkMaterialIds.value];
    const materials = [...checkMaterials.value];
    ids.splice(idIndex, 1);
    materials.splice(idIndex, 1);
    store.setCheckMaterialIds(ids);
    store.setCheckMaterials(materials);
    lastSelectedIndex.value = -1;
  } else {
    store.setCheckMaterialIds([row.id]);
    store.setCheckMaterials([row]);
    lastSelectedIndex.value = index;
  }
}

function handleShiftClick(currentIndex: number) {
  if (currentIndex < 0 || lastSelectedIndex.value < 0) return;
  const start = Math.min(currentIndex, lastSelectedIndex.value);
  const end = Math.max(currentIndex, lastSelectedIndex.value);
  const selectedItems = materialList.value.slice(start, end + 1);
  store.setCheckMaterialIds(selectedItems.map((item) => item.id));
  store.setCheckMaterials(selectedItems);
  lastSelectedIndex.value = currentIndex;
}

function handleCtrlClick(row: Record<string, any>, index: number) {
  const ids = [...checkMaterialIds.value];
  const materials = [...checkMaterials.value];
  const idIndex = ids.indexOf(row.id);
  if (idIndex > -1) {
    ids.splice(idIndex, 1);
    materials.splice(idIndex, 1);
  } else {
    ids.push(row.id);
    materials.push(row);
  }
  store.setCheckMaterialIds(ids);
  store.setCheckMaterials(materials);
  lastSelectedIndex.value = index;
}

function onDragStart(row: Record<string, any>, event: DragEvent) {
  if (!checkMaterialIds.value.length) {
    store.setCheckMaterialIds([row.id]);
    store.setCheckMaterials([row]);
  }
  event.dataTransfer!.effectAllowed = 'move';
  event.dataTransfer!.setData(
    'application/json',
    JSON.stringify({
      type: 'material',
      materialIds: checkMaterialIds.value,
    }),
  );
  handleDragItem(checkMaterialIds.value);
}

async function rateChange(score: number, row: Record<string, any>) {
  if (checkMaterialIds.value.length) {
    materialList.value.forEach((item) => {
      if (checkMaterialIds.value.includes(item.id)) {
        item.fileScore = score;
        if (!item.addDate) item.addDate = formatNow();
      }
    });
    setFileScoreAllFn(score);
  } else {
    setFileScoreFn(score, row);
  }
}

async function rateChangeEvent(value: number, row: Record<string, any>) {
  await putMaterialScoreApi({
    materialIds: [row.id],
    fileScore: value,
  });
  ElMessage.success($t('sourceMaterial.body.successMessage'));
  materialList.value.forEach((el) => {
    if (el.id === row.id) {
      el.fileScore = value;
      if (!el.addDate) el.addDate = formatNow();
    }
  });
  checkMaterials.value.forEach((el) => {
    if (el.id === row.id) {
      el.fileScore = value;
      if (!el.addDate) el.addDate = formatNow();
    }
  });
  await store.getMaterialTypeTotal();
}

const setFileScoreFn = trailingThrottle(
  async (score: number, item: Record<string, any>) => {
    await rateChangeEvent(score, item);
  },
  300,
);

const setFileScoreAllFn = trailingThrottle(async (score: number) => {
  await putMaterialScoreApi({
    materialIds: checkMaterialIds.value,
    fileScore: score,
  });
  ElMessage.success($t('sourceMaterial.body.successMessage'));
  checkMaterials.value.forEach((el) => {
    el.fileScore = score;
    if (!el.addDate) el.addDate = formatNow();
  });
  await store.getMaterialTypeTotal();
}, 300);

function toggleTag(labelName: string) {
  lastSelectedIndex.value = -1;
  const tagObj = materialTagList.value.find(
    (tag) => tag.labelName === labelName,
  );
  if (!tagObj) return;
  const currentTagIds = [...storeSelectedTagIds.value];
  const index = currentTagIds.indexOf(tagObj.id);
  if (index > -1) currentTagIds.splice(index, 1);
  else currentTagIds.push(tagObj.id);
  store.setSelectedTags(currentTagIds);
  filterMaterial();
}

function onFolderCheck(_data: any, info: any) {
  store.setSelectedFolders(info.checkedKeys || []);
  filterMaterial();
}

function onFolderNodeClick(data: Record<string, any>) {
  const eventKey = data.id;
  const folders = [...selectedFolders.value];
  if (folders.includes(eventKey)) {
    store.setSelectedFolders(folders.filter((item) => item !== eventKey));
  } else {
    folders.push(eventKey);
    store.setSelectedFolders(folders);
  }
  nextTick(() => folderTreeRef.value?.setCheckedKeys(selectedFolders.value));
  filterMaterial();
}

function toggleScore(score: number) {
  lastSelectedIndex.value = -1;
  const scores = [...selectedScores.value];
  const index = scores.indexOf(score);
  if (index > -1) scores.splice(index, 1);
  else scores.push(score);
  store.setSelectedScores(scores.sort((a, b) => b - a));
  filterMaterial();
}

function dblClickMaterial(row: Record<string, any>, index: number) {
  if (clickTimeout.value) clearTimeout(clickTimeout.value);
  mediaPreviewRef.value?.open(index);
}

function handleReachEnd(index: number) {
  if (index === materialList.value.length - 1) {
    const hasMore = currentPage.value * pageSize.value < totalCount.value;
    if (hasMore) loadMoreData();
    else ElMessage.success($t('sourceMaterial.body.allMediaLoaded'));
  }
}

function closeCheck(
  key: 'selectedFolders' | 'selectedScores' | 'selectedTags',
) {
  if (key === 'selectedFolders') {
    store.setSelectedFolders([]);
    folderSearchKeyword.value = '';
    popFolder.value = false;
    nextTick(() => folderTreeRef.value?.setCheckedKeys([]));
  } else if (key === 'selectedTags') {
    selectedTags.value = [];
    tagSearchKeyword.value = '';
    popTag.value = false;
  } else if (key === 'selectedScores') {
    store.setSelectedScores([]);
    popScore.value = false;
  }
  filterMaterial();
}

async function materialReload(row: Record<string, any>) {
  await putMaterialBatchCallbackApi({ ids: [row.id] });
  ElMessage.success($t('sourceMaterial.body.successMessage'));
  store.setMaterialList(
    materialList.value.filter((item) => item.id !== row.id),
  );
  store.setCheckMaterials([]);
  store.setCheckMaterialIds([]);
  await store.getMaterialTypeTotal();
  await store.getMaterialTotalNum();
}

function resizeSplit(val: number) {
  store.setSplitPaneDefaultPercent(val);
}

watch(
  isTypeOrFolderTree,
  (val) => {
    if (val !== '-') {
      initSearchQuery();
      clearSelection();
      nextTick(() => filterMaterial());
    }
  },
  { immediate: true },
);

watch(materialList, () => observeLazyItems(), { flush: 'post' });

watch(popFolder, (visible) => {
  if (visible) {
    nextTick(() => {
      folderTreeRef.value?.setCheckedKeys?.(selectedFolders.value);
    });
  }
});

onMounted(() => {
  getHttpTagList();
  window.addEventListener('keydown', handleKeyDown, { passive: true });
  window.addEventListener('keyup', handleKeyUp, { passive: true });
});

onBeforeUnmount(() => {
  mediaManager.clearAll();
  window.removeEventListener('keydown', handleKeyDown);
  window.removeEventListener('keyup', handleKeyUp);
  initSearchQuery();
  clearSelection();
  store.resetMaterialList();
  lazyObservers.forEach((disconnect) => disconnect());
});
</script>

<template>
  <div class="material_wrap">
    <SplitPane
      split="vertical"
      :default-percent="splitPaneDefaultPercent"
      :min-percent="17"
      @resize="resizeSplit"
    >
      <template #paneL>
        <div class="content_wrap">
          <div class="header_box">
            <div class="left">
              <el-popover
                v-model:visible="popTag"
                trigger="click"
                placement="bottom-start"
                :width="280"
                popper-class="source-material-filter-popover"
              >
                <template #reference>
                  <span class="filter-ref">
                    <el-tooltip
                      placement="top"
                      :disabled="!selectedTags.length"
                      :content="selectedTags.join('、')"
                    >
                      <div class="down_link">
                        <AppIcon name="icon-biaoqian" class="iconfont icon" />
                        <span>{{ displaySelectedTags }}</span>
                        <span v-if="selectedTags.length > 2" class="badge">
                          +{{ selectedTags.length - 2 }}
                        </span>
                        <el-icon class="down_icon"><ArrowDown /></el-icon>
                        <el-icon
                          v-show="selectedTags.length"
                          class="close_circle"
                          @click.stop="closeCheck('selectedTags')"
                        >
                          <CircleCloseFilled />
                        </el-icon>
                      </div>
                    </el-tooltip>
                  </span>
                </template>
                <div class="dropdown_menu" @click.stop>
                  <div class="current_input">
                    <el-input
                      v-model="tagSearchKeyword"
                      size="small"
                      :placeholder="
                        $t('sourceMaterial.body.searchTagPlaceholder')
                      "
                      clearable
                      @click.stop
                    />
                  </div>
                  <div v-show="materialTagList.length" class="current_menu">
                    <div
                      v-for="tag in filteredMaterialTagList"
                      :key="tag.id"
                      class="menu_item"
                      @click.stop="toggleTag(tag.labelName)"
                    >
                      <el-checkbox
                        :model-value="selectedTags.includes(tag.labelName)"
                        @click.stop.prevent="toggleTag(tag.labelName)"
                      >
                        {{ tag.labelName }}
                      </el-checkbox>
                    </div>
                  </div>
                </div>
              </el-popover>

              <el-popover
                v-model:visible="popFolder"
                trigger="click"
                placement="bottom-start"
                :width="280"
                popper-class="source-material-filter-popover"
              >
                <template #reference>
                  <span class="filter-ref">
                    <el-tooltip
                      placement="top"
                      :disabled="!selectedFolders.length"
                      :content="selectedFolderNames.join('、')"
                    >
                      <div class="down_link">
                        <AppIcon
                          name="icon-weifenleiwenjianjia"
                          class="iconfont icon"
                        />
                        <span>{{ displaySelectedFolders }}</span>
                        <span v-if="selectedFolders.length > 2" class="badge">
                          +{{ selectedFolders.length - 2 }}
                        </span>
                        <el-icon class="down_icon"><ArrowDown /></el-icon>
                        <el-icon
                          v-show="selectedFolders.length"
                          class="close_circle"
                          @click.stop="closeCheck('selectedFolders')"
                        >
                          <CircleCloseFilled />
                        </el-icon>
                      </div>
                    </el-tooltip>
                  </span>
                </template>
                <div class="dropdown_menu tree_dropdown" @click.stop>
                  <div class="current_input">
                    <el-input
                      v-model="folderSearchKeyword"
                      size="small"
                      :placeholder="
                        $t('sourceMaterial.body.searchFolderPlaceholder')
                      "
                      clearable
                      @click.stop
                    />
                  </div>
                  <div v-if="filteredFolderTree.length" class="current_menu">
                    <el-tree
                      ref="folderTreeRef"
                      :data="filteredFolderTree"
                      node-key="id"
                      show-checkbox
                      check-strictly
                      default-expand-all
                      :props="{ label: 'folderName', children: 'children' }"
                      :default-checked-keys="selectedFolders"
                      @check="onFolderCheck"
                      @node-click="onFolderNodeClick"
                    />
                  </div>
                </div>
              </el-popover>

              <el-popover
                v-model:visible="popScore"
                trigger="click"
                placement="bottom-start"
                :width="220"
                popper-class="source-material-filter-popover"
              >
                <template #reference>
                  <span class="filter-ref">
                    <template v-if="selectedScores.length">
                      <el-tooltip
                        placement="top"
                        :content="displaySelectedScores"
                      >
                        <div class="down_link">
                          <AppIcon name="icon-xingxing" class="iconfont icon" />
                          <span>{{ displaySelectedScores }}</span>
                          <el-icon class="down_icon"><ArrowDown /></el-icon>
                          <el-icon
                            class="close_circle"
                            @click.stop="closeCheck('selectedScores')"
                          >
                            <CircleCloseFilled />
                          </el-icon>
                        </div>
                      </el-tooltip>
                    </template>
                    <template v-else>
                      <div class="down_link">
                        <AppIcon name="icon-xingxing" class="iconfont icon" />
                        <span>{{ displaySelectedScores }}</span>
                        <el-icon class="down_icon"><ArrowDown /></el-icon>
                      </div>
                    </template>
                  </span>
                </template>
                <div class="dropdown_menu" @click.stop>
                  <div
                    v-for="score in materialScores"
                    :key="score"
                    class="menu_item score_item"
                    :class="{ selected_score: selectedScores.includes(score) }"
                    @click.stop="toggleScore(score)"
                  >
                    <el-rate v-if="score" :model-value="score" disabled />
                    <span v-else>{{ $t('sourceMaterial.body.noScore') }}</span>
                  </div>
                </div>
              </el-popover>
            </div>

            <div class="right">
              <el-tooltip placement="top">
                <template #content>
                  <div>{{ $t('sourceMaterial.body.tipCtrlClick') }}</div>
                  <div>{{ $t('sourceMaterial.body.tipShiftClick') }}</div>
                  <div>{{ $t('sourceMaterial.body.tipAltClick') }}</div>
                  <div>{{ $t('sourceMaterial.body.tipDragToFolder') }}</div>
                  <div>{{ $t('sourceMaterial.body.tipKeyboardScore') }}</div>
                </template>
                <el-icon class="tip_info"><QuestionFilled /></el-icon>
              </el-tooltip>
              <el-input
                v-model="searchQuery"
                :placeholder="$t('sourceMaterial.body.searchPlaceholder')"
                clearable
                @input="filterMaterial"
              />
            </div>
          </div>

          <div class="slider_wrap">
            <div class="label">
              {{ $t('sourceMaterial.body.materialWidth') }}
            </div>
            <el-slider
              v-model="materialSliderWidth"
              :max="materialSliderMax"
              :min="materialSliderMin"
            />
          </div>

          <div
            ref="contentBoxRef"
            class="content_box"
            @scroll="onScroll"
            @click="handleContentBoxClick"
            @mousedown="handleMouseDown"
            @mousemove="handleMouseMove"
            @mouseup="handleMouseUp"
            @mouseleave="handleMouseUp"
            @selectstart.prevent
          >
            <div
              v-for="(item, index) in materialList"
              :key="item.id"
              class="gutter_row"
              :class="{ active: checkMaterialIds.includes(item.id) }"
              :data-id="item.id"
              :style="{
                width: `${materialSliderWidth}px`,
                height: `${(materialSliderWidth * 9) / 16 + 25}px`,
              }"
              draggable="true"
              tabindex="0"
              @click.stop="clickMaterial(item, $event, index)"
              @dblclick.stop="dblClickMaterial(item, index)"
              @dragstart="onDragStart(item, $event)"
              @mouseover="hoveredItem = item.id"
              @mouseleave="hoveredItem = null"
            >
              <div class="file_url_box" data-lazy>
                <VideoThumbnail
                  v-if="isMaterialVideo(item.fileType)"
                  :file-type="item.fileType"
                  :video-url="item.fileUrl"
                />
                <img
                  v-else-if="!failedImageIds.has(String(item.id))"
                  class="material_img"
                  draggable="false"
                  :src="toProxyUrl(formatProcessUrl(item.fileUrl))"
                  loading="lazy"
                  alt=""
                  @error="markImageFailed(item.id)"
                />
                <div v-else class="material_img_error">
                  <span>{{ item.fileType || '图片' }}</span>
                  <span>加载失败</span>
                </div>
              </div>
              <el-tooltip
                placement="top"
                :disabled="!item.fileName"
                :content="item.fileName"
              >
                <span class="file_name ellipsis">{{ item.fileName }}</span>
              </el-tooltip>
              <div
                v-show="
                  (!checkMaterialIds.length && hoveredItem === item.id) ||
                  (checkMaterialIds.length &&
                    checkMaterialIds.includes(item.id))
                "
                class="rate_box"
              >
                <div @click.stop>
                  <el-rate
                    v-model="item.fileScore"
                    class="rate"
                    :allow-half="false"
                    :clearable="false"
                    :disabled="activeMaterialClassify === 'RECYCLE_BIN'"
                    @change="rateChange(item.fileScore, item)"
                  />
                </div>
                <div
                  v-if="activeMaterialClassify === 'RECYCLE_BIN'"
                  class="reload_btn"
                >
                  <el-icon @click.stop="materialReload(item)">
                    <RefreshRight />
                  </el-icon>
                </div>
              </div>
            </div>

            <div
              v-if="isBoxSelecting"
              class="box-selection"
              :style="{
                left: `${boxSelectRect.left}px`,
                top: `${boxSelectRect.top}px`,
                width: `${boxSelectRect.width}px`,
                height: `${boxSelectRect.height}px`,
              }"
            />

            <div v-if="!materialList.length" class="result_box">
              <div class="img_box">
                <AppIcon name="icon-wenjianjia" class="iconfont icon" />
              </div>
              <div class="text1">
                {{ $t('sourceMaterial.body.awesomeTitle') }}
              </div>
              <div class="text2">{{ formatText }}</div>
            </div>
          </div>
        </div>
      </template>

      <template #paneR>
        <DetailWrap class="detail_wrap" />
      </template>
    </SplitPane>

    <MediaPreview
      ref="mediaPreviewRef"
      :media-list="previewMaterials"
      @reach-end="handleReachEnd"
    />
  </div>
</template>

<style scoped lang="less">
.material_wrap {
  height: 100%;
  flex: 1;
  min-width: 0;
  display: flex;
}
.content_wrap {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  height: 100%;
}
.detail_wrap {
  width: 100%;
  min-width: 0;
  margin-left: 0;
  border: 1px solid #d9d9d9;
  padding: 10px;
  border-radius: 4px;
  height: 100%;
  overflow: hidden;
  overflow-y: auto;
  box-sizing: border-box;
}
.header_box {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  margin-bottom: 0;
  flex-shrink: 0;
  background-color: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 8px;
  .left,
  .right {
    display: flex;
    align-items: center;
    gap: 4px;
  }

  .right :deep(.el-input__wrapper) {
    background-color: var(--el-fill-color-blank);
    box-shadow: 0 0 0 1px var(--el-color-primary-light-5) inset;
  }

  .right :deep(.el-input__inner) {
    color: var(--el-text-color-primary);
  }

  .down_link .iconfont,
  .down_link .down_icon {
    color: inherit;
  }
  .down_link {
    margin-right: 4px;
    color: var(--el-color-primary);
    position: relative;
    user-select: none;
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 2px 6px;
    border-radius: 6px;
    cursor: pointer;
    transition:
      background-color 0.25s ease,
      color 0.25s ease,
      transform 0.25s cubic-bezier(0.22, 1, 0.36, 1),
      box-shadow 0.25s ease;

    .iconfont {
      font-size: 14px;
      margin-right: 0;
      transition: transform 0.25s cubic-bezier(0.22, 1, 0.36, 1);
    }

    .down_icon {
      margin-left: 2px;
      font-size: 12px;
      transition: transform 0.25s ease;
    }

    &:hover {
      background-color: var(--el-color-primary-light-8);
      transform: translateY(-1px);
      box-shadow: 0 2px 8px rgb(0 0 0 / 8%);

      .iconfont {
        transform: scale(1.06);
      }

      .down_icon {
        transform: translateY(1px);
      }
    }

    &:hover .close_circle {
      display: block;
    }

    .close_circle {
      display: none;
      position: absolute;
      top: -5px;
      right: 10px;
      cursor: pointer;
      color: #f5222d;
      z-index: 9;
    }
  }
  .badge {
    background-color: #f5222d;
    color: #fff;
    border-radius: 15px;
    padding: 0 4px;
    font-size: 12px;
  }
}
.filter-ref {
  display: inline-flex;
}

.dropdown_menu {
  overflow: hidden;
  color: var(--el-text-color-primary);
  background: transparent;

  .current_input {
    padding: 8px 10px;
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  .current_menu {
    max-height: 400px;
    overflow-y: auto;
    padding: 4px;
  }

  .menu_item {
    padding: 4px 6px;
    cursor: pointer;
    border-radius: 4px;

    &:hover {
      background-color: var(--el-fill-color-light);
    }

    :deep(.el-checkbox__label) {
      color: var(--el-text-color-regular);
    }
  }

  .score_item.selected_score {
    background-color: var(--el-color-primary-light-9);
  }

  :deep(.el-rate) {
    cursor: pointer;
  }

  :deep(.el-input__wrapper) {
    background-color: var(--el-fill-color-blank);
    box-shadow: 0 0 0 1px var(--el-border-color) inset;
  }

  :deep(.el-tree) {
    color: var(--el-text-color-regular);
    background: transparent;
  }
}

:global(.source-material-filter-popover.el-popper) {
  padding: 0 !important;
  background: var(--el-bg-color-overlay) !important;
  border: 1px solid var(--el-border-color-light) !important;
  box-shadow: var(--el-box-shadow-light) !important;
}

:global(.source-material-filter-popover .el-popper__arrow::before) {
  background: var(--el-bg-color-overlay) !important;
  border-color: var(--el-border-color-light) !important;
}
.tree_dropdown {
  .current_menu {
    max-height: 400px;
    overflow-x: hidden;
    overflow-y: auto;
  }

  :deep(.el-tree) {
    min-width: 200px;
    max-height: none;
    overflow: visible;
  }

  :deep(.el-tree-node__content) {
    height: auto;
    min-height: 26px;
  }
}
.slider_wrap {
  display: flex;
  align-items: center;
  gap: 15px;
  :deep(.el-slider) {
    width: 400px;
  }
}
.content_box {
  display: flex;
  flex-wrap: wrap;
  flex: 1;
  padding: 10px;
  border: 1px solid #d9d9d9;
  border-radius: 4px;
  cursor: pointer;
  overflow-y: auto;
  position: relative;
  gap: 8px;
  align-content: flex-start;
  user-select: none;
}
.gutter_row {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  border: 1px solid transparent;
  border-radius: 4px;
  padding: 3px;
  flex: 0 0 auto;
  user-select: none;
  &:focus {
    outline: none;
  }
  &.active {
    background: linear-gradient(90deg, #03a9f4, #f441a5);
    border-radius: 4px;
  }
  &:hover {
    border-color: #1890ff;
    .rate_box {
      display: flex;
      align-items: flex-start;
      z-index: 1;
    }
  }
  .reload_btn {
    position: absolute;
    top: 50%;
    left: 50%;
    transform: translate(-50%, -50%);
    font-size: 23px;
    color: #fff;
    cursor: pointer;
    transition: all 0.3s;
    z-index: 2;
    &:hover {
      transform: translate(-50%, -50%) scale(1.3);
    }
  }
}
.file_url_box {
  flex: 1 1 0;
  display: flex;
  justify-content: center;
  align-items: center;
  border: 1px solid #d9d9d9;
  padding: 5px;
  position: relative;
  background-color: #fff;
  overflow: hidden;
  .video_loading {
    color: #1890ff;
    display: flex;
    flex-direction: column;
    font-size: 10px;
    width: 100%;
    max-width: 100%;
    min-width: 0;
    box-sizing: border-box;
    padding: 4px 4px 20px;
    position: relative;
    align-items: center;
    justify-content: center;
    .flex {
      display: flex;
      flex-direction: column;
      align-items: center;
      width: 100%;
      min-width: 0;
      .el-icon {
        font-size: 24px;
        flex-shrink: 0;
      }
    }
    .tip {
      display: block;
      width: 100%;
      max-width: 100%;
      margin-top: 4px;
      text-align: center;
      line-height: 1.2;
      word-break: break-word;
      white-space: normal;
    }
    .down_tip {
      z-index: 999;
      color: #1890ff;
      cursor: pointer;
      position: absolute;
      bottom: 2px;
      left: 50%;
      transform: translateX(-50%);
      padding: 2px 5px;
      border-radius: 4px;
      max-width: calc(100% - 8px);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      &:hover {
        background-color: #fff;
      }
    }
  }
}
.material_img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.material_img_error {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-lighter);
}
.gutter_row :deep(.el-tooltip__trigger) {
  display: block;
  width: 100%;
  min-width: 0;
}

.file_name {
  display: block;
  box-sizing: border-box;
  width: 100%;
  max-width: 100%;
  min-height: 25px;
  padding: 2px 5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: center;
  color: rgba(0, 0, 0, 0.88);
  background-color: #fff;
  border-radius: 0 0 4px 4px;
}
.rate_box {
  display: none;
  justify-content: center;
  align-items: center;
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.4);
  border-radius: 4px;

  :deep(.el-rate) {
    height: auto;
    margin-top: 12px;
    --el-rate-icon-size: 18px;
    --el-rate-icon-margin: 8px;
  }

  :deep(.el-rate .el-rate__icon) {
    font-size: 20px;
  }
}
.box-selection {
  position: absolute;
  box-sizing: border-box;
  border: 2px solid var(--el-color-primary);
  background-color: color-mix(
    in srgb,
    var(--el-color-primary) 10%,
    transparent
  );
  pointer-events: none;
  z-index: 100;
}
.result_box {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  padding: 40px 0;
  flex: 1 1 0;
  width: 100%;
  .img_box {
    padding: 0 40px;
    border: 1px dashed #d9d9d9;
    border-radius: 4px;
    color: rgb(222, 191, 247);
    .iconfont {
      font-size: 160px;
    }
  }
  .text1,
  .text2 {
    margin-top: 20px;
    color: rgba(0, 0, 0, 0.45);
  }
  .text1 {
    font-size: 24px;
    color: rgba(0, 0, 0, 0.85);
  }
}
.tip_info {
  color: #f5222d;
  margin-right: 10px;
}

html.dark {
  .material_wrap,
  .content_wrap {
    background: transparent;
  }

  .detail_wrap {
    margin-left: 0;
    padding: 10px 12px;
    background: var(--el-bg-color);
    border: none;
    border-radius: 0;
  }

  :deep(.split-pane__resizer) {
    background: transparent;
  }

  .header_box {
    background-color: color-mix(
      in srgb,
      var(--el-color-primary) 22%,
      var(--el-bg-color)
    );
    border-color: color-mix(in srgb, var(--el-color-primary) 40%, transparent);

    .down_link {
      color: var(--el-color-primary-light-3);

      &:hover {
        background: color-mix(
          in srgb,
          var(--el-color-primary) 28%,
          var(--el-bg-color)
        );
        box-shadow: 0 2px 10px rgb(0 0 0 / 25%);
      }
    }

    .right :deep(.el-input__wrapper) {
      background-color: rgb(255 255 255 / 6%);
      box-shadow: 0 0 0 1px
        color-mix(in srgb, var(--el-color-primary) 45%, transparent) inset;
    }

    .right :deep(.el-input__inner) {
      color: rgb(255 255 255 / 88%);
    }
  }

  .slider_wrap {
    color: rgb(255 255 255 / 75%);
  }

  .content_box {
    background: transparent;
    border-color: var(--el-border-color);
  }

  .gutter_row {
    &:hover {
      border-color: #4d9dff;
    }
  }

  .file_url_box {
    background-color: #1e1f22;
    border-color: #3a3a3a;

    .down_tip:hover {
      background-color: #2a2a2a;
    }
  }

  .file_name {
    color: rgb(255 255 255 / 82%);
    background-color: #1a1a1a;
  }

  .result_box {
    .img_box {
      border-color: #434343;
      color: rgb(222 191 247 / 65%);
    }

    .text1 {
      color: rgb(255 255 255 / 88%);
    }

    .text2 {
      color: rgb(255 255 255 / 55%);
    }
  }
}
</style>
