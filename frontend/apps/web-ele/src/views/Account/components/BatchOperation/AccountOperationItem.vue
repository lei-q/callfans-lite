<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import draggable from 'vuedraggable';

import { $t } from '@vben/locales';

import { ElMessageBox } from 'element-plus';

import ComplianceAiButton from '#/compliance/components/ComplianceAiButton.vue';
import SubmitForm from '#/components/SubmitForm/index.vue';
import { useBatchOperationGridStore } from '#/store/modules/batchOperationGrid';

import FieldPlaceholder from './FieldPlaceholder.vue';
import NumberTypeSelector from './NumberTypeSelector.vue';

const props = withDefaults(
  defineProps<{
    account: Record<string, any>;
    /** 当前投放应用 id，用于合规规则域与模型配置匹配 */
    appId?: number | string;
    columnWidths: number[];
    /** 合规反馈回传的入口标识 */
    entry?: string;
    expanded?: boolean;
    index: number;
    multiColumns: Record<string, any>[];
    /** 投放平台名，用于合规规则域路由 */
    platform?: string;
    selectedColumnIndex?: number;
  }>(),
  {
    appId: '',
    entry: '',
    expanded: true,
    platform: '',
    selectedColumnIndex: -1,
  },
);

const emit = defineEmits([
  'batchFillData',
  'clearColumnSelection',
  'columnSelected',
  'executionCountChange',
  'executionRowsChange',
  'hideContextMenu',
  'recalculateColumnWidths',
  'toggleExpanded',
]);

function t(key: string, fallback: string) {
  const v = $t(key as never) as string;
  return v && v !== key ? v : fallback;
}

function toNullableNumber(value: any): null | number {
  if (value === '' || value === null || value === undefined) return null;
  const n = Number(value);
  return Number.isNaN(n) ? null : n;
}

const gridStore = useBatchOperationGridStore();

const localExecutionCount = ref(1);
const isExecutionConfirmOpen = ref(false);
const executionCountDirty = ref(false);
const suppressExecutionCountBlur = ref(false);
const executionCountInputRef = ref<any>(null);
const executionRows = ref<any[]>([]);
const drawerVisible = ref(false);
const drawerTitle = ref('');
/** 抽屉内表单实例：内容字段的合规检测与统一 AI 复核都挂在该表单上 */
const drawerFormRef = ref<any>();
const currentEditingIndex = ref(-1);
const currentEditingFieldProp = ref<string | null>(null);
const currentFieldConfig = ref<Record<string, any> | null>(null);
const currentEditingArrayIndex = ref<number | null>(null);
const drawerFormData = ref<Record<string, any>>({});
const drawerFormColumns = ref<any[]>([]);
const numberSelector = ref<InstanceType<typeof NumberTypeSelector>>();

const selectedGridCells = computed(() => gridStore.selectedGridCells);
/** 合规抽屉里用于区分账号的面板标题 */
const accountRowLabel = computed(() =>
  String(props.account?.nickName || props.account?.deviceIp || ''),
);

const selectedFields = computed(() =>
  (selectedGridCells.value || [])
    .filter((cell) => cell.accountIndex === props.index)
    .map((cell) => ({ rowIndex: cell.rowIndex, fieldProp: cell.fieldProp })),
);

watch(
  () => props.account,
  (val) => {
    if (val) localExecutionCount.value = val.executeCount ?? 1;
  },
  { immediate: true },
);

watch(
  () => props.account.executeCount,
  (val) => {
    localExecutionCount.value = val;
    executionCountDirty.value = false;
    initExecutionRows();
  },
  { immediate: true },
);

watch(
  () => props.multiColumns,
  () => {
    initExecutionRows();
  },
  { immediate: true, deep: true },
);

watch(
  () => props.account.executionRows,
  (val) => {
    if (!val?.length) return;
    // 仅在外部替换 executionRows 引用时同步；deep 会在每次输入时整表 remap，导致输入框重渲染、空格等字符丢失
    if (val === executionRows.value) return;
    executionRows.value = val.map((r: any, i: number) => ensureRowShape(r, i));
  },
);

function getEmptyPlaceholder(type: string) {
  if (['uploadFile', 'uploadVideo', 'uploadImg'].includes(type)) {
    return { value: {}, isSaved: false };
  }
  return { value: '', isSaved: false };
}

