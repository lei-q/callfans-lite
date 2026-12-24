<script setup lang="ts">
import type { AigcSavePayload } from './components/AIGC/index.vue';
import type { TableColumn } from './config';
import type {
  DictOption,
  TextLibrarySearchValues,
} from './text-library-search-config';

import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';
import { useI18n } from 'vue-i18n';

import { Page } from '@vben/common-ui';
import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import { ElMessage, ElMessageBox } from 'element-plus';
import { storeToRefs } from 'pinia';

import { useVbenForm } from '#/adapter/form';
import {
  deleteWcmTextLibraryApi,
  postWcmTextLibraryBatchApi,
  postWcmTextLibraryBatchUpdateApi,
  postWcmTextLibraryPageApi,
  postWcmTextLibraryUpdateApi,
  putWcmTextLibraryCancelApi,
  putWcmTextLibraryModifyApi,
  putWcmTextLibraryStartApi,
} from '#/api';
import {
  ArrowDown,
  ArrowLeft,
  ArrowRight,
  CircleClose,
} from '#/components/AppIcon/element-plus';
import AppIcon from '#/components/AppIcon/index.vue';
import { useDictStore } from '#/store';
import { trailingThrottle } from '#/utils/throttle';

import AIGC from './components/AIGC/index.vue';
import EditableCell from './components/EditableCell/index.vue';
import LocalUpload from './components/LocalUpload/index.vue';
import MaterialLibrary from './components/MaterialLibrary/index.vue';
import ViewFile from './components/ViewFile/index.vue';
import {
  applyColumnStateChange,
  columnToFieldProp,
  DEFAULT_COLUMN_STATE,
  EDITABLE_LIST,
  fieldPropToColumn,
  getColumnsTable,
  isColumnFieldDisabled,
  normalizeTextLibraryRow,
  parseColumnState,
} from './config';
import { getFormOptions } from './text-library-search-config';

const { locale } = useI18n();
const dictStore = useDictStore();
const { dictInfo } = storeToRefs(dictStore);

const tableRef = ref();
const tableWrapperRef = ref<HTMLElement>();
const localUploadRef = ref<InstanceType<typeof LocalUpload>>();
const materialLibraryRef = ref<InstanceType<typeof MaterialLibrary>>();
const aigcRef = ref<InstanceType<typeof AIGC>>();
const viewFileRef = ref<InstanceType<typeof ViewFile>>();

const columnsTable = ref<TableColumn[]>([]);
const taskStatusEnum = ref<DictOption[]>([]);
const taskStatus = ref<DictOption[]>([]);
const searchForm = reactive<Record<string, any>>({});

const [SearchForm, searchFormApi] = useVbenForm({
  ...getFormOptions(),
  showDefaultActions: true,
  handleSubmit: () => {
    void handleSearch();
  },
  handleReset: async () => {
    await searchFormApi.resetForm();
    Object.keys(searchForm).forEach((key) => {
      searchForm[key] = undefined;
    });
    await handleSearch();
  },
});

const loading = ref(false);
const tableData = ref<Record<string, any>[]>([]);
const selectedRowKeys = ref<Array<number | string>>([]);
const selectedRows = ref<Record<string, any>[]>([]);
const sorter = ref<Array<{ asc: boolean; column: string }>>([]);

const pagination = reactive({
  current: 1,
  pageSize: 10,
  total: 0,
});

const record = ref<Record<string, any>>({});
const showContextMenu = ref(false);
const menuPosition = reactive({ x: 0, y: 0 });
const selectedRecord = ref<null | Record<string, any>>(null);
const selectedColumn = ref('');

const selectColumn = ref<string[]>([]);
const selectedKeys = ref<string[]>([]);
const selecteds = ref<Record<string, any>[]>([]);
const autoRefreshTimer = ref<null | ReturnType<typeof setTimeout>>(null);
/** page 接口常不带全量 columnState，缓存各行走 update 后的状态（与旧项目行内就地改 columnState 一致） */
const columnStateOverrides = ref<Map<string, Record<string, any>>>(new Map());

const restrictedColumns = new Set(['state', 'taskRef', 'themeSettings']);

const longPressState = reactive({
  isPressing: false,
  startRow: -1,
  startCol: -1,
  startColumn: '',
  isRestricted: false,
  timer: null as null | ReturnType<typeof setTimeout>,
});

const columnNames = computed(() =>
  columnsTable.value.map((el) =>
    el.dataIndex === 'textTitle' ? 'title' : el.dataIndex,
  ),
);

const isShowPopover = computed(() => {
  const arr = selecteds.value;
  if (!arr?.length) return true;
  return arr.every((item) => item.themeSettings === arr[0]?.themeSettings);
});

const isOptionCol = computed(() => {
  if (selectColumn.value.length > 0) {
    return !(
      selectColumn.value.length === 1 && selectColumn.value[0] === 'taskRef'
    );
  }
  return true;
});

const propSelectedKeys = computed(() => {
  if (!isOptionCol.value) return selectedKeys.value;
  return [];
});

function camelToSnake(str: string) {
  return str.replaceAll(/([A-Z])/g, '_$1').toLowerCase();
}

function syncTableColumns() {
  columnsTable.value = getColumnsTable();
}

function applySearchFormOptions() {
  const opts = getFormOptions(taskStatusEnum.value, taskStatus.value);
  searchFormApi.setState({
    schema: opts.schema,
    submitButtonOptions: opts.submitButtonOptions,
    resetButtonOptions: opts.resetButtonOptions,
  });
}

function updateStatusOptions() {
  const dict = dictInfo.value as Record<string, { children?: DictOption[] }>;
  taskStatusEnum.value = dict.TASK_STATUS?.children || [];
  taskStatus.value = dict.TEXT_LIB_STATE?.children || [];
}

async function syncSearchFormValues() {
  const values = (await searchFormApi.getValues()) as TextLibrarySearchValues;
  Object.keys(searchForm).forEach((key) => {
    searchForm[key] = undefined;
  });
  Object.assign(searchForm, values);
  const range = values.generationTimeRange;
  if (!range || !Array.isArray(range) || range.length === 0) {
    searchForm.generationTimeRange = null;
    return;
  }
  searchForm.generationTimeRange = [
    `${dayjs(range[0]).format('YYYY-MM-DD')} 00:00:00`,
    `${dayjs(range[1]).format('YYYY-MM-DD')} 23:59:59`,
  ];
}

function formatText(row: Record<string, any>, prop: string) {
  const dicObj: Record<string, DictOption[]> = {
    execState: taskStatusEnum.value,
    state: taskStatus.value,
  };
  const text = dicObj[prop]?.find((el) => el.name === row[prop])?.content;
  return text || '';
}

function onSelectionChange(rows: Record<string, any>[]) {
  selectedRows.value = rows;
  selectedRowKeys.value = rows
    .map((r) => r.id)
    .filter((id) => id !== '' && id != null);
}

function resetSelection() {
  tableRef.value?.clearSelection?.();
  selectedRowKeys.value = [];
  selectedRows.value = [];
}

