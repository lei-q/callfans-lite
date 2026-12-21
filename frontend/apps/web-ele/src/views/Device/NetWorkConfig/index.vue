<!--
 * @Author: 小妹 cuiling.liu@callfanai.com
 * @Date: 2026-05-07 17:34:48
 * @LastEditors: 小妹 cuiling.liu@callfanai.com
 * @LastEditTime: 2026-05-18 17:52:57
 * @FilePath: \workSpace\social-media-web-vue3\apps\web-ele\src\views\Device\NetWorkConfig\index.vue
 * @Description: 这是默认设置,请设置`customMade`, 打开koroFileHeader查看配置 进行设置: https://github.com/OBKoro1/koro1FileHeader/wiki/%E9%85%8D%E7%BD%AE
-->
<script lang="ts" setup>
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, nextTick, onMounted, provide, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import { ArrowDown } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  addNetworkConfigRemarkApi,
  deleteNetworkConfigApi,
  disableNetworkConfigProxyApi,
  downloadNetworkConfigApi,
  downloadNetworkConfigTemplateApi,
  getImportTaskPageApi,
  // getNetworkConfigAgreementsListApi,
  getNetworkConfigDetailApi,
  getNetworkConfigNodesApi,
  getNetworkConfigPageApi,
  getSuitePageApi,
  importNetworkConfigCsvApi,
  renewNetworkConfigApi,
  updateNetworkConfigProxyApi,
} from '#/api';
import { getDeviceDetailApi } from '#/api/core/device';
import { readNoticeQueryIds } from '#/composables/useNoticeDeepLinkFilter';
import { mergeDeviceDetail } from '#/components/Scrcpy/WebAdb/utils/device';
import { useDictStore } from '#/store';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import {
  resolveBlobDownloadResponse,
  triggerBrowserFileDownload,
} from '#/utils/file-download';
import { markDeviceAutoUrl } from '#/utils/pending-auto-url';
import { applyDeviceStatusAfterPowerOp } from '#/utils/sync-device-power-status';

import BindDevice from './BindDevice/index.vue';
import CEModal from './CEModal/index.vue';
import ViewModal from './CEModal/viewModel.vue';
import { getFormOptions, useColumns } from './config.js';
import ModelImportLog from './ModelImportLog/index.vue';
import Promotion from './Promotion/index.vue';
import SetGrouping from './SetGrouping/index.vue';
import UnBindDevice from './UnBindDevice/index.vue';

type DictOption = { content: string; name: string };
type NetworkRow = Record<string, any> & {
  id: number;
  networkStatus?: string;
  networkStatusName?: string;
  operationStatus?: boolean;
  phones?: Array<{ phoneId?: number | string; phoneIp?: string }>;
  remark?: string;
};
type FormValues = {
  agreement?: string;
  area?: string;
  ip?: string;
  isNearExpire?: boolean;
  networkStatus?: string;
  phoneIp?: string;
};

const dictStore = useDictStore();
const route = useRoute();
const router = useRouter();
const noticeProxyIds = computed(() => readNoticeQueryIds(route.query.proxyIds));
const noticeDeviceIds = computed(() => readNoticeQueryIds(route.query.deviceIds));
const promotionScrcpyStore = useAccountPromotionScrcpyStore();
const dictInfo = computed(() => dictStore.dictInfo || {});

const ceModalRef = ref<InstanceType<typeof CEModal>>();
const viewModalRef = ref<InstanceType<typeof ViewModal>>();
const bindDeviceRef = ref<InstanceType<typeof BindDevice>>();
const unbindDeviceRef = ref<InstanceType<typeof UnBindDevice>>();
const promotionRef = ref<InstanceType<typeof Promotion>>();
const setGroupingRef = ref<InstanceType<typeof SetGrouping>>();
const modelImportLogRef = ref<InstanceType<typeof ModelImportLog>>();

const visibleImport = ref(false);
const importing = ref(false);
const importFile = ref<File | null>(null);
const IMPORT_BUSINESS_TYPE = 'NETWORK_IMPORT';
const IMPORT_STATUS_POLL_MAX_RETRY = 20;
const IMPORT_STATUS_POLL_DELAY_MS = 5000;

const agreements = ref<Array<{ label: string; value: string }>>([]);
const statusOptions = ref<DictOption[]>([]);
const suiteOptions = ref<any[]>([]);
const isUpdateTableInfo = ref(false);
const deviceList = ref<any[]>([]);