function defaultCellForColumn(col: Record<string, any>) {
  if (['uploadFile', 'uploadVideo', 'uploadImg'].includes(col.type)) {
    return [{ value: {}, isSaved: false }];
  }
  const def = col.defaultValue ?? '';
  return [{ value: def, isSaved: false }];
}

function buildDefaultRow(rowIndex: number) {
  const row: any = {};
  props.multiColumns.forEach((col) => {
    row[col.prop] = defaultCellForColumn(col);
  });
  row.__rowDragKey = `${props.account.accountId}-${rowIndex}`;
  return row;
}

/** 与父级 shapeExecutionRows 一致：补全列、保证单元格为数组，避免执行条数变化时抹掉已有占位 */
function ensureRowShape(row: any, rowIndex: number) {
  const out: any = row && typeof row === 'object' ? { ...row } : {};
  if (!out.__rowDragKey) {
    out.__rowDragKey = `${props.account.accountId}-${rowIndex}`;
  }
  props.multiColumns.forEach((col) => {
    const prop = String(col.prop);
    let cur = out[prop];
    if (cur === undefined || cur === null) {
      out[prop] = defaultCellForColumn(col);
      return;
    }
    if (!Array.isArray(cur)) {
      if (cur && typeof cur === 'object' && 'value' in cur) {
        out[prop] = [cur];
      } else {
        out[prop] = defaultCellForColumn(col);
      }
    }
  });
  return out;
}

function initExecutionRows() {
  if (!props.multiColumns.length) {
    executionRows.value = [];
    return;
  }

  const target = localExecutionCount.value;
  const parentRows = props.account.executionRows;

  if (executionRows.value.length === target) {
    let changed = false;
    executionRows.value.forEach((row) => {
      props.multiColumns.forEach((col) => {
        if (row[col.prop] === undefined) {
          row[col.prop] = [];
          changed = true;
        }
      });
    });
    if (changed) emit('executionRowsChange', props.index, executionRows.value);
    return;
  }

  if (Array.isArray(parentRows) && parentRows.length === target && target > 0) {
    executionRows.value = parentRows.map((r: any, i: number) => ensureRowShape(r, i));
    return;
  }

  const rows: any[] = [];
  const local = executionRows.value;
  for (let i = 0; i < target; i++) {
    if (local[i] && typeof local[i] === 'object') {
      rows.push(ensureRowShape(local[i], i));
    } else if (parentRows?.[i] && typeof parentRows[i] === 'object') {
      rows.push(ensureRowShape(parentRows[i], i));
    } else {
      rows.push(buildDefaultRow(i));
    }
  }
  executionRows.value = rows;
  emit('executionRowsChange', props.index, executionRows.value);
}

function toggleExpanded() {
  emit('toggleExpanded', props.index, !props.expanded);
}

function getRowFieldValue(row: any, prop: string) {
  const val = row[prop];
  const col = props.multiColumns.find((c) => c.prop === prop);
  if (!col) return [{ value: '', isSaved: false }];
  if (['uploadFile', 'uploadVideo', 'uploadImg'].includes(col.type)) {
    return Array.isArray(val) ? val : [{ value: {}, isSaved: false }];
  }
  return Array.isArray(val) ? val : [{ value: '', isSaved: false }];
}

function clickFieldCircle(rowIndex: number, col: any, event: Event, index: number | null = null) {
  event.stopPropagation();
  checkSelectedGridCellsConsistency(col.prop);

  currentEditingIndex.value = rowIndex;
  currentEditingFieldProp.value = col.prop;
  currentEditingArrayIndex.value = index;
  currentFieldConfig.value = { ...col, show: true };
  drawerTitle.value = getDrawerTitle();

  const currentValue = !selectedGridCells.value.length
    ? executionRows.value[rowIndex][col.prop]
    : getEmptyPlaceholder(col.type);

  let valueToEdit: any = currentValue;
  if (Array.isArray(currentValue) && index !== null) {
    valueToEdit =
      currentValue[index] !== null && currentValue[index] !== undefined
        ? currentValue[index]
        : '';
  }

  setupDrawerForm(valueToEdit, col);
  drawerVisible.value = true;
}