function uncheckEvent() {
  selectColumn.value = [];
  selectedKeys.value = [];
  selecteds.value = [];
}

function tableHttpAfter(list: Record<string, any>[]) {
  const needRefresh = list.some((item) =>
    ['IN_EXECUTION', 'IN_QUEUE'].includes(item?.execState),
  );
  if (needRefresh) {
    resetAutoRefreshTimer();
  } else {
    clearAutoRefreshTimer();
  }
}

function resetAutoRefreshTimer() {
  clearAutoRefreshTimer();
  autoRefreshTimer.value = setTimeout(() => {
    getPageList('getPageList');
  }, 60_000);
}

function clearAutoRefreshTimer() {
  if (autoRefreshTimer.value) {
    clearTimeout(autoRefreshTimer.value);
    autoRefreshTimer.value = null;
  }
}

async function fetchPageList(extra: Record<string, any> = {}) {
  try {
    loading.value = true;
    const data = {
      ...searchForm,
      ...extra,
      isEnd: false,
      orders: sorter.value.length > 0 ? sorter.value : null,
      current: pagination.current,
      size: pagination.pageSize,
    };
    const response: any = await postWcmTextLibraryPageApi(data);
    const payload = response?.data ?? response ?? {};
    const list = applyColumnStateOverridesToList(
      (payload.records || []).map((row: Record<string, any>) =>
        normalizeTextLibraryRow({ ...row }),
      ),
    );
    pagination.total = payload.total || 0;
    tableHttpAfter(list);
    tableData.value = list;
    if (pagination.current !== 1 && list.length === 0) {
      pagination.current = 1;
      await fetchPageList(extra);
    }
  } catch (error) {
    console.log(error);
    tableData.value = [];
  } finally {
    loading.value = false;
  }
}

const getPageList = trailingThrottle(async (type?: string) => {
  if (type === 'init') {
    uncheckEvent();
    pagination.current = 1;
    await fetchPageList();
  } else {
    resetSelection();
    await fetchPageList();
  }
}, 100);

async function handleSearch() {
  await syncSearchFormValues();
  resetSelection();
  pagination.current = 1;
  uncheckEvent();
  fetchPageList();
}

function handlePageChange(page: number) {
  pagination.current = page;
  fetchPageList();
}

function handleSizeChange(size: number) {
  pagination.pageSize = size;
  pagination.current = 1;
  fetchPageList();
}

function handleSortChange({
  prop,
  order,
}: {
  column: unknown;
  order: 'ascending' | 'descending' | null;
  prop: string;
}) {
  sorter.value =
    prop && order
      ? [
          {
            column: camelToSnake(prop),
            asc: order === 'ascending',
          },
        ]
      : [];
  fetchPageList();
}

async function delAllFn() {
  try {
    if (!selectedRowKeys.value?.length) {
      await ElMessageBox.alert(
        $t('textLibrary.pleaseSelectCopy'),
        $t('common.tip'),
        { type: 'warning' },
      );
      return;
    }
    await ElMessageBox.confirm(
      $t('textLibrary.confirmDeleteCopy'),
      $t('common.tip'),
      {
        type: 'warning',
        confirmButtonText: $t('common.yes'),
        cancelButtonText: $t('common.no'),
        confirmButtonClass: 'el-button--danger',
      },
    );
    const res = await deleteWcmTextLibraryApi({
      textIds: selectedRowKeys.value,
    });
    ElMessage.success($t('common.operationSuccess'));
    getPageList();
  } catch (error) {
    console.log(error);
  }
}

async function handleAdd() {
  try {
    const isAdd = tableData.value.some((item) => !item.id);
    if (isAdd) {
      ElMessage.warning($t('textLibrary.rowAlreadyExists'));
      return;
    }
    const params = {
      id: '',
      themeSettings: 'L',
      execState: 'BE_EXECUTED',
      state: 'DISABLED',
      columnState: { ...DEFAULT_COLUMN_STATE },
    };
    tableData.value =
      tableData.value.length === pagination.pageSize
        ? [params, ...tableData.value.slice(0, -1)]
        : [params, ...tableData.value];
    pagination.total += 1;
  } catch (error) {
    console.log(error);
  }
}

function opClick(
  row: Record<string, any>,
  type: 'AIGC' | 'LocalUpload' | 'MaterialLibrary',
) {
  record.value = row;
  if (type === 'LocalUpload') localUploadRef.value?.open();
  else if (type === 'MaterialLibrary') materialLibraryRef.value?.open();
  else aigcRef.value?.open();
}

async function changeUploadAll(list: string[], source: string) {
  try {
    const data = {
      textLibs: selectedKeys.value.map((el, index) => ({
        textId: el.split('_')[0],
        filePath: list[index],
      })),
      source,
    };
    const res = await postWcmTextLibraryBatchApi(data);
    uncheckEvent();
    getPageList('getPageList');
  } catch (error) {
    console.log(error);
  }
}

function normalizeAigcComponentParam(componentParam: unknown): unknown[] {
  if (!componentParam) return [];
  if (Array.isArray(componentParam)) return componentParam;
  if (typeof componentParam === 'object') {
    const data = componentParam as Record<string, unknown>;
    if (Array.isArray(data.assembles)) return data.assembles;
    if (Array.isArray(data.cells)) return data.cells;
  }
  return [];
}

async function saveTextLibraryRowImmediate(row: Record<string, any>) {
  const data = { ...row, textId: row.id };
  delete data.id;
  const res: any = await postWcmTextLibraryUpdateApi(data);
  if (res?.data !== undefined && res?.data !== null) {
    row.id = res.data;
  }
}

async function saveAigc(payload: AigcSavePayload) {
  const cells = normalizeAigcComponentParam(payload.componentParam);
  const aigcIdValue = payload.aigcId ?? '';

  if (payload.batchKeys && payload.batchKeys.length > 1) {
    await Promise.all(
      payload.batchKeys.map(async (key) => {
        const textId = key.split('_')[0];
        const row = tableData.value.find((el) => String(el.id) === textId);
        if (!row) return;
        row.source = 'AIGC';
        row.aigcId = aigcIdValue;
        row.componentParam = cells;
        await saveTextLibraryRowImmediate(row);
      }),
    );
    uncheckEvent();
  } else {
    record.value.source = 'AIGC';
    record.value.aigcId = aigcIdValue;
    record.value.componentParam = cells;
    const index = tableData.value.findIndex((el) => el.id === record.value.id);
    if (index !== -1) {
      tableData.value[index]!.source = 'AIGC';
      tableData.value[index]!.aigcId = aigcIdValue;
      tableData.value[index]!.componentParam = cells;
    }
    await saveTextLibraryRowImmediate(record.value);
  }
  resetSelection();
  await fetchPageList();
}

