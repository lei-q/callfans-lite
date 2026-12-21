<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { ElMessage } from 'element-plus';
import { CircleCloseFilled } from '#/components/AppIcon/element-plus';

import { postMaterialListApi, postMaterialSearchTagListApi } from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { formatProcessUrl } from '#/utils/asset-url';

const props = withDefaults(
  defineProps<{
    fileSuffix?: string;
    folderTree?: Array<Record<string, any>>;
    mediaType?: string;
  }>(),
  {
    fileSuffix: '',
    folderTree: () => [],
    mediaType: '',
  },
);

const loading = ref(false);
const loadingMore = ref(false);
const currentPage = ref(1);
const pageSize = 60;
const totalCount = ref(0);
const scrollbarRef = ref();
const contentBoxRef = ref<HTMLElement>();
let scrollDebounceTimer: ReturnType<typeof setTimeout> | undefined;
const materialList = ref<Record<string, any>[]>([]);
const materialTagList = ref<Record<string, any>[]>([]);
const selectedUrls = ref<string[]>([]);
const lastSelectedIndex = ref<null | number>(null);
const isSelecting = ref(false);
const isDragging = ref(false);
const dragThreshold = 5;
const startPoint = ref({ x: 0, y: 0 });
const selectionBox = ref({ x: 0, y: 0, width: 0, height: 0 });
const contentBoxRect = ref<DOMRect | null>(null);
const initialScroll = ref({ x: 0, y: 0 });
const popTag = ref(false);
const popFolder = ref(false);
const popScore = ref(false);
const folderTreeRef = ref();

const selectedTags = ref<string[]>([]);
const selectedFolders = ref<Array<number | string>>([]);
const selectedScores = ref<number[]>([]);
const searchQuery = ref('');
const tagSearchKeyword = ref('');
const folderSearchKeyword = ref('');

const scoreOptions = [5, 4, 3, 2, 1, 0];

function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

const folderOptions = computed(() => {
  const list: Array<{ label: string; value: number | string }> = [];
  const walk = (tree: Array<Record<string, any>>) => {
    tree.forEach((node) => {
      list.push({ label: node.folderName, value: node.id });
      if (node.children && node.children.length > 0) {
        walk(node.children);
      }
    });
  };
  walk(props.folderTree);
  return list;
});

const filteredTagOptions = computed(() => {
  if (!tagSearchKeyword.value) return materialTagList.value;
  return materialTagList.value.filter((item) =>
    item.labelName.includes(tagSearchKeyword.value),
  );
});

const filteredFolderTree = computed(() => {
  if (!folderSearchKeyword.value) return props.folderTree;
  const filterTree = (
    nodes: Array<Record<string, any>>,
  ): Array<Record<string, any>> => {
    const result: Array<Record<string, any>> = [];
    nodes.forEach((node) => {
      const children: Array<Record<string, any>> = node.children
        ? filterTree(node.children)
        : [];
      if (
        node.folderName.includes(folderSearchKeyword.value) ||
        children.length > 0
      ) {
        result.push({ ...node, children });
      }
    });
    return result;
  };
  return filterTree(props.folderTree);
});

const selectedTagIds = computed(() =>
  selectedTags.value
    .map((tagName) => {
      const tag = materialTagList.value.find((t) => t.labelName === tagName);
      return tag ? tag.id : null;
    })
    .filter((id) => id !== null && id !== undefined && id !== ''),
);

const displaySelectedTags = computed(() =>
  selectedTags.value.length > 0
    ? `${selectedTags.value.slice(0, 2).join('、')}${selectedTags.value.length > 2 ? '...' : ''}`
    : t('aigcFileBody.tagFilterLabel', '标签'),
);

const selectedFolderNames = computed(() =>
  selectedFolders.value
    .map(
      (id) =>
        folderOptions.value.find((item) => item.value === id)?.label || `${id}`,
    )
    .filter(Boolean),
);

const displaySelectedFolders = computed(() => {
  if (selectedFolderNames.value.length === 0)
    return t('aigcFileBody.folderFilterLabel', '文件夹');
  return selectedFolderNames.value.length <= 2
    ? selectedFolderNames.value.join('、')
    : `${selectedFolderNames.value.slice(0, 2).join('、')}...`;
});