const editingRemarkId = ref<null | number>(null);
const editingRemarkValue = ref('');
const originalRemarkValue = ref('');
const remarkInputRefs = ref<Record<string, any>>({});

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions(),
  showSearchForm: true,
  gridOptions: {
    id: 'NetworkConfig',
    columns: useColumns(),
    checkboxConfig: { reserve: true },
    rowConfig: { keyField: 'id' },
    pagerConfig: {
      enabled: true,
      pageSize: 20,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: {
        result: 'items',
        total: 'total',
      },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const response: any = await getNetworkConfigPageApi({
            ...formValues,
            ...(noticeProxyIds.value.length ? { proxyIds: noticeProxyIds.value } : {}),
            ...(noticeDeviceIds.value.length ? { deviceIds: noticeDeviceIds.value } : {}),
            current: page.currentPage,
            size: page.pageSize,
          });
          const payload = response?.data || response || {};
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

watch(() => [route.query.proxyIds, route.query.deviceIds], () => {
  if (route.path === '/Device/NetWorkConfig') void gridApi.query();
});

function clearNoticeFilter() {
  const query = { ...route.query };
  delete query.proxyIds;
  delete query.deviceIds;
  delete query.notice_id;
  void router.replace({ query });
}

function applyFormOptions() {
  gridApi.setState({
    formOptions: getFormOptions(agreements.value, statusOptions.value),
  });
}

async function loadSuiteOptions() {
  try {
    const response: any = await getSuitePageApi({ current: 1, size: 10_000 });
    const records = response?.data?.records ?? [];
    suiteOptions.value = Array.isArray(records) ? records : [];
  } catch {
    /* error toasted by interceptor */
  }
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as NetworkRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as NetworkRow[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number, NetworkRow>();
  rows.forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

function formatPhoneIp(list: Array<{ phoneIp?: string }> = []) {
  return list
    .map((item) => item.phoneIp)
    .filter(Boolean)
    .join('、');
}

async function loadAgreements() {
  // const response: any = await getNetworkConfigAgreementsListApi();
  // const payload = response?.data || response || [];
  agreements.value = dictInfo.value?.PROTOCOL_TYPE?.children || [];

  // agreements.value = Array.isArray(payload)
  //   ? payload.map((item: string) => ({ label: item, value: item }))
  //   : [];
  applyFormOptions();
}

function syncDictOptions() {
  statusOptions.value = dictInfo.value?.MOBILE_NETWORK_STATUS?.children || [];
  applyFormOptions();
}

async function editEvent(
  row: Partial<NetworkRow> = {},
  rowType?: 'add' | 'view',
) {
  let params = {};
  if (row?.id) {
    const response: any = await getNetworkConfigDetailApi(row.id);
    params = response?.data || response || {};
  }
  if (rowType === 'view') {
    viewModalRef.value?.open(params);
    return;
  }
  ceModalRef.value?.open(params);
}

async function bindEvent(row: NetworkRow) {
  bindDeviceRef.value?.open(row.id);
}

async function unbindEvent(row: NetworkRow) {
  const response: any = await getNetworkConfigDetailApi(row.id);
  const payload = response?.data || response || {};
  unbindDeviceRef.value?.open(payload);
}

async function renewEvent(row: NetworkRow) {
  await ElMessageBox.confirm(
    $t('netWorkConfig.confirmRenew'),
    $t('common.tip'),
    {
      type: 'warning',
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
    },
  );
  try {
    const response: any = await renewNetworkConfigApi({ id: row.id });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload();
  } catch {
    /* error toasted by interceptor */
  }
}

async function enableEvent(row: NetworkRow) {
  await ElMessageBox.confirm(
    $t('netWorkConfig.confirmEnable'),
    $t('common.tip'),
    {
      type: 'warning',
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
    },
  );
  try {
    const response: any = await updateNetworkConfigProxyApi({
      networkId: row.id,
      operationStatus: true,
    });
    ElMessage.success($t('common.operationSuccess'));
    // 启用成功后给绑定设备打标记：下次在矩阵总览等页面打开该设备时，设备浏览器自动访问网络检测地址
    (row.phones || []).forEach((phone) => markDeviceAutoUrl(phone.phoneIp));
    await gridApi.reload();
  } catch {
    /* error toasted by interceptor */
  }
}

async function disableEvent(row: NetworkRow) {
  await ElMessageBox.confirm(
    $t('netWorkConfig.confirmDisable'),
    $t('common.tip'),
    {
      type: 'warning',
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
    },
  );
  try {
    const response: any = await disableNetworkConfigProxyApi({
      networkId: row.id,
      operationStatus: false,
    });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload();
  } catch {
    /* error toasted by interceptor */
  }
}

function hasBoundDevices(row: NetworkRow) {
  return Array.isArray(row.phones) && row.phones.length > 0;
}

async function delFn(row: NetworkRow) {
  await ElMessageBox.confirm($t('common.confirmDelete'), $t('common.tip'), {
    type: 'warning',
    cancelButtonText: $t('common.no'),
    confirmButtonText: $t('common.yes'),
  });
  try {
    const response: any = await deleteNetworkConfigApi({ ids: [row.id] });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload();
  } catch {
    /* error toasted by interceptor */
  }
}

async function delBatchFn() {
  const ids = getSelectedRows().map((item) => item.id);
  if (ids.length === 0) {
    ElMessage.warning($t('netWorkConfig.pleaseSelectNetwork'));
    return;
  }
  await ElMessageBox.confirm(
    $t('netWorkConfig.confirmBatchDelete'),
    $t('common.tip'),
    {
      type: 'warning',
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
    },
  );
  try {
    const response: any = await deleteNetworkConfigApi({ ids });
    ElMessage.success($t('common.operationSuccess'));
    await gridApi.reload();
  } catch {
    /* error toasted by interceptor */
  }
}

async function exportFn() {
  const ids = getSelectedRows().map((item) => item.id);
  if (ids.length === 0) {
    ElMessage.warning($t('netWorkConfig.pleaseSelectNetwork'));
    return;
  }
  await ElMessageBox.confirm(
    $t('netWorkConfig.confirmBatchExport'),
    $t('common.tip'),
    {
      type: 'warning',
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
    },
  );
  const response = await downloadNetworkConfigApi({ ids });
  const { blob, filename } = resolveBlobDownloadResponse(
    response,
    `network-config-${Date.now()}.xlsx`,
  );
  triggerBrowserFileDownload(
    blob,
    filename || `network-config-${Date.now()}.xlsx`,
  );
  ElMessage.success($t('common.operationSuccess'));
}

function importFn() {
  importFile.value = null;
  visibleImport.value = true;
}

function importLogFn() {
  modelImportLogRef.value?.open();
}

async function downloadTemplate() {
  const response = await downloadNetworkConfigTemplateApi();
  const { blob, filename } = resolveBlobDownloadResponse(
    response,
    'network-config-template.csv',
  );
  triggerBrowserFileDownload(blob, filename || 'network-config-template.csv');
}

function onImportFileChange(uploadFile: any) {
  importFile.value = uploadFile?.raw || null;
}

async function submitImport() {
  if (!importFile.value) {
    ElMessage.warning($t('netWorkConfig.pleaseInputFile'));
    return;
  }
  importing.value = true;
  try {
    const formData = new FormData();
    formData.append('file', importFile.value);
    const response: any = await importNetworkConfigCsvApi(formData);
    ElMessage.success($t('common.operationSuccess'));
    visibleImport.value = false;
    const taskId = response?.data?.taskId ?? response?.data;
    if (!taskId) {
      await gridApi.reload();
      return;
    }
    await pollImportTaskStatus(taskId);
  } finally {
    importing.value = false;
  }
}

function sleep(ms: number) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function pollImportTaskStatus(taskId: number | string) {
  for (
    let retryCount = 0;
    retryCount <= IMPORT_STATUS_POLL_MAX_RETRY;
    retryCount++
  ) {
    try {
      const response: any = await getImportTaskPageApi({
        businessType: IMPORT_BUSINESS_TYPE,
        current: 1,
        size: 10,
        taskId,
      });
      const payload = response?.data || response || {};
      const records = payload?.records || [];
      const taskStatus = records[0]?.status;
      if (['FAILED', 'SUCCESS'].includes(taskStatus)) {
        await gridApi.reload();
        return;
      }
    } catch {}
    if (retryCount < IMPORT_STATUS_POLL_MAX_RETRY) {
      await sleep(IMPORT_STATUS_POLL_DELAY_MS);
    }
  }
}

function setGroupingEvent() {
  const selectedRows = getSelectedRows();
  if (selectedRows.length === 0) {
    ElMessage.warning($t('netWorkConfig.pleaseSelectNetwork'));
    return;
  }
  const proxyIds = [
    ...new Set(
      selectedRows
        .map((item) => item.proxyId || item.id)
        .filter(Boolean)
        .map(String),
    ),
  ];
  if (proxyIds.length === 0) {
    ElMessage.warning($t('netWorkConfig.selectGroupingNoProxy'));
    return;
  }
  setGroupingRef.value?.open({ proxyIds, suiteOptions: suiteOptions.value });
}

function networkTestFn() {
  const selectedRows = getSelectedRows();
  if (selectedRows.length === 0) {
    ElMessage.warning($t('netWorkConfig.pleaseSelectNetwork'));
    return;
  }
  void getNetworkTestDeviceList(selectedRows);
}

/**
 * 预取网络节点（每个网络只请求一次），供多台设备复用，
 * 避免逐台按 phoneIp 查询造成 N+1 请求放大。
 */
async function fetchNetworkNodeMap(networkId: any) {
  const map = new Map<string, any>();
  if (networkId === undefined || networkId === null) return map;
  try {
    const response: any = await getNetworkConfigNodesApi({
      networkId,
      pageNum: 1,
      pageSize: 500,
    });
    const payload = response?.data || response || {};
    (payload.records || []).forEach((node: any) => {
      if (node?.deviceId !== undefined && node?.deviceId !== null) {
        map.set(String(node.deviceId), node);
      }
    });
  } catch {
    // 取不到节点信息时保持空表，至少不会阻断网络检查
  }
  return map;
}

/**
 * 补齐云机标记。
 *
 * 网络配置的 phones 只保证 phoneId / phoneIp，缺 chipCode / deviceType，
 * 群控层会把云机当成真机走 ADB，也就不会调云机接口执行「网络检查」。
 * 先用列表行自身的字段，再退到设备详情与（已预取的）网络节点列表。
 */
async function fillCloudMarkers(device: any, nodeMap?: Map<string, any>) {
  if (device.chipCode || device.deviceType) return device;
  try {
    const response: any = await getDeviceDetailApi(device.deviceId);
    const detail = response?.data || response || {};
    if (detail?.chipCode || detail?.deviceType) {
      return mergeDeviceDetail(detail, device);
    }
  } catch {
    // 云机可能没有 ADB 设备详情，继续走节点列表
  }
  const node = nodeMap?.get(String(device.deviceId));
  if (node) return mergeDeviceDetail(node, device);
  return device;
}

async function getNetworkTestDeviceList(selectedRows: NetworkRow[]) {
  const allDevices: any[] = [];
  selectedRows.forEach((row) => {
    (row.phones || []).forEach((phone) => {
      if (phone?.phoneId) {
        allDevices.push({
          ...phone,
          deviceId: phone.phoneId,
          deviceIp: phone.phoneIp,
          networkId: row.id,
        });
      }
    });
  });
  if (allDevices.length === 0) {
    deviceList.value = [];
    ElMessage.warning($t('netWorkConfig.noDeviceInSelectedNetwork'));
    return;
  }
  const networkIds = [
    ...new Set(
      allDevices
        .map((device) => device.networkId)
        .filter((id) => id !== undefined && id !== null),
    ),
  ];
  const nodeMaps = await Promise.all(
    networkIds.map((id) => fetchNetworkNodeMap(id)),
  );
  const nodeMap = new Map<string, any>();
  nodeMaps.forEach((map) => {
    map.forEach((value, key) => nodeMap.set(key, value));
  });

  const enriched = await Promise.all(
    allDevices.map((device) => fillCloudMarkers(device, nodeMap)),
  );
  deviceList.value = enriched;
  promotionRef.value?.open(enriched);
}

function setRemarkInputRef(id: number, el: any) {
  if (!el) return;
  remarkInputRefs.value[`remarkInput-${id}`] = el;
}

function handleRemarkEdit(record: NetworkRow) {
  editingRemarkId.value = record.id;
  editingRemarkValue.value = record.remark || '';
  originalRemarkValue.value = record.remark || '';
  nextTick(() => {
    const inputRef = remarkInputRefs.value[`remarkInput-${record.id}`];
    inputRef?.focus?.();
  });
}

async function handleRemarkSave(record: NetworkRow) {
  if (editingRemarkValue.value !== originalRemarkValue.value) {
    const previousRemark = record.remark || '';
    record.remark = editingRemarkValue.value;
    try {
      const response: any = await addNetworkConfigRemarkApi({
        networkId: record.id,
        remark: editingRemarkValue.value,
      });
      ElMessage.success($t('netWorkConfig.remarkUpdated'));
      await gridApi.reload();
    } catch {
      record.remark = previousRemark;
      editingRemarkValue.value = previousRemark;
      ElMessage.error($t('netWorkConfig.updateRemarkFailed'));
    }
  }
  editingRemarkId.value = null;
  editingRemarkValue.value = '';
  originalRemarkValue.value = '';
}

function handleRemarkCancel() {
  editingRemarkId.value = null;
  editingRemarkValue.value = '';
  originalRemarkValue.value = '';
}

function handleRemarkBlur(record: NetworkRow) {
  setTimeout(() => {
    if (editingRemarkId.value === record.id) {
      void handleRemarkSave(record);
    }
  }, 200);
}

async function afterEvent() {
  await loadAgreements();
  await gridApi.reload();
}

async function onSetGroupingSuccess() {
  await afterEvent();
  await loadSuiteOptions();
}

function updateDetailStatus(params: Record<string, any>, res: unknown) {
  const operation = params?.operation;
  if (!operation) return;
  applyDeviceStatusAfterPowerOp(deviceList.value, operation, res, {
    deviceIds: params.deviceIds as Array<number | string> | undefined,
  });
  applyDeviceStatusAfterPowerOp(
    promotionScrcpyStore.checkDeviceList,
    operation,
    res,
    {
      deviceIds: params.deviceIds as Array<number | string> | undefined,
    },
  );
  isUpdateTableInfo.value = true;
}

provide('updateDetailStatus', updateDetailStatus);

function closePromotion() {
  if (isUpdateTableInfo.value) {
    void gridApi.reload();
    isUpdateTableInfo.value = false;
  }
}

watch(
  () => dictInfo.value,
  () => {
    syncDictOptions();
  },
  { deep: true, immediate: true },
);

onMounted(async () => {
  await loadAgreements();
  await loadSuiteOptions();
});
</script>

<template>
  <Page auto-content-height>
    <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button v-if="noticeProxyIds.length || noticeDeviceIds.length" text @click="clearNoticeFilter">
            {{ $t('notification.center.clearFilter') }}
          </el-button>
          <el-button type="primary" @click="editEvent({}, 'add')">
            {{ $t('common.add') }}
          </el-button>
          <el-button type="primary" plain @click="importFn">
            {{ $t('common.import') }}
          </el-button>
          <el-button type="primary" plain @click="importLogFn">
            {{ $t('common.importLog') }}
          </el-button>
          <el-button type="primary" plain @click="exportFn">
            {{ $t('netWorkConfig.export') }}
          </el-button>
          <el-button type="danger" @click="delBatchFn">
            {{ $t('common.batchDelete') }}
          </el-button>
          <el-button type="primary" plain @click="networkTestFn">
            {{ $t('netWorkConfig.networkTest') }}
          </el-button>
          <el-button type="primary" @click="setGroupingEvent">
            {{ $t('netWorkConfig.setGrouping.title') }}
          </el-button>
        </div>
      </template>

      <template #networkStatus="{ row }">
        <span :class="row.networkStatus">
          {{ row.networkStatusName || row.networkStatus }}
          <span v-if="row.isNearExpire" class="tip-color"
            >({{ $t('netWorkConfig.pendingRenewal') }})</span
          >
        </span>
      </template>

      <template #expirationTime="{ row }">
        <span :class="{ 'expiration-near': row.isNearExpire }">
          {{ row.expirationTime || '-' }}
        </span>
      </template>

      <template #phoneIp="{ row }">
        <el-tooltip
          :content="formatPhoneIp(row.phones || [])"
          :disabled="!formatPhoneIp(row.phones || [])"
          placement="top"
        >
          <div class="ellipsis-text">{{ formatPhoneIp(row.phones || []) }}</div>
        </el-tooltip>
      </template>

      <template #networkLink="{ row }">
        <el-tooltip
          :content="row.networkLink || ''"
          :disabled="!(row.networkLink && String(row.networkLink).trim())"
          placement="top"
        >
          <div class="ellipsis-text">{{ row.networkLink || '' }}</div>
        </el-tooltip>
      </template>

      <template #remark="{ row }">
        <div v-if="editingRemarkId === row.id" class="remark-edit-wrapper">
          <el-input
            :model-value="editingRemarkValue"
            :maxlength="50"
            size="small"
            @blur="handleRemarkBlur(row)"
            @input="(value) => (editingRemarkValue = value)"
            @keydown.esc="handleRemarkCancel"
            @keyup.enter="handleRemarkSave(row)"
            :ref="(el) => setRemarkInputRef(row.id, el)"
          />
        </div>
        <el-tooltip
          v-else
          :content="row.remark || ''"
          :disabled="!(row.remark && String(row.remark).trim())"
          placement="top"
        >
          <div class="remark-display" @dblclick="handleRemarkEdit(row)">
            {{ row.remark || '' }}
          </div>
        </el-tooltip>
      </template>

      <template #action="{ row }">
        <div class="action-box table-action-cell">
          <el-button
            v-if="row.networkStatus !== 'INVALID' && !hasBoundDevices(row)"
            class="action-success"
            link
            @click="bindEvent(row)"
          >
            {{ $t('netWorkConfig.bind') }}
          </el-button>
          <el-button
            v-if="hasBoundDevices(row)"
            class="action-warning"
            link
            @click="unbindEvent(row)"
          >
            {{ $t('netWorkConfig.unbind') }}
          </el-button>
          <el-button
            v-if="row.networkStatus !== 'INVALID'"
            type="primary"
            link
            @click="renewEvent(row)"
          >
            {{ $t('netWorkConfig.renew') }}
          </el-button>
          <el-button type="primary" link @click="editEvent(row)">
            {{ $t('common.edit') }}
          </el-button>
          <el-dropdown trigger="click">
            <el-button link type="primary">
              {{ $t('common.more') }}
              <el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  v-if="row.operationStatus === false"
                  @click="enableEvent(row)"
                >
                  {{ $t('common.enable') }}
                </el-dropdown-item>
                <el-dropdown-item
                  v-if="row.operationStatus === true"
                  @click="disableEvent(row)"
                >
                  {{ $t('common.disable') }}
                </el-dropdown-item>
                <el-dropdown-item @click="editEvent(row, 'view')">
                  {{ $t('common.view') }}
                </el-dropdown-item>
                <el-dropdown-item divided @click="delFn(row)">
                  <span class="action-danger">{{ $t('common.delete') }}</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </template>
    </Grid>

    <CEModal ref="ceModalRef" @submit-after="afterEvent" />
    <ViewModal ref="viewModalRef" />
    <BindDevice ref="bindDeviceRef" @get-page-list="afterEvent" />
    <UnBindDevice ref="unbindDeviceRef" @get-page-list="afterEvent" />
    <Promotion ref="promotionRef" @close-promotion="closePromotion" />
    <SetGrouping ref="setGroupingRef" @get-page-list="onSetGroupingSuccess" />
    <ModelImportLog ref="modelImportLogRef" />

    <el-dialog
      v-model="visibleImport"
      :title="$t('common.import')"
      width="520px"
      destroy-on-close
      :close-on-click-modal="false"
    >
      <div class="import-dialog-content">
        <el-upload
          :auto-upload="false"
          :limit="1"
          :on-change="onImportFileChange"
          :show-file-list="true"
          accept=".csv,.xlsx,.xls"
        >
          <el-button type="primary" plain>
            {{ $t('netWorkConfig.selectFile') }}
          </el-button>
        </el-upload>
      </div>
      <template #footer>
        <el-button @click="downloadTemplate">
          {{ $t('netWorkConfig.downloadTemplate') }}
        </el-button>
        <el-button @click="visibleImport = false">
          {{ $t('common.cancel') }}
        </el-button>
        <el-button type="primary" :loading="importing" @click="submitImport">
          {{ $t('common.confirm') }}
        </el-button>
      </template>
    </el-dialog>
  </Page>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
}

.tip-color {
  color: #faad14;
}

.expiration-near {
  color: var(--el-color-danger);
  font-weight: 500;
}

.action-danger {
  color: var(--el-color-danger);
}

.ARREARAGE {
  color: #da1e28;
}

.BINDING {
  color: #52c41a;
}

.INVALID {
  color: rgb(0 0 0 / 25%);
}

.LEISURE {
  color: #1890ff;
}

.ellipsis-text {
  max-width: 280px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.remark-display {
  display: block;
  min-height: 24px;
  padding: 4px 8px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
}

.remark-display:hover {
  background-color: var(--el-fill-color-light);
}

.remark-edit-wrapper {
  width: 100%;
}

.action-box {
  justify-content: center;
}

:deep(.action-success.el-button.is-link) {
  color: var(--el-color-success);
}

:deep(.action-success.el-button.is-link:hover) {
  opacity: 0.85;
}

:deep(.action-warning.el-button.is-link) {
  color: var(--el-color-warning);
}

:deep(.action-warning.el-button.is-link:hover) {
  opacity: 0.85;
}

.import-dialog-content {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
</style>