function changeUpload(val: unknown, source: string) {
  record.value.source = source;
  if (
    source === 'AIGC' &&
    val &&
    typeof val === 'object' &&
    (val as Record<string, any>).aigcId !== undefined &&
    (val as Record<string, any>).componentParam !== undefined
  ) {
    const payload = val as Record<string, any>;
    record.value.componentParam = normalizeAigcComponentParam(
      payload.componentParam,
    );
    record.value.aigcId = payload.aigcId || '';
    if (payload.suiteName) record.value.suiteName = payload.suiteName;
    void saveTextLibraryRowImmediate(record.value).then(() => {
      getPageList('getPageList');
    });
  } else {
    updateCell('taskRef', val, null, source);
  }
}

function changeThemeSettings(val: string, row: Record<string, any>) {
  if (['IN_EXECUTION', 'IN_QUEUE'].includes(row.execState)) {
    const statusText =
      row.execState === 'IN_EXECUTION'
        ? $t('textLibrary.recordExecuting')
        : $t('textLibrary.recordQueued');
    ElMessage.warning($t('textLibrary.recordLocked', { state: statusText }));
    return;
  }
  row.themeSettings = val;
  editThemeSettings(val, row);
}

const editThemeSettings = trailingThrottle(
  (val: string, row: Record<string, any>) => {
    row.source = '';
    row.aigcId = '';
    if (selectedKeys.value.includes(`${row.id}_themeSettings`)) {
      batchFn({ value: val, type: 'edit' });
    } else {
      updateCell('themeSettings', val, row);
      uncheckEvent();
    }
  },
  100,
);

function editableCellFocus(key: string, row: Record<string, any>) {
  if (!selectedKeys.value.includes(`${row.id}_${key}`)) {
    uncheckEvent();
  }
}

function updateCell(
  key: string,
  value: unknown,
  row: null | Record<string, any> = null,
  source = '',
) {
  const target = row || record.value;
  const index = tableData.value.findIndex((el) => el.id === target.id);
  if (index === -1) return;

  let prop = key === 'textTitle' ? 'title' : key;
  if (prop === 'taskRef' && source === 'AIGC') {
    prop = 'aigcId';
  }
  tableData.value[index][prop] = value;
  if (source) {
    tableData.value[index].source = source;
  }
  updateCellHttp(tableData.value[index]);
}

const updateCellHttp = trailingThrottle(async (row: Record<string, any>) => {
  try {
    const data = { ...row, textId: row.id };
    delete data.id;
    const res: any = await postWcmTextLibraryUpdateApi(data);
    row.id = res?.data ?? res;
  } catch (error) {
    console.log(error);
  }
}, 100);

function closeMenu() {
  showContextMenu.value = false;
}

function handleExecute(type = 'execute') {
  const scope = type === 'executeAll' ? $t('textLibrary.batchPrefix') : '';
  const action = `${scope}${$t('wcm.execute')}`.trim();
  const title = $t('wcm.confirmAction', { action });
  const textList =
    type === 'executeAll' ? selectedRows.value : [selectedRecord.value!];
  const textIds = textList.map((el) => el.id);

  if (type === 'executeAll') {
    if (!selectedRows.value?.length) {
      ElMessageBox.alert($t('textLibrary.pleaseSelectCopy'), $t('common.tip'), {
        type: 'warning',
      });
      return;
    }
    const hasMissingAssociation = selectedRows.value.some(
      (item) => item.themeSettings === 'R' && !item.taskRef?.length,
    );
    if (hasMissingAssociation) {
      ElMessageBox.alert(
        $t('textLibrary.pleaseSelectAssociation'),
        $t('common.tip'),
        {
          type: 'warning',
        },
      );
      return;
    }
  } else {
    const row = selectedRecord.value!;
    if (row.state === 'DISABLED') {
      ElMessage.warning($t('textLibrary.recordDisabled'));
      return;
    }
    if (row.themeSettings === 'R' && !row.taskRef?.length) {
      ElMessageBox.alert(
        $t('textLibrary.pleaseSelectAssociation'),
        $t('common.tip'),
        {
          type: 'warning',
        },
      );
      return;
    }
  }

  ElMessageBox.confirm(title, $t('common.tip'), {
    confirmButtonText: $t('common.yes'),
    cancelButtonText: $t('common.no'),
  })
    .then(async () => {
      const res: any = await putWcmTextLibraryStartApi({ textIds });
      await getPageList('getPageList');
      ElMessage.success(res.msg || $t('common.operationSuccess'));
    })
    .catch(() => {});
}

function handleExecuteCancel() {
  ElMessageBox.confirm(
    $t('textLibrary.confirmCancelExecute'),
    $t('common.tip'),
    {
      type: 'warning',
      confirmButtonText: $t('common.yes'),
      cancelButtonText: $t('common.no'),
      confirmButtonClass: 'el-button--danger',
    },
  )
    .then(async () => {
      const res: any = await putWcmTextLibraryCancelApi({
        textIds: [selectedRecord.value!.id],
      });
      await getPageList('getPageList');
      ElMessage.success($t('common.operationSuccess'));
    })
    .catch(() => {});
}

function getRowColumnStateBase(row: Record<string, any>) {
  const id = String(row.id);
  const cached = columnStateOverrides.value.get(id);
  return {
    ...DEFAULT_COLUMN_STATE,
    ...parseColumnState(row.columnState),
    ...cached,
  };
}

function syncColumnStateOverride(
  rowId: number | string,
  columnState: Record<string, any>,
) {
  const next = new Map(columnStateOverrides.value);
  next.set(String(rowId), { ...columnState });
  columnStateOverrides.value = next;
}

function applyColumnStateOverridesToList(list: Record<string, any>[]) {
  return list.map((row) => {
    const cached = columnStateOverrides.value.get(String(row.id));
    if (!cached) return row;
    return {
      ...row,
      columnState: {
        ...DEFAULT_COLUMN_STATE,
        ...parseColumnState(row.columnState),
        ...cached,
      },
    };
  });
}

async function statusEvent(type: string) {
  try {
    const column = selectedColumn.value;
    const record = selectedRecord.value;
    if (!record?.id || !column) return;

    const tableRow =
      tableData.value.find((r) => String(r.id) === String(record.id)) ?? record;

    const columnState = applyColumnStateChange(
      getRowColumnStateBase(tableRow),
      column,
      type,
    );

    tableRow.columnState = columnState;
    syncColumnStateOverride(tableRow.id, columnState);

    const data: Record<string, any> = {
      ...tableRow,
      textId: tableRow.id,
      columnState,
    };
    delete data.id;

    const res: any = await postWcmTextLibraryUpdateApi(data);

    showContextMenu.value = false;
    await nextTick();
    await fetchPageList();
  } catch (error) {
    console.log(error);
  }
}