function getDrawerTitle() {
  if (!currentFieldConfig.value) return t('account.batchOperation.setParams', '参数设置');
  const cfg = currentFieldConfig.value;
  const map: Record<string, string> = {
    textarea: t('account.batchOperation.specialText', '特殊文本类参数'),
    input: t('account.batchOperation.normalText', '普通文本类参数'),
    select: t('account.batchOperation.otherParams', '其他类参数'),
    inputNumber: t('account.batchOperation.numberParams', '数字类参数'),
    variableNumber: t('account.batchOperation.numberParams', '数字类参数'),
    uploadFile: t('account.batchOperation.fileParams', '文件类参数'),
    uploadImg: t('account.batchOperation.imageParams', '图片类参数'),
    uploadVideo: t('account.batchOperation.videoParams', '视频类参数'),
  };
  return map[cfg.type] || t('account.batchOperation.otherParams', '其他类参数');
}

function isTextFieldType(type: string) {
  return ['input', 'textarea'].includes(type);
}

function setupDrawerForm(currentValue: any, col: any) {
  if (!currentFieldConfig.value) return;
  const cfg = currentFieldConfig.value;
  let defaultValue: any = '';

  if (currentEditingArrayIndex.value !== null && Array.isArray(currentValue)) {
    const item = currentValue[currentEditingArrayIndex.value];
    if (item && typeof item === 'object' && item.value !== undefined) {
      defaultValue = item.value;
    } else {
      defaultValue = item !== null && item !== undefined ? item : '';
    }
  } else if (['uploadFile', 'uploadVideo', 'uploadImg'].includes(cfg.type)) {
    defaultValue = [];
    if (
      currentValue &&
      typeof currentValue === 'object' &&
      currentValue.value !== undefined
    ) {
      const fileObject = currentValue.value;
      if (fileObject && typeof fileObject === 'object' && Object.keys(fileObject).length > 0) {
        const fileUrl = fileObject.url || fileObject.fileUrl;
        if (fileUrl) {
          defaultValue = [
            {
              ...fileObject,
              url: fileUrl,
              name: fileObject.name || fileObject.fileName || '',
              status: fileObject.status || 'done',
              uid: fileObject.uid || Date.now().toString(),
            },
          ];
        }
      }
    } else if (Array.isArray(currentValue) && currentValue.length) {
      const files = currentValue
        .map((item: any) => {
          const f = item?.value ?? item;
          if (!f || typeof f !== 'object') return null;
          const fileUrl = f.url || f.fileUrl;
          if (!fileUrl) return null;
          return {
            ...f,
            url: fileUrl,
            name: f.name || f.fileName || '',
            status: f.status || 'done',
            uid: f.uid || Date.now().toString(),
          };
        })
        .filter(Boolean);
      if (files.length) defaultValue = files;
    }
    if (!Array.isArray(defaultValue)) defaultValue = [];
  } else {
    if (isTextFieldType(cfg.type) && Array.isArray(currentValue)) {
      const nonEmptyValues = currentValue
        .filter((item: any) => {
          if (item && typeof item === 'object' && item.value !== undefined) {
            return item.value && String(item.value).trim() !== '';
          }
          return item && String(item).trim() !== '';
        })
        .map((item: any) => {
          if (item && typeof item === 'object' && item.value !== undefined) {
            return item.value;
          }
          return item;
        });
      defaultValue = nonEmptyValues.join('\n');
    } else {
      if (
        currentValue &&
        typeof currentValue === 'object' &&
        currentValue.value !== undefined
      ) {
        defaultValue = currentValue.value;
      } else {
        defaultValue =
          currentValue !== null && currentValue !== undefined ? currentValue : '';
      }
      if (!defaultValue?.length) {
        defaultValue = col.defaultValue || '';
      }
    }
  }

  drawerFormData.value = {
    [cfg.prop]: defaultValue,
    [`${cfg.prop}_random`]: false,
  };

  if (isVariableNumberField(col)) {
    const numVal = toNullableNumber(defaultValue);
    const mode = getFieldMode(col.prop, currentEditingArrayIndex.value ?? 0);
    drawerFormData.value[`${col.prop}_mode`] = mode;
    drawerFormData.value[`${col.prop}_min`] = toNullableNumber(col.min);
    drawerFormData.value[`${col.prop}_max`] = toNullableNumber(col.max);
    drawerFormData.value[`${col.prop}_initial`] = toNullableNumber(col.min);
    drawerFormData.value[`${col.prop}_step`] = toNullableNumber(col.step);
    drawerFormData.value[col.prop] = numVal;
  }

  drawerFormColumns.value = [
    {
      ...cfg,
      show: true,
      // 文本类字段显式开启合规检测：动态表单的 prop 名不一定在默认白名单内
      ...(isTextFieldType(cfg.type) ? { compliance: true } : {}),
      ...(cfg.type === 'input' ? { showCharCounter: true } : {}),
      ...(cfg.type === 'textarea'
        ? {
            autoSize: cfg.autoSize || {
              minRows: cfg.minRows ?? 2,
              maxRows: cfg.maxRows ?? 6,
            },
            textareaUpload: !!cfg.textareaUpload,
            aigc: !!cfg.aigc,
            isNum: !!cfg.isNum,
            httpUrl: cfg.httpUrl,
            httpUrlTemp: cfg.httpUrlTemp,
            httpMethods: cfg.httpMethods,
            httpMethodsTemp: cfg.httpMethodsTemp,
            fileFormat: cfg.fileFormat || '.txt',
          }
        : {}),
    },
  ];
  if (col.type === 'select') {
    drawerFormColumns.value.push({
      type: 'switch',
      label: t('account.batchOperation.random', '随机'),
      prop: `${col.prop}_random`,
      defaultValue: false,
    });
  }
}