const displaySelectedScores = computed(() =>
  selectedScores.value.length > 0
    ? `${selectedScores.value
        .map((score) =>
          score === 0 ? t('aigcFileBody.scorePending', '尚未评分') : score,
        )
        .slice(0, 2)
        .join('、')}${selectedScores.value.length > 2 ? '...' : ''}`
    : t('aigcFileBody.scoreFilterLabel', '评分'),
);

const selectedScoresTooltip = computed(() =>
  selectedScores.value
    .map((score) =>
      score === 0 ? t('aigcFileBody.scorePending', '尚未评分') : `${score}`,
    )
    .join('、'),
);

function getFileExt(file: Record<string, any>) {
  const fileType = String(file?.fileType || '')
    .toLowerCase()
    .replace(/^\./, '');
  if (fileType) return fileType;
  const fileUrl = String(file?.fileUrl || '');
  if (!fileUrl.includes('.')) return '';
  return fileUrl.split('.').pop()?.toLowerCase().split('?')[0] || '';
}

function getAllowedExtSet() {
  const extSet = new Set<string>();
  String(props.fileSuffix || '')
    .split(',')
    .map((item) => item.trim().replace(/^\./, ''))
    .filter(Boolean)
    .forEach((item) => extSet.add(item));
  return extSet;
}

function filterMaterialByType(records: Record<string, any>[]) {
  if (!Array.isArray(records) || !records.length) return [];
  if (!props.mediaType) return records;
  const allowedExtSet = getAllowedExtSet();
  if (allowedExtSet.size === 0) return [];
  return records.filter((item) => allowedExtSet.has(getFileExt(item)));
}

async function loadTags() {
  try {
    const response: any = await postMaterialSearchTagListApi({
      materialLabelEnum: 'ALL',
    });
    materialTagList.value = response.data;
  } catch {
    materialTagList.value = [];
  }
}

function buildMaterialListParams(page = currentPage.value) {
  return {
    materialClassify: 'ALL',
    fileSuffix: props.fileSuffix,
    current: page,
    size: pageSize,
    tagIds: selectedTagIds.value,
    onlyFolderIds: selectedFolders.value,
    fileScores: selectedScores.value,
    fileName: searchQuery.value,
  };
}

async function loadMaterialList() {
  loading.value = true;
  try {
    const response: any = await postMaterialListApi(buildMaterialListParams());
    const records = response?.data?.records || [];
    materialList.value = filterMaterialByType(records);
    totalCount.value = response?.data?.total || 0;
    selectedUrls.value = selectedUrls.value.filter((url) =>
      materialList.value.some((item) => item.fileUrl === url),
    );
  } catch {
    ElMessage.error(t('aigcFileBody.loadFailed', '素材加载失败'));
  } finally {
    loading.value = false;
  }
}

async function loadMorePage() {
  if (loadingMore.value || loading.value) return;
  if (materialList.value.length >= totalCount.value) return;

  loadingMore.value = true;
  const nextPage = currentPage.value + 1;
  try {
    const response: any = await postMaterialListApi(
      buildMaterialListParams(nextPage),
    );
    const moreMaterials = filterMaterialByType(response?.data?.records || []);
    materialList.value = [...materialList.value, ...moreMaterials];
    currentPage.value = nextPage;
  } catch {
    ElMessage.error(
      t('aigcFileBody.loadMoreFailed', '加载更多素材失败，请稍后重试'),
    );
  } finally {
    loadingMore.value = false;
  }
}

function resetPagination() {
  currentPage.value = 1;
  const wrapEl = scrollbarRef.value?.wrapRef as HTMLElement | undefined;
  if (wrapEl) wrapEl.scrollTop = 0;
}

function onScroll(event: Event) {
  if (scrollDebounceTimer) clearTimeout(scrollDebounceTimer);
  scrollDebounceTimer = setTimeout(() => {
    const target = event.target as HTMLElement;
    const scrollBottom =
      target.scrollHeight - target.scrollTop - target.clientHeight;
    if (
      scrollBottom < 100 &&
      !loadingMore.value &&
      !loading.value &&
      materialList.value.length < totalCount.value
    ) {
      loadMorePage();
    }
  }, 50);
}

function isVideoType(fileType: string) {
  return ['avi', 'flv', 'mkv', 'mov', 'mp4', 'webm', 'wmv'].includes(fileType);
}