function statusBatchEvent(libState: string, type: string) {
  const scope = type === 'all' ? $t('textLibrary.batchPrefix') : '';
  const action =
    libState === 'DISABLED' ? $t('common.disable') : $t('common.enable');
  const title = $t('wcm.confirmAction', { action: `${scope}${action}`.trim() });
  const textIds =
    type === 'all' ? selectedRowKeys.value : [selectedRecord.value!.id];

  if (!textIds?.length) {
    ElMessageBox.alert($t('textLibrary.pleaseSelectCopy'), $t('common.tip'), {
      type: 'warning',
    });
    return;
  }

  ElMessageBox.confirm(title, $t('common.tip'), {
    type: libState === 'DISABLED' ? 'warning' : 'info',
    confirmButtonText: $t('common.yes'),
    cancelButtonText: $t('common.no'),
  })
    .then(async () => {
      const res: any = await putWcmTextLibraryModifyApi({ textIds, libState });
      await getPageList('getPageList');
      ElMessage.success($t('common.operationSuccess'));
      showContextMenu.value = false;
    })
    .catch(() => {});
}

function handleContextMenu(event: MouseEvent) {
  event.preventDefault();
  uncheckEvent();
  const target = (event.target as HTMLElement).closest('[data-column]');
  if (!target) return;
  const columnKey = (target as HTMLElement).dataset.column || '';
  const rowKey = (target as HTMLElement).dataset.rowKey || '';
  const row = tableData.value.find((item) => String(item.id) === rowKey);
  if (!row) return;
  selectedRecord.value = row;
  selectedColumn.value = columnKey;
  menuPosition.x = event.clientX;
  menuPosition.y = event.clientY;
  showContextMenu.value = true;
}

function viewFile(row: Record<string, any> = {}) {
  if (selectedKeys.value.length < 2) {
    viewFileRef.value?.open(row);
  }
}

function delFile(row: Record<string, any> = {}) {
  ElMessageBox.confirm(
    $t('textLibrary.confirmDeleteAssociation'),
    $t('common.tip'),
    {
      type: 'warning',
      confirmButtonText: $t('common.yes'),
      cancelButtonText: $t('common.no'),
      confirmButtonClass: 'el-button--danger',
    },
  )
    .then(() => {
      record.value = row;
      changeUpload('', '');
    })
    .catch(() => {});
}

function getColumnFromEvent(e: MouseEvent) {
  const target = (e.target as HTMLElement).closest('[data-column]');
  return target?.getAttribute('data-column') || '';
}

function findNearestValidCol(startCol: number, currentCol: number) {
  const step = currentCol > startCol ? 1 : -1;
  let validCol = startCol;
  for (let i = startCol; i !== currentCol + step; i += step) {
    const colName = columnNames.value[i];
    if (colName && !restrictedColumns.has(colName)) {
      validCol = i;
    } else {
      break;
    }
  }
  return validCol;
}

function validateColumnRange(startCol: number, currentCol: number) {
  const minCol = Math.min(startCol, currentCol);
  const maxCol = Math.max(startCol, currentCol);
  for (let i = minCol; i <= maxCol; i++) {
    if (restrictedColumns.has(columnNames.value[i] || '')) {
      return findNearestValidCol(startCol, currentCol);
    }
  }
  return currentCol;
}

function processRestrictedColumn(
  row: Record<string, any>,
  colIndex: number,
  results: {
    columns: Set<string>;
    ids: string[];
    records: Record<string, any>[];
  },
) {
  const colName = columnNames.value[colIndex];
  if (!colName) return;
  const key = `${row.id}_${colName}`;
  results.ids.push(key);
  results.records.push({ ...row, colKey: colName });
  results.columns.add(colName);
}

function processNormalColumns(
  row: Record<string, any>,
  colStart: number,
  colEnd: number,
  results: {
    columns: Set<string>;
    ids: string[];
    records: Record<string, any>[];
  },
) {
  for (let colIdx = colStart; colIdx <= colEnd; colIdx++) {
    const colName = columnNames.value[colIdx];
    if (!colName || restrictedColumns.has(colName)) continue;
    const key = `${row.id}_${colName}`;
    results.ids.push(key);
    results.records.push({ ...row, colKey: colName });
    results.columns.add(colName);
  }
}

function calculateSelection(
  startRow: number,
  endRow: number,
  startCol: number,
  endCol: number,
  isRestricted: boolean,
) {
  const results = {
    ids: [] as string[],
    records: [] as Record<string, any>[],
    columns: new Set<string>(),
  };
  const excludeStates = new Set(['IN_EXECUTION', 'IN_QUEUE']);
  const colStart = Math.min(startCol, endCol);
  const colEnd = Math.max(startCol, endCol);

  for (let rowIdx = startRow; rowIdx <= endRow; rowIdx++) {
    const row = tableData.value[rowIdx];
    if (!row || excludeStates.has(row.execState)) continue;
    if (isRestricted) {
      processRestrictedColumn(row, startCol, results);
    } else {
      processNormalColumns(row, colStart, colEnd, results);
    }
  }

  return {
    ids: results.ids,
    records: results.records,
    columns: [...results.columns],
  };
}

function updateSelection(currentRow: number, currentCol: number) {
  const { startRow, startCol, isRestricted } = longPressState;
  let endCol = currentCol;
  if (!isRestricted) {
    endCol = validateColumnRange(startCol, currentCol);
  }
  const endRow = Math.max(0, Math.min(currentRow, tableData.value.length - 1));
  const selected = calculateSelection(
    Math.min(startRow, endRow),
    Math.max(startRow, endRow),
    startCol,
    endCol,
    isRestricted,
  );
  selectedKeys.value = selected.ids;
  selecteds.value = selected.records;
  selectColumn.value = selected.columns;
}

function handleMouseDown(
  e: MouseEvent,
  rowIndex: number,
  dataColIndex: number,
) {
  if (e.button !== 0) return;
  const startColumn = getColumnFromEvent(e);
  const isRestrictedStart = restrictedColumns.has(startColumn);
  if (longPressState.timer) clearTimeout(longPressState.timer);
  longPressState.isPressing = false;
  longPressState.startRow = rowIndex;
  longPressState.startCol = dataColIndex;
  longPressState.startColumn = startColumn;
  longPressState.isRestricted = isRestrictedStart;
  longPressState.timer = setTimeout(() => {
    longPressState.isPressing = true;
    updateSelection(rowIndex, dataColIndex);
  }, 200);
}

function handleMouseMove(
  e: MouseEvent,
  rowIndex: number,
  dataColIndex: number,
) {
  if (!longPressState.isPressing) return;
  const currentColumn = getColumnFromEvent(e);
  const isRestrictedCurrent = restrictedColumns.has(currentColumn);
  let finalColIndex = dataColIndex;
  if (longPressState.isRestricted) {
    finalColIndex = longPressState.startCol;
  } else if (isRestrictedCurrent) {
    finalColIndex = findNearestValidCol(longPressState.startCol, dataColIndex);
  }
  updateSelection(rowIndex, finalColIndex);
}

function handleMouseUp() {
  if (longPressState.timer) clearTimeout(longPressState.timer);
  longPressState.isPressing = false;
  longPressState.timer = null;
}

