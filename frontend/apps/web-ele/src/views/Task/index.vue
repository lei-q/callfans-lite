<script lang="ts" setup>
import type { TaskPageParams } from '#/api/core/task';
import type { VxeTableGridOptions } from '#/adapter/vxe-table';

import {
  computed,
  nextTick,
  onActivated,
  onBeforeUnmount,
  onDeactivated,
  onMounted,
  ref,
  watch,
} from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { ArrowDown } from '#/components/AppIcon/element-plus';
import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';
import { ElMessage, ElMessageBox } from 'element-plus';
import { formatProcessUrl } from '#/utils/asset-url';
import {
  resolveBlobDownloadResponse,
  triggerBrowserFileDownload,
} from '#/utils/file-download';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { readNoticeQueryIds, useNoticeDeepLinkFilter } from '#/composables/useNoticeDeepLinkFilter';
import {
  batchCancelTaskApi,
  cancelTaskApi,
  deleteTaskApi,
  downloadTaskApi,
  downloadTaskDocumentsApi,
  executeTaskApi,
  getAccountDetailApi,
  getApplicationManagementDuplicateApi,
  getApplicationManagementPageApi,
  getDispatchPageApi,
  getTaskLogPageApi,
  getTaskPageApi,
} from '#/api';
import { useAccountPromotionScrcpyStore, useDictStore } from '#/store';

import {
  getFormOptions,
  type CascaderOption,
  type OptionItem,
  type TaskLogRow,
  type TaskRow,
  useColumns,
} from './task-table-config';
import { openAiBot } from '#/components/AiBot/bot-bus';

import { getTaskLogPageTaskId } from './task-log-nav';
import FailureSummary from './component/FailureSummary.vue';
import Promotion from './component/Promotion/index.vue';
import FeishuExport from './component/FeishuExport/index.vue';
import TaskLogViewer from './component/TaskLogViewer/index.vue';
import TaskDetailDrawer from './component/TaskDetailDrawer/index.vue';

type DictNode = { children?: OptionItem[] };
type FormValues = {
  appIds?: number | number[];
  appTaskType?: Array<[string, string]>;
  deviceIp?: string;
  executionTimeRange?: string[];
  failReason?: string;
  failureCategory?: string;
  groupId?: number;
  projectName?: string;
  taskStatus?: string;
  taskTypeIds?: string | string[];
  title?: string;
  userName?: string;
};

const props = withDefaults(
  defineProps<{
    showTaskTypeTabs?: boolean;
    taskDetail?: boolean;
  }>(),
  {
    showTaskTypeTabs: false,
  },
);

const router = useRouter();
const route = useRoute();
const dictStore = useDictStore();
const scrcpyStore = useAccountPromotionScrcpyStore();
const dictInfo = computed(() => dictStore.dictInfo || {});
const showTaskTypeTabs = computed(() => !!props.showTaskTypeTabs);

/** 矩阵带入的设备；点「选中」后才会带 deviceIds 去搜索 */
const matrixDevices = ref<Array<{ deviceId: string; deviceIp?: string }>>([]);
const matrixFilterActive = ref(false);
/** 矩阵异常任务跳转：默认选中任务 id，搜索传 taskIds；名称仅展示 */
const matrixTaskId = ref<number | string | undefined>();
const matrixTaskName = ref<string | undefined>();

// 进页即带上 taskId，避免表格首查打出全量
const pendingAtSetup = scrcpyStore.pendingMatrixTask;
if (!props.taskDetail && pendingAtSetup?.taskId != null) {
  const pending = scrcpyStore.consumePendingMatrixTask();
  matrixTaskId.value = pending?.taskId;
  matrixTaskName.value = pending?.taskName;
  matrixFilterActive.value = true;
}

const appOptions = ref<OptionItem[]>([]);
const allTaskTypeGroupedData = ref<Record<string, OptionItem[]>>({});
/** 当前「所属项目」筛选：'0'=日常任务，空=全部，其他=项目 id */
const selectedProjectAffiliation = ref('0');

/** 任务类目选项按业务场景编码匹配；历史数据（null/空）按日常任务处理 */
function matchesBizTypes(item: any, bizTypes?: string[]) {
  if (!bizTypes || bizTypes.length === 0) return true;
  const raw = Array.isArray(item?.bizTypes) ? item.bizTypes : [];
  const itemBizTypes = raw.length > 0 ? raw : ['DAILY_TASK'];
  return itemBizTypes.some((type: string) => bizTypes.includes(type));
}

