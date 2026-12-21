<script setup lang="ts">
import {
  computed,
  nextTick,
  onActivated,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';

import { QuestionFilled } from '#/components/AppIcon/element-plus';

import { useVbenForm } from '#/adapter/form';
import { getProjectionSuiteScreenPageApi } from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import { useDictStore, useProjectionMatrixStore } from '#/store';
import { trailingThrottle } from '#/utils/throttle';

import ChipDeviceList from '../ChipDeviceList/index.vue';
import GroupingDevice from '../GroupingDevice/index.vue';
import { slotToLegacyRow } from './matrix-slot-adapter';

const dictStore = useDictStore();
const projectionStore = useProjectionMatrixStore();

const visiblePopover = ref(false);
const groupingRef = ref<any>(null);

const toggleMode = computed({
  get: () => projectionStore.toggleMode,
  set: (val) => {
    projectionStore.toggleMode = !!val;
  },
});
const searchForm = computed({
  get: () => projectionStore.searchForm,
  set: (val) => {
    projectionStore.searchForm = val || {};
  },
});
const dictInfo = computed(() => dictStore.dictInfo || {});
const matrixIncomingDevices = computed(
  () => projectionStore.matrixIncomingDevices,
);
const matrixFilterActive = computed(() => projectionStore.matrixFilterActive);

const [Form, formApi] = useVbenForm({
  schema: [
    {
      component: 'CheckboxGroup',
      fieldName: 'deviceStatuses',
      label: $t('projectionMatrix.deviceAll.status'),
      componentProps: { options: [] },
    },
    {
      component: 'ApiGroupSelect',
      fieldName: 'suiteId',
      label: $t('projectionMatrix.deviceAll.group'),
      componentProps: {
        api: () =>
          getProjectionSuiteScreenPageApi({
            current: 1,
            size: 10_000,
          }),
        resultField: 'data.records',
        labelField: 'suiteName',
        valueField: 'id',
        clearable: true,
      },
    },
    {
      component: 'Input',
      fieldName: 'deviceIdx',
      label: $t('projectionMatrix.deviceAll.serialNumberAlias'),
      componentProps: { clearable: true },
    },
    {
      component: 'Input',
      fieldName: 'server',
      label: $t('projectionMatrix.deviceAll.nodeIp'),
      componentProps: { clearable: true },
    },
  ],
  commonConfig: {
    labelWidth: 70,
  },
  showDefaultActions: false,
  submitOnEnter: true,
  handleSubmit: async () => {
    await runSearch();
  },
});

function updateStatusOptions() {
  const opts = (dictInfo.value.MOBILE_STATUS?.children || []).map(
    (item: any) => ({
      label: item.content,
      value: item.name,
    }),
  );
  formApi.updateSchema([
    { fieldName: 'deviceStatuses', componentProps: { options: opts } },
  ]);
}

watch(
  () => dictInfo.value,
  () => {
    updateStatusOptions();
  },
  { deep: true },
);

function applyIncomingFromMatrix() {
  const pending = projectionStore.consumePendingMatrixDevices();
  if (!pending?.deviceIds?.length) return;
  projectionStore.matrixIncomingDevices = pending.deviceIds.map((deviceId) => ({
    deviceId,
  }));
  projectionStore.matrixFilterActive = false;
}

async function handleSelectMatrixDevices() {
  if (matrixIncomingDevices.value.length === 0) return;

  if (matrixFilterActive.value) {
    projectionStore.matrixFilterActive = false;
    const ids = matrixIncomingDevices.value.map((d) => d.deviceId);
    projectionStore.checkDeviceID = projectionStore.checkDeviceID.filter(
      (id) => !ids.some((mid) => mid == id),
    );
    projectionStore.checkDeviceList = projectionStore.checkDeviceList.filter(
      (row) => !ids.some((mid) => mid == row.deviceId),
    );
    projectionStore.pruneLargeScreenIfNotSelected();
    await reloadDeviceList();
    return;
  }

  projectionStore.matrixFilterActive = true;
  projectionStore.toggleMode = false;
  projectionStore.matrixChipPagination = {
    ...projectionStore.matrixChipPagination,
    pageNum: 1,
    total: 0,
  };
  await projectionStore.getMatrixChipList();
  selectMatrixDevicesFromList();
}

function selectMatrixDevicesFromList() {
  const ids = matrixIncomingDevices.value.map((d) => d.deviceId);
  const matched = projectionStore.matrixChips
    .flatMap((chip) => chip.slots || [])
    .map((slot) => slotToLegacyRow(slot))
    .filter((row) => ids.some((id) => id == row.deviceId));
  // 仅勾选查询到的设备，查不到的不选中
  if (matched.length === 0) return;
  const nextIds = [...projectionStore.checkDeviceID];
  const nextList = [...projectionStore.checkDeviceList];
  for (const row of matched) {
    if (nextIds.some((id) => id == row.deviceId)) continue;
    nextIds.push(row.deviceId as any);
    nextList.push({ ...row });
  }
  projectionStore.checkDeviceID = nextIds;
  projectionStore.checkDeviceList = nextList;
}

function clearMatrixDevices() {
  const ids = matrixIncomingDevices.value.map((d) => d.deviceId);
  const wasActive = projectionStore.matrixFilterActive;
  projectionStore.matrixIncomingDevices = [];
  projectionStore.matrixFilterActive = false;
  if (ids.length > 0) {
    projectionStore.checkDeviceID = projectionStore.checkDeviceID.filter(
      (id) => !ids.some((mid) => mid == id),
    );
    projectionStore.checkDeviceList = projectionStore.checkDeviceList.filter(
      (row) => !ids.some((mid) => mid == row.deviceId),
    );
    projectionStore.pruneLargeScreenIfNotSelected();
  }
  if (wasActive) {
    void reloadDeviceList();
  }
}

async function reloadDeviceList() {
  if (toggleMode.value) {
    groupingRef.value?.initFn?.();
  } else {
    projectionStore.matrixChipPagination = {
      ...projectionStore.matrixChipPagination,
      pageNum: 1,
      total: 0,
    };
    await projectionStore.getMatrixChipList();
  }
}

onMounted(() => {
  updateStatusOptions();
  applyIncomingFromMatrix();
  document.addEventListener('click', handleDocumentClick);
});

onActivated(() => {
  applyIncomingFromMatrix();
});

watch(
  () => projectionStore.pendingMatrixDevices,
  (pending) => {
    if (!pending) return;
    void nextTick(() => applyIncomingFromMatrix());
  },
);

onBeforeUnmount(() => {
  document.removeEventListener('click', handleDocumentClick);
});

async function syncFormToStore() {
  const values = await formApi.getValues();
  searchForm.value = { ...searchForm.value, ...values };
}

async function doSearch() {
  if (toggleMode.value) {
    groupingRef.value?.initFn?.();
  } else {
    projectionStore.matrixChipPagination = {
      ...projectionStore.matrixChipPagination,
      pageNum: 1,
      total: 0,
    };
    await projectionStore.getMatrixChipList();
  }
}

async function runSearch() {
  visiblePopover.value = false;
  await syncFormToStore();
  await doSearch();
}

const handleSearch = trailingThrottle(runSearch, 500);

function togglePopover() {
  visiblePopover.value = !visiblePopover.value;
}

/** 点击 popover 外部关闭，但排除 el-select 下拉层（.group-select-popper） */
function handleDocumentClick(e: MouseEvent) {
  if (!visiblePopover.value) return;
  const target = e.target as HTMLElement;
  // 排除 el-select 下拉层
  if (target.closest?.('.group-select-popper')) return;
  // 排除 reference 图标
  if (target.closest?.('.icon-tools')) return;
  // 排除 popover 内容
  if (target.closest?.('.serach_form')) return;
  visiblePopover.value = false;
}

async function handleReset() {
  visiblePopover.value = false;
  await formApi.resetForm();
  searchForm.value = {};
  await doSearch();
}

const toggleModeFn = trailingThrottle(() => {
  toggleMode.value = !toggleMode.value;
}, 100);
</script>

<template>
  <div class="device_box">
    <div class="header">
      <div class="label">
        {{ $t('projectionMatrix.deviceAll.title') }}
        <el-tooltip placement="top-start">
          <template #content>
            {{ $t('projectionMatrix.deviceAll.tooltipMaxGroups') }}
          </template>
          <el-icon><QuestionFilled /></el-icon>
        </el-tooltip>
      </div>
      <AppIcon
        name="icon-qiehuanliebiao"
        class="iconfont icon"
        @click="toggleModeFn"
      />
    </div>

    <div v-if="matrixIncomingDevices.length > 0" class="matrix-device-bar">
      <div class="matrix-device-ips">
        <span
          v-for="item in matrixIncomingDevices"
          :key="item.deviceId"
          class="matrix-device-ip"
        >
          {{ item.deviceId }}
        </span>
      </div>
      <el-button size="small" type="primary" @click="handleSelectMatrixDevices">
        {{
          matrixFilterActive
            ? $t('projectionMatrix.deviceAll.matrixSelected')
            : $t('common.selected')
        }}
      </el-button>
      <el-button size="small" text @click="clearMatrixDevices">
        {{ $t('common.cancel') }}
      </el-button>
    </div>

    <div class="select_box flex">
      <el-input
        v-model="searchForm.deviceIp"
        :placeholder="$t('projectionMatrix.deviceAll.placeholder')"
        size="small"
        clearable
        @keyup.enter="handleSearch"
      />
      <div class="icon-tools">
        <AppIcon
          name="icon-search"
          class="iconfont icon"
          @click.stop="handleSearch"
        />
        <AppIcon
          name="icon-reset"
          class="iconfont icon"
          @click.stop="handleReset"
        />
        <el-popover
          :visible="visiblePopover"
          trigger="click"
          placement="bottom-end"
          :width="420"
          :teleported="true"
        >
          <template #reference>
            <AppIcon
              class="icon iconfont"
              :class="{ active: visiblePopover }"
              :name="
                visiblePopover ? 'icon-search-more-active' : 'icon-search-more'
              "
              @click="togglePopover"
            />
          </template>
          <div class="serach_form">
            <Form />
          </div>
        </el-popover>
      </div>
    </div>

    <GroupingDevice v-if="toggleMode" ref="groupingRef" />
    <ChipDeviceList v-else />
  </div>
</template>

<style lang="less" scoped>
.device_box {
  padding: 0 0 10px 0;
  display: flex;
  flex-direction: column;
  font-size: 14px;
  font-weight: 400;

  .header {
    display: flex;
    align-items: center;
    padding-bottom: 10px;
    height: 36px;
    .label {
      font-weight: 400;
    }

    & > i,
    & > svg.app-icon {
      margin-left: 10px;
      width: 20px;
      cursor: pointer;
    }
  }

  .select_box {
    justify-content: space-between;
    display: flex;
    align-items: center;
    height: 35px;
    padding: 0 0 10px 0;
  }

  .icon-tools {
    display: flex;
    align-items: center;

    i,
    svg.app-icon {
      display: inline-block;
      width: 20px;
      margin-left: 10px;
      cursor: pointer;

      &.active {
        color: #0038bf;
      }
    }
  }
}

.matrix-device-bar {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 10px;
  padding: 8px 10px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}

.matrix-device-ips {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: 8px 12px;
  min-width: 0;
}

.matrix-device-ip {
  color: var(--el-text-color-primary);
  font-size: 12px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  word-break: break-all;
}

.serach_form {
  padding: 15px;
}
</style>