function handleFormChange(field: string, value: any) {
  if (!currentFieldConfig.value) return;
  const prop = currentFieldConfig.value.prop;
  if (currentFieldConfig.value.type === 'select') {
    if (field === `${prop}_random` && value) drawerFormData.value[prop] = '';
    if (field === prop && value) drawerFormData.value[`${prop}_random`] = false;
  }
}

function isVariableNumberField(col: any) {
  return col && ['inputNumber', 'variableNumber'].includes(col.type);
}

function getFieldMode(prop: string, idx = 0) {
  const row = executionRows.value[currentEditingIndex.value];
  if (!row) return 'fixed';
  const val = row[prop];
  if (Array.isArray(val) && val[idx]) return val[idx]._mode || 'fixed';
  return val?._mode || 'fixed';
}

function handleNumberModeChange(mode: string) {
  if (!currentFieldConfig.value) return;
  const prop = currentFieldConfig.value.prop;
  drawerFormData.value[`${prop}_mode`] = mode;
  drawerFormData.value[prop] = '';
}

function closeDrawer() {
  drawerVisible.value = false;
  currentFieldConfig.value = null;
  drawerFormData.value = {};
}

function normalizeUploadFile(file: any) {
  if (!file || typeof file !== 'object') return null;
  const fileUrl = file.fileUrl ?? file.url;
  if (!fileUrl) return null;
  return {
    ...file,
    fileUrl,
    url: file.url ?? fileUrl,
    name: file.name ?? file.fileName,
    fileName: file.fileName ?? file.name,
  };
}

function parseUploadFilesFromForm(form: Record<string, any>, prop: string) {
  const fileArray = form[prop];
  let files: any[] = [];
  if (Array.isArray(fileArray)) {
    files = fileArray;
  } else if (fileArray && typeof fileArray === 'object') {
    files = [fileArray];
  }
  return files.map(normalizeUploadFile).filter(Boolean);
}