function canPlayVideo(_fileUrl: string, item: Record<string, any>) {
  const videoFormats = ['mp4', 'mov', 'webm'];
  const ext = item.fileType;
  return videoFormats.includes(ext);
}

function downloadVideo(videoUrl: string) {
  const link = document.createElement('a');
  link.href = formatProcessUrl(videoUrl) || videoUrl;
  link.download = videoUrl.split('/').pop() || 'video';
  document.body.append(link);
  link.click();
  link.remove();
}

function toggleTag(tagName: string) {
  const index = selectedTags.value.indexOf(tagName);
  if (index > -1) {
    selectedTags.value.splice(index, 1);
  } else {
    selectedTags.value.push(tagName);
  }
  tagSearchKeyword.value = '';
  scheduleLoadMaterialList();
}

function filterMaterial() {
  scheduleLoadMaterialList();
}

let loadDebounceTimer: ReturnType<typeof setTimeout> | undefined;

function scheduleLoadMaterialList() {
  if (loadDebounceTimer) clearTimeout(loadDebounceTimer);
  loadDebounceTimer = setTimeout(() => {
    resetPagination();
    loadMaterialList();
  }, 300);
}

function onFolderCheck(_data: any, checked: any) {
  selectedFolders.value = checked.checkedKeys || [];
  scheduleLoadMaterialList();
}

function onFolderNodeClick(data: Record<string, any>) {
  const eventKey = data.id;
  if (selectedFolders.value.includes(eventKey)) {
    selectedFolders.value = selectedFolders.value.filter(
      (item) => item !== eventKey,
    );
  } else {
    selectedFolders.value.push(eventKey);
  }
  nextTick(() => {
    folderTreeRef.value?.setCheckedKeys(selectedFolders.value);
  });
  scheduleLoadMaterialList();
}

function toggleScore(score: number) {
  const index = selectedScores.value.indexOf(score);
  if (index === -1) {
    selectedScores.value.push(score);
  } else {
    selectedScores.value.splice(index, 1);
  }
  selectedScores.value.sort((a, b) => b - a);
  scheduleLoadMaterialList();
}

function closeCheck(
  key: 'selectedFolders' | 'selectedScores' | 'selectedTags',
) {
  if (key === 'selectedFolders') {
    selectedFolders.value = [];
    folderSearchKeyword.value = '';
    popFolder.value = false;
    nextTick(() => {
      folderTreeRef.value?.setCheckedKeys([]);
    });
  } else if (key === 'selectedTags') {
    selectedTags.value = [];
    tagSearchKeyword.value = '';
    popTag.value = false;
  } else if (key === 'selectedScores') {
    selectedScores.value = [];
    popScore.value = false;
  }
  scheduleLoadMaterialList();
}

function getScrollEl() {
  return scrollbarRef.value?.wrapRef as HTMLElement | undefined;
}

function startSelection(event: MouseEvent) {
  if (event.button !== 0) return;
  const container = contentBoxRef.value;
  const scrollEl = getScrollEl();
  if (!container || !scrollEl?.contains(event.target as Node)) return;

  if (event.shiftKey || event.ctrlKey || event.metaKey) {
    event.preventDefault();
    return;
  }

  event.preventDefault();
  isSelecting.value = true;
  isDragging.value = false;
  contentBoxRect.value = container.getBoundingClientRect();
  const rect = contentBoxRect.value;
  const scrollX = scrollEl.scrollLeft;
  const scrollY = scrollEl.scrollTop;
  startPoint.value = {
    x: event.clientX - rect.left + scrollX,
    y: event.clientY - rect.top + scrollY,
  };
  initialScroll.value = { x: scrollX, y: scrollY };
  selectionBox.value = {
    x: startPoint.value.x,
    y: startPoint.value.y,
    width: 0,
    height: 0,
  };
}