/** 按当前所属项目过滤后的任务类目分组（应用 + 业务场景） */
const filteredTaskTypeGroups = computed<
  Array<{ key: string; list: OptionItem[] }>
>(() => {
  const scope = resolveTaskTypeScope(selectedProjectAffiliation.value);
  return Object.entries(allTaskTypeGroupedData.value)
    .filter(([key]) => !scope.appId || key === scope.appId)
    .map(([key, list]) => ({
      key,
      list: list.filter((item: any) =>
        matchesBizTypes(item, scope.bizTypes),
      ),
    }))
    .filter((group) => group.list.length > 0);
});

const taskTypeOptions = computed<OptionItem[]>(() =>
  filteredTaskTypeGroups.value.flatMap((group) => group.list),
);

const cascaderOptions = computed<CascaderOption[]>(() => {
  return filteredTaskTypeGroups.value.map(({ key, list }) => {
    const app = appOptions.value.find((a) => String(a.id) === key);
    return {
      label: app?.applicationName ?? key,
      value: String(key),
      children: list.map((item: any) => ({
        label: item.applicationType,
        value: String(item.id),
      })),
    };
  });
});
const taskStatusOptions = ref<OptionItem[]>([]);
const activeTaskType = ref('');

const promotionRef = ref<any>();
const detailTask = ref<null | TaskRow>(null);
const detailLoading = ref(false);
const detailView = ref<InstanceType<typeof TaskDetailDrawer>>();
const detailTaskId = computed(() => String(route.params.taskId ?? ''));
/** 飞书导出弹窗 */
const feishuExportVisible = ref(false);
const feishuExportTaskIds = ref<Array<number | string>>([]);
const tableColumns = useColumns(onActionClick);