async function submitDrawerForm() {
  try {
    if (!currentFieldConfig.value) return;
    const prop = currentFieldConfig.value.prop;
    const type = currentFieldConfig.value.type;
    const form = { ...drawerFormData.value };
    const isFileType = ['uploadFile', 'uploadVideo', 'uploadImg'].includes(type);

    if (type === 'select') {
      const rand = form[`${prop}_random`];
      const sel = form[prop];
      if (rand && sel) {
        await ElMessageBox.alert(
          t('account.batchOperation.cannotBoth', '随机与固定不能同时选择'),
          t('common.prompt', '提示'),
        );
        return;
      }
    } else if (isVariableNumberField(currentFieldConfig.value)) {
      const ns = numberSelector.value;
      if (!ns?.validate()) return;
    }

    const selected = selectedFields.value.filter((f) => f.fieldProp === prop);
    if (selected.length) {
      let dataArray: any = [];
      if (type === 'textarea') {
        const lines = String(form[prop] ?? '')
          .split('\n')
          .filter((line) => line.trim() !== '');
        dataArray = lines.length <= 1 ? [lines[0] ?? ''] : lines;
      } else if (isFileType) {
        const files = parseUploadFilesFromForm(form, prop);
        dataArray = files.length <= 1 ? [files[0] ?? {}] : files;
      } else if (type === 'select') {
        const rand = form[`${prop}_random`];
        if (rand) {
          dataArray = selected.map(() =>
            generateRandomValue(currentFieldConfig.value),
          ) as any[];
          dataArray._isRandom = true;
          dataArray._fieldConfig = currentFieldConfig.value;
        } else {
          dataArray = [form[prop]];
        }
      } else if (isVariableNumberField(currentFieldConfig.value)) {
        const ns = numberSelector.value!;
        const mode = form[`${prop}_mode`] || 'fixed';
        if (mode === 'fixed') {
          dataArray = [ns.getCurrentValue()];
        } else {
          dataArray = selected.map((_, index) =>
            ns.generateNumberValue(mode, form, index),
          ) as any[];
          dataArray._isNumberMode = true;
          dataArray._fieldConfig = currentFieldConfig.value;
          dataArray._mode = mode;
          dataArray._formData = form;
        }
      } else {
        dataArray = [form[prop] ?? ''];
      }
      emit('batchFillData', prop, dataArray);
    } else {
      const row = executionRows.value[currentEditingIndex.value];
      if (!row) return;

      if (isFileType) {
        const files = parseUploadFilesFromForm(form, prop);
        let arr = Array.isArray(row[prop]) ? [...row[prop]] : [{ value: '', isSaved: false }];
        if (files.length > 0) {
          let fileIndex = 0;
          const startIdx =
            currentEditingArrayIndex.value !== null
              ? currentEditingArrayIndex.value
              : 0;
          if (arr[startIdx]) {
            arr[startIdx] = { value: files[fileIndex], isSaved: true };
            fileIndex++;
          }
          const emptyIdx: number[] = [];
          for (let i = 0; i < arr.length; i++) {
            if (i === startIdx) continue;
            const v = arr[i]?.value;
            if (
              !v ||
              (typeof v === 'object' && !v.fileUrl && !v.url)
            ) {
              emptyIdx.push(i);
            }
          }
          let targets = [...emptyIdx];
          if (targets.length < files.length - fileIndex) {
            const need = files.length - fileIndex - targets.length;
            for (let i = 0; i < need; i++) {
              targets.push(arr.length + i);
            }
          }
          const maxIdx = Math.max(...targets, arr.length - 1);
          while (arr.length <= maxIdx) {
            arr.push({ value: {}, isSaved: false });
          }
          targets.forEach((idx) => {
            if (fileIndex < files.length) {
              arr[idx] = { value: files[fileIndex], isSaved: true };
              fileIndex++;
            }
          });
        }
        row[prop] = arr;
      } else if (Array.isArray(row[prop])) {
        let finalVal: any = '';
        if (type === 'select') {
          const rand = form[`${prop}_random`];
          finalVal = rand
            ? generateRandomValue(currentFieldConfig.value)
            : form[prop];
        } else if (isVariableNumberField(currentFieldConfig.value)) {
          finalVal = numberSelector.value!.getCurrentValue();
        } else {
          finalVal = form[prop] ?? '';
        }
        const arr = [...row[prop]];
        const targetIdx =
          currentEditingArrayIndex.value !== null
            ? currentEditingArrayIndex.value
            : 0;
        arr[targetIdx] = { value: finalVal, isSaved: true };
        row[prop] = arr;
      } else {
        row[prop] = [{ value: form[prop] ?? '', isSaved: true }];
      }
    }

    emit('executionRowsChange', props.index, executionRows.value);
    closeDrawer();
  } catch {
    /* noop */
  }
}

function generateRandomValue(col: any) {
  if (!col.options?.length) return '';
  const i = Math.floor(Math.random() * col.options.length);
  return col.labelKey ? col.options[i][col.labelKey] : col.options[i];
}

function handleExecutionCountBlur() {
  if (suppressExecutionCountBlur.value) {
    executionCountInputRef.value?.focus?.();
    return;
  }
  if (!executionCountDirty.value) return;
  executionCountDirty.value = false;
  const n = Number(localExecutionCount.value);
  const o = Number(props.account.executeCount);
  if (n === o || isExecutionConfirmOpen.value) return;

  isExecutionConfirmOpen.value = true;
  ElMessageBox.confirm(
    $t('account.batchOperation.confirmModifyMsg', { old: o, new: n }),
    $t('account.batchOperation.confirmModifyCount'),
    {
      confirmButtonText: t('common.yes', '是'),
      cancelButtonText: t('common.no', '否'),
    },
  )
    .then(() => {
      emit('executionCountChange', props.index, n);
      isExecutionConfirmOpen.value = false;
    })
    .catch(() => {
      localExecutionCount.value = o;
      isExecutionConfirmOpen.value = false;
    });
}

