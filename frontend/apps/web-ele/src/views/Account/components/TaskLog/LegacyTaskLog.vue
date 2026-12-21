<script setup lang="ts">
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';

import dayjs from 'dayjs';
import { $t } from '@vben/locales';
import { View } from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';
import { formatProcessUrl } from '#/utils/asset-url';
import { openViewFilePage } from '#/utils/view-file';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import {
  cancelAccountInfoTaskApi,
  cancelTaskApi,
  deleteAccountInfoTaskApi,
  deleteTaskApi,
  executeTaskApi,
  getAccountInfoPageApi,
  getDynamicFormDetailApi,
  getSuitePageApi,
  getTaskPageApi,
  postApplicationManagementTypeApi,
} from '#/api';
import { useDictStore } from '#/store';

import type {
  OptionItem,
  TaskLogRow,
  TaskRow,
} from '#/views/Task/task-table-config';
import ViewModal from '#/views/Task/component/ViewModal/index.vue';
import LegacyTaskLogChildTable from './LegacyTaskLogChildTable.vue';

type FormValues = {
  accGroupId?: number;
  accName?: string;
  appId?: number | string;
  deviceIp?: string;
  executionTimeRange?: string[];
  programId?: number | string;
  size?: number;
  current?: number;
  taskStatus?: string;
  title?: string;
};

function parseAppIdFromAccountPath(path: string) {
  const m = path.replace(/\/+$/, '').match(/\/account\/([^/]+)$/i);
  return m?.[1];
}

function normalizeExecutionTimeRange(range?: string[]) {
  if (!range?.length || range.length < 2) return range;
  return [
    `${dayjs(range[0]).format('YYYY-MM-DD')} 00:00:00`,
    `${dayjs(range[1]).format('YYYY-MM-DD')} 23:59:59`,
  ];
}

/** 与老项目 PublicTasks initColumns 一致：仅 like_prob / collect_prob 保留 snake_case */
function taskLogColumnField(prop = '') {
  return prop.replace(/_(\w)/g, (_, c: string) => c.toUpperCase());
}
/**
 * 仅转换对象【一级属性key】为驼峰，嵌套对象key不做转换
 * @param originRecord 原始单条record对象
 */
function formatRecordTopLevelKey(originRecord: Record<string, any>) {
  const newRecord: Record<string, any> = {};
  for (const key in originRecord) {
    const camelKey = taskLogColumnField(key);
    newRecord[camelKey] = originRecord[key];
  }
  return newRecord;
}

function isCreateTimeColumn(item: Record<string, any>) {
  return item.prop === 'create_time' || item.label === '创建时间';
}

function rowField(row: Record<string, any>, key: string) {
  if (key === 'taskData') return '';
  const v = row?.[key];
  if (v === undefined || v === null || v === '') return '';
  return v;
}

/**
 * 将下拉字段的 value 映射为 label。
 * options 数据格式默认 { name: value, content: label }（与 taskFormDynamicColumns 约定一致），
 * 同时兼容 { value, label } 结构。
 */