function batchFn({ value, type }: { type: string; value: unknown }) {
  let num = 0;
  const rowMap: Record<string, string[]> = {};
  selectedKeys.value.forEach((el) => {
    const params = el.split('_');
    if (rowMap[params[0]]) {
      rowMap[params[0]].push(params[1]);
    } else {
      rowMap[params[0]] = [params[1]];
    }
  });

  const updateRow: Record<string, any>[] = [];
  tableData.value.forEach((row) => {
    if (!rowMap[row.id]) return;
    rowMap[row.id].forEach((colKey) => {
      if (type === 'edit') {
        row[colKey] = value;
        if (colKey === 'title') {
          row.textTitle = value;
        } else if (colKey === 'themeSettings') {
          row.source = '';
          row.aigcId = '';
        }
      } else {
        const values = value as unknown[];
        row[colKey] = values[num];
        num += 1;
        if (colKey === 'title') {
          row.textTitle = values[num];
          num += 1;
        }
      }
    });
    updateRow.push(row);
  });

  nextTick(() => {
    bathUpdate(updateRow);
  });
}

async function bathUpdate(updateRow: Record<string, any>[]) {
  try {
    const batchDtos = updateRow.map((el) => {
      const tempObj = { ...el, textId: el.id };
      delete tempObj.id;
      return tempObj;
    });
    const res: any = await postWcmTextLibraryBatchUpdateApi({ batchDtos });
    getPageList('getPageList');
    ElMessage.success($t('common.operationSuccess'));
    uncheckEvent();
  } catch (error) {
    console.log(error);
  }
}

function getCellDataColumn(dataIndex: string) {
  return dataIndex === 'textTitle' ? 'title' : dataIndex;
}

function getColumnFieldState(row: null | Record<string, any>, column: string) {
  if (!row || !column) return 'ENABLE';
  return isColumnFieldDisabled(row.columnState, column) ? 'DISABLED' : 'ENABLE';
}

function getSelectedClass(record: Record<string, any>, dataIndex: string) {
  const col = getCellDataColumn(dataIndex);
  return selectedKeys.value.includes(`${record.id}_${col}`)
    ? 'selected_row'
    : '';
}

function isEditableColumn(dataIndex: string) {
  return (EDITABLE_LIST as readonly string[]).includes(dataIndex);
}

async function onAigcUpdateCellAll(list: Array<Record<string, any>>) {
  const keys =
    propSelectedKeys.value.length > 0
      ? propSelectedKeys.value
      : selectedKeys.value;
  try {
    await Promise.all(
      keys.map(async (key, index) => {
        const textId = key.split('_')[0];
        const row = tableData.value.find((el) => String(el.id) === textId);
        const item = list[index];
        if (!row || !item) return;
        row.source = 'AIGC';
        row.aigcId = item.aigcId ?? '';
        row.componentParam = normalizeAigcComponentParam(item.componentParam);
        await saveTextLibraryRowImmediate(row);
      }),
    );
    uncheckEvent();
    resetSelection();
    await fetchPageList();
  } catch (error) {
    console.log(error);
  }
}

watch(
  () => dictInfo.value,
  () => {
    updateStatusOptions();
    applySearchFormOptions();
  },
  { deep: true },
);

// 语言切换后 BasicLayout 会 tabbar.refresh 重挂载本页，onMounted 会拉列表；此处只更新文案，避免与 remount 重复请求 page
watch(locale, () => {
  updateStatusOptions();
  syncTableColumns();
  applySearchFormOptions();
});

onMounted(() => {
  updateStatusOptions();
  applySearchFormOptions();
  syncTableColumns();
  getPageList('init');
  document.addEventListener('click', closeMenu);
  tableWrapperRef.value?.addEventListener('contextmenu', handleContextMenu);
});

onBeforeUnmount(() => {
  clearAutoRefreshTimer();
  document.removeEventListener('click', closeMenu);
  tableWrapperRef.value?.removeEventListener('contextmenu', handleContextMenu);
});
</script>