function duringSelection(event: MouseEvent) {
  if (!isSelecting.value) return;
  const scrollEl = getScrollEl();
  const container = contentBoxRef.value;
  if (!scrollEl || !container) return;

  const scrollX = scrollEl.scrollLeft;
  const scrollY = scrollEl.scrollTop;
  const scrollDeltaX = scrollX - initialScroll.value.x;
  const scrollDeltaY = scrollY - initialScroll.value.y;
  const rect = contentBoxRect.value || container.getBoundingClientRect();
  const currentX = event.clientX - rect.left + scrollX;
  const currentY = event.clientY - rect.top + scrollY;
  const adjustedStartX = startPoint.value.x + scrollDeltaX;
  const adjustedStartY = startPoint.value.y + scrollDeltaY;

  selectionBox.value = {
    x: Math.min(adjustedStartX, currentX),
    y: Math.min(adjustedStartY, currentY),
    width: Math.abs(currentX - adjustedStartX),
    height: Math.abs(currentY - adjustedStartY),
  };

  if (
    !isDragging.value &&
    (Math.abs(currentX - adjustedStartX) > dragThreshold ||
      Math.abs(currentY - adjustedStartY) > dragThreshold)
  ) {
    isDragging.value = true;
  }

  if (isDragging.value) {
    updateBoxSelection();
  }
}

function updateBoxSelection() {
  const newSelection: string[] = [];
  const box = selectionBox.value;
  const boxRight = box.x + box.width;
  const boxBottom = box.y + box.height;
  const scrollEl = getScrollEl();
  const scrollX = scrollEl?.scrollLeft || 0;
  const scrollY = scrollEl?.scrollTop || 0;
  const containerRect = contentBoxRect.value;
  if (!containerRect || !contentBoxRef.value) return;

  contentBoxRef.value
    .querySelectorAll<HTMLElement>('.card[data-file-url]')
    .forEach((card) => {
      const cardRect = card.getBoundingClientRect();
      const cardLeft = cardRect.left - containerRect.left + scrollX;
      const cardTop = cardRect.top - containerRect.top + scrollY;
      const cardRight = cardLeft + cardRect.width;
      const cardBottom = cardTop + cardRect.height;
      if (
        cardLeft < boxRight &&
        cardRight > box.x &&
        cardTop < boxBottom &&
        cardBottom > box.y
      ) {
        const fileUrl = card.dataset.fileUrl;
        if (fileUrl) newSelection.push(fileUrl);
      }
    });

  selectedUrls.value = newSelection;
}

function endSelection(event: MouseEvent) {
  if (!isSelecting.value) return;

  const closestMaterialItem = (event.target as HTMLElement).closest('.card');
  if (!(event.shiftKey || isDragging.value || closestMaterialItem)) {
    selectedUrls.value = [];
    lastSelectedIndex.value = null;
  }

  isSelecting.value = false;
  selectionBox.value = { x: 0, y: 0, width: 0, height: 0 };
  contentBoxRect.value = null;

  setTimeout(() => {
    isDragging.value = false;
  }, 100);
}

function clickMaterial(
  row: Record<string, any>,
  event: MouseEvent,
  index: number,
) {
  if (isDragging.value) return;

  if (event.shiftKey) {
    event.preventDefault();
    event.stopPropagation();
    handleShiftClick(row, index);
  } else if (event.ctrlKey || event.metaKey) {
    event.preventDefault();
    event.stopPropagation();
    handleCtrlClick(row);
    lastSelectedIndex.value = index;
  } else {
    lastSelectedIndex.value = index;
    handleNormalClick(row);
  }
}

function handleNormalClick(row: Record<string, any>) {
  const index = selectedUrls.value.indexOf(row.fileUrl);
  if (index > -1) {
    selectedUrls.value.splice(index, 1);
  } else {
    selectedUrls.value.push(row.fileUrl);
  }
}

function handleShiftClick(row: Record<string, any>, index: number) {
  if (selectedUrls.value.length === 0 || lastSelectedIndex.value === null) {
    selectedUrls.value = [row.fileUrl];
    lastSelectedIndex.value = index;
    return;
  }

  const currentIndex = materialList.value.findIndex(
    (item) => item.fileUrl === row.fileUrl,
  );
  const start = Math.min(currentIndex, lastSelectedIndex.value);
  const end = Math.max(currentIndex, lastSelectedIndex.value);
  selectedUrls.value = materialList.value
    .slice(start, end + 1)
    .map((item) => item.fileUrl);
  lastSelectedIndex.value = index;
}

function handleCtrlClick(row: Record<string, any>) {
  const index = selectedUrls.value.indexOf(row.fileUrl);
  if (index > -1) {
    selectedUrls.value.splice(index, 1);
  } else {
    selectedUrls.value.push(row.fileUrl);
  }
}

function formatNum(row: Record<string, any>) {
  return selectedUrls.value.indexOf(row.fileUrl) + 1;
}