function handleExecutionCountChange() {
  executionCountDirty.value = true;
  executionCountInputRef.value?.focus?.();
}

function handleExecutionCountMouseDown() {
  // 点击 +/- 时会出现短暂 blur，这里只屏蔽这一拍
  suppressExecutionCountBlur.value = true;
  executionCountInputRef.value?.focus?.();
  window.requestAnimationFrame(() => {
    suppressExecutionCountBlur.value = false;
  });
}

function handleExecutionRowsReorder() {
  emit('executionRowsChange', props.index, executionRows.value);
}

function handleItemsReorder(rowIdx: number, prop: string, payload: any) {
  const items = Array.isArray(payload) ? payload : payload?.items ?? [];
  executionRows.value[rowIdx][prop] = items;
  emit('executionRowsChange', props.index, executionRows.value);
}

function selectAllRows() {
  const idx = props.selectedColumnIndex;
  if (idx < 0) return;
  const col = props.multiColumns[idx];
  if (!col) return;
  const p = col.prop;
  const others = gridStore.selectedGridCells.filter((c) => c.accountIndex !== props.index);
  const mine = executionRows.value.map((_, ri) => ({
    accountIndex: props.index,
    fieldProp: p,
    rowIndex: ri,
  }));
  gridStore.setSelectedGridCells([...others, ...mine]);
}

function clearSelection() {
  gridStore.setSelectedGridCells(
    gridStore.selectedGridCells.filter((c) => c.accountIndex !== props.index),
  );
}

function handleRowClick(rowIdx: number, prop: string, e: MouseEvent) {
  if (e.altKey) toggleFieldSelection(rowIdx, prop);
}

function toggleFieldSelection(rowIdx: number, prop: string) {
  const has = selectedFields.value.some(
    (f) => f.rowIndex === rowIdx && f.fieldProp === prop,
  );
  if (has) {
    gridStore.setSelectedGridCells(
      selectedGridCells.value.filter(
        (c) =>
          !(
            c.accountIndex === props.index &&
            c.rowIndex === rowIdx &&
            c.fieldProp === prop
          ),
      ),
    );
  } else {
    gridStore.setSelectedGridCells([
      ...selectedGridCells.value,
      { accountIndex: props.index, rowIndex: rowIdx, fieldProp: prop },
    ]);
  }
}

function isFieldSelected(rowIdx: number, prop: string) {
  return selectedFields.value.some((f) => f.rowIndex === rowIdx && f.fieldProp === prop);
}

function isColumnFullySelected(prop: string) {
  return executionRows.value.every((_, i) => isFieldSelected(i, prop));
}

function getColumnWidth(idx: number) {
  return props.columnWidths[idx] || 100;
}

function getFieldSavedStatus(rowIdx: number, prop: string, idx: number | null = null) {
  const val = executionRows.value[rowIdx][prop];
  if (Array.isArray(val) && idx !== null) return val[idx]?.isSaved ?? false;
  return val?.isSaved ?? false;
}

function getItemSavedStates(rowIdx: number, prop: string) {
  const val = executionRows.value[rowIdx][prop];
  if (!Array.isArray(val)) return [getFieldSavedStatus(rowIdx, prop)];
  return val.map((v) => v.isSaved);
}

function addDefaultValue(rowIdx: number, prop: string, e: Event) {
  e.stopPropagation();
  const col = props.multiColumns.find((c) => c.prop === prop);
  if (!col) return;
  const cur = executionRows.value[rowIdx][prop];
  const next = Array.isArray(cur) ? [...cur] : [];
  next.push(getEmptyPlaceholder(col.type));
  executionRows.value[rowIdx][prop] = next;
  emit('executionRowsChange', props.index, executionRows.value);
}

function deleteFieldValue(rowIdx: number, prop: string, e: Event, idx: number | null = null) {
  e.stopPropagation();
  const col = props.multiColumns.find((c) => c.prop === prop);
  if (!col) return;
  const arr = executionRows.value[rowIdx][prop];
  if (arr.length > 1 && idx !== null) arr.splice(idx, 1);
  else executionRows.value[rowIdx][prop] = arr.map(() => getEmptyPlaceholder(col.type));
  emit('executionRowsChange', props.index, executionRows.value);
}