const noticeFilter = useNoticeDeepLinkFilter<{
  taskName?: string;
  taskStatus?: string;
}>('task');
const failureQuery = ref<TaskPageParams>();
const [Grid, gridApi] = useVbenVxeGrid({
  formOptions: getFormOptions([], [], {}),
  showSearchForm: true,
  gridEvents: {
    // 点击行即打开详情抽屉；按钮、链接、复选框等交互元素不触发
    cellClick: ({ row, $event }: any) => {
      const target = $event?.target as HTMLElement | null;
      if (
        target?.closest(
          'a, button, img, input, .el-checkbox, .el-image, .vxe-cell--checkbox',
        )
      ) {
        return;
      }
      viewTask(row as TaskRow);
    },
  },
  gridOptions: {
    id: 'Task',
    columns: tableColumns,
    checkboxConfig: {
      reserve: true,
    },
    rowConfig: {
      keyField: 'id',
    },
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
          const { appTaskType: _, ...rest } = formValues;

          const cascaderRaw = formValues.appTaskType || [];
          const cascaderValue = Array.isArray(cascaderRaw)
            ? cascaderRaw
            : [];

          failureQuery.value = undefined;
          const request: TaskPageParams = {
            ...rest,
            ...(route.query.noticeTaskStatus === 'FAIL' ? { taskStatus: 'FAIL' } : {}),
            appIds:
              cascaderValue.length > 0
                ? [...new Set(cascaderValue.map(([id]) => id))]
                : undefined,
            taskTypeIds: props.showTaskTypeTabs
              ? activeTaskType.value || undefined
              : cascaderValue.length > 0
                ? cascaderValue.map(([, id]) => id)
                : undefined,
            // 异常任务跳转：只传 taskIds；下一步带设备：传 deviceIds
            deviceIds:
              matrixFilterActive.value && matrixTaskId.value == null
                ? matrixDevices.value.map((d) => d.deviceId).filter(Boolean)
                : undefined,
            taskIds: route.query.noticeTaskIds
              ? readNoticeQueryIds(route.query.noticeTaskIds)
              : matrixFilterActive.value && matrixTaskId.value != null
                ? [matrixTaskId.value]
                : undefined,
            current: page.currentPage,
            size: page.pageSize,
          };
          const response: any = await getTaskPageApi(request);
          failureQuery.value = request;
          const payload = response?.data;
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

function getStatusEnum(row: Partial<TaskLogRow & TaskRow>) {
  if (row.taskStatusEnum) return row.taskStatusEnum;
  const matched = taskStatusOptions.value.find((item) => {
    return item.name === row.taskStatus || item.content === row.taskStatus;
  });
  return matched?.name || row.taskStatus || '';
}

type StatusTagType = 'danger' | 'info' | 'primary' | 'success' | 'warning';

function getStatusTagType(
  row: Partial<TaskLogRow & TaskRow>,
): StatusTagType {
  const status = getStatusEnum(row);
  if (status === 'SUCCESS') return 'success';
  if (status === 'FAIL' || status === 'TIMEOUT') return 'danger';
  if (status === 'IN_EXECUTION') return 'warning';
  if (status === 'IN_QUEUE') return 'primary';
  if (status === 'CANCEL') return 'info';
  if (status === 'NOT_EXECUTED') return 'warning';
  if (status === 'BE_EXECUTED') return 'info';
  return 'info';
}

function applyFormOptions() {
  gridApi.setState({
    formOptions: getFormOptions(
      taskStatusOptions.value,
      cascaderOptions.value,
      {
        handleReset: async () => {
          // 深链筛选已落到表单；重置时必须解除，否则会一直查失败任务
          noticeFilter.value = null;
          if (route.query.noticeTaskStatus || route.query.noticeTaskIds) {
            const query = { ...route.query };
            delete query.noticeTaskStatus;
            delete query.noticeTaskIds;
            delete query.notice_id;
            await router.replace({ query });
          }
          await gridApi.formApi.resetForm();
          const values = await gridApi.formApi.getValues();
          selectedProjectAffiliation.value =
            (values as any)?.projectAffiliation === null ||
            (values as any)?.projectAffiliation === undefined
              ? ''
              : String((values as any).projectAffiliation);
          await gridApi.formApi.setValues({ appTaskType: [] });
          gridApi.formApi.setLatestSubmissionValues(values as any);
          await gridApi.reload(values as any);
        },
        onProjectAffiliationChange: async (value: any) => {
          selectedProjectAffiliation.value =
            value === null || value === undefined ? '' : String(value);
          await gridApi.formApi.setValues({ appTaskType: [] });
        },
      },
    ),
  });
}

/** 项目过滤信息映射：projectId -> { business(业务场景编码), appId(应用ID) } */
const projectMetaMap = ref<
  Record<string, { appId?: string; business?: string }>
>({});

/**
 * 任务类目过滤规则：
 * - 所属项目为 0（日常任务）：只按日常任务过滤，不限应用
 * - 具体项目：按项目应用 + 项目业务场景过滤（缺一不传，不额外限制）
 * - 未选：不过滤
 */
function resolveTaskTypeScope(projectAffiliation: any): {
  appId?: string;
  bizTypes?: string[];
} {
  const affiliation =
    projectAffiliation === null || projectAffiliation === undefined
      ? ''
      : String(projectAffiliation);
  if (!affiliation) return {};
  if (affiliation === '0') return { bizTypes: ['DAILY_TASK'] };
  const meta = projectMetaMap.value[affiliation];
  if (!meta) return {};
  return {
    appId: meta.appId,
    bizTypes: meta.business ? [meta.business] : undefined,
  };
}

async function loadProjectMeta() {
  try {
    const response: any = await getDispatchPageApi({
      current: 1,
      size: 10000,
    });
    const records = response?.data?.records || [];
    projectMetaMap.value = Object.fromEntries(
      records
        .filter((item: any) => item?.projectId)
        .map((item: any) => [
          String(item.projectId),
          {
            appId: item?.appId ? String(item.appId) : undefined,
            business: item?.business ? String(item.business) : undefined,
          },
        ]),
    );
  } catch {
    /* error toasted by interceptor */
  }
}

async function loadAppOptions() {
  try {
    const response: any = await getApplicationManagementPageApi({
      applicationStatus: 0,
      current: 1,
      size: 10000,
    });
    const payload = response?.data;
    appOptions.value = payload.records || [];
  } catch {
    /* error toasted by interceptor */
  }
}

async function loadTaskTypeOptions() {
  try {
    // 一次性加载全部任务类目，业务场景/应用过滤在前端按「所属项目」完成
    const response: any = await getApplicationManagementDuplicateApi({
      applicationStatus: 0,
      current: 1,
      size: 10000,
      systemConfig: 1,
    });
    allTaskTypeGroupedData.value = response?.data || response || {};
  } catch {
    /* error toasted by interceptor */
  }
}

function onTaskTypeTabChange(value: string | number) {
  activeTaskType.value = String(value || '');
}

function syncDictOptions() {
  const dict = dictInfo.value as Record<string, DictNode>;
  taskStatusOptions.value = dict.TASK_STATUS?.children || [];
  if (!taskStatusOptions.value.some((item) => item.name === 'NOT_EXECUTED')) {
    taskStatusOptions.value = [
      ...taskStatusOptions.value,
      { name: 'NOT_EXECUTED', content: '因网络未执行' },
    ];
  }
  applyFormOptions();
}

function getSelectedRows() {
  const grid = (gridApi as any).grid;
  const current = (grid?.getCheckboxRecords?.() || []) as TaskRow[];
  const reserve = (grid?.getCheckboxReserveRecords?.() || []) as TaskRow[];
  const rows = [...reserve, ...current];
  const rowMap = new Map<number, TaskRow>();
  rows.forEach((row) => {
    if (row?.id) rowMap.set(row.id, row);
  });
  return [...rowMap.values()];
}

async function reloadMainList() {
  await (gridApi.reload?.() || gridApi.query?.());
}

function applyIncomingFromMatrix() {
  const pending = scrcpyStore.consumePendingMatrixTask();
  if (!pending?.devices?.length && pending?.taskId == null) return;

  matrixDevices.value = pending.devices?.length ? pending.devices : [];
  matrixTaskId.value = pending.taskId;
  matrixTaskName.value = pending.taskName;
  // 带 taskId：默认选中并用 taskIds 搜索；只带设备：等用户点「选中」
  matrixFilterActive.value = pending.taskId != null;
  if (matrixFilterActive.value) void reloadMainList();
}

/** 点「选中」：用带入的 deviceIds / taskIds 搜索；再点取消该筛选 */
function handleSelectMatrixDevices() {
  if (!matrixDevices.value.length && matrixTaskId.value == null) return;
  matrixFilterActive.value = !matrixFilterActive.value;
  void reloadMainList();
}

function clearMatrixDevices() {
  matrixDevices.value = [];
  matrixTaskId.value = undefined;
  matrixTaskName.value = undefined;
  if (matrixFilterActive.value) {
    matrixFilterActive.value = false;
    void reloadMainList();
  }
}

async function executeTask(
  id: number,
  child: Record<string, any> = {},
  options: { reloadMain?: boolean } = {},
) {
  const { reloadMain = true } = options;
  await executeTaskApi({ child, id });
  ElMessage.success($t('task.operationSuccess'));
  if (reloadMain) {
    await reloadMainList();
  }
}

async function executeTaskFromList(row: TaskRow) {
  // 列表行只有 SystemTask id，/task/perform 需要同时带一条任务日志 child.id
  const response: any = await getTaskLogPageApi({
    current: 1,
    size: 1,
    systemTaskId: row.id,
  });
  const log = response?.data?.records?.[0] ?? response?.records?.[0];
  if (!log?.id) {
    ElMessage.warning($t('task.taskLogNotFound'));
    return;
  }
  await executeTask(row.id, { id: log.id });
}

async function cancelTask(row: TaskRow) {
  await ElMessageBox.confirm($t('task.confirmCancel'), $t('common.prompt'), {
    cancelButtonText: $t('common.no'),
    confirmButtonText: $t('common.yes'),
    type: 'warning',
  });
  try {
    await cancelTaskApi({ id: row.id });
    ElMessage.success($t('task.operationSuccess'));
    await reloadMainList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteTasks(taskIds: number[]) {
  try {
    await deleteTaskApi({ taskIds });
    ElMessage.success($t('task.operationSuccess'));
    await reloadMainList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function deleteTask(row: TaskRow) {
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
}

async function batchDelete() {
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
}

/** 可取消状态（IN_EXECUTION / IN_QUEUE）的展示文案取自 TASK_STATUS 字典，不硬编码文案 */
function getCancellableStatusLabel() {
  return ['IN_EXECUTION', 'IN_QUEUE']
    .map((name) => {
      const matched = taskStatusOptions.value.find(
        (item) => item.name === name,
      );
      return matched?.content || name;
    })
    .join('/');
}

/** 批量取消：仅队列中/执行中的任务可取消，与行内「取消」按钮的展示条件一致 */
async function batchCancel() {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('task.pleaseSelectTask'));
    return;
  }
  const cancellableRows = selectedRows.filter((row) =>
    ['IN_EXECUTION', 'IN_QUEUE'].includes(getStatusEnum(row)),
  );
  if (!cancellableRows.length) {
    ElMessage.warning(
      $t('task.noCancellableTask', { statuses: getCancellableStatusLabel() }),
    );
    return;
  }
  await ElMessageBox.confirm(
    cancellableRows.length === selectedRows.length
      ? $t('task.confirmBatchCancel', { count: cancellableRows.length })
      : $t('task.confirmBatchCancelFiltered', {
          statuses: getCancellableStatusLabel(),
          selected: selectedRows.length,
          count: cancellableRows.length,
        }),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  try {
    const response: any = await batchCancelTaskApi({
      taskIds: cancellableRows.map((item) => item.id),
    });
    const failedCount = Number(response?.data) || 0;
    if (failedCount > 0) {
      ElMessage.warning($t('task.batchCancelPartial', { count: failedCount }));
    } else {
      ElMessage.success($t('task.operationSuccess'));
    }
    await reloadMainList();
  } catch {
    /* error toasted by interceptor */
  }
}

async function exportTasks() {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('task.pleaseSelectTask'));
    return;
  }
  await ElMessageBox.confirm(
    $t('task.confirmBatchExport'),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );
  const response = await downloadTaskApi({
    taskIds: selectedRows.map((item) => item.id),
  });
  const { blob, filename } = resolveBlobDownloadResponse(
    response,
    `task-export-${Date.now()}.xlsx`,
  );
  triggerBrowserFileDownload(
    blob,
    filename || `task-export-${Date.now()}.xlsx`,
  );
  ElMessage.success($t('task.operationSuccess'));
}

// 数据汇总导出
async function exportSummaryTasks() {
  const selectedRows = getSelectedRows();
  if (!selectedRows.length) {
    ElMessage.warning($t('task.pleaseSelectTask'));
    return;
  }
  await ElMessageBox.confirm(
    $t('task.confirmSummaryExport'),
    $t('common.prompt'),
    {
      cancelButtonText: $t('common.no'),
      confirmButtonText: $t('common.yes'),
      type: 'warning',
    },
  );

  const response = await downloadTaskDocumentsApi({
    taskIds: selectedRows.map((item) => item.id),
  });
  const { blob, filename } = resolveBlobDownloadResponse(
    response,
    `task-export-${Date.now()}.xlsx`,
  );
  triggerBrowserFileDownload(
    blob,
    filename || `task-export-${Date.now()}.xlsx`,
  );
  ElMessage.success($t('task.operationSuccess'));
}

/** 数据汇总导出下拉：直接导出 / 导出到飞书文档 */
function handleSummaryExportCommand(command: 'direct' | 'feishu') {
  if (command === 'feishu') {
    const selectedRows = getSelectedRows();
    if (!selectedRows.length) {
      ElMessage.warning($t('task.pleaseSelectTask'));
      return;
    }
    feishuExportTaskIds.value = selectedRows.map((item) => item.id);
    feishuExportVisible.value = true;
    return;
  }
  void exportSummaryTasks();
}

function viewTask(row: TaskRow) {
  return router.push({ name: 'TaskExecutionDetail', params: { taskId: String(row.id) } });
}

async function loadTaskDetail(taskId: string): Promise<null | TaskRow> {
  if (!/^\d+$/.test(taskId)) return null;
  const result = await getTaskPageApi({ current: 1, size: 1, taskIds: [taskId] });
  return result?.data?.records?.find((row: TaskRow) => String(row.id) === taskId) ?? null;
}

if (props.taskDetail) {
  watch(detailTaskId, async (id, _previous, onCleanup) => {
    let current = true;
    onCleanup(() => { current = false; });
    detailTask.value = null;
    detailLoading.value = true;
    try {
      const task = await loadTaskDetail(id);
      if (current) detailTask.value = task;
    } catch {
      // 请求错误由客户端统一提示，详情区显示空状态。
    } finally {
      if (current) detailLoading.value = false;
    }
  }, { immediate: true });
}

function handleDetailEditSchedule(row: TaskLogRow) {
  if (detailTask.value) void editSchedule(detailTask.value, row);
}

async function handleDetailExecuteNow(row: TaskLogRow) {
  const task = detailTask.value;
  if (!task) return;
  const taskId = String(task.id);
  await executeTask(task.id, row, { reloadMain: false });
  if (detailTaskId.value === taskId) {
    await detailView.value?.refreshLogs();
  }
}

async function onActionClick({ code, row }: { code: string; row: TaskRow }) {
  switch (code) {
    case 'execute': {
      await executeTask(row.id);
      break;
    }
    case 'cancel': {
      await cancelTask(row);
      break;
    }
    case 'delete': {
      await deleteTask(row);
      break;
    }
    case 'view': {
      await viewTask(row);
      break;
    }
    default:
      break;
  }
}

/** 点「状态」直接在当前页右侧抽屉里看日志（含执行中的任务：实时刷新） */
const logDrawerVisible = ref(false);
const logDrawerTaskId = ref<number | string>('');
const logDrawerTitle = ref('');

function viewLog(row: TaskLogRow) {
  const taskId = getTaskLogPageTaskId(row);
  if (taskId == null || taskId === '') {
    ElMessage.warning($t('common.noData'));
    return;
  }
  logDrawerTaskId.value = taskId;
  logDrawerTitle.value = `${$t('task.runningLogTitle')} · ${(row as any).deviceIp || ''} ${(row as any).taskStatus || ''}`.trim();
  logDrawerVisible.value = true;
}

/** 「AI 诊断」：打开机器人，按任务 id 让它取详情/日志/设备并给失败结论 */
function diagnoseTask(row: TaskRow) {
  const title = (row as any).title || (row as any).appName || '';
  openAiBot($t('aiBot.diagnosePrompt', { id: row.id, title }));
}

function openLogInNewWindow() {
  const resolved = router.resolve({
    name: 'Tasklog',
    query: { taskId: logDrawerTaskId.value },
  });
  window.open(resolved.href, '_blank');
}

async function editSchedule(parent: TaskRow, row: TaskLogRow) {
  if (!row?.scheduleId) {
    ElMessage.warning($t('task.taskNotLinkedSchedule'));
    return;
  }
  if (!row?.accId) {
    ElMessage.warning($t('task.accountNotExist'));
    return;
  }

  const response: any = await getAccountDetailApi(row.accId);
  const detail = response?.data || {};
  const listRow = { ...parent, ...row } as Record<string, any>;
  if (!listRow.deviceIp && !detail.deviceIp) {
    ElMessage.warning($t('task.deviceBindingError'));
    return;
  }

  const accId = row.accId;

  promotionRef.value?.open({
    accountId: accId,
    accountInfo: {
      ...detail,
      ...listRow,
      accId,
      accountId: accId,
      id: accId,
    },
    parentTaskId: parent.id,
  });
}

watch(
  dictInfo,
  () => {
    if (!props.taskDetail) syncDictOptions();
  },
  { deep: true },
);

watch(
  () => activeTaskType.value,
  (value, oldValue) => {
    if (!showTaskTypeTabs.value || !value || value === oldValue) return;
    void reloadMainList();
  },
);

// 任务类目随「所属项目」变化后，保证当前 tab 仍存在
watch(
  taskTypeOptions,
  (list) => {
    if (!props.showTaskTypeTabs) return;
    const exists = list.some(
      (item) => item.applicationType === activeTaskType.value,
    );
    if (!exists) {
      activeTaskType.value = list[0]?.applicationType || '';
    }
  },
  { immediate: true },
);

// 任务类目联动选项变化后重新应用表单配置（与现有 options 快照机制保持一致）
watch(cascaderOptions, () => {
  applyFormOptions();
});

onMounted(async () => {
  if (props.taskDetail) return;
  await Promise.all([loadAppOptions(), loadProjectMeta()]);
  // 默认筛选「日常任务」(projectAffiliation=0)
  await loadTaskTypeOptions();
  syncDictOptions();
  applyFormOptions();
  await applyNoticeFilter();
  applyIncomingFromMatrix();
});

function onNoticeDeepLink(event: Event) {
  if (props.taskDetail) return;
  const detail = (event as CustomEvent).detail;
  if (detail?.page === 'task' && detail.filter) {
    void applyNoticeFilter(detail.filter);
  }
}
onMounted(() => window.addEventListener('notice:deep-link-filter', onNoticeDeepLink));
onBeforeUnmount(() => window.removeEventListener('notice:deep-link-filter', onNoticeDeepLink));

onActivated(() => {
  if (props.taskDetail) return;
  void applyNoticeFilter();
  applyIncomingFromMatrix();
});

async function filterFailure(failureCategory: string) {
  await gridApi.formApi.setValues({ failureCategory });
  const values = await gridApi.formApi.getValues();
  gridApi.formApi.setLatestSubmissionValues(values);
  await gridApi.reload(values);
}

/** 通知深链筛选落到表单，保证状态下拉可见、重置可清。 */
async function applyNoticeFilter(incoming?: { taskName?: string; taskStatus?: string }) {
  const filter = incoming ?? noticeFilter.value;
  if (!filter) return;
  const values: Record<string, any> = {};
  if (filter.taskStatus) values.taskStatus = filter.taskStatus;
  // 批次卡含多个任务，带 taskStatus 时不再按单个任务名过滤
  if (filter.taskName && !filter.taskStatus) values.title = filter.taskName;
  noticeFilter.value = null;
  if (Object.keys(values).length === 0) return;
  await gridApi.formApi.setValues(values);
  // setValues 只改表单，不更新查询快照；必须同步 latestSubmission 再 reload
  const merged = await gridApi.formApi.getValues();
  gridApi.formApi.setLatestSubmissionValues(merged);
  await gridApi.reload(merged);
}

watch(
  () => scrcpyStore.pendingMatrixTask,
  (pending) => {
    if (props.taskDetail || !pending) return;
    void nextTick(() => applyIncomingFromMatrix());
  },
);

function disposeTaskEmbeddedScrcpy() {
  promotionRef.value?.close?.();
}

onBeforeUnmount(disposeTaskEmbeddedScrcpy);
onDeactivated(disposeTaskEmbeddedScrcpy);
</script>

<template>
  <Page auto-content-height>
    <div v-if="props.taskDetail" v-loading="detailLoading" class="task-detail-page">
      <el-button link type="primary" class="task-detail-back" @click="router.push('/Task')">
        {{ $t('common.back') }}
      </el-button>
      <TaskDetailDrawer
        v-if="detailTask"
        :key="detailTaskId"
        ref="detailView"
        :task="detailTask"
        @edit-schedule="handleDetailEditSchedule"
        @execute-now="handleDetailExecuteNow"
        @view-log="viewLog"
      />
      <el-empty v-else-if="!detailLoading" :description="$t('common.noData')" />
    </div>

    <template v-else>
    <div
      v-if="showTaskTypeTabs && taskTypeOptions.length"
      class="task-type-tabs-wrap"
    >
      <el-tabs v-model="activeTaskType" @tab-change="onTaskTypeTabChange">
        <el-tab-pane
          v-for="item in taskTypeOptions"
          :key="item.applicationType"
          :label="item.applicationType"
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

    <div
      v-if="matrixDevices.length || matrixTaskId != null"
      class="matrix-device-bar"
    >
      <div class="matrix-device-ips">
        <span v-if="matrixTaskId != null" class="matrix-device-ip">
          {{ matrixTaskName || matrixTaskId }}
        </span>
        <template v-else>
          <span
            v-for="item in matrixDevices"
            :key="item.deviceId || item.deviceIp"
            class="matrix-device-ip"
          >
            {{ item.deviceIp || item.deviceId }}
          </span>
        </template>
      </div>
      <el-button size="small" type="primary" @click="handleSelectMatrixDevices">
        {{
          matrixFilterActive ? $t('task.matrixSelected') : $t('common.selected')
        }}
      </el-button>
      <el-button size="small" text @click="clearMatrixDevices">
        {{ $t('common.cancel') }}
      </el-button>
    </div>

    <Grid>
      <template #toolbar-actions>
        <div class="toolbar-actions">
          <el-button type="danger" @click="batchDelete">
            {{ $t('task.batchDelete') }}
          </el-button>
          <el-button type="warning" plain @click="batchCancel">
            {{ $t('task.batchCancel') }}
          </el-button>
          <FailureSummary :query="failureQuery" @filter="filterFailure" />
          <el-tooltip :content="$t('task.exportTip')" placement="top">
            <el-button type="primary" plain @click="exportTasks">
              {{ $t('task.export') }}
            </el-button>
          </el-tooltip>
          <el-tooltip
            :content="$t('task.summaryExportTip')"
            placement="top"
          >
            <el-dropdown trigger="click" class="ml-3">
              <el-button type="primary" plain>
                {{ $t('task.summaryExport') }}
                <el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item
                    @click="handleSummaryExportCommand('direct')"
                  >
                    {{ $t('task.summaryExportDirect') }}
                  </el-dropdown-item>
                  <el-dropdown-item
                    @click="handleSummaryExportCommand('feishu')"
                  >
                    {{ $t('task.summaryExportFeishu') }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </el-tooltip>
        </div>
      </template>

      <template #taskStatus="{ row }">
        <el-tag
          v-if="row.taskStatus"
          :type="getStatusTagType(row)"
          effect="light"
          size="small"
        >
          {{ row.taskStatus }}
        </el-tag>
        <span v-else>-</span>
      </template>

      <template #action="{ row }">
        <div class="task-action-cell">
          <el-button
            v-if="
              row.rpaJobId &&
              ['BE_EXECUTED', 'FAIL', 'CANCEL'].includes(
                row.taskStatusEnum || '',
              )
            "
            class="task-action-btn task-action-btn--primary"
            link
            @click="executeTaskFromList(row)"
          >
            {{ $t('task.executeNow') }}
          </el-button>
          <el-button
            v-if="
              ['IN_EXECUTION', 'IN_QUEUE'].includes(row.taskStatusEnum || '')
            "
            class="task-action-btn task-action-btn--danger"
            link
            @click="cancelTask(row)"
          >
            {{ $t('common.cancel') }}
          </el-button>
          <el-button
            v-if="
              !['IN_EXECUTION', 'IN_QUEUE'].includes(row.taskStatusEnum || '')
            "
            class="task-action-btn task-action-btn--danger"
            link
            @click="deleteTask(row)"
          >
            {{ $t('common.delete') }}
          </el-button>
          <el-button
            v-if="
              ['FAIL', 'TIMEOUT', 'CANCEL', 'NOT_EXECUTED'].includes(
                row.taskStatusEnum || '',
              )
            "
            class="task-action-btn task-action-btn--primary"
            link
            @click="diagnoseTask(row)"
          >
            {{ $t('aiBot.diagnose') }}
          </el-button>
          <el-button
            class="task-action-btn task-action-btn--primary"
            link
            @click="viewTask(row)"
          >
            {{ $t('task.view') }}
          </el-button>
        </div>
      </template>
    </Grid>

    <FeishuExport v-model="feishuExportVisible" :task-ids="feishuExportTaskIds" />

    </template>
    <Promotion ref="promotionRef" />

    <!-- 任务日志抽屉：点状态直接看；执行中的任务每 2 秒刷新新增内容 -->
    <el-drawer
      v-model="logDrawerVisible"
      destroy-on-close
      direction="rtl"
      size="min(900px, 90vw)"
      :title="logDrawerTitle"
    >
      <template #header>
        <div class="task-log-drawer__head">
          <span>{{ logDrawerTitle }}</span>
          <el-button link type="primary" @click="openLogInNewWindow">新窗口打开</el-button>
        </div>
      </template>
      <TaskLogViewer :task-id="logDrawerTaskId" />
    </el-drawer>
  </Page>
</template>

<style scoped>
.task-detail-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 320px;
}

.task-detail-back {
  align-self: flex-start;
  flex-shrink: 0;
  margin: 12px 20px;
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

.matrix-device-bar {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 12px;
  padding: 10px 12px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
}

.matrix-device-ips {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: 8px 16px;
  min-width: 0;
}

.matrix-device-ip {
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.task-action-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

:deep(.task-action-btn--primary.el-button.is-link) {
  color: var(--el-color-primary);
}

:deep(.task-action-btn--danger.el-button.is-link) {
  color: var(--el-color-danger);
}
</style>