<template>
  <Page auto-content-height>
    <div class="TextLibrary_box">
      <div class="text-library-search">
        <SearchForm />
      </div>

      <div class="btnlist">
        <el-button type="primary" @click="handleAdd()">
          {{ $t('common.add') }}
        </el-button>
        <el-button type="success" @click="statusBatchEvent('ENABLE', 'all')">
          {{ $t('common.batchEnable') }}
        </el-button>
        <el-button type="warning" @click="statusBatchEvent('DISABLED', 'all')">
          {{ $t('common.batchDisable') }}
        </el-button>
        <el-button type="danger" plain @click="delAllFn()">
          {{ $t('common.batchDelete') }}
        </el-button>
        <el-button type="primary" plain @click="handleExecute('executeAll')">
          {{ $t('textLibrary.batchExecute') }}
        </el-button>
      </div>

      <div ref="tableWrapperRef" class="table-scroll-wrap">
        <el-table
          ref="tableRef"
          v-loading="loading"
          element-loading-custom-class="text-library-table-loading"
          :data="tableData"
          row-key="id"
          size="small"
          border
          class="text-library-table"
          @selection-change="onSelectionChange"
          @sort-change="handleSortChange"
        >
          <template #empty>
            <div v-if="!loading" class="text-library-empty">
              {{ $t('wcm.noData') }}
            </div>
          </template>
          <el-table-column
            type="selection"
            width="48"
            fixed="left"
            align="center"
            header-align="center"
            class-name="text-library-selection-col"
            label-class-name="text-library-selection-col"
          />
          <el-table-column
            v-for="(col, colIndex) in columnsTable"
            :key="col.dataIndex"
            :prop="col.dataIndex"
            :label="col.title"
            :width="col.width"
            :min-width="col.minWidth"
            :fixed="col.fixed"
            :sortable="col.sortable === 'custom' ? 'custom' : false"
            align="center"
            header-align="center"
            :class-name="col.className"
            :label-class-name="col.labelClassName || col.className"
            show-overflow-tooltip
          >
            <template #default="{ row, $index }">
              <template v-if="col.dataIndex === 'execState'">
                <div
                  class="exec-state-cell"
                  :class="row.execState"
                  data-column="execState"
                  :data-row-key="row.id"
                >
                  <el-tooltip v-if="row.execState === 'FAIL'" placement="top">
                    <template #content>{{ row.errorMsg }}</template>
                    <span class="ellipsis">{{
                      formatText(row, 'execState')
                    }}</span>
                  </el-tooltip>
                  <template v-else>{{ formatText(row, 'execState') }}</template>
                </div>
              </template>

              <template v-else-if="col.dataIndex === 'themeSettings'">
                <div
                  class="arrow_box"
                  :class="getSelectedClass(row, col.dataIndex)"
                  data-column="themeSettings"
                  :data-row-key="row.id"
                  @mousedown="handleMouseDown($event, $index, colIndex)"
                  @mouseup="handleMouseUp"
                  @mousemove="handleMouseMove($event, $index, colIndex)"
                >
                  <div
                    :class="`direction ${row.themeSettings}`"
                    @click="
                      changeThemeSettings(
                        row.themeSettings === 'L' ? 'R' : 'L',
                        row,
                      )
                    "
                  >
                    <el-icon v-if="row.themeSettings === 'R'">
                      <ArrowLeft />
                    </el-icon>
                    <el-icon v-else-if="row.themeSettings === 'L'">
                      <ArrowRight />
                    </el-icon>
                  </div>
                </div>
              </template>

              <template v-else-if="col.dataIndex === 'state'">
                <EditableCell
                  :class="[row.state, getSelectedClass(row, col.dataIndex)]"
                  field-prop="state"
                  :row-value="row.state"
                  :record="row"
                  :selected-keys="selectedKeys"
                  ui-type="select"
                  :options="taskStatus"
                  data-column="state"
                  :data-row-key="row.id"
                  @mousedown="handleMouseDown($event, $index, colIndex)"
                  @mouseup="handleMouseUp"
                  @mousemove="handleMouseMove($event, $index, colIndex)"
                  @batch-fn="batchFn"
                  @editable-cell-focus="editableCellFocus('state', row)"
                  @update-cell="(val) => updateCell('state', val, row)"
                />
              </template>

              <template v-else-if="col.dataIndex === 'taskRef'">
                <div
                  class="task_box"
                  :class="getSelectedClass(row, col.dataIndex)"
                  data-column="taskRef"
                  :data-row-key="row.id"
                  @mousedown="handleMouseDown($event, $index, colIndex)"
                  @mouseup="handleMouseUp"
                  @mousemove="handleMouseMove($event, $index, colIndex)"
                >
                  <el-popover
                    placement="top"
                    trigger="hover"
                    popper-class="text_library_popover_box"
                  >
                    <template #reference>
                      <span class="task-trigger" @click.stop.prevent>
                        <AppIcon
                          name="icon-bendishangchuan"
                          class="iconfont icon"
                          v-if="row.source === 'local'"
                        />
                        <AppIcon
                          name="icon-sucaiku"
                          class="iconfont icon"
                          v-else-if="row.source === 'material'"
                        />
                        <AppIcon
                          name="icon-AIGC1"
                          class="iconfont icon"
                          v-else-if="row.source === 'AIGC'"
                        />
                        <el-icon v-else><ArrowDown /></el-icon>
                      </span>
                    </template>
                    <div class="popover-icons">
                      <el-tooltip
                        v-if="
                          row.themeSettings === 'R' &&
                          (isShowPopover || isOptionCol)
                        "
                        :content="$t('textLibrary.localUpload')"
                        placement="top"
                      >
                        <AppIcon
                          name="icon-bendishangchuan"
                          class="iconfont icon"
                          @click.stop="opClick(row, 'LocalUpload')"
                        />
                      </el-tooltip>
                      <el-tooltip
                        :content="$t('textLibrary.materialLibrary')"
                        placement="top"
                      >
                        <AppIcon
                          name="icon-sucaiku"
                          class="iconfont icon"
                          @click.stop="opClick(row, 'MaterialLibrary')"
                        />
                      </el-tooltip>
                      <el-tooltip
                        v-if="
                          row.themeSettings === 'L' &&
                          (isShowPopover || isOptionCol)
                        "
                        :content="$t('textLibrary.aigc')"
                        placement="top"
                      >
                        <AppIcon
                          name="icon-AIGC1"
                          class="iconfont icon"
                          @click.stop="opClick(row, 'AIGC')"
                        />
                      </el-tooltip>
                    </div>
                  </el-popover>
                  <a
                    v-if="row.taskRef"
                    href="javascript:;"
                    class="task_ref"
                    @click.stop="viewFile(row)"
                  >
                    {{ $t('textLibrary.previewLinkedInfo') }}
                    <el-icon
                      v-if="
                        !['IN_EXECUTION', 'IN_QUEUE'].includes(row.execState)
                      "
                      class="task_ref_close"
                      @click.stop="delFile(row)"
                    >
                      <CircleClose />
                    </el-icon>
                  </a>
                </div>
              </template>

              <template v-else-if="isEditableColumn(col.dataIndex)">
                <EditableCell
                  :class="getSelectedClass(row, col.dataIndex)"
                  :field-prop="fieldPropToColumn(col.dataIndex)"
                  :row-value="row[col.dataIndex]"
                  :record="row"
                  :selected-keys="selectedKeys"
                  :data-column="getCellDataColumn(col.dataIndex)"
                  :data-row-key="row.id"
                  @mousedown="handleMouseDown($event, $index, colIndex)"
                  @mouseup="handleMouseUp"
                  @mousemove="handleMouseMove($event, $index, colIndex)"
                  @batch-fn="batchFn"
                  @editable-cell-focus="
                    editableCellFocus(fieldPropToColumn(col.dataIndex), row)
                  "
                  @update-cell="
                    (val) =>
                      updateCell(columnToFieldProp(col.dataIndex), val, row)
                  "
                />
              </template>

              <template v-else>
                <span
                  class="text-library-plain-cell"
                  :data-column="col.dataIndex"
                  :data-row-key="row.id"
                  >{{ row[col.dataIndex] }}</span
                >
              </template>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="pagination.current"
          v-model:page-size="pagination.pageSize"
          :total="pagination.total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          size="small"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>

      <LocalUpload
        ref="localUploadRef"
        :multiple="propSelectedKeys.length > 1"
        @update-cell="(val) => changeUpload(val, 'local')"
        @update-cell-all="(val) => changeUploadAll(val, 'local')"
      />

      <MaterialLibrary
        ref="materialLibraryRef"
        :multiple="propSelectedKeys.length > 1"
        @update-cell="(val) => changeUpload(val, 'material')"
        @update-cell-all="(val) => changeUploadAll(val, 'material')"
      />

      <AIGC
        ref="aigcRef"
        :record="record"
        :save-aigc="saveAigc"
        :selected-keys="propSelectedKeys"
        @update-cell="(val) => changeUpload(val, 'AIGC')"
        @update-cell-all="onAigcUpdateCellAll"
        @refresh-list="getPageList('getPageList')"
      />

      <ViewFile ref="viewFileRef" />

      <div
        v-if="showContextMenu && selectedRecord"
        class="context_menu"
        :style="{ left: `${menuPosition.x}px`, top: `${menuPosition.y}px` }"
      >
        <el-button
          v-show="
            !['IN_EXECUTION', 'IN_QUEUE'].includes(selectedRecord.execState)
          "
          type="primary"
          link
          @click="handleExecute('execute')"
        >
          {{ $t('textLibrary.executeNow') }}
        </el-button>
        <el-button
          v-show="
            ['IN_EXECUTION', 'IN_QUEUE'].includes(selectedRecord.execState)
          "
          type="danger"
          link
          @click="handleExecuteCancel"
        >
          {{ $t('textLibrary.cancelExecution') }}
        </el-button>
        <el-button
          v-show="
            !['IN_EXECUTION', 'IN_QUEUE'].includes(selectedRecord.execState) &&
            getColumnFieldState(selectedRecord, selectedColumn) === 'DISABLED'
          "
          type="success"
          link
          @click="statusEvent('ENABLE')"
        >
          {{ $t('textLibrary.enableField') }}
        </el-button>
        <el-button
          v-show="
            !['IN_EXECUTION', 'IN_QUEUE'].includes(selectedRecord.execState) &&
            getColumnFieldState(selectedRecord, selectedColumn) === 'ENABLE'
          "
          type="warning"
          link
          @click="statusEvent('DISABLED')"
        >
          {{ $t('textLibrary.disableField') }}
        </el-button>
      </div>
    </div>
  </Page>