function executionRowsChange(col: any) {
  checkSelectedGridCellsConsistency(col.prop);
  emit('executionRowsChange', props.index, executionRows.value);
}

function checkSelectedGridCellsConsistency(prop: string) {
  if (
    selectedGridCells.value.length &&
    selectedGridCells.value[0]?.fieldProp !== prop
  ) {
    gridStore.setSelectedGridCells([]);
  }
}

function clearAllData() {
  executionRows.value = [];
  gridStore.clearSelectedGridCells();
  closeDrawer();
  initExecutionRows();
}

/** Sortable 偶发把 cursor 留在根节点，松手后全局仍是抓取手势 */
function onExecutionRowDragEnd() {
  document.body.style.removeProperty('cursor');
  document.documentElement.style.removeProperty('cursor');
}

defineExpose({
  clearAllData,
  clearSelection,
  executionRows,
  getEmptyPlaceholder,
  multiColumns: computed(() => props.multiColumns),
  selectAllRows,
  selectedFields,
});

</script>

<template>
  <div class="account-operation-item">
    <div class="row-header">
      <div class="expand-icon-wrapper" @click="toggleExpanded">
        <span class="expand-icon">{{ expanded ? '▼' : '▶' }}</span>
      </div>
      <span class="account-name">
        {{ account.deviceIp }}<template v-if="account.nickName">（{{ account.nickName }}）</template>
      </span>
      <span class="execution-count-label">
        {{ t('account.batchOperation.executeCountLabel', '执行次数:') }}
      </span>
      <div
        @click.stop
        @mousedown.capture="handleExecutionCountMouseDown"
        @touchstart.capture="handleExecutionCountMouseDown"
      >
        <el-input-number
          ref="executionCountInputRef"
          v-model="localExecutionCount"
          :min="1"
          :precision="0"
          controls-position="right"
          size="small"
          class="execution-count-input"
          @blur="handleExecutionCountBlur"
          @change="handleExecutionCountChange"
        />
      </div>
    </div>

    <div v-if="expanded && multiColumns && multiColumns.length > 0" class="row-content">
      <draggable
        v-model="executionRows"
        class="execution-rows-container"
        item-key="__rowDragKey"
        handle=".row-drag-handle"
        direction="vertical"
        :animation="0"
        ghost-class="row-drag-ghost"
        chosen-class="row-drag-chosen"
        @change="handleExecutionRowsReorder"
        @end="onExecutionRowDragEnd"
      >
        <template #item="{ element: row, index: rowIndex }">
          <div
            class="execution-row"
            :style="{
              '--column-count': multiColumns.length,
            }"
          >
            <div
              class="row-drag-handle"
              :title="t('common.dragToSort', '拖动排序')"
            >
              <span class="drag-icon">⠿</span>
            </div>

            <div class="content-row" :style="{ '--column-count': multiColumns.length }">
              <div
                v-for="(column, columnIndex) in multiColumns"
                :key="column.prop"
                class="content-cell"
                :class="[
                  `${column.prop}-cell`,
                  {
                    'column-selected':
                      selectedColumnIndex === columnIndex && isColumnFullySelected(column.prop),
                  },
                ]"
                :style="{
                  width: `${getColumnWidth(columnIndex)}px`,
                  minWidth: `${getColumnWidth(columnIndex)}px`,
                }"
                @click="handleRowClick(rowIndex, column.prop, $event)"
              >
                <div class="field-section">
                  <FieldPlaceholder
                    :value="getRowFieldValue(row, column.prop)"
                    :account-label="accountRowLabel"
                    :account-index="index"
                    :exec-row-index="rowIndex"
                    :field-index="columnIndex"
                    :field-prop="column.prop"
                    :field-config="column"
                    :entry="entry"
                    :platform="platform"
                    :selected="isFieldSelected(rowIndex, column.prop)"
                    :is-saved="getFieldSavedStatus(rowIndex, column.prop)"
                    :item-saved-states="getItemSavedStates(rowIndex, column.prop)"
                    @click="(event, idx) => clickFieldCircle(rowIndex, column, event, idx)"
                    @add-default="(event) => addDefaultValue(rowIndex, column.prop, event)"
                    @delete="(event, idx) => deleteFieldValue(rowIndex, column.prop, event, idx)"
                    @items-reorder="(p) => handleItemsReorder(rowIndex, column.prop, p)"
                    @execution-rows-change="() => executionRowsChange(column)"
                  />
                </div>
              </div>
            </div>
          </div>
        </template>
      </draggable>
    </div>

    <el-drawer
      v-model="drawerVisible"
      :title="drawerTitle"
      destroy-on-close
      direction="rtl"
      size="500px"
      @close="closeDrawer"
    >
      <div class="drawer-content">
        <div v-if="currentFieldConfig" class="field-editor">
          <NumberTypeSelector
            v-if="isVariableNumberField(currentFieldConfig)"
            ref="numberSelector"
            :field-config="currentFieldConfig"
            :form-data="drawerFormData"
            :item-index="currentEditingArrayIndex ?? 0"
            @mode-change="handleNumberModeChange"
          />

          <SubmitForm
            v-else
            ref="drawerFormRef"
            :app-id="appId"
            :base-form="drawerFormData"
            :columns="drawerFormColumns"
            :compliance="isTextFieldType(currentFieldConfig.type)"
            :entry="entry"
            :platform="platform"
            @change="handleFormChange"
          />

          <div class="drawer-actions">
            <ComplianceAiButton
              v-if="isTextFieldType(currentFieldConfig.type)"
              class="drawer-compliance-btn"
              :controller="drawerFormRef?.unifiedAi"
            />
            <el-button @click="closeDrawer">{{ t('common.cancel', '取消') }}</el-button>
            <el-button type="primary" @click="submitDrawerForm">{{ t('common.save', '保存') }}</el-button>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped lang="less">
