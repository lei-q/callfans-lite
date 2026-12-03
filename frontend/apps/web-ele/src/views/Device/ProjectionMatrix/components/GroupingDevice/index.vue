<template>
  <div class="demo-infinite-container">
    <div
      v-for="item in suiteList"
      :key="item.id"
      class="suite-item"
    >
      <DeviceList
        class="children"
        :info="item"
        :active="active"
        @toggle-active="toggleActive"
      />
    </div>
    <div v-if="hasLoaded && !loading && suiteList.length === 0" class="empty_box">
      {{ $t('projectionMatrix.deviceList.noData') }}
    </div>
    <div v-if="loading && !busy" class="loading_box">{{ $t('common.loading') }}</div>
  </div>
</template>

<script setup lang="ts">
import { computed, provide, ref } from 'vue';
import { $t } from '@vben/locales';

import { getProjectionSuiteScreenPageApi } from '#/api';
import { useProjectionMatrixStore } from '#/store';

import DeviceList from './DeviceList.vue';
import { groupingDeviceDragKey } from './grouping-device-drag';

const projectionStore = useProjectionMatrixStore();

const isDeviceDragging = ref(false);
const dragSourceSuiteId = ref<string | number>('');
const draggedDevices = ref<Array<Record<string, any>>>([]);
const dragSelectDevices = ref<Array<Record<string, any>>>([]);
const dragSelectSuiteId = ref<string | number>('');
const hoverTargetSuiteId = ref<string | number>('');
const lastDropTargetSuiteId = ref<string | number>('');

provide(groupingDeviceDragKey, {
  isDragging: isDeviceDragging,
  sourceSuiteId: dragSourceSuiteId,
  draggedDevices,
  dragSelectDevices,
  dragSelectSuiteId,
  hoverTargetSuiteId,
  lastDropTargetSuiteId,
  pointer: { x: 0, y: 0 },
});

const loading = ref(false);
const hasLoaded = ref(false);
const busy = ref(false);
const pageParams = ref({
  current: 1,
  size: 20,
});
const totalPage = ref(1);
const active = ref('');

const suiteList = computed({
  get: () => projectionStore.treeDeviceList,
  set: (val) => {
    projectionStore.treeDeviceList = val || [];
  },
});

function handleInfiniteOnLoad() {
  loading.value = true;
  if (pageParams.value.current > totalPage.value) {
    busy.value = true;
    loading.value = false;
    return;
  }
  getHttpSuitePage();
}

async function getHttpSuitePage() {
  if (pageParams.value.current === 1) {
    suiteList.value = [];
  }
  const searchForm = { ...(projectionStore.searchForm || {}) };
  if (searchForm.deviceStatuses) {
    searchForm.deviceStatuses = searchForm.deviceStatuses.toString();
  }
  const params = {
    ...pageParams.value,
    ...searchForm,
  };
  const res: any = await getProjectionSuiteScreenPageApi(params);
  const list = (res?.data?.records || []).map((el: any) => ({
    ...el,
    checkbox: false,
    check: false,
    deviceList: [],
    pageParams: {
      current: 1,
      size: 10,
    },
  }));
  suiteList.value = suiteList.value.concat(list);
  loading.value = false;
  pageParams.value.current += 1;
  totalPage.value = Number(res?.data?.pages || 1);
  hasLoaded.value = true;
}

function toggleActive(v: string) {
  active.value = v;
}

function initFn() {
  loading.value = true;
  hasLoaded.value = false;
  active.value = '';
  busy.value = false;
  pageParams.value.current = 1;
  totalPage.value = 1;
  suiteList.value = [];
  setTimeout(() => {
    getHttpSuitePage();
  }, 300);
}

handleInfiniteOnLoad();

defineExpose({
  initFn,
});
</script>

<style lang="less" scoped>
.demo-infinite-container {
  overflow: auto;
  min-height: 0;
  padding: 0;
  border: none;
}

.suite-item {
  background-color: var(--el-fill-color-light);
  margin-bottom: 2px;
}

.loading_box {
  min-height: 102px;
  display: flex;
  justify-content: center;
  align-items: center;
}

.empty_box {
  min-height: 102px;
  display: flex;
  justify-content: center;
  align-items: center;
  color: var(--el-text-color-secondary);
}
</style>