</template>

<style lang="less">
.text_library_popover_box {
  .popover-icons {
    padding: 3px;
    display: flex;
    gap: 5px;

    .icon {
      flex-shrink: 0;
      margin: 0;
      color: rgba(0, 0, 0, 0.65);
      font-weight: 400;
      white-space: nowrap;
      cursor: pointer;
      transition: all 0.3s;
      padding: 0 3px;
      font-size: 18px;
      border: 1px solid transparent;
      border-radius: 4px;

      &:hover {
        background-color: #e6f7ff;
        color: #1890ff;
        border-color: #91d5ff;
      }
    }
  }
}
</style>

<style lang="less" scoped>
.TextLibrary_box {
  -webkit-user-select: none;
  user-select: none;
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
}

.text-library-search {
  flex-shrink: 0;
  padding: 14px 16px 6px;
  margin-bottom: 4px;
  background: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;

  :deep(form) {
    width: 100%;
  }

  :deep(.grid) {
    width: 100%;
  }

  :deep(.flex-shrink-0) {
    margin-bottom: 0 !important;
  }

  :deep(.el-form-item) {
    margin-bottom: 0;
  }

  :deep(.el-form-item__label) {
    color: var(--el-text-color-regular);
    font-weight: normal;
    padding-right: 8px;
  }

  /* Vben 默认将操作区落在最后一列，与第二行表单项底对齐 */
  :deep(.col-span-full) {
    margin-bottom: 0 !important;
    padding-bottom: 0 !important;
  }
}

.btnlist {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

.btnlist :deep(.el-button + .el-button) {
  margin-left: 0;
}

.table-scroll-wrap {
  flex: 1;
  min-height: 0;
  overflow-x: auto;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.text-library-empty {
  padding: 48px 0;
  color: var(--el-text-color-secondary);
  font-size: 14px;
  line-height: 1.5;
}

.pagination-wrap {
  display: flex;
  justify-content: flex-end;
}

.text-library-table {
  background: var(--el-bg-color);

  :deep(.el-table) {
    --el-table-row-hover-bg-color: var(--el-bg-color);
    font-size: 14px;
  }

  :deep(.el-table__header th .cell),
  :deep(.el-table__body td .cell) {
    font-size: 14px;
  }

  :deep(.el-table__body tr:hover > td.el-table__cell) {
    background-color: var(--el-bg-color) !important;
  }

  :deep(.el-table__body-wrapper),
  :deep(.el-table__empty-block) {
    background-color: var(--el-bg-color);
  }

  :deep(.el-table__header th),
  :deep(.el-table__body td) {
    padding: 0;
    height: 42px;
    cursor: pointer;
  }

  :deep(.el-table__header th .cell) {
    display: flex;
    align-items: center;
    justify-content: center;
    text-align: center;
    padding: 0 4px;
  }

  :deep(.el-table__header th .caret-wrapper) {
    margin-left: 4px;
  }

  :deep(th.text-library-selection-col .cell),
  :deep(td.text-library-selection-col .cell) {
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 0;
    height: 42px;
  }

  :deep(.el-table__body td:not(.text-library-selection-col) .cell) {
    padding: 0;
    height: 42px;
    display: flex;
    align-items: center;
    justify-content: center;
    text-align: center;
  }

  :deep(th.text-library-cell-center .cell),
  :deep(td.text-library-cell-center .cell) {
    align-items: center;
    justify-content: center;
    text-align: center;
  }

  :deep(.editable-cell) {
    width: 100%;
  }

  :deep(td.text-library-state-col .editable-cell--select .el-select),
  :deep(td.text-library-state-col .editable-cell--select .el-select__wrapper) {
    width: 100%;
    justify-content: center;
  }

  :deep(
    td.text-library-state-col .editable-cell--select .el-select__selection
  ) {
    flex: 0 1 auto;
    justify-content: center;
  }
}

.text-library-plain-cell {
  display: block;
  width: 100%;
  font-size: 14px;
  text-align: center;
  line-height: 42px;
}

.exec-state-cell {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  text-align: center;
  box-sizing: border-box;

  &.CANCEL {
    color: rgb(0 0 0 / 25%);
  }

  &.SUCCESS {
    color: #52c41a;
  }

  &.FAIL {
    color: #da1e28;
    cursor: pointer;
  }

  &.BE_EXECUTED {
    color: rgb(0 0 0 / 45%);
  }

  &.DISABLED,
  &.PENDING {
    color: #faad14;
  }

  .ellipsis {
    max-width: 100%;
  }
}

.task-trigger {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  font-size: 14px;
  cursor: pointer;
}

.direction {
  padding: 2px 8px;
  border-radius: 4px;
  display: inline-flex;
  align-items: center;
  line-height: 14px;
  cursor: pointer;

  &.L {
    background-color: #e0e9ff;
  }

  &.R {
    background-color: #fee7cd;
  }
}

/* 亮色主题：行悬停/选中高亮（暗色见下方 html.dark 块，避免 #e6f1ff 盖住白字） */
html:not(.dark) .TextLibrary_box {
  :deep(.selected_row) {
    background-color: #b5ddef !important;

    .el-input__wrapper,
    .el-textarea__inner,
    .el-select__wrapper {
      background-color: #b5ddef !important;
    }
  }
}

.context_menu {
  position: fixed;
  z-index: 1000;
  background: white;
  border: 1px solid #e8e8e8;
  border-radius: 4px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.15);
  padding: 8px 0;
  min-width: 120px;
  display: flex;
  flex-direction: column;

  .el-button {
    justify-content: flex-start;
    margin: 0;
    padding: 5px 12px;
  }
}

.arrow_box {
  height: 100%;
  width: 100%;
  display: flex;
  justify-content: center;
  align-items: center;
}

.task_box {
  height: 100%;
  width: 100%;
  min-width: 150px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 1px 7px;
  transition: all 0.3s;

  .task_ref {
    font-size: 14px;
    position: relative;

    .task_ref_close {
      display: none;
      position: absolute;
      top: -4px;
      right: -10px;
      cursor: pointer;
      color: #f5222d;
    }

    &:hover .task_ref_close {
      display: inline-flex;
    }
  }
}

.ENABLE {
  :deep(.el-select__selected-item) {
    color: #52c41a;
  }
}

.DISABLED {
  :deep(.el-select__selected-item) {
    color: #faad14;
  }
}

.ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
  display: inline-block;
}
</style>