function normalizeColumnOptions(raw: unknown): Array<Record<string, any>> {
  if (Array.isArray(raw)) return raw;
  if (typeof raw === 'string' && raw.trim()) {
    try {
      const parsed = JSON.parse(raw);
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  }
  return [];
}

function resolveOptionLabel(value: unknown, column: Record<string, any>) {
  const meta = columnOptionsMap.value[column.field];
  const options = meta?.options;
  if (!Array.isArray(options) || !options.length) return undefined;
  const valueKey = meta.valueKey || 'name';
  const labelKey = meta.labelKey || 'content';
  const list = Array.isArray(value) ? value : [value];
  const labels = list.map((v) => {
    const hit = options.find(
      (opt) => opt?.[valueKey] === v || opt?.value === v || opt?.name === v,
    );
    return hit ? (hit[labelKey] ?? hit.label ?? hit.content ?? hit.name) : v;
  });
  const text = labels
    .filter((l) => l !== undefined && l !== null && l !== '')
    .join(', ');
  return text || undefined;
}

function textCellValue(row: Record<string, any>, column: Record<string, any>) {
  const raw = rowField(row, column.field);
  if (raw === '' || raw === undefined || raw === null) return '';
  return resolveOptionLabel(raw, column) ?? raw;
}

function normalizeUploadItems(raw: unknown) {
  if (!raw) return [];
  if (Array.isArray(raw)) return raw;
  if (typeof raw === 'string') {
    const name = raw.split('/').pop() || raw;
    return [{ url: raw, fileUrl: raw, fileName: name }];
  }
  if (typeof raw === 'object') {
    const item = raw as Record<string, any>;
    if (item.url || item.fileUrl) return [item];
  }
  return [];
}

function uploadRowKey(column: Record<string, any>) {
  return column?.params?.uploadProp || column?.field || '';
}

function getUploadItems(row: Record<string, any>, key: string) {
  return normalizeUploadItems(row?.[key]);
}

function getUploadName(item: any) {
  return item?.fileName || '-';
}

function getUploadUrl(item: any) {
  return item?.url || item?.fileUrl || '';
}

const VIDEO_EXT_RE = /\.(mp4|mov|avi|wmv|flv|webm|mkv)(\?|#|$)/i;
const MEDIA_EXT_RE =
  /\.(mp4|mov|avi|wmv|flv|webm|mkv|jpg|jpeg|png|bmp|gif)(\?|#|$)/i;

function isVideoUploadItem(item: any) {
  const mime = `${item?.mimeType || item?.fileType || ''}`.toLowerCase();
  if (mime.startsWith('video/')) return true;
  const url = getUploadUrl(item);
  return url ? VIDEO_EXT_RE.test(url) : false;
}

function isMediaFile(url: string) {
  return MEDIA_EXT_RE.test(url);
}

function openUploadFile(item: any) {
  const url = getUploadUrl(item);
  if (!url) return;
  const processedUrl = formatProcessUrl(url) || '';
  if (isMediaFile(url)) {
    window.open(processedUrl);
    return;
  }
  openViewFilePage(processedUrl);
}

function openPreview(item: any, type: 'uploadImg' | 'uploadVideo') {
  const url = getUploadUrl(item);
  if (!url) return;
  previewType.value = type;
  previewUrl.value = url;
  previewVisible.value = false;
  nextTick(() => {
    previewVisible.value = true;
  });
}

function closePreview() {
  previewVisible.value = false;
  previewUrl.value = '';
}

const route = useRoute();
const dictStore = useDictStore();

const dictInfo = computed(() => dictStore.dictInfo || {});

const currentAppId = ref<number | string | undefined>(
  parseAppIdFromAccountPath(route.path),
);
const activeTaskType = ref('');
const activeProgramId = ref<number | string | undefined>(undefined);

const taskTypeOptions = ref<Array<Record<string, any>>>([]);
const taskStatusOptions = ref<OptionItem[]>([]);

const mergedColumns = reactive<any[]>([]);
const dynamicColumns = ref<any[]>([]);
const uploadColumnTypes = ref<Record<string, string>>({});
const columnOptionsMap = ref<
  Record<
    string,
    {
      labelKey?: string;
      options: Array<Record<string, any>>;
      valueKey?: string;
    }
  >
>({});
const previewVisible = ref(false);
const previewUrl = ref('');
const previewType = ref<'uploadImg' | 'uploadVideo'>('uploadImg');

const viewModalRef = ref<InstanceType<typeof ViewModal>>();
const legacyComponentKeyMap: Record<string, string> = {
  信息同步: 'InfoSynch',
  信息修改: 'InfoEdit',
};

function resolveLegacyComponentKey(taskType?: string) {
  if (!taskType) return '';
  return legacyComponentKeyMap[taskType] || taskType;
}

function isAccountInfoTaskType(taskType?: string) {
  return ['InfoSynch', 'InfoEdit'].includes(
    resolveLegacyComponentKey(taskType),
  );
}

function getLegacyAccountInfoColumns() {
  return [
    {
      field: 'title',
      title: $t('task.taskName'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'deviceNum',
      title: $t('task.deviceId'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'deviceIp',
      title: $t('task.deviceIp'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'deviceAliases',
      title: $t('task.deviceAliases'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'accountName',
      title: $t('task.accountLabel'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'applicationType',
      title: $t('task.appType'),
      minWidth: 120,
      align: 'center',
      showOverflow: 'tooltip',
    },
    {
      field: 'taskStatus',
      title: $t('task.status'),
      minWidth: 120,
      align: 'center',
      slots: { default: 'taskStatus' },
    },
    {
      field: 'executionTimeRange',
      title: $t('task.executionTimeRange'),
      minWidth: 220,
      align: 'center',
      showOverflow: false,
    },
  ];
}

function getLegacyFormOptions(
  statusOptions: OptionItem[] = [],
  options: { accountInfoMode?: boolean } = {},
) {
  const accountInfoMode = !!options.accountInfoMode;
  return {
    collapsed: false,
    commonConfig: { labelWidth: 100 },
    wrapperClass: 'grid-cols-1 md:grid-cols-2 lg:grid-cols-3',
    schema: [
      {
        component: 'Select',
        fieldName: 'taskStatus',
        label: $t('task.status'),
        componentProps: {
          clearable: true,
          filterable: true,
          options: statusOptions.map((item) => ({
            label: item.content,
            value: item.name,
          })),
        },
      },
      {
        component: 'ApiGroupSelect',
        fieldName: 'accGroupId',
        label: $t('task.group'),
        if: !accountInfoMode,
        componentProps: {
          api: () =>
            getSuitePageApi({
              current: 1,
              size: 10000,
            }),
          resultField: 'data.records',
          labelField: 'suiteName',
          valueField: 'id',
          clearable: true,
          filterable: true,
        },
      },
      {
        component: 'Input',
        fieldName: 'deviceIp',
        label: $t('task.deviceIp'),
        componentProps: { clearable: true },
      },
      {
        component: 'Input',
        fieldName: 'title',
        label: $t('task.taskName'),
        componentProps: { clearable: true },
      },
      {
        component: 'Input',
        fieldName: 'accName',
        label: $t('task.accountLabel'),
        if: !accountInfoMode,
        componentProps: { clearable: true },
      },
      {
        component: 'DatePicker',
        fieldName: 'executionTimeRange',
        label: $t('task.executionTime'),
        componentProps: {
          type: 'daterange',
          format: 'YYYY-MM-DD HH:mm:ss',
          valueFormat: 'YYYY-MM-DD HH:mm:ss',
          defaultTime: [
            new Date(2000, 0, 1, 0, 0, 0),
            new Date(2000, 0, 1, 23, 59, 59),
          ],
          onChange: (val: string[] | null) => {
            if (val?.length === 2) {
              const normalized = normalizeExecutionTimeRange(val);
              val[0] = normalized![0]!;
              val[1] = normalized![1]!;
            }
          },
        },
      },
    ],
    showCollapseButton: false,
    submitOnChange: false,
    submitOnEnter: true,
  } as any;
}

const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getLegacyFormOptions([], {
    accountInfoMode: false,
  }),
  showSearchForm: true,
  gridOptions: {
    id: `AccountTaskLog-${currentAppId.value || 'default'}`,
    columns: mergedColumns,
    checkboxConfig: { reserve: true },
    rowConfig: { keyField: 'id' },
    pagerConfig: {
      enabled: true,
      pageSize: 10,
      pageSizes: [10, 20, 50, 100],
      layouts: ['PrevPage', 'JumpNumber', 'NextPage', 'Sizes', 'Total'],
    },
    proxyConfig: {
      response: { result: 'items', total: 'total' },
      ajax: {
        query: async ({ page }, formValues: FormValues) => {
          const { executionTimeRange, ...rest } = formValues;
          const payloadParams = {
            ...rest,
            ...(executionTimeRange?.length
              ? {
                  executionTimeRange:
                    normalizeExecutionTimeRange(executionTimeRange),
                }
              : {}),
            appId: currentAppId.value as any,
            current: page.currentPage,
            programId: activeProgramId.value as any,
            size: page.pageSize,
          } as any;
          const response: any = isAccountInfoTaskType(activeTaskType.value)
            ? await getAccountInfoPageApi(payloadParams)
            : await getTaskPageApi(payloadParams);
          const payload = response?.data || response || {};
          const items = payload.records.map((item) =>
            formatRecordTopLevelKey(item),
          );
          return {
            items,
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

function rebuildColumns() {
  const isAccountInfo = isAccountInfoTaskType(activeTaskType.value);
  const nextColumns = [
    ...(isAccountInfo
      ? []
      : [{ type: 'expand', width: 42, slots: { content: 'taskExpand' } }]),
    { type: 'checkbox', width: 50, align: 'center' },
    ...(isAccountInfo ? getLegacyAccountInfoColumns() : dynamicColumns.value),
    {
      field: 'action',
      title: $t('task.operation'),
      ...(isAccountInfo ? { width: 140 } : { minWidth: 200 }),
      slots: { default: 'action' },
      fixed: 'right',
    },
  ];
  mergedColumns.splice(0, mergedColumns.length, ...nextColumns);
}

function applyFormOptions() {
  const accountInfoMode = isAccountInfoTaskType(activeTaskType.value);
  gridApi.setState({
    formOptions: getLegacyFormOptions(taskStatusOptions.value, {
      accountInfoMode,
    }),
  });
}

async function loadTaskTypeOptions() {
  try {
    const response: any = await postApplicationManagementTypeApi({
      applicationStatus: 0,
      bizTypes: ['DAILY_TASK'],
      id: currentAppId.value,
    });
    const list = response?.data || response || [];
    taskTypeOptions.value = Array.isArray(list) ? list : [];
    if (!activeTaskType.value && taskTypeOptions.value.length) {
      activeTaskType.value = taskTypeOptions.value[0]?.applicationType || '';
      activeProgramId.value = taskTypeOptions.value[0]?.id;
    }
  } catch {
    /* error toasted by interceptor */
  }
}

async function loadDynamicColumns(programId?: number | string) {
  if (isAccountInfoTaskType(activeTaskType.value)) {
    dynamicColumns.value = [];
    uploadColumnTypes.value = {};
    columnOptionsMap.value = {};
    rebuildColumns();
    return;
  }
  if (!programId) {
    dynamicColumns.value = [];
    uploadColumnTypes.value = {};
    columnOptionsMap.value = {};
    rebuildColumns();
    return;
  }
  try {
    const response: any = await getDynamicFormDetailApi(programId);
    const detail = response?.data || response || {};
    const extended = detail?.extendedColumn || [];
    const dedupe = new Set<string>();
    const uploadTypeMap: Record<string, string> = {};
    const optionMap: Record<
      string,
      {
        labelKey?: string;
        options: Array<Record<string, any>>;
        valueKey?: string;
      }
    > = {};
    dynamicColumns.value = (extended || [])
      .filter(
        (item: Record<string, any>) => item?.status === 'enable' && item?.prop,
      )
      .map((item: Record<string, any>) => {
        const field = taskLogColumnField(item.prop);
        if (dedupe.has(field)) return null;
        dedupe.add(field);
        const isUploadType = [
          'uploadImg',
          'uploadVideo',
          'uploadFile',
        ].includes(item.type);
        const isCreateTime = isCreateTimeColumn(item);
        const useTextCell =
          !isUploadType && !isCreateTime && field !== 'taskStatus';
        if (isUploadType) uploadTypeMap[item.prop] = item.type;

        const options = normalizeColumnOptions(item.options);
        if (options.length) {
          optionMap[field] = {
            options,
            valueKey: item.valueKey,
            labelKey: item.labelKey,
          };
        }

        return {
          field,
          align: 'center',
          minWidth: isUploadType ? 280 : isCreateTime ? 180 : 120,
          showOverflow: false,
          ...(isUploadType
            ? {
                params: { uploadProp: item.prop },
                slots: { default: 'uploadCell' },
              }
            : {}),
          ...(useTextCell ? { slots: { default: 'textCell' } } : {}),
          ...(field === 'taskStatus'
            ? { slots: { default: 'taskStatus' } }
            : {}),
          title: item.label,
        };
      })
      .filter((col: Record<string, any> | null) => col != null);
    uploadColumnTypes.value = uploadTypeMap;
    columnOptionsMap.value = optionMap;
    rebuildColumns();
  } catch {
    /* error toasted by interceptor */
  }
}

function syncDictOptions() {
  taskStatusOptions.value = dictInfo.value?.TASK_STATUS?.children || [];
  applyFormOptions();
}

function getStatusEnum(row: Partial<TaskLogRow & TaskRow>) {
  return row.taskStatusEnum || row.taskStatus || '';
}

function getStatusClass(row: Partial<TaskLogRow & TaskRow>) {
  return getStatusEnum(row);
}

function getStatusText(row: Partial<TaskLogRow & TaskRow>) {
  const matched = taskStatusOptions.value.find(
    (item) => item.name === row.taskStatus,
  );
  return matched?.content || row.taskStatus || '';
}

function canCancelRow(row: Partial<TaskLogRow & TaskRow>) {
  return ['IN_EXECUTION', 'IN_QUEUE'].includes(getStatusEnum(row));
}

function canDeleteRow(row: Partial<TaskLogRow & TaskRow>) {
  const status = getStatusEnum(row);
  if (isAccountInfoTaskType(activeTaskType.value)) {
    return ['BE_EXECUTED', 'SUCCESS', 'FAIL', 'CANCEL'].includes(status);
  }
  return !['IN_EXECUTION', 'IN_QUEUE'].includes(status);
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as TaskRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as TaskRow[];
  const rowMap = new Map<number, TaskRow>();
  [...reserve, ...current].forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function reloadMainList() {
  await (gridApi.reload?.() || gridApi.query?.());
}

async function executeTask(
  id: number,
  child: Record<string, any> = {},
): Promise<boolean> {
  try {
    await executeTaskApi({ child, id });
    ElMessage.success($t('task.operationSuccess'));
    await reloadMainList();
    return true;
  } catch {
    /* error toasted by interceptor */
    return false;
  }
}

const childTableRefs = ref<Record<string, any>>({});

function setChildTableRef(taskId: number | string, el: any) {
  if (el) childTableRefs.value[taskId] = el;
  else delete childTableRefs.value[taskId];
}

async function onChildExecuteNow(row: TaskRow, childRow: Record<string, any>) {
  const ok = await executeTask(row.id, childRow);
  if (ok) {
    await childTableRefs.value[row.id]?.reload?.();
  }
}

async function cancelTask(row: TaskRow) {
  try {
    await ElMessageBox.confirm($t('task.confirmCancel'), $t('common.prompt'), {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    });
    const response: any = isAccountInfoTaskType(activeTaskType.value)
      ? await cancelAccountInfoTaskApi({ id: row.id })
      : await cancelTaskApi({ id: row.id });
    ElMessage.success($t('task.operationSuccess'));
    await reloadMainList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteTasks(taskIds: number[]) {
  try {
    const response: any = isAccountInfoTaskType(activeTaskType.value)
      ? await deleteAccountInfoTaskApi({ taskIds })
      : await deleteTaskApi({ taskIds });
    ElMessage.success($t('task.operationSuccess'));
    await reloadMainList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteTask(row: TaskRow) {
  try {
    await ElMessageBox.confirm(
      `${$t('task.confirmDelete')}?`,
      $t('common.prompt'),
      {
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
        type: 'warning',
      },
    );
    await deleteTasks([row.id]);
  } catch {
    /* error toasted by interceptor */
  }
}

async function batchDelete() {
  try {
    const selectedRows = getSelectedRows();
    if (!selectedRows.length) {
      ElMessage.warning($t('task.pleaseSelectTask'));
      return;
    }
    await ElMessageBox.confirm(
      `${$t('task.confirmDelete')}?`,
      $t('common.prompt'),
      {
        cancelButtonText: $t('common.no'),
        confirmButtonText: $t('common.yes'),
        type: 'warning',
      },
    );
    await deleteTasks(selectedRows.map((item) => item.id));
  } catch {
    /* error toasted by interceptor */
  }
}

async function viewTask(row: TaskRow) {
  viewModalRef.value?.open({
    data: row as Record<string, any>,
    programId: activeProgramId.value,
  });
}

async function onTaskTypeTabChange(value: string | number) {
  activeTaskType.value = value ? `${value}` : '';
  const hit = taskTypeOptions.value.find(
    (item) => item.applicationType === activeTaskType.value,
  );
  activeProgramId.value = hit?.id;
  applyFormOptions();
  await loadDynamicColumns(activeProgramId.value);
  await reloadMainList();
}

watch(
  dictInfo,
  () => {
    syncDictOptions();
  },
  { deep: true },
);

async function recalculateLayout() {
  await nextTick();
  gridApi.grid?.recalculate?.();
}

onMounted(async () => {
  await Promise.all([loadTaskTypeOptions()]);
  syncDictOptions();
  await loadDynamicColumns(activeProgramId.value);
  await reloadMainList();
  await recalculateLayout();
});

defineExpose({ recalculateLayout });
</script>

<template>
  <div class="legacy-task-log-wrap">
    <div v-if="taskTypeOptions.length" class="task-type-tabs-wrap">
      <el-tabs
        v-model="activeTaskType"
        @tab-change="onTaskTypeTabChange"
        class="task-type-tabs"
      >
        <el-tab-pane
          v-for="item in taskTypeOptions"
          :key="item.applicationType"
          :name="item.applicationType"
        >
          <template #label>
            <div class="task-type-tab-label">
              <img
                v-if="item.logoPath"
                class="task-type-tab-logo"
                :src="formatProcessUrl(item.logoPath)"
                alt=""
              />
              <span>{{ item.applicationType }}</span>
            </div>
          </template>
        </el-tab-pane>
      </el-tabs>
    </div>

    <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button type="danger" @click="batchDelete">{{
            $t('task.batchDelete')
          }}</el-button>
        </div>
      </template>

      <template #taskStatus="{ row }">
        <span :class="getStatusClass(row)">{{ getStatusText(row) }}</span>
      </template>

      <template #textCell="{ row, column }">
        <span
          class="task-log-cell-ellipsis"
          :title="textCellValue(row, column) || undefined"
        >
          {{ textCellValue(row, column) || '' }}
        </span>
      </template>

      <template #uploadCell="{ row, column }">
        <div class="upload-cell">
          <template v-if="getUploadItems(row, uploadRowKey(column)).length">
            <template
              v-if="uploadColumnTypes[uploadRowKey(column)] === 'uploadImg'"
            >
              <div
                v-for="(item, idx) in getUploadItems(row, uploadRowKey(column))"
                :key="`img-${idx}`"
                class="file-item"
              >
                <video
                  v-if="isVideoUploadItem(item)"
                  class="upload-video"
                  :src="formatProcessUrl(getUploadUrl(item))"
                  controls
                  controlslist="nodownload noplaybackrate"
                  disable-picture-in-picture
                  muted
                  playsinline
                  preload="metadata"
                  @click.stop="openPreview(item, 'uploadVideo')"
                />
                <img
                  v-else
                  class="upload-thumb"
                  :src="formatProcessUrl(getUploadUrl(item))"
                  alt=""
                  @click.stop="openPreview(item, 'uploadImg')"
                />
                <div
                  class="icon-box"
                  @click.stop="
                    openPreview(
                      item,
                      isVideoUploadItem(item) ? 'uploadVideo' : 'uploadImg',
                    )
                  "
                >
                  <el-icon class="icon-eye"><View /></el-icon>
                </div>
              </div>
            </template>
            <template
              v-else-if="
                uploadColumnTypes[uploadRowKey(column)] === 'uploadVideo'
              "
            >
              <div
                v-for="(item, idx) in getUploadItems(row, uploadRowKey(column))"
                :key="`video-${idx}`"
                class="file-item"
              >
                <video
                  class="upload-video"
                  :src="formatProcessUrl(getUploadUrl(item))"
                  controls
                  controlslist="nodownload noplaybackrate"
                  disable-picture-in-picture
                  muted
                  playsinline
                  preload="metadata"
                  @click.stop="openPreview(item, 'uploadVideo')"
                />
                <div
                  class="icon-box"
                  @click.stop="openPreview(item, 'uploadVideo')"
                >
                  <el-icon class="icon-eye"><View /></el-icon>
                </div>
              </div>
            </template>
            <template v-else>
              <el-link
                v-for="(item, idx) in getUploadItems(row, uploadRowKey(column))"
                :key="`file-${idx}`"
                underline="never"
                type="primary"
                class="upload-link"
                @click="openUploadFile(item)"
              >
                {{ getUploadName(item) }}
              </el-link>
            </template>
          </template>
          <span v-else>-</span>
        </div>
      </template>

      <template #taskExpand="{ row }">
        <LegacyTaskLogChildTable
          :ref="(el) => setChildTableRef(row.id, el)"
          :task-id="row.id"
          @execute-now="(childRow) => onChildExecuteNow(row, childRow)"
        />
      </template>

      <template #action="{ row }">
        <div class="task-action-cell">
          <el-button
            v-if="
              !isAccountInfoTaskType(activeTaskType) &&
              row.rpaJobId &&
              ['BE_EXECUTED', 'FAIL', 'CANCEL'].includes(
                row.taskStatusEnum || '',
              )
            "
            class="task-action-btn task-action-btn--primary"
            link
            @click="executeTask(row.id)"
          >
            {{ $t('task.executeNow') }}
          </el-button>
          <el-button
            v-if="canCancelRow(row)"
            class="task-action-btn task-action-btn--danger"
            link
            @click="cancelTask(row)"
          >
            {{ $t('common.cancel') }}
          </el-button>
          <el-button
            v-if="canDeleteRow(row)"
            class="task-action-btn task-action-btn--danger"
            link
            @click="deleteTask(row)"
          >
            {{ $t('common.delete') }}
          </el-button>
          <el-button
            v-if="!isAccountInfoTaskType(activeTaskType)"
            class="task-action-btn task-action-btn--primary"
            link
            @click="viewTask(row)"
          >
            {{ $t('task.view') }}
          </el-button>
        </div>
      </template>
    </Grid>

    <el-dialog
      v-model="previewVisible"
      width="700px"
      append-to-body
      destroy-on-close
      @closed="closePreview"
    >
      <video
        v-if="previewType === 'uploadVideo' && previewUrl"
        :key="previewUrl"
        class="preview-media"
        :src="formatProcessUrl(previewUrl)"
        controls
        controlslist="nodownload noplaybackrate"
        disable-picture-in-picture
        playsinline
      />
      <img
        v-else-if="previewUrl"
        :key="previewUrl"
        class="preview-media"
        :src="formatProcessUrl(previewUrl)"
        alt=""
      />
      <template #footer>
        <el-button @click="closePreview">{{ $t('common.close') }}</el-button>
      </template>
    </el-dialog>

    <ViewModal ref="viewModalRef" />
  </div>
</template>

<style scoped>
.task-type-tabs {
  :deep(.el-tabs__item.is-top) {
    flex-shrink: 0;
  }
}

.legacy-task-log-wrap {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  height: 100%;
  overflow: hidden;
}

.legacy-task-log-wrap > .task-type-tabs-wrap {
  flex-shrink: 0;
}

.legacy-task-log-wrap :deep(.vben-vxe-grid-root) {
  flex: 1;
  min-height: 0;
  max-height: 100%;
  overflow: hidden;
}

.task-type-tabs-wrap {
  margin-bottom: 8px;
}

.task-type-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.task-type-tab-logo {
  width: 16px;
  height: 16px;
  border-radius: 2px;
  object-fit: cover;
}

.toolbar-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
}

.CANCEL {
  color: rgb(0 0 0 / 25%);
}

.SUCCESS {
  color: #52c41a;
}

.FAIL {
  color: #da1e28;
}

.task-action-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.upload-cell {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: center;
  align-items: center;
  width: 100%;
}

.file-item {
  width: 80px;
  height: 80px;
  padding: 8px;
  border: 1px solid #d9d9d9;
  border-radius: 2px;
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
}

.file-item:hover .icon-box {
  opacity: 1;
}

.upload-thumb,
.upload-video {
  max-width: 100%;
  max-height: 100%;
}

.icon-box {
  position: absolute;
  top: 8px;
  left: 8px;
  right: 8px;
  bottom: 8px;
  background-color: rgb(0 0 0 / 50%);
  opacity: 0;
  transition: all 0.3s;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.icon-eye {
  color: rgb(255 255 255 / 85%);
  font-size: 16px;
}

.preview-media {
  width: 100%;
}

.upload-link {
  display: inline-flex;
  justify-content: center;
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  width: 100%;
  text-align: center;
}

.task-log-cell-ellipsis {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: middle;
}

:deep(.task-action-btn--primary.el-button.is-link) {
  color: var(--el-color-primary);
}

:deep(.task-action-btn--danger.el-button.is-link) {
  color: var(--el-color-danger);
}
</style>
