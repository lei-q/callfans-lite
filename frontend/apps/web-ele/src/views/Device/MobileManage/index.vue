<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, onMounted, ref, watch } from 'vue';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ArrowDown } from '#/components/AppIcon/element-plus';
import { ElMessage } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { getDevicePageApi, getSharedDeviceSourcesApi, getSuitePageApi, updateDeviceApi } from '#/api';
import { useDictStore } from '#/store';

import SetGroupingDialog from './SetGroupingDialog.vue';
import {
  type DeviceRow,
  type DictOption,
  type SuiteOption,
  getFormOptions,
  useColumns,
} from './mobile-manage-table-config';

type DictNode = {
  children?: DictOption[];
};

type FormValues = {
  deviceCategories?: string;
  deviceIdx?: string;
  deviceStatuses?: string | string[];
  phoneUser?: string;
  sharedSourceNode?: string;
  suiteId?: number;
};

const setGroupingRef = ref<InstanceType<typeof SetGroupingDialog>>();
const dictStore = useDictStore();
const statusOptions = ref<DictOption[]>([]);
const brandOptions = ref<DictOption[]>([]);
const operationOptions = ref<DictOption[]>([]);
const suiteOptions = ref<SuiteOption[]>([]);
const sharedSourceOptions = ref<Array<{ nodeId: string; nodeName: string }>>([]);
const dictInfo = computed(() => dictStore.dictInfo || {});
const successCodes = new Set([200]);

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  // 强制展示搜索表单（避免 showSearchForm 被偏好/上次操作置为 false）
  showSearchForm: true,
  gridOptions: {
    id: 'MobileManage',
    columns: useColumns(),
    checkboxConfig: {
      reserve: true,
      // 共享设备来自归属节点，设备管理里只读，不允许勾选做本机管理操作
      checkMethod: ({ row }: { row: DeviceRow }) => !row?.isLock && !row?.shared,
    },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    rowClassName: ({ row }: { row: DeviceRow }) =>
      row.isLock ? 'device-row--locked' : '',
    rowConfig: {
      keyField: 'deviceId',
      rowClassName: ({ row }: { row: DeviceRow }) =>
        row.isLock ? 'device-row--locked' : '',
    },
    proxyConfig: {
      response: {
        result: 'items',
        total: 'total',
      },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const response: any = await getDevicePageApi({
            current: page.currentPage,
            size: page.pageSize,
            deviceStatuses: Array.isArray(formValues?.deviceStatuses)
              ? formValues.deviceStatuses.join(',')
              : '',
            deviceIdx: formValues?.deviceIdx || '',
            suiteId: formValues?.suiteId,
            deviceCategories: formValues?.deviceCategories,
            phoneUser: formValues?.phoneUser || '',
            sharedSourceNode: formValues?.sharedSourceNode || '',
          });
          const payload = response?.data || {};
          return {
            items: payload.records || [],
            total: payload.total || 0,
          };
        },
      },
    },
    customConfig: { storage: true },
    toolbarConfig: {
      custom: true,
      refresh: true,
      resizable: true,
      search: true,
      zoom: true,
    },
  } as VxeTableGridOptions,
});

function applyFormOptions() {
  gridApi.setState({
    formOptions: getFormOptions(
      statusOptions.value,
      brandOptions.value,
      suiteOptions.value,
      sharedSourceOptions.value,
    ),
  });
}

async function loadSharedSourceOptions() {
  try {
    const response: any = await getSharedDeviceSourcesApi();
    const records = response?.data ?? response ?? [];
    sharedSourceOptions.value = Array.isArray(records) ? records : [];
  } catch (error) {
    sharedSourceOptions.value = [];
  }
  applyFormOptions();
}

async function loadSuiteOptions() {
  try {
    const response: any = await getSuitePageApi({ current: 1, size: 10000 });
    const records = response?.data?.records ?? [];
    suiteOptions.value = Array.isArray(records) ? records : [];
  } catch (error) {
    suiteOptions.value = [];
  }
  applyFormOptions();
}

function syncDictOptions() {
  const dict = dictInfo.value as Record<string, DictNode>;
  statusOptions.value = dict.MOBILE_STATUS?.children || [];
  brandOptions.value = dict.MOBILE_BRAND?.children || [];
  operationOptions.value = dict.DEVICE_OPERATE_FUNCTION?.children || [];
  applyFormOptions();
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as DeviceRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as DeviceRow[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number, DeviceRow>();
  rows.forEach((row) => {
    if (row?.deviceId && !row?.shared) rowMap.set(row.deviceId, row);
  });
  return [...rowMap.values()];
}

async function handleBatchOperation(operation: string) {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('mobileManage.pleaseSelectDevice'));
    return;
  }
  const response: any = await updateDeviceApi({
    deviceIds: selectedRows.map((item) => item.deviceId),
    operation,
  });
  const code = response?.code;
  if (successCodes.has(code)) {
    ElMessage.success($t('mobileManage.operationSuccess'));
    gridApi.reload();
  }
}

function onSetGrouping() {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('mobileManage.pleaseSelectDevice'));
    return;
  }
  setGroupingRef.value?.open(selectedRows, suiteOptions.value);
}

function onBatchOperationCommand(command: string) {
  if (!command) return;
  void handleBatchOperation(command);
}

async function onGroupingSuccess() {
  gridApi.reload();
  await loadSuiteOptions();
}

watch(
  dictInfo,
  () => {
    syncDictOptions();
  },
  { deep: true },
);

onMounted(async () => {
  syncDictOptions();
  await Promise.all([loadSuiteOptions(), loadSharedSourceOptions()]);
});
</script>

<template>
  <Page auto-content-height>
    <div class="mobile-manage-page">
      <Grid>
        <template #toolbar-actions>
          <div class="toolbar-actions">
            <el-dropdown @command="onBatchOperationCommand">
              <el-button type="primary">
                {{ $t('mobileManage.changeStatus') }}
                <el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    v-for="item in operationOptions"
                    :key="item.name"
                    :command="item.name"
                  >
                    {{ item.content }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <el-button type="primary" @click="onSetGrouping">
              {{ $t('mobileManage.deviceGrouping') }}
            </el-button>
          </div>
        </template>
      </Grid>

      <SetGroupingDialog ref="setGroupingRef" @success="onGroupingSuccess" />
    </div>
  </Page>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

:deep(.vxe-table--empty-content) {
  padding: 40px 0 !important;
}

:deep(tr.device-row--locked td.vxe-body--column) {
  background-color: var(--el-fill-color-light) !important;
}

:deep(tr.device-row--locked .vxe-cell) {
  color: var(--el-text-color-placeholder) !important;
}
</style>