<style lang="less">
html.dark .TextLibrary_box,
body.dark .TextLibrary_box,
.dark .TextLibrary_box {
  color: rgb(255 255 255 / 88%);

  /* 未 scoped 块勿用 :deep()，与数据中心等页统一用 --el-border-color */
  .text-library-search {
    background: var(--el-bg-color);
    border: 1px solid var(--el-border-color);
  }

  .text-library-search .el-form-item__label {
    color: var(--el-text-color-regular);
  }

  .text-library-search .el-input__wrapper,
  .text-library-search .el-select__wrapper,
  .text-library-search .el-date-editor .el-input__wrapper {
    background-color: var(--el-fill-color-blank);
    box-shadow: 0 0 0 1px var(--el-border-color) inset;
  }

  .text-library-search .el-input__inner,
  .text-library-search .el-select__selected-item,
  .text-library-search .el-range-input {
    color: var(--el-text-color-primary);
  }

  .text-library-search .el-input__inner::placeholder,
  .text-library-search .el-range-input::placeholder {
    color: var(--el-text-color-placeholder);
  }

  .table-scroll-wrap {
    background: var(--el-bg-color);
    border: 1px solid rgb(255 255 255 / 12%);
  }

  .text-library-table.el-table,
  .text-library-table .el-table {
    --el-table-bg-color: var(--el-bg-color);
    --el-table-tr-bg-color: var(--el-bg-color);
    /* 表头与表体同色，与其它列表页（VXE）暗色表现一致 */
    --el-table-header-bg-color: var(--el-bg-color);
    --el-table-header-text-color: var(--el-text-color-primary);
    --el-table-text-color: var(--el-text-color-primary);
    --el-table-row-hover-bg-color: var(--el-bg-color);
    /* 单线网格，避免与单元格内控件描边叠成「双线」 */
    --el-table-border-color: rgb(255 255 255 / 12%);
    --el-table-current-row-bg-color: rgb(24 144 255 / 15%);
  }

  /* 去掉 EP 表格底部额外伪元素线，与末行 cell 边框重复 */
  .text-library-table .el-table__inner-wrapper::before {
    display: none;
  }

  .text-library-table.el-table--border::before,
  .text-library-table.el-table--border::after,
  .text-library-table.el-table--border .el-table__inner-wrapper::after {
    background-color: rgb(255 255 255 / 12%);
  }

  .text-library-table.el-table--border .el-table__cell,
  .text-library-table .el-table--border .el-table__cell {
    border-right: 1px solid rgb(255 255 255 / 12%);
    border-bottom: 1px solid rgb(255 255 255 / 12%);
  }

  .text-library-table .el-table__header th.el-table__cell {
    background-color: var(--el-bg-color) !important;
  }

  .text-library-table .el-table__header th .cell {
    color: var(--el-text-color-primary);
  }

  /* 单元格内输入框不再额外描边，避免与表格线重叠 */
  .text-library-table .el-input__wrapper,
  .text-library-table .el-textarea__inner,
  .text-library-table .el-select__wrapper {
    background-color: transparent !important;
    border: 1px solid transparent !important;
    box-shadow: none !important;
  }

  .text-library-table .el-input__wrapper.is-focus,
  .text-library-table .el-textarea__inner:focus,
  .text-library-table .el-select__wrapper.is-focused {
    border-color: var(--el-color-primary) !important;
    box-shadow: none !important;
  }

  .text-library-table .el-input__inner,
  .text-library-table .el-textarea__inner,
  .text-library-table .el-select__selected-item {
    color: var(--el-text-color-primary) !important;
  }

  .text-library-table .el-input__inner::placeholder,
  .text-library-table .el-textarea__inner::placeholder {
    color: var(--el-text-color-placeholder);
  }

  .text-library-table .el-checkbox__inner {
    background-color: var(--el-fill-color-blank);
    border: 1px solid var(--el-border-color);
  }

  .text-library-table .el-checkbox__input.is-checked .el-checkbox__inner,
  .text-library-table .el-checkbox__input.is-indeterminate .el-checkbox__inner {
    background-color: var(--el-color-primary);
    border-color: var(--el-color-primary);
  }

  .text-library-table .el-checkbox__input.is-focus .el-checkbox__inner,
  .text-library-table .el-checkbox__inner:hover {
    border-color: var(--el-color-primary);
  }

  .exec-state-cell {
    &.CANCEL {
      color: rgb(255 255 255 / 30%);
    }

    &.BE_EXECUTED {
      color: rgb(255 255 255 / 50%);
    }
  }

  .direction {
    &.L {
      background-color: rgb(24 144 255 / 22%);
      color: #69b1ff;
    }

    &.R {
      background-color: rgb(250 140 22 / 22%);
      color: #ffa940;
    }
  }

  .task_box {
    .task_ref {
      color: #69b1ff;
      cursor: pointer;
    }

    .icon {
      color: rgb(255 255 255 / 75%);
    }
  }

  .text-library-table .selected_row {
    background-color: rgb(24 144 255 / 22%) !important;
  }

  .text-library-table .selected_row .el-input__wrapper,
  .text-library-table .selected_row .el-textarea__inner,
  .text-library-table .selected_row .el-select__wrapper {
    background-color: transparent !important;
    box-shadow: none !important;
  }

  .text-library-table .el-table__body td:has(.selected_row) {
    background-color: rgb(24 144 255 / 22%) !important;
  }

  .text-library-table .el-table__body tr:hover > td.el-table__cell {
    background-color: var(--el-bg-color) !important;
  }

  .text-library-table .el-table__body tr:hover > td:has(.selected_row),
  .text-library-table
    .el-table__body
    tr:hover
    > td:has(.selected_row).el-table__cell {
    background-color: rgb(24 144 255 / 22%) !important;
  }

  .context_menu {
    background: #1f1f1f;
    border-color: #434343;
    box-shadow: 0 2px 12px rgb(0 0 0 / 45%);
  }

  .pagination-wrap {
    .el-pagination.is-background .btn-next,
    .el-pagination.is-background .btn-prev,
    .el-pagination.is-background .el-pager li {
      background-color: var(--el-fill-color-dark);
      color: var(--el-text-color-regular);
      border: 1px solid var(--el-border-color);
    }

    .el-pagination.is-background .el-pager li.is-active {
      background-color: var(--el-color-primary);
      border-color: var(--el-color-primary);
      color: #fff;
    }

    .el-pagination__total,
    .el-pagination__jump {
      color: var(--el-text-color-secondary);
    }

    .el-select__wrapper {
      background-color: var(--el-fill-color-blank);
      box-shadow: 0 0 0 1px var(--el-border-color) inset;
    }
  }
}

.text-library-table-loading {
  background-color: rgb(255 255 255 / 55%) !important;
}

html.dark .text-library-table-loading,
body.dark .text-library-table-loading,
.dark .text-library-table-loading {
  background-color: rgb(0 0 0 / 28%) !important;
}

html.dark .text_library_popover_box {
  .popover-icons .icon {
    color: rgb(255 255 255 / 75%);

    &:hover {
      background-color: rgb(24 144 255 / 18%);
      color: #69b1ff;
      border-color: rgb(24 144 255 / 35%);
    }
  }
}
</style>