function getCheckMaterials() {
  return materialList.value.filter((item) =>
    selectedUrls.value.includes(item.fileUrl),
  );
}

defineExpose({ getCheckMaterials });

watch(
  [selectedTags, selectedFolders, selectedScores, searchQuery],
  () => {
    scheduleLoadMaterialList();
  },
  { deep: true },
);

onMounted(async () => {
  await loadTags();
  await loadMaterialList();
  nextTick(() => {
    scrollbarRef.value?.wrapRef?.addEventListener('scroll', onScroll);
  });
});

onUnmounted(() => {
  if (loadDebounceTimer) clearTimeout(loadDebounceTimer);
  if (scrollDebounceTimer) clearTimeout(scrollDebounceTimer);
  scrollbarRef.value?.wrapRef?.removeEventListener('scroll', onScroll);
});
</script>

<template>
  <div class="material-wrap">
    <div class="header-box">
      <div class="left">
        <el-popover
          v-model="popTag"
          trigger="click"
          placement="bottom-start"
          :width="220"
        >
          <template #reference>
            <span class="filter-ref">
              <el-tooltip
                placement="top"
                :disabled="selectedTags.length === 0"
                :content="selectedTags.join('、')"
              >
                <div class="down-link">
                  <AppIcon name="icon-biaoqian" class="iconfont icon" />
                  <span>{{ displaySelectedTags }}</span>
                  <span v-if="selectedTags.length > 2" class="badge">
                    +{{ selectedTags.length - 2 }}
                  </span>
                  <AppIcon
                    name="icon-zhankai"
                    class="iconfont icon down-icon"
                  />
                  <el-icon
                    v-show="selectedTags.length > 0"
                    class="close-circle"
                    @click.stop="closeCheck('selectedTags')"
                  >
                    <CircleCloseFilled />
                  </el-icon>
                </div>
              </el-tooltip>
            </span>
          </template>
          <div class="dropdown-menu">
            <el-input
              v-model="tagSearchKeyword"
              :placeholder="t('aigcFileBody.searchTagPlaceholder', '搜索标签')"
            />
            <div class="menu-list">
              <div
                v-for="item in filteredTagOptions"
                :key="item.id"
                class="menu-item"
              >
                <el-checkbox
                  :model-value="selectedTags.includes(item.labelName)"
                  @click.prevent="toggleTag(item.labelName)"
                >
                  {{ item.labelName }}
                </el-checkbox>
              </div>
            </div>
          </div>
        </el-popover>

        <el-popover
          v-model="popFolder"
          trigger="click"
          placement="bottom-start"
          :width="220"
        >
          <template #reference>
            <span class="filter-ref">
              <el-tooltip
                placement="top"
                :disabled="selectedFolders.length === 0"
                :content="selectedFolderNames.join('、')"
              >
                <div class="down-link">
                  <AppIcon
                    name="icon-weifenleiwenjianjia"
                    class="iconfont icon"
                  />
                  <span>{{ displaySelectedFolders }}</span>
                  <span v-if="selectedFolders.length > 2" class="badge">
                    +{{ selectedFolders.length - 2 }}
                  </span>
                  <AppIcon
                    name="icon-zhankai"
                    class="iconfont icon down-icon"
                  />
                  <el-icon
                    v-show="selectedFolders.length > 0"
                    class="close-circle"
                    @click.stop="closeCheck('selectedFolders')"
                  >
                    <CircleCloseFilled />
                  </el-icon>
                </div>
              </el-tooltip>
            </span>
          </template>
          <div class="dropdown-menu">
            <el-input
              v-model="folderSearchKeyword"
              :placeholder="
                t('aigcFileBody.searchFolderPlaceholder', '搜索文件夹')
              "
            />
            <div class="menu-list">
              <el-tree
                ref="folderTreeRef"
                :data="filteredFolderTree"
                node-key="id"
                :props="{ label: 'folderName', children: 'children' }"
                show-checkbox
                check-strictly
                default-expand-all
                :default-checked-keys="selectedFolders"
                @check="onFolderCheck"
                @node-click="onFolderNodeClick"
              />
            </div>
          </div>
        </el-popover>

        <el-popover
          v-model="popScore"
          trigger="click"
          placement="bottom-start"
          :width="220"
        >
          <template #reference>
            <span class="filter-ref">
              <el-tooltip
                placement="top"
                :disabled="selectedScores.length === 0"
                :content="selectedScoresTooltip"
              >
                <div class="down-link">
                  <AppIcon name="icon-xingxing" class="iconfont icon" />
                  <span>{{ displaySelectedScores }}</span>
                  <AppIcon
                    name="icon-zhankai"
                    class="iconfont icon down-icon"
                  />
                  <el-icon
                    v-show="selectedScores.length > 0"
                    class="close-circle"
                    @click.stop="closeCheck('selectedScores')"
                  >
                    <CircleCloseFilled />
                  </el-icon>
                </div>
              </el-tooltip>
            </span>
          </template>
          <div class="dropdown-menu">
            <div class="menu-list">
              <div
                v-for="score in scoreOptions"
                :key="score"
                class="menu-item score-item"
                @click="toggleScore(score)"
              >
                <el-rate v-if="score" :model-value="score" disabled />
                <span v-else>{{
                  t('aigcFileBody.scorePending', '尚未评分')
                }}</span>
              </div>
            </div>
          </div>
        </el-popover>
      </div>

      <div class="right">
        <el-tooltip placement="top" popper-class="aigc-tip-tooltip">
          <template #content>
            <div>
              {{
                t(
                  'aigcFileBody.tipShiftClick',
                  'Shift+鼠标左键：鼠标左键单击多选素材',
                )
              }}
            </div>
            <div>
              {{ t('aigcFileBody.tipLongPressSelect', '鼠标左键长按框选素材') }}
            </div>
          </template>
          <span class="tip-info">?</span>
        </el-tooltip>
        <el-input
          v-model="searchQuery"
          :placeholder="t('aigcFileBody.searchPlaceholder', '搜索素材')"
          clearable
          @input="filterMaterial"
          @keyup.enter="filterMaterial"
        >
          <template #suffix>
            <AppIcon
              name="icon-sousuo"
              class="iconfont icon search-icon"
              @click="filterMaterial"
            />
          </template>
        </el-input>
      </div>
    </div>

    <el-scrollbar ref="scrollbarRef" v-loading="loading" class="body">
      <div
        ref="contentBoxRef"
        class="grid-wrap"
        @mousedown="startSelection"
        @mousemove="duringSelection"
        @mouseup="endSelection"
        @mouseleave="endSelection"
        @selectstart.prevent
      >
        <div class="grid">
          <div
            v-for="(item, index) in materialList"
            :key="item.fileUrl"
            class="card"
            :class="{ active: selectedUrls.includes(item.fileUrl) }"
            :data-file-url="item.fileUrl"
            @click.stop="clickMaterial(item, $event, index)"
          >
            <div class="preview">
              <div v-if="isVideoType(item.fileType)" class="material-video">
                <div
                  v-if="canPlayVideo(item.fileUrl, item)"
                  class="video-thumbnail"
                >
                  <video
                    :src="formatProcessUrl(item.fileUrl)"
                    muted
                    loop
                  ></video>
                </div>
                <div v-else class="video-loading">
                  <div class="video-loading-top">
                    <AppIcon name="icon-shipinbofang" class="iconfont icon" />
                    <span class="tip">{{
                      t('aigcFileBody.videoUnsupported', '视频格式暂不支持')
                    }}</span>
                  </div>
                  <span
                    class="down-tip"
                    @click.stop="downloadVideo(item.fileUrl)"
                  >
                    {{ t('aigcFileBody.videoDownload', '下载视频') }}
                  </span>
                </div>
              </div>
              <img v-else :src="formatProcessUrl(item.fileUrl)" />
              <i v-if="selectedUrls.includes(item.fileUrl)" class="num">{{
                formatNum(item)
              }}</i>
            </div>
            <div class="file-row">
              <AppIcon
                class="icon iconfont"
                :name="
                  isVideoType(item.fileType)
                    ? 'icon-shipinbofang'
                    : 'icon-tupian'
                "
              />
              <span class="name">{{ item.fileName }}</span>
            </div>
            <el-rate :model-value="item.fileScore || 0" disabled />
          </div>
        </div>

        <div
          v-if="isSelecting && (selectionBox.width || selectionBox.height)"
          class="selection-box"
          :style="{
            left: `${selectionBox.x}px`,
            top: `${selectionBox.y}px`,
            width: `${selectionBox.width}px`,
            height: `${selectionBox.height}px`,
          }"
        />

        <div v-if="loadingMore" class="loading-more">
          {{ t('aigcFileBody.loadingMore', '加载更多...') }}
        </div>
      </div>
    </el-scrollbar>
  </div>