.account-operation-item {
  .row-header {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    padding: 12px 16px;
    background: var(--el-fill-color-blank);

    .expand-icon-wrapper {
      margin-right: 8px;
      flex-shrink: 0;
      cursor: pointer;
      padding: 4px;
      border-radius: 4px;
    }

    .expand-icon {
      color: var(--el-text-color-secondary);
      font-size: 12px;
    }

    .account-name {
      font-weight: 500;
      color: var(--el-text-color-primary);
      margin-right: 8px;
      flex-shrink: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      max-width: 300px;
    }

    .execution-count-label {
      color: var(--el-text-color-secondary);
      margin-right: 8px;
      font-size: 14px;
    }

    .execution-count-input {
      width: 80px;
    }
  }

  .row-content {
    background: transparent;
  }

  .execution-row {
    margin-bottom: 16px;
    min-height: 60px;
    transition: all 0.3s ease;
    position: relative;
    display: flex;
    align-items: flex-start;

    .row-drag-handle {
      position: absolute;
      top: 50%;
      left: 0;
      width: 18px;
      height: 32px;
      transform: translateY(-50%);
      z-index: 1000;
      cursor: grab;
      touch-action: none;
      user-select: none;
      flex-shrink: 0;
      background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
      border-radius: 6px;
      display: flex;
      align-items: center;
      justify-content: center;

      &:active {
        cursor: grabbing;
      }

      .drag-icon {
        font-size: 12px;
        color: #fff;
        pointer-events: none;
      }
    }

    .content-row {
      flex: 1;
      display: flex;
      align-items: center;
      padding-left: 18px;

      .content-cell {
        flex-shrink: 0;
        overflow: visible;
        box-sizing: border-box;
        min-width: 0;
        width: max-content;
        border: 2px dashed var(--el-border-color);
        border-radius: 6px;

        &.column-selected {
          background-color: var(--el-color-primary-light-9);
          border: 2px dashed var(--el-color-primary);
        }
      }
    }
  }
}

.drawer-content {
  .field-editor {
    :deep(.el-form-item) {
      margin-bottom: 16px;
    }

    :deep(.textarea-wrap.extend) {
      margin-top: 28px;
    }
  }
}

.drawer-actions {
  margin-top: 24px;
  display: flex;
  justify-content: flex-end;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;

  .drawer-compliance-btn {
    margin-right: auto;
  }
}

:deep(.row-drag-ghost) {
  opacity: 0.55;
  background: var(--el-fill-color-light);
  box-sizing: border-box;
  display: flex !important;
  flex-direction: row !important;
  flex-wrap: nowrap !important;
  align-items: flex-start !important;
  min-height: 60px;
}

:deep(.row-drag-chosen) {
  opacity: 0.92;
}

.execution-rows-container {
  width: 100%;
}

:deep(.el-drawer__header) {
  margin-bottom: 12px;
}

:deep(.el-drawer__title) {
  width: 100%;
}
</style>