</template>

<style scoped>
.material-wrap {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.header-box {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: linear-gradient(135deg, #4b6cb7 0%, #3d60a8 100%);
  border-radius: 8px;
  padding: 16px 24px;
  margin-bottom: 12px;
  color: #fff;
}

.left,
.right {
  display: flex;
  align-items: center;
}

.filter-ref {
  display: inline-flex;
}

.right :deep(.el-input) {
  width: 300px;
}

.down-link {
  margin-right: 15px;
  color: rgba(255, 255, 255, 0.85);
  background: rgba(255, 255, 255, 0.15);
  border-radius: 6px;
  padding: 8px 16px;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  transition: all 0.3s;
}

.down-link:hover {
  background: rgba(255, 255, 255, 0.25);
}

.down-link span {
  font-size: 13px;
}

.down-icon {
  font-size: 12px;
}

.close-circle {
  margin-left: 5px;
  cursor: pointer;
  color: rgba(255, 255, 255, 0.8);
  font-size: 14px;
  transition: all 0.3s;
}

.close-circle:hover {
  color: #fff;
  transform: scale(1.1);
}

.badge {
  background-color: #f5222d;
  color: #fff;
  border-radius: 10px;
  padding: 0 6px;
  font-size: 12px;
  height: 18px;
  line-height: 18px;
  display: inline-block;
  margin-left: 5px;
}

.tip-info {
  color: #fff;
  margin-right: 8px;
  cursor: pointer;
  border: 1px solid rgba(255, 255, 255, 0.9);
  border-radius: 50%;
  width: 18px;
  height: 18px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  line-height: 1;
}

.search-icon {
  color: #8c8c8c;
  cursor: pointer;
}

.dropdown-menu {
  max-height: 320px;
}

.menu-list {
  max-height: 260px;
  overflow: auto;
  margin-top: 4px;
}

.menu-item {
  padding: 1px 2px;
}

.score-item {
  cursor: pointer;
  min-height: 24px;
}

.score-item :deep(.el-rate) {
  height: 20px;
  line-height: 20px;
}

.dropdown-menu :deep(.el-checkbox) {
  height: 24px;
}

.dropdown-menu :deep(.el-checkbox__label) {
  font-size: 13px;
  padding-left: 6px;
}

:global(.aigc-tip-tooltip) {
  max-width: 280px;
  line-height: 1.5;
}

.body {
  flex: 1;
  min-height: 420px;
}

.grid-wrap {
  position: relative;
  min-height: 100%;
  user-select: none;
}

.grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 12px;
}

.selection-box {
  position: absolute;
  box-sizing: border-box;
  border: 2px solid var(--el-color-primary);
  background-color: color-mix(
    in srgb,
    var(--el-color-primary) 10%,
    transparent
  );
  pointer-events: none;
  z-index: 10;
}

.card {
  border: 2px solid var(--el-border-color);
  border-radius: 4px;
  padding: 6px;
  cursor: pointer;
  user-select: none;
  transition: border-color 0.2s ease;
}

.card.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.preview {
  position: relative;
  height: 132px;
  background: #f5f7fa;
}

.preview img,
.preview video {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.material-video,
.video-thumbnail {
  width: 100%;
  height: 100%;
}

.video-loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: 100%;
  color: var(--el-color-primary);
}

.video-loading-top {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
}

.down-tip {
  margin-top: 8px;
  color: var(--el-color-primary);
  text-decoration: underline;
  cursor: pointer;
  font-size: 12px;
}

.num {
  position: absolute;
  top: 8px;
  left: 8px;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--el-color-primary);
  color: var(--el-color-white);
  font-size: 13px;
  font-weight: 600;
  line-height: 28px;
  text-align: center;
  font-style: normal;
  box-shadow: 0 2px 8px rgb(0 0 0 / 15%);
}

.file-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
}

.file-row .iconfont {
  color: var(--el-color-primary);
}

.name {
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.loading-more {
  padding: 16px 0;
  text-align: center;
  color: #8c8c8c;
  font-size: 13px;
}

:deep(.el-rate) {
  margin-top: 4px;
}

:deep(.el-select .el-select__wrapper) {
  min-height: 32px;
}
</style>
