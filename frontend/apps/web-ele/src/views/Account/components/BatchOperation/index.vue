<script setup lang="ts">
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  watch,
} from 'vue';
import { useRoute } from 'vue-router';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import {
  CaretBottom,
  CaretTop,
  QuestionFilled,
  Sort,
} from '#/components/AppIcon/element-plus';
import { ElMessage, ElMessageBox } from 'element-plus';

import {
  getDynamicFormDetailApi,
  getSystemScheduleBatchIntervalRangeApi,
  postApplicationManagementTypeApi,
  postSystemScheduleBatchOperateApi,
} from '#/api';
import { useAppArea } from '#/compliance/app-area';
import ComplianceAiButton from '#/compliance/components/ComplianceAiButton.vue';
import ComplianceDrawer from '#/compliance/components/ComplianceDrawer.vue';
import {
  complianceDrawerKey,
  createComplianceDrawer,
} from '#/compliance/panel-coordinator';
import { complianceUnifiedKey } from '#/compliance/unified';
import { useUnifiedAiReview } from '#/compliance/use-unified-ai';
import Slider from '#/components/Slider/index.vue';
import SubmitForm from '#/components/SubmitForm/index.vue';
import TagCascader from '#/components/TagCascader/index.vue';
import { formatDynamicFormColumns } from '#/components/TaskForm/taskFormDynamicColumns';
import { useDictStore } from '#/store';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { useBatchOperationGridStore } from '#/store/modules/batchOperationGrid';
import { formatTimeDivision } from '#/views/Task/component/Fullcalendar/calendarHelpers';

import {
  getBatchScheduleNowMinutes,
  getBatchScheduleMsUntilNextBoundary,
  getBatchScheduleNextSelectableMinute,
  getBatchScheduleTodayKey,
  isBatchScheduleDateDisabled,
  resolveBatchScheduleCurrentDate,
} from '../batchScheduleDate';
import AccountOperationItem from './AccountOperationItem.vue';
import ContextMenu from './ContextMenu.vue';
import { getBatchOperationBaseColumns } from './config';
import AccountMultiSelect from '../Promotion/components/AccountMultiSelect/index.vue';

dayjs.extend(utc);
dayjs.extend(timezone);

const props = defineProps<{
  accountList: Record<string, any>[];
  active?: boolean;
  /** 由父组件传入（与账号页 / BatchPosting 一致），避免抽屉内 route.meta 无 originId */
  appId?: number | string;
  appName?: string;
}>();

const emit = defineEmits<{
  (event: 'refresh'): void;
  (
    event: 'switch-to-schedule-board',
    selectedAccountIds: Array<number | string>,
  ): void;
}>();

const fullCalendarStore = useFullCalendarStore();
const currentDate = ref('');

/** 当天调度时滑杆窗口起始的最小可选分钟（业务时区当前时刻之后第一个 5 分钟边界）；非当天为 undefined */
const timeSlotMinLimit = ref<number | undefined>(undefined);
let timeSlotLimitTimer: ReturnType<typeof setTimeout> | null = null;

function clearTimeSlotLimitTimer() {
  if (timeSlotLimitTimer) {
    clearTimeout(timeSlotLimitTimer);
    timeSlotLimitTimer = null;
  }
}

/**
 * 根据执行日期与业务时区实时计算滑杆可开始时间的下限：
 * - 执行日期为业务时区“今天” → 已过期时间段（当前时刻之前）不可选
 * - 执行日期为未来日期 → 全部时间段保持可选（维持原有逻辑）
 * - 非激活 / 未选日期 / 非当天 → 不施加限制
 * 同时在下一个 5 分钟边界自调度刷新，覆盖时间流逝与业务时区午夜跨天。
 */
function updateTimeSlotLimit() {
  clearTimeSlotLimitTimer();
  if (!props.active) {
    timeSlotMinLimit.value = undefined;
    return;
  }
  const timeZone = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const startDate = submitData.value.startDate;
  if (typeof startDate !== 'string' || startDate === '') {
    timeSlotMinLimit.value = undefined;
    return;
  }
  if (startDate !== getBatchScheduleTodayKey(timeZone)) {
    timeSlotMinLimit.value = undefined;
    return;
  }
  timeSlotMinLimit.value = getBatchScheduleNextSelectableMinute(timeZone);
  const delay = Math.min(
    getBatchScheduleMsUntilNextBoundary(timeZone),
    5 * 60 * 1000 + 1000,
  );
  timeSlotLimitTimer = setTimeout(updateTimeSlotLimit, delay);
}

function updateCurrentDate() {
  currentDate.value = resolveBatchScheduleCurrentDate(
    fullCalendarStore.timeZone.value,
  );
}

function disabledDate(date: Date) {
  return isBatchScheduleDateDisabled(
    date,
    fullCalendarStore.timeZone.value || LOCAL_TIMEZONE,
  );
}

function datePickerChange() {
  submitFormRef.value?.validateField?.('startDate');
}

const dictStore = useDictStore();
const gridStore = useBatchOperationGridStore();
const route = useRoute();

const submitFormRef = ref<InstanceType<typeof SubmitForm>>();
const accountItemMap = ref<
  Record<number, InstanceType<typeof AccountOperationItem>>
>({});
const accountItems = computed(() =>
  scheduleParams.value
    .map((_, index) => accountItemMap.value[index])
    .filter(
      (item): item is InstanceType<typeof AccountOperationItem> => !!item,
    ),
);
const contextMenuRef = ref<InstanceType<typeof ContextMenu>>();

const selectedColumn = ref<Record<string, any> | null>(null);
const selectedColumnIndex = ref(-1);
const contextMenuVisible = ref(false);
const contextMenuX = ref(0);
const contextMenuY = ref(0);
const currentRightClickColumn = ref<Record<string, any> | null>(null);
const currentRightClickIndex = ref(-1);
const resizeTimer = ref<number>();

const formColumns = ref<Record<string, any>[]>([]);
const selectedAccountIds = ref<Array<number | string>>([]);
const postingList = ref<Record<string, any>[]>([]);
const otherColumns = ref<Record<string, any>[]>([]);
const multiColumns = ref<Record<string, any>[]>([]);
const scheduleParams = ref<Record<string, any>[]>([]);
const columnWidths = ref<number[]>([]);
const submitLoading = ref(false);
const tagNameValue = ref<number | string | undefined>();

const submitData = ref<Record<string, any>>({
  globalExecuteCount: 1,
  interval: null,
  programId: null,
  scheduleType: 'SINGLE',
  title: '',
  startDate: null,
  tagId: null,
  timeZone: [0, 1440],
});

/** 间隔时间 Slider 的可选范围（来自 interval-range 接口） */
const intervalRangeLimits = ref<null | { max: number; min: number }>(null);
let intervalRangeTimer: ReturnType<typeof setTimeout> | null = null;
let intervalRangeRequestId = 0;

/** 间隔时间可拖动的最小值：不允许低于 5 分钟 */
const MIN_INTERVAL = 5;

const intervalMin = computed(() => {
  const limits = intervalRangeLimits.value;
  if (!limits) return MIN_INTERVAL;
  return Math.min(Math.max(limits.min, MIN_INTERVAL), limits.max);
});

/** 间隔时间刻度：仅保留起止刻度，带 min 单位 */
const intervalMarks = computed(() => {
  const limits = intervalRangeLimits.value;
  if (!limits) return {};
  return {
    [intervalMin.value]: `${intervalMin.value}min`,
    [limits.max]: `${limits.max}min`,
  };
});

function formatIntervalTooltip(value: number) {
  return `${value}min`;
}

/** 账号执行次数之和 */
const totalExecuteCount = computed(() =>
  scheduleParams.value.reduce(
    (sum, item) => sum + (Number(item.executeCount) || 0),
    0,
  ),
);

async function fetchIntervalRange() {
  if (!props.active) return;
  const timeZone = submitData.value.timeZone;
  if (!Array.isArray(timeZone) || timeZone.length < 2) return;
  const executeCount = totalExecuteCount.value;
  if (executeCount <= 0) {
    intervalRangeLimits.value = null;
    return;
  }
  const requestId = ++intervalRangeRequestId;
  try {
    const res: any = await getSystemScheduleBatchIntervalRangeApi({
      windowStartTime: formatTimeDivision(timeZone[0]),
      windowEndTime: formatTimeDivision(timeZone[1]),
      executeCount,
    });
    if (requestId !== intervalRangeRequestId) return;
    const body = res?.data ?? res ?? {};
    const rawMin = Array.isArray(body) ? body[0] : body.minInterval;
    const rawMax = Array.isArray(body) ? body[1] : body.maxInterval;
    const minInterval = Number(rawMin);
    const maxInterval = Number(rawMax);
    if (!Number.isFinite(minInterval) || !Number.isFinite(maxInterval)) return;
    const min = Math.min(minInterval, maxInterval);
    const max = Math.max(minInterval, maxInterval);
    intervalRangeLimits.value = { min, max };

    const selectableMin = Math.min(Math.max(min, MIN_INTERVAL), max);
    const current = Number(submitData.value.interval);
    submitData.value.interval =
      submitData.value.interval === null ||
      submitData.value.interval === undefined ||
      submitData.value.interval === ''
        ? max
        : Math.min(
            Math.max(Number.isFinite(current) ? current : max, selectableMin),
            max,
          );
  } catch {}
}

function scheduleFetchIntervalRange() {
  if (intervalRangeTimer) clearTimeout(intervalRangeTimer);
  intervalRangeTimer = setTimeout(() => {
    intervalRangeTimer = null;
    fetchIntervalRange();
  }, 300);
}

function parseAppIdFromAccountPath(path: string) {
  const m = path.replace(/\/+$/, '').match(/\/account\/([^/]+)$/i);
  return m?.[1];
}

function isNonEmptyId(v: unknown): v is number | string {
  if (v === undefined || v === null) return false;
  if (typeof v === 'string' && v.trim() === '') return false;
  return true;
}

const resolvedAppId = computed(() => {
  if (isNonEmptyId(props.appId)) {
    return props.appId as number | string;
  }
  const meta = route.meta as Record<string, unknown>;
  const fromMeta = meta.originId ?? meta.appId;
  if (isNonEmptyId(fromMeta)) {
    return fromMeta as number | string;
  }
  const fromPath = parseAppIdFromAccountPath(route.path);
  return (fromPath ?? '') as number | string;
});

const resolvedAppName = computed(() => {
  if (typeof props.appName === 'string' && props.appName.trim() !== '') {
    return props.appName;
  }
  return String(route.meta.title || '');
});

/**
 * 整页共用一个合规上下文：顶部表单、账号表格单元格的检测结果统一进入同一个悬浮抽屉，
 * 底部 AI 复查也一次性覆盖所有已注册字段。
 */
const complianceAppId = computed(() => {
  const value = resolvedAppId.value;
  return value === undefined || value === null || value === ''
    ? ''
    : String(value);
});
const compliancePlatform = computed(() => resolvedAppName.value || '');
const complianceDomain = useAppArea(complianceAppId);
const pageUnifiedAi = useUnifiedAiReview(compliancePlatform, {
  appId: complianceAppId,
  domain: complianceDomain,
});
const pageComplianceDrawer = createComplianceDrawer();
/** 抽屉关闭后的重新打开入口与总风险数 */
const pageRiskCount = pageComplianceDrawer.riskCount;
provide(complianceUnifiedKey, pageUnifiedAi);
provide(complianceDrawerKey, pageComplianceDrawer);
function t(key: string, fallback: string) {
  const value = $t(key as never) as string;
  return value && value !== key ? value : fallback;
}

function initFormColumns() {
  const baseColumns = getBatchOperationBaseColumns();
  /** 必须与动态列合并，否则 programChange 里写入的 otherColumns 会被覆盖，页面上看不到表单 */
  formColumns.value = [...baseColumns, ...otherColumns.value];
  formColumns.value.forEach((item) => {
    // 动态表单的 prop 名不一定在合规白名单内，文本字段显式开启检测
    if (
      ['input', 'textarea'].includes(item.type) &&
      item.compliance === undefined
    ) {
      item.compliance = true;
    }
    if (item.prop === 'appId') {
      item.options = [
        { appId: resolvedAppId.value, appName: resolvedAppName.value },
      ];
      submitData.value.appId = resolvedAppId.value;
    }
    if (item.prop === 'programId') {
      item.options = postingList.value;
      item.change = programChange;
    }
  });
}

function isSameAccountId(rowId: unknown, selectedId: unknown) {
  return String(rowId) === String(selectedId);
}

function defaultCellForColumn(column: Record<string, any>) {
  if (
    column.type === 'uploadFile' ||
    column.type === 'uploadVideo' ||
    column.type === 'uploadImg'
  ) {
    return [{ isSaved: false, value: {} }];
  }
  const dv = column.defaultValue;
  const cell = dv === undefined || dv === null ? '' : dv;
  return [{ isSaved: false, value: cell }];
}

function shapeExecutionRows(
  rows: Record<string, any>[] | undefined,
  executeCount: number,
): Record<string, any>[] {
  const count = Math.max(1, executeCount || 1);
  const cols = multiColumns.value;
  const next = (Array.isArray(rows) ? rows : []).map((r) => ({ ...r }));
  while (next.length < count) {
    next.push({});
  }
  if (next.length > count) {
    next.splice(count);
  }
  next.forEach((row) => {
    cols.forEach((column) => {
      const prop = String(column.prop);
      let cur = row[prop];
      if (cur === undefined || cur === null) {
        row[prop] = defaultCellForColumn(column);
        return;
      }
      if (!Array.isArray(cur)) {
        if (cur && typeof cur === 'object' && 'value' in cur) {
          row[prop] = [cur];
        } else {
          row[prop] = defaultCellForColumn(column);
        }
      }
    });
  });
  return next;
}

function updateScheduleParams() {
  const oldMap: Record<string, any> = {};
  scheduleParams.value.forEach((item) => {
    oldMap[String(item.accountId)] = item;
  });
  scheduleParams.value = selectedAccountIds.value
    .map((accountId) => {
      const account = props.accountList.find((el) =>
        isSameAccountId(el.id, accountId),
      );
      if (!account) return null;
      const old = oldMap[String(accountId)];
      const executeCount =
        old?.executeCount ?? submitData.value.globalExecuteCount ?? 1;
      const next: Record<string, any> = old
        ? {
            ...old,
            accountId,
            deviceIp: account.deviceIp,
            nickName: account.nickName,
          }
        : {
            accountId,
            deviceIp: account.deviceIp,
            nickName: account.nickName,
            executeCount,
          };
      next.executeCount = executeCount;
      next.expanded = old?.expanded ?? true;
      next.executionRows = shapeExecutionRows(
        next.executionRows,
        next.executeCount,
      );
      next.executionRows.forEach((row: Record<string, any>, ri: number) => {
        row.__rowDragKey = row.__rowDragKey ?? `${next.accountId}-${ri}`;
      });
      return next;
    })
    .filter(Boolean) as Record<string, any>[];
  nextTick(calculateColumnWidths);
}

function getColumnWidth(columnIndex: number) {
  return columnWidths.value[columnIndex] || 200;
}

function getColumnControlTip(column: Record<string, any>) {
  const tip =
    column?.controlTip ??
    column?.tip ??
    column?.description ??
    column?.remark ??
    '';
  return String(tip || '').trim();
}

const sortConfig = ref<{
  column: null | string;
  direction: 'asc' | 'desc' | null;
}>({
  column: null,
  direction: null,
});
const preSortState = ref<Record<string, any>[] | null>(null);

function savePreSortState() {
  preSortState.value = JSON.parse(JSON.stringify(scheduleParams.value));
}

function restorePreSortState() {
  if (!preSortState.value) return;
  scheduleParams.value = JSON.parse(JSON.stringify(preSortState.value));
}

function clearSortState() {
  sortConfig.value = { column: null, direction: null };
  preSortState.value = null;
}

function handleSort(column: Record<string, any>, _columnIndex: number) {
  if (sortConfig.value.column === column.prop) {
    if (sortConfig.value.direction === 'asc') {
      sortConfig.value.direction = 'desc';
    } else if (sortConfig.value.direction === 'desc') {
      sortConfig.value.direction = null;
      sortConfig.value.column = null;
      restorePreSortState();
      return;
    } else {
      sortConfig.value.direction = 'asc';
      savePreSortState();
    }
  } else {
    savePreSortState();
    sortConfig.value.column = column.prop;
    sortConfig.value.direction = 'asc';
  }
  sortAccountData();
}

function getSortIconState(columnProp: string): 'asc' | 'desc' | 'none' {
  if (sortConfig.value.column === columnProp) {
    return sortConfig.value.direction === 'asc' ? 'asc' : 'desc';
  }
  return 'none';
}

function extractSortValue(value: any, fieldType: string) {
  if (!value) return '';

  if (
    fieldType === 'uploadFile' ||
    fieldType === 'uploadVideo' ||
    fieldType === 'uploadImg'
  ) {
    if (typeof value === 'object') {
      const hasFileName = value.fileName;
      if (!hasFileName) return '\uFFFF';
      return value.fileName;
    }
    if (typeof value === 'string' && value.includes('.')) {
      return value.split('/').pop()!.split('\\').pop()!;
    }
    return value.toString();
  }

  if (['inputNumber', 'variableNumber'].includes(fieldType)) {
    const num = Number(value);
    return Number.isNaN(num) ? 0 : num;
  }

  return value.toString();
}

function compareMixedAsc(a: string, b: string) {
  const extractNumberStrings = (str: string) => str.match(/\d+/g) || [];
  const hasChinese = (str: string) => /\p{Script=Han}/u.test(str);
  const getSpecialPriority = (str: string) =>
    str.includes('-') ? 1 : str.includes('_') ? 2 : 3;

  const aNumStrings = extractNumberStrings(a);
  const bNumStrings = extractNumberStrings(b);
  const maxLen = Math.max(aNumStrings.length, bNumStrings.length, 1);

  for (let i = 0; i < maxLen; i++) {
    const av = aNumStrings[i];
    const bv = bNumStrings[i];
    if (av !== undefined && bv === undefined) return -1;
    if (av === undefined && bv !== undefined) return 1;
    if (av !== bv) {
      return av! < bv! ? -1 : av! > bv! ? 1 : 0;
    }
  }

  const ap = getSpecialPriority(a);
  const bp = getSpecialPriority(b);
  if (ap !== bp) return ap - bp;

  const aCn = hasChinese(a);
  const bCn = hasChinese(b);
  if (aCn !== bCn) return aCn ? 1 : -1;

  if (aCn && bCn) {
    return a.localeCompare(b, 'zh-CN', { sensitivity: 'base' });
  }
  return a.localeCompare(b, 'zh-CN', { numeric: true, sensitivity: 'base' });
}

function compareValues(aValue: any, bValue: any, fieldType: string) {
  const aIsEmpty =
    !aValue || aValue === '' || aValue === null || aValue === undefined;
  const bIsEmpty =
    !bValue || bValue === '' || bValue === null || bValue === undefined;

  if (aIsEmpty && bIsEmpty) return 0;
  if (aIsEmpty) return 1;
  if (bIsEmpty) return -1;

  const aStr = extractSortValue(aValue, fieldType);
  const bStr = extractSortValue(bValue, fieldType);

  if (['inputNumber', 'variableNumber'].includes(fieldType)) {
    const aNum = Number(aValue);
    const bNum = Number(bValue);
    if (Number.isNaN(aNum) && Number.isNaN(bNum)) return 0;
    if (Number.isNaN(aNum)) return 1;
    if (Number.isNaN(bNum)) return -1;
    return aNum - bNum;
  }

  const getCategory = (s: string) => {
    const ch = (s || '').toString().trim()[0] || '';
    if (/\d/.test(ch)) return 0;
    if (/[A-Z]/.test(ch)) return 1;
    if (/[a-z]/.test(ch)) return 2;
    if (/\p{Script=Han}/u.test(ch)) return 3;
    return 4;
  };

  const ca = getCategory(aStr);
  const cb = getCategory(bStr);
  if (ca !== cb) return ca - cb;

  if (ca === 1 || ca === 2) {
    const r = aStr.toLowerCase().localeCompare(bStr.toLowerCase());
    if (r !== 0) return r;
    return aStr.localeCompare(bStr);
  }

  if (/[\d_-]|\p{Script=Han}/u.test(aStr + bStr)) {
    return compareMixedAsc(aStr, bStr);
  }

  return aStr.localeCompare(bStr, 'zh-CN', {
    numeric: true,
    sensitivity: 'base',
  });
}

function sortAccountData() {
  const columnProp = sortConfig.value.column;
  const direction = sortConfig.value.direction;

  if (!columnProp || !direction) {
    restorePreSortState();
    return;
  }

  const fieldConfig = multiColumns.value.find((col) => col.prop === columnProp);
  const fieldType = fieldConfig ? fieldConfig.type : 'text';

  scheduleParams.value = scheduleParams.value.map((account) => {
    if (!account.executionRows?.length) return account;

    const rowFirstValues = account.executionRows.map(
      (row: Record<string, any>, rowIndex: number) => {
        const fieldData = row[columnProp];
        let firstValue = '';
        let isEmpty = true;

        if (fieldData && Array.isArray(fieldData) && fieldData.length > 0) {
          const firstItem = fieldData[0];

          if (
            firstItem &&
            typeof firstItem === 'object' &&
            firstItem.value !== undefined
          ) {
            firstValue = firstItem.value;
            if (
              fieldType === 'uploadFile' ||
              fieldType === 'uploadVideo' ||
              fieldType === 'uploadImg'
            ) {
              isEmpty = !firstItem.value || !firstItem.value.fileName;
            } else {
              isEmpty =
                firstValue === '' ||
                firstValue === null ||
                firstValue === undefined;
            }
          } else if (firstItem !== undefined) {
            firstValue = firstItem;
            if (
              fieldType === 'uploadFile' ||
              fieldType === 'uploadVideo' ||
              fieldType === 'uploadImg'
            ) {
              isEmpty = !firstItem || !firstItem.fileName;
            } else {
              isEmpty =
                firstValue === '' ||
                firstValue === null ||
                firstValue === undefined;
            }
          }
        }

        return { rowIndex, firstValue, fieldData, isEmpty };
      },
    );

    rowFirstValues.sort((a, b) => {
      if (a.isEmpty && !b.isEmpty) return 1;
      if (!a.isEmpty && b.isEmpty) return -1;
      if (a.isEmpty && b.isEmpty) return 0;
      const result = compareValues(a.firstValue, b.firstValue, fieldType);
      return direction === 'asc' ? result : -result;
    });

    const newExecutionRows = account.executionRows.map(
      (originalRow: Record<string, any>, originalIndex: number) => {
        const newRow = { ...originalRow };
        const sortedItem = rowFirstValues[originalIndex];
        if (sortedItem) {
          newRow[columnProp] = sortedItem.fieldData;
        }
        return newRow;
      },
    );

    return { ...account, executionRows: newExecutionRows };
  });
}

const tableHeaderStyle = computed(() => {
  const count = multiColumns.value.length;
  if (!count) return {};
  return {
    '--column-count': count,
    gridTemplateColumns: multiColumns.value
      .map((_, index) => `${getColumnWidth(index)}px`)
      .join(' '),
  };
});

function measureHeaderCellWidth(el: HTMLElement) {
  const label = el.querySelector('.column_label') as HTMLElement | null;
  const style = getComputedStyle(el);
  const extra =
    parseFloat(style.paddingLeft) +
    parseFloat(style.paddingRight) +
    parseFloat(style.borderLeftWidth) +
    parseFloat(style.borderRightWidth);
  if (label) return Math.ceil(label.scrollWidth + extra);
  return el.scrollWidth;
}

/** 测量单元格内容自然宽度（不受已设置的列宽 inline style 影响） */
function measureContentCellWidth(el: HTMLElement) {
  const inner =
    (el.querySelector('.field-circles-area') as HTMLElement | null) ??
    (el.querySelector('.field-placeholder') as HTMLElement | null) ??
    (el.querySelector('.field-section') as HTMLElement | null);
  const style = getComputedStyle(el);
  const extra =
    parseFloat(style.paddingLeft) +
    parseFloat(style.paddingRight) +
    parseFloat(style.borderLeftWidth) +
    parseFloat(style.borderRightWidth);
  if (inner) return Math.ceil(inner.scrollWidth + extra);
  return el.scrollWidth;
}

let columnWidthRaf = 0;
let pendingResetBeforeMeasure = false;

function runColumnWidthMeasure() {
  const container = document.querySelector(
    '.table_container',
  ) as HTMLElement | null;
  const cnt = multiColumns.value.length;
  if (!container || cnt === 0) return;
  const cw = container.clientWidth - 18;
  const avg = Math.floor(cw / cnt);
  const aw: number[] = [];
  const hs = container.querySelectorAll('.table_header .header_cell');
  const cs = container.querySelectorAll('.content-cell');
  multiColumns.value.forEach((_, i) => {
    let m = 200;
    if (hs[i]) {
      m = Math.max(m, measureHeaderCellWidth(hs[i] as HTMLElement));
    }
    cs.forEach((el, j) => {
      if (j % cnt === i) {
        m = Math.max(m, measureContentCellWidth(el as HTMLElement));
      }
    });
    aw.push(m);
  });
  const total = aw.reduce((a, b) => a + b, 0);
  columnWidths.value = total <= cw ? Array(cnt).fill(avg) : aw;
}

function calculateColumnWidths(resetBeforeMeasure = false) {
  if (!props.active) return;
  if (resetBeforeMeasure) pendingResetBeforeMeasure = true;
  if (columnWidthRaf) cancelAnimationFrame(columnWidthRaf);

  nextTick(() => {
    columnWidthRaf = requestAnimationFrame(() => {
      const reset = pendingResetBeforeMeasure;
      pendingResetBeforeMeasure = false;
      if (reset) {
        columnWidths.value = [];
        // 重置列宽后再等一帧布局，才能测到缩小后的内容宽度
        columnWidthRaf = requestAnimationFrame(() => {
          columnWidthRaf = 0;
          runColumnWidthMeasure();
        });
        return;
      }
      columnWidthRaf = 0;
      runColumnWidthMeasure();
    });
  });
}

function handleWindowResize() {
  if (!props.active) return;
  if (resizeTimer.value) window.clearTimeout(resizeTimer.value);
  resizeTimer.value = window.setTimeout(() => {
    calculateColumnWidths();
  }, 180);
}

async function getTaskList() {
  try {
    updateCurrentDate();
    const id = resolvedAppId.value;
    if (!isNonEmptyId(id)) {
      postingList.value = [];
      ElMessage.warning(
        t(
          'account.batchOperation.missingAppId',
          '未获取到应用 ID，请从账号菜单进入推广后再试',
        ),
      );
      return;
    }
    const res: any = await postApplicationManagementTypeApi({
      applicationStatus: 0,
      bizTypes: ['DAILY_TASK'],
      id,
      systemConfig: 1,
    });
    const raw = res?.data;
    postingList.value = Array.isArray(raw)
      ? raw
      : Array.isArray(res)
        ? res
        : [];
  } catch {}
}

async function programChange(id: number | string) {
  try {
    if (!id) {
      multiColumns.value = [];
      otherColumns.value = [];
      scheduleParams.value = [];
      columnWidths.value = [];
      selectedColumn.value = null;
      selectedColumnIndex.value = -1;
      contextMenuVisible.value = false;
      clearSortState();
      gridStore.clearSelectedGridCells();
      initFormColumns();
      return;
    }
    const res: any = await getDynamicFormDetailApi(id);
    clearSortState();
    columnWidths.value = [];
    const body = res?.data ?? res;
    const apiForm = Array.isArray(body?.form) ? body.form : [];

    const formData = [
      ...apiForm,
      {
        currentId: '1762148918185-126050',
        dateFormat: 'YYYY-MM-DD HH:mm:ss',
        disabled: true,
        label: t('account.batchOperation.executeTime', '执行时间'),
        multiModal: true,
        multiModalShow: true,
        prop: 'executionTime',
        required: false,
        show: false,
        showTime: true,
        status: 'enable',
        type: 'date',
        valueFormat: 'YYYY-MM-DD HH:mm:ss',
      },
    ];
    const filteredFormData = formData.filter(
      (item) => item.multiModal !== true,
    );
    const multiFormData = formData.filter(
      (item) => item.multiModal === true && item.multiModalShow !== false,
    );
    otherColumns.value = await formatDynamicFormColumns(
      { form: filteredFormData },
      {
        dictInfo: dictStore.dictInfo,
        submitData,
        t: (key: string) => {
          return ($t(key as never) as string) || key;
        },
      },
    );
    multiColumns.value = await formatDynamicFormColumns(
      { form: multiFormData },
      {
        dictInfo: dictStore.dictInfo,
        submitData,
        t: (key: string) => {
          return ($t(key as never) as string) || key;
        },
      },
    );

    multiColumns.value.forEach((el) => {
      if (el.defaultValue != null && el.defaultValue !== '') {
        submitData.value[el.prop] = el.defaultValue;
      }
    });
    otherColumns.value.forEach((el) => {
      if (el.defaultValue != null && el.defaultValue !== '') {
        submitData.value[el.prop] = el.defaultValue;
      }
    });

    initFormColumns();
    updateScheduleParams();
    // 与旧项目一致：任务切换后强制重算一次列宽（即使列 prop 未变化）
    nextTick(() => {
      calculateColumnWidths();
    });
    nextTick(() => {
      accountItems.value.forEach((i) => i.clearSelection?.());
    });
  } catch {}
}

function setAccountItemRef(el: any, index: number) {
  if (el) {
    accountItemMap.value[index] = el as InstanceType<
      typeof AccountOperationItem
    >;
  } else {
    delete accountItemMap.value[index];
  }
}

function handleTagPathChange(
  _pathArray: unknown,
  selectedNode: null | { id?: number | string },
) {
  submitData.value.tagId = selectedNode?.id;
}

function extractRowValue(value: any, columnType: string) {
  if (Array.isArray(value)) {
    if (
      columnType === 'uploadFile' ||
      columnType === 'uploadVideo' ||
      columnType === 'uploadImg'
    ) {
      return value
        .map((item) => {
          if (item && typeof item === 'object' && item.value) {
            if (Array.isArray(item.value)) return item.value;
            return [item.value];
          }
          return item;
        })
        .flat();
    }
    const mapped = value.map((item) => {
      if (item && typeof item === 'object' && item.value !== undefined) {
        return item.value;
      }
      return item;
    });
    if (mapped.length === 1) return mapped[0];
    return mapped;
  }
  if (value && typeof value === 'object' && value.value !== undefined) {
    return value.value;
  }
  return value;
}

function isNotEmpty(value: any): boolean {
  if (value === null || value === undefined) return false;
  if (typeof value === 'string') return value.trim() !== '';
  if (Array.isArray(value)) {
    return value.length > 0 && value.some((item) => isNotEmpty(item));
  }
  if (typeof value === 'object') {
    const keys = Object.keys(value);
    if (keys.length === 0) return false;
    return keys.some((key) => isNotEmpty(value[key]));
  }
  return true;
}

function handleExecutionCountChange(index: number, count: number) {
  const acc = scheduleParams.value[index];
  if (!acc) return;
  acc.executeCount = count;
  acc.executionRows = shapeExecutionRows(acc.executionRows, count);
  acc.executionRows.forEach((row: Record<string, any>, ri: number) => {
    row.__rowDragKey = row.__rowDragKey ?? `${acc.accountId}-${ri}`;
  });
  if (preSortState.value) {
    savePreSortState();
  }
}

function handleExecutionRowsChange(index: number, rows: Record<string, any>[]) {
  if (!scheduleParams.value[index]) return;
  scheduleParams.value[index].executionRows = rows;
  if (preSortState.value) {
    savePreSortState();
  }
}

function createNewRows(count: number) {
  const rows: Record<string, any>[] = [];
  const safeCount = Math.max(0, Number(count) || 0);
  for (let i = 0; i < safeCount; i++) {
    rows.push(shapeExecutionRows([], 1)[0] || {});
  }
  return rows;
}

function updateExecutionCounts(count: number) {
  const newCount = Math.max(1, Number(count) || 1);
  scheduleParams.value.forEach((account) => {
    const oldRows = Array.isArray(account.executionRows)
      ? account.executionRows
      : [];
    const oldCount = oldRows.length;

    account.executeCount = newCount;

    if (newCount > oldCount) {
      const additionalRows = createNewRows(newCount - oldCount);
      account.executionRows = [...oldRows, ...additionalRows];
    } else if (newCount < oldCount) {
      account.executionRows = oldRows.slice(0, newCount);
    } else {
      account.executionRows = shapeExecutionRows(oldRows, newCount);
    }

    account.executionRows.forEach((row: Record<string, any>, ri: number) => {
      row.__rowDragKey = row.__rowDragKey ?? `${account.accountId}-${ri}`;
    });
  });

  calculateColumnWidths();
}

function handleGlobalExecuteCountChange(value: number | undefined) {
  const newCount = Number(value ?? submitData.value.globalExecuteCount);
  if (newCount > 0) {
    updateExecutionCounts(newCount);
  }
}

function selectColumn(col: Record<string, any>, i: number) {
  selectedColumn.value = col;
  selectedColumnIndex.value = i;
}

function checkSelectedGridCellsConsistency(prop: string) {
  const cells = gridStore.selectedGridCells;
  if (cells.length && cells[0]?.fieldProp !== prop) {
    gridStore.clearSelectedGridCells();
  }
}

function handleToggleExpanded(index: number, expanded: boolean) {
  const row = scheduleParams.value[index];
  if (row) row.expanded = expanded;
}

function handleHeaderClick(col: Record<string, any>, i: number) {
  if (selectedColumn.value?.prop === col.prop) {
    clearSelection();
  } else {
    selectColumn(col, i);
    accountItems.value.forEach((c) => {
      nextTick(() => c.selectAllRows?.());
    });
  }
}

function handleHeaderRightClick(
  e: MouseEvent,
  col: Record<string, any>,
  i: number,
) {
  e.preventDefault();
  e.stopPropagation();
  checkSelectedGridCellsConsistency(col.prop);
  currentRightClickColumn.value = col;
  currentRightClickIndex.value = i;
  contextMenuX.value = e.clientX;
  contextMenuY.value = e.clientY;
  contextMenuVisible.value = true;
  setTimeout(
    () => document.addEventListener('mousedown', handleDocumentMouseDown),
    0,
  );
}

function isEventInsideContextMenu(target: EventTarget | null) {
  const root = contextMenuRef.value?.$el as HTMLElement | undefined;
  if (!root || !target) return false;
  return root.contains(target as Node);
}

function hideContextMenu() {
  contextMenuRef.value?.commitBatchAddOnClose?.();
  contextMenuVisible.value = false;
  document.removeEventListener('mousedown', handleDocumentMouseDown);
}

function handleDocumentMouseDown(e: MouseEvent) {
  if (!contextMenuVisible.value) return;
  if (isEventInsideContextMenu(e.target)) return;

  const root = contextMenuRef.value?.$el as HTMLElement | undefined;
  const active = document.activeElement as HTMLElement | null;
  // 先让菜单内焦点元素失焦，再关闭，避免 v-if 销毁导致 blur 不触发
  if (active && root?.contains(active)) {
    active.blur();
  }
  hideContextMenu();
}

function selectAllRows() {
  if (!currentRightClickColumn.value || currentRightClickIndex.value < 0)
    return;
  selectColumn(currentRightClickColumn.value, currentRightClickIndex.value);
  accountItems.value.forEach((c) => {
    nextTick(() => c.selectAllRows?.());
  });
  hideContextMenu();
}

function clearSelection() {
  selectedColumn.value = null;
  selectedColumnIndex.value = -1;
  accountItems.value.forEach((c) => c.clearSelection?.());
  hideContextMenu();
}

function handleClearColumnSelection() {
  selectedColumn.value = null;
  selectedColumnIndex.value = -1;
  gridStore.clearSelectedGridCells();
  hideContextMenu();
}

function isEmptyPlaceholder(it: any, columnType: string) {
  if (!it || it.value === undefined) return true;
  if (it.isSaved === false) return true;
  const v = it.value;
  if (
    columnType === 'uploadFile' ||
    columnType === 'uploadVideo' ||
    columnType === 'uploadImg'
  ) {
    return !v || (Array.isArray(v) ? !v.length : !v.fileUrl);
  }
  return v == null || String(v).trim() === '';
}

function generateRandomValue(col: Record<string, any>) {
  if (!col?.options?.length) return '';
  const idx = Math.floor(Math.random() * col.options.length);
  return col.labelKey ? col.options[idx][col.labelKey] : col.options[idx];
}

function generateNumberValue(
  col: Record<string, any>,
  mode: string,
  data: Record<string, any>,
  idx = 0,
) {
  const p = col.prop as string;
  switch (mode) {
    case 'fixed':
      return Number(data[p]) || 0;
    case 'range': {
      const vMin = Number(data[`${p}_min`]);
      const vMax = Number(data[`${p}_max`]);
      if (!vMin && vMin !== 0) return col.min ?? 0;
      if (!vMax && vMax !== 0) return vMin;
      if (vMin >= vMax) return vMin;
      return Math.floor(Math.random() * (vMax - vMin + 1)) + vMin;
    }
    case 'increment': {
      const initial = Number(data[`${p}_initial`]);
      const step = Number(data[`${p}_step`]);
      if (!initial && initial !== 0) return col.min ?? 0;
      if (!step && step !== 0) return initial;
      return initial + step * idx;
    }
    default:
      return 0;
  }
}

function batchFillDataToAllAccounts(p: string, arr: any) {
  if (!p || !arr?.length) return;
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) return;

  const hasSelectedField = accountItems.value.some((c) =>
    c.selectedFields?.some((f) => f.fieldProp === p),
  );
  if (!hasSelectedField) {
    ElMessage.warning(
      t('account.batchOperation.selectFieldFirst', '请先选择要填充的字段'),
    );
    return;
  }

  const useSequentialValues = [
    'uploadFile',
    'uploadVideo',
    'uploadImg',
  ].includes(col.type);
  const isUpload = useSequentialValues;
  let g = 0;
  // 先固定选中数量：循环中 clearSelection 会导致最后一行误判为单格，按全部素材扩出多余空占位
  const selectedCellCount = gridStore.selectedGridCells.filter(
    (cell) => cell.fieldProp === p,
  ).length;

  accountItems.value.forEach((c, ai) => {
    const s = c.selectedFields?.filter((f) => f.fieldProp === p);
    if (!s?.length) return;
    s.forEach((f) => {
      const row = c.executionRows?.[f.rowIndex];
      if (!row) return;
      let v = row[p];
      const ph = Array.isArray(v)
        ? [...v]
        : v?.value !== undefined
          ? [v]
          : [{ value: isUpload ? {} : '', isSaved: false }];
      const defaultEmpty = ph
        .map((it: any, i: number) =>
          isEmptyPlaceholder(it, col.type) ? i : -1,
        )
        .filter((i: number) => i !== -1);
      let emptyPlaceholders = [...defaultEmpty];
      if (selectedCellCount <= 1) {
        if (useSequentialValues && defaultEmpty.length < arr.length) {
          for (let i = 0; i < arr.length - defaultEmpty.length; i++) {
            emptyPlaceholders.push(ph.length + i);
          }
        }
      }
      const maxIdx = Math.max(ph.length - 1, ...emptyPlaceholders, -1);
      while (ph.length <= maxIdx) {
        ph.push({ value: isUpload ? {} : '', isSaved: false });
      }
      emptyPlaceholders.forEach((idx: number) => {
        if (arr._isRandom) {
          ph[idx] = { value: generateRandomValue(col), isSaved: true };
        } else if (arr._isNumberMode) {
          const mode = arr._mode || 'fixed';
          const gen = generateNumberValue(col, mode, arr._formData, g);
          ph[idx] = { value: gen, isSaved: true, _mode: mode };
          g++;
        } else if (col.type === 'textarea' || useSequentialValues) {
          if (arr.length === 1) {
            ph[idx] = { value: arr[0], isSaved: true };
          } else if (g < arr.length) {
            ph[idx] = { value: arr[g], isSaved: true };
            g++;
          }
        } else if (arr.length === 1) {
          ph[idx] = { value: arr[0], isSaved: true };
        } else if (g < arr.length) {
          ph[idx] = { value: arr[g], isSaved: true };
          g++;
        }
      });
      row[p] = ph;
      handleExecutionRowsChange(ai, c.executionRows as Record<string, any>[]);
    });
  });
}

function handleBatchFillData(prop: string, data: any) {
  const arr = Array.isArray(data) ? data : [data];
  batchFillDataToAllAccounts(prop, arr);
  clearSelection();
}

function getBatchAddTargetCells(fieldProp: string) {
  const selectedCells = gridStore.selectedGridCells.filter(
    (cell) => cell.fieldProp === fieldProp,
  );
  if (selectedCells.length) return selectedCells;

  const columnProp =
    selectedColumn.value?.prop ?? currentRightClickColumn.value?.prop;
  if (columnProp !== fieldProp) return [];

  const cells: Array<{
    accountIndex: number;
    fieldProp: string;
    rowIndex: number;
  }> = [];
  scheduleParams.value.forEach((acc, accountIndex) => {
    (acc.executionRows || []).forEach(
      (_: Record<string, any>, rowIndex: number) => {
        cells.push({ accountIndex, fieldProp, rowIndex });
      },
    );
  });
  return cells;
}

function getChildExecutionRows(
  child: InstanceType<typeof AccountOperationItem>,
) {
  const rows = child.executionRows as
    | Record<string, any>[]
    | { value: Record<string, any>[] };
  return Array.isArray(rows) ? rows : rows?.value;
}

function batchAddPlaceholder(p: string, cnt = 1) {
  if (!p) {
    ElMessage.warning(
      t('account.batchOperation.selectColumnFirst', '请先选择列'),
    );
    return;
  }
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) return;

  const targetCells = getBatchAddTargetCells(p);
  if (!targetCells.length) {
    ElMessage.warning(
      t('account.batchOperation.selectColumnOrField', '请先选择列或单元格'),
    );
    return;
  }

  const isUpload = ['uploadFile', 'uploadVideo', 'uploadImg'].includes(
    col.type,
  );
  const touched = new Set<number>();
  targetCells.forEach((cell) => {
    const child = accountItemMap.value[cell.accountIndex];
    if (!child) return;
    const rows = getChildExecutionRows(child);
    const row = rows?.[cell.rowIndex];
    if (!row) return;
    const v = row[p];
    let arr: any[] = [];
    if (Array.isArray(v)) arr = [...v];
    else if (v?.value !== undefined) arr = [v];
    else arr = [{ value: '', isSaved: false }];
    const emptyItem = child.getEmptyPlaceholder(col.type);
    for (let i = 0; i < cnt; i++) {
      arr.push(
        isUpload
          ? { ...emptyItem, value: { ...(emptyItem.value || {}) } }
          : { ...emptyItem },
      );
    }
    row[p] = arr;
    touched.add(cell.accountIndex);
  });
  touched.forEach((ai) => {
    const child = accountItemMap.value[ai];
    const rows = child ? getChildExecutionRows(child) : undefined;
    if (rows) handleExecutionRowsChange(ai, rows);
  });
  nextTick(() => calculateColumnWidths(true));
}

function handleBatchAddPlaceholder(p: string, cnt = 1) {
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) {
    ElMessage.warning(
      t('account.batchOperation.fieldNotExistShort', `字段不存在: ${p}`),
    );
    return;
  }
  accountItems.value.forEach((c, ai) => {
    if (!c.selectedFields?.length) return;
    c.selectedFields.forEach((f) => {
      if (f.fieldProp === p) {
        const row = c.executionRows?.[f.rowIndex];
        if (!row) return;
        const arr = row[p];
        if (!Array.isArray(arr)) return;
        const cfg = c.multiColumns.find((x: any) => x.prop === p);
        if (cfg) {
          for (let i = 0; i < cnt; i++) {
            arr.push(c.getEmptyPlaceholder(cfg.type));
          }
        }
      }
    });
    handleExecutionRowsChange(ai, c.executionRows as Record<string, any>[]);
  });
  nextTick(() => calculateColumnWidths(true));
}

function handleBatchAdd(cnt = 1) {
  const columnProp =
    (selectedColumn.value?.prop as string | undefined) ??
    (currentRightClickColumn.value?.prop as string | undefined) ??
    null;

  if (columnProp) {
    batchAddPlaceholder(columnProp, cnt);
  } else {
    let has = false;
    let p: string | null = null;
    accountItems.value.forEach((c) => {
      if (c.selectedFields?.length) {
        has = true;
        p = c.selectedFields?.[0]?.fieldProp ?? null;
      }
    });
    if (has && p) handleBatchAddPlaceholder(p, cnt);
    else
      ElMessage.warning(
        t('account.batchOperation.selectColumnOrField', '请先选择列或单元格'),
      );
  }
  hideContextMenu();
}

function hasItemContent(it: any, columnType: string) {
  if (!it || it.value === undefined) return false;
  const v = it.value;
  if (
    columnType === 'uploadFile' ||
    columnType === 'uploadVideo' ||
    columnType === 'uploadImg'
  ) {
    return !!(v && (Array.isArray(v) ? v.length : v.fileUrl));
  }
  return v != null && String(v).trim() !== '';
}

function batchDeletePlaceholders(p: string) {
  if (!scheduleParams.value.length) {
    ElMessage.warning(t('account.batchOperation.noData', '暂无数据'));
    return;
  }
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) return;
  let cnt = 0;
  let hasSel = false;
  accountItems.value.forEach((c) => {
    if (c.selectedFields?.some((f) => f.fieldProp === p)) hasSel = true;
  });
  accountItems.value.forEach((c) => {
    if (hasSel) {
      const s = c.selectedFields?.filter((f) => f.fieldProp === p);
      s?.forEach((f) => {
        const row = c.executionRows[f.rowIndex];
        const cellArr = row?.[p];
        if (!row || !Array.isArray(cellArr) || cellArr.length <= 1) return;
        let idx = -1;
        for (let i = cellArr.length - 1; i >= 0; i--) {
          if (isEmptyPlaceholder(cellArr[i], col.type)) {
            idx = i;
            break;
          }
        }
        if (idx !== -1) {
          row[p] = cellArr.filter((_: unknown, i: number) => i !== idx);
          cnt++;
        }
      });
    } else {
      c.executionRows.forEach((row: Record<string, any>) => {
        const cellArr = row[p];
        if (!Array.isArray(cellArr) || cellArr.length <= 1) return;
        let idx = -1;
        for (let i = cellArr.length - 1; i >= 0; i--) {
          if (isEmptyPlaceholder(cellArr[i], col.type)) {
            idx = i;
            break;
          }
        }
        if (idx !== -1) {
          row[p] = cellArr.filter((_: unknown, i: number) => i !== idx);
          cnt++;
        }
      });
    }
  });
  accountItems.value.forEach((c, ai) => {
    handleExecutionRowsChange(ai, c.executionRows as Record<string, any>[]);
  });
  nextTick(() => calculateColumnWidths(true));
  if (cnt) {
    ElMessage.success(
      t('account.batchOperation.deletedPlaceholder', '已删除空占位符'),
    );
  } else {
    ElMessage.info(
      t('account.batchOperation.noEmptyPlaceholder', '没有可删除的空占位符'),
    );
  }
}

function handleBatchDeletePlaceholders() {
  if (selectedColumn.value) {
    batchDeletePlaceholders(selectedColumn.value.prop as string);
  } else {
    let has = false;
    let p: string | null = null;
    accountItems.value.forEach((c) => {
      if (c.selectedFields?.length) {
        has = true;
        p = c.selectedFields?.[0]?.fieldProp ?? null;
      }
    });
    if (has && p) batchDeletePlaceholders(p);
    else
      ElMessage.warning(
        t('account.batchOperation.selectOpField', '请先选择操作区域'),
      );
  }
  hideContextMenu();
}

function clearSelectedPlaceholders(p: string) {
  if (!scheduleParams.value.length) {
    ElMessage.warning(t('account.batchOperation.noData', '暂无数据'));
    return;
  }
  let hasSel = false;
  accountItems.value.forEach((c) => {
    if (c.selectedFields?.some((f) => f.fieldProp === p)) hasSel = true;
  });
  if (!hasSel) {
    ElMessage.warning(
      t('account.batchOperation.selectOpFieldShort', '请先选择要清空的单元格'),
    );
    return;
  }
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) return;
  accountItems.value.forEach((c, _ai) => {
    const s = c.selectedFields?.filter((f) => f.fieldProp === p);
    s?.forEach((f) => {
      const row = c.executionRows?.[f.rowIndex];
      if (!row) return;
      const cur = row[p];
      if (!Array.isArray(cur)) return;
      const keep = cur.filter((it: any) => !isEmptyPlaceholder(it, col.type));
      row[p] =
        keep.length > 0
          ? keep
          : [
              ['uploadFile', 'uploadVideo', 'uploadImg'].includes(col.type)
                ? { value: {}, isSaved: false }
                : { value: '', isSaved: false },
            ];
    });
  });
  accountItems.value.forEach((c, ai) => {
    handleExecutionRowsChange(ai, c.executionRows as Record<string, any>[]);
  });
  nextTick(() => calculateColumnWidths(true));
  ElMessage.success(
    t('account.batchOperation.clearedSelected', '已清空选中占位'),
  );
}

function handleClearSelectedPlaceholders() {
  if (selectedColumn.value) {
    clearSelectedPlaceholders(selectedColumn.value.prop as string);
  } else {
    let has = false;
    let p: string | null = null;
    accountItems.value.forEach((c) => {
      if (c.selectedFields?.length) {
        has = true;
        p = c.selectedFields?.[0]?.fieldProp ?? null;
      }
    });
    if (has && p) clearSelectedPlaceholders(p);
    else
      ElMessage.warning(
        t('account.batchOperation.selectOpField', '请先选择操作区域'),
      );
  }
  hideContextMenu();
}

function clearAllPlaceholders(p: string) {
  if (!scheduleParams.value.length) {
    ElMessage.warning(t('account.batchOperation.noData', '暂无数据'));
    return;
  }
  const col = multiColumns.value.find((c) => c.prop === p);
  if (!col) return;
  const empty = (tpe: string) =>
    tpe === 'uploadFile' || tpe === 'uploadVideo' || tpe === 'uploadImg'
      ? { value: {}, isSaved: false }
      : { value: '', isSaved: false };
  let hasSel = false;
  accountItems.value.forEach((c) => {
    if (c.selectedFields?.some((f) => f.fieldProp === p)) hasSel = true;
  });
  let cnt = 0;
  accountItems.value.forEach((c) => {
    if (hasSel) {
      const s = c.selectedFields?.filter((f) => f.fieldProp === p);
      s?.forEach((f) => {
        const row = c.executionRows?.[f.rowIndex];
        if (!row) return;
        const cur = row[p];
        if (!Array.isArray(cur)) return;
        cur.forEach((it: any, i: number) => {
          if (hasItemContent(it, col.type)) {
            cur[i] = empty(col.type);
            cnt++;
          }
        });
      });
    } else {
      c.executionRows.forEach((row: Record<string, any>) => {
        const cur = row[p];
        if (!Array.isArray(cur)) return;
        cur.forEach((it: any, i: number) => {
          if (hasItemContent(it, col.type)) {
            cur[i] = empty(col.type);
            cnt++;
          }
        });
      });
    }
  });
  accountItems.value.forEach((c, ai) => {
    handleExecutionRowsChange(ai, c.executionRows as Record<string, any>[]);
  });
  if (cnt) {
    ElMessage.success(t('account.batchOperation.clearedContent', '已清空内容'));
  }
}

function handleClearAllPlaceholders() {
  if (selectedColumn.value) {
    clearAllPlaceholders(selectedColumn.value.prop as string);
  } else {
    let has = false;
    let p: string | null = null;
    accountItems.value.forEach((c) => {
      if (c.selectedFields?.length) {
        has = true;
        p = c.selectedFields?.[0]?.fieldProp ?? null;
      }
    });
    if (has && p) clearAllPlaceholders(p);
    else
      ElMessage.warning(
        t('account.batchOperation.selectOpField', '请先选择操作区域'),
      );
  }
  hideContextMenu();
}

function selectAll() {
  selectedAccountIds.value = props.accountList.map((item) => item.id);
}

// 当账号选择被清空时，同步清理相关状态
watch(
  () => selectedAccountIds.value,
  (newVal, oldVal) => {
    if (oldVal && oldVal.length > 0 && newVal.length === 0) {
      gridStore.clearSelectedGridCells();
      nextTick(() => {
        accountItems.value.forEach((c) => c.clearSelection?.());
      });
    }
  },
);

/** 仅清空本地状态，不发起接口（避免跳转前卡住 UI） */
function clearBatchOperationState() {
  scheduleParams.value = [];
  selectedAccountIds.value = [];
  selectedColumn.value = null;
  selectedColumnIndex.value = -1;
  contextMenuVisible.value = false;
  currentRightClickColumn.value = null;
  currentRightClickIndex.value = -1;
  columnWidths.value = [];
  gridStore.clearSelectedGridCells();

  otherColumns.value = [];
  multiColumns.value = [];
  tagNameValue.value = undefined;

  submitData.value = {
    globalExecuteCount: 1,
    interval: null,
    programId: null,
    scheduleType: 'SINGLE',
    title: '',
    startDate: null,
    tagId: null,
    timeZone: [0, 1440],
    appId: resolvedAppId.value,
  };
  intervalRangeLimits.value = null;
  if (intervalRangeTimer) {
    clearTimeout(intervalRangeTimer);
    intervalRangeTimer = null;
  }
  initFormColumns();
}

/**
 * 提交前兜底校验：当天调度时执行窗口不得已过期。
 * 场景：填写其他信息期间时间流逝（浏览器后台节流、跨 5 分钟边界竞态等），
 * 导致原本合理的窗口在提交瞬间已过期 —— UI 限制可能未及时刷新，需在此硬校验。
 */
function validateExecutionWindow(): boolean {
  const timeZone = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const startDate = submitData.value.startDate;
  if (typeof startDate !== 'string' || startDate === '') return true;
  // 非当天（未来日期）不设限制，保持原有逻辑
  if (startDate !== getBatchScheduleTodayKey(timeZone)) return true;

  const nowMinutes = getBatchScheduleNowMinutes(timeZone);
  const nextSelectable = getBatchScheduleNextSelectableMinute(timeZone);
  const [winStart, winEnd] = submitData.value.timeZone;

  // 整个窗口已过期：结束时间已过
  if (winEnd <= nowMinutes) {
    ElMessage.warning(
      t(
        'account.batchOperation.windowExpired',
        '执行窗口已过期，请重新选择执行日期或执行窗口',
      ),
    );
    // 刷新滑块限制，让过期区域立即反映到 UI
    // updateTimeSlotLimit();
    return false;
  }
  // 窗口起点已过期：开始时间已过（滑杆理论上会自动抬升，此为兜底校验）
  if (winStart < nextSelectable) {
    ElMessage.warning(
      t(
        'account.batchOperation.windowStartExpired',
        '执行窗口开始时间已过期，请重新选择执行窗口',
      ),
    );
    // updateTimeSlotLimit();
    return false;
  }
  return true;
}

async function handleSubmit() {
  const valid = await submitFormRef.value?.validateFn();
  if (!valid) return;
  if (selectedAccountIds.value.length === 0) {
    ElMessage.warning(
      t('account.batchOperation.selectAccountsFirst', '请先选择账号'),
    );
    return;
  }

  // 提交瞬间的时间段过期兜底校验
  if (!validateExecutionWindow()) return;

  submitLoading.value = true;
  try {
    const payload: Record<string, any> = {
      accountIds: selectedAccountIds.value,
      appId: submitData.value.appId,
      globalExecuteCount: submitData.value.globalExecuteCount,
      interval: submitData.value.interval,
      programId: submitData.value.programId,
      scheduleType: submitData.value.scheduleType,
      title: submitData.value.title,
      startDate: submitData.value.startDate,
      tagId: submitData.value.tagId,
      timeZone: fullCalendarStore.timeZone.value,
      windowEndTime: formatTimeDivision(submitData.value.timeZone[1]),
      windowStartTime: formatTimeDivision(submitData.value.timeZone[0]),
    };

    otherColumns.value.forEach((column) => {
      if (Object.prototype.hasOwnProperty.call(submitData.value, column.prop)) {
        payload[column.prop] = submitData.value[column.prop];
      }
      if (column.type === 'variableNumber' && column.prop) {
        const keys = [
          `${column.prop}_mode`,
          `${column.prop}_min`,
          `${column.prop}_max`,
          `${column.prop}_initial`,
          `${column.prop}_step`,
        ];
        keys.forEach((key) => {
          if (Object.prototype.hasOwnProperty.call(submitData.value, key)) {
            payload[key] = submitData.value[key];
          }
        });
      }
    });

    if (multiColumns.value.length > 0) {
      payload.scheduleParams = scheduleParams.value
        .map((account) => ({
          accountId: account.accountId,
          executeCount: account.executeCount,
          items: (account.executionRows || []).map(
            (row: Record<string, any>) => {
              const convertedRow: Record<string, any> = {};
              Object.keys(row || {}).forEach((prop) => {
                if (prop.startsWith('__')) return;
                const column = multiColumns.value.find(
                  (col) => col.prop === prop,
                );
                const columnType = column?.type || '';
                const convertedValue = extractRowValue(row[prop], columnType);
                if (isNotEmpty(convertedValue)) {
                  convertedRow[prop] = convertedValue;
                }
              });
              return convertedRow;
            },
          ),
        }))
        .filter((item) => item.items.length > 0);
    }

    const submitRes: any = await postSystemScheduleBatchOperateApi(payload);
    // 提交接口成功后立即结束按钮 loading，避免确认弹窗期间仍显示"提交中"
    submitLoading.value = false;

    try {
      await ElMessageBox.confirm(
        t(
          'account.batchOperation.submitSuccessMsg',
          '批量操作提交成功！是否跳转到日程看板查看？',
        ),
        t('account.batchOperation.submitSuccess', '提交成功'),
        {
          confirmButtonText: t('account.batchOperation.goToBoard', '跳转'),
          cancelButtonText: t(
            'account.batchOperation.stayHere',
            '留在当前页面',
          ),
          type: 'success',
          showClose: true,
          closeOnClickModal: false,
          distinguishCancelAndClose: true,
          customClass: 'batch-operation-submit-success-msgbox',
        },
      );
      // 先切换 tab，避免跳转前 await 任务列表接口造成卡顿
      emit('switch-to-schedule-board', [...selectedAccountIds.value]);
      nextTick(() => {
        clearBatchOperationState();
        emit('refresh');
      });
    } catch {
      // 留在当前页：后台刷新日程数据即可
      emit('refresh');
    }
  } finally {
    submitLoading.value = false;
  }
}

watch(
  () => [props.active, resolvedAppId.value] as const,
  async ([active]) => {
    updateTimeSlotLimit();
    if (!active) return;
    submitData.value.appId = resolvedAppId.value;
    await getTaskList();
    initFormColumns();
    selectAll();
    updateTimeSlotLimit();
    scheduleFetchIntervalRange();
  },
  { immediate: true },
);

watch(
  () => selectedAccountIds.value,
  () => {
    updateScheduleParams();
  },
  { deep: true },
);

const multiColumnsPropKey = computed(() =>
  multiColumns.value.map((c) => String(c.prop)).join('\0'),
);

watch(
  () => multiColumnsPropKey.value,
  () => {
    if (!props.active) return;
    if (!multiColumns.value.length || !selectedAccountIds.value.length) return;
    updateScheduleParams();
    calculateColumnWidths();
  },
);

watch(
  () => scheduleParams.value,
  () => {
    if (!props.active) return;
    calculateColumnWidths();
  },
  { deep: true },
);

watch(
  () => submitData.value.startDate,
  () => {
    updateTimeSlotLimit();
  },
);

/** 执行窗口或执行次数变化时，重新获取间隔时间可选范围 */
watch(
  () => [submitData.value.timeZone, totalExecuteCount.value] as const,
  () => {
    scheduleFetchIntervalRange();
  },
  { deep: true },
);

watch(
  () => gridStore.selectedGridCells.length,
  (len) => {
    if (len === 0) {
      selectedColumn.value = null;
      selectedColumnIndex.value = -1;
    }
  },
);

watch(
  () => fullCalendarStore.timeZone,
  () => {
    updateCurrentDate();
    updateTimeSlotLimit();
  },
  { deep: true },
);

onMounted(() => {
  window.addEventListener('resize', handleWindowResize);
});

onBeforeUnmount(() => {
  clearTimeSlotLimitTimer();
  if (intervalRangeTimer) {
    clearTimeout(intervalRangeTimer);
    intervalRangeTimer = null;
  }
  window.removeEventListener('resize', handleWindowResize);
  if (resizeTimer.value) window.clearTimeout(resizeTimer.value);
  if (columnWidthRaf) cancelAnimationFrame(columnWidthRaf);
});
</script>

<template>
  <div class="batch_operation_wrap">
    <Teleport to="body">
      <ComplianceDrawer />
    </Teleport>
    <div class="batch_account_list">
      <AccountMultiSelect
        v-model="selectedAccountIds"
        :account-options="accountList"
      />
    </div>

    <div class="batch_operation_content">
      <SubmitForm
        ref="submitFormRef"
        :base-form="submitData"
        :columns="formColumns"
        :compliance="true"
        entry="batch_operation"
        :platform="resolvedAppName"
        advanced-grouping
        :form-layout="{ labelWidth: '160px', labelPosition: 'right' }"
      >
        <template #taskTag>
          <TagCascader
            v-model="tagNameValue"
            @change-path="handleTagPathChange"
          />
        </template>
        <template #globalExecuteCount>
          <el-input-number
            v-model="submitData.globalExecuteCount"
            :min="1"
            :precision="0"
            style="width: 100%"
            @change="handleGlobalExecuteCountChange"
          />
        </template>
        <template #startDate>
          <div class="execution_date">
            <el-date-picker
              v-model="submitData.startDate"
              format="YYYY-MM-DD"
              value-format="YYYY-MM-DD"
              type="date"
              popper-class="dropdown_class"
              :disabled-date="disabledDate"
              @change="datePickerChange"
            />
            <span
              >{{ t('account.batchOperation.currentTimezone', '当前时区：')
              }}<span class="red">{{
                fullCalendarStore.timeZone.label
              }}</span></span
            >
          </div>
        </template>
        <template #timeZone>
          <Slider v-model="submitData.timeZone" :min-limit="timeSlotMinLimit" />
        </template>
        <template #interval>
          <div v-if="intervalRangeLimits" class="interval_slider">
            <el-slider
              v-model="submitData.interval"
              class="interval_slider_control"
              :min="intervalMin"
              :max="intervalRangeLimits.max"
              :step="1"
              :marks="intervalMarks"
              :format-tooltip="formatIntervalTooltip"
            />
            <span class="interval_current">
              {{
                submitData.interval == null
                  ? '--'
                  : formatIntervalTooltip(submitData.interval)
              }}
            </span>
          </div>
          <span v-else>--</span>
        </template>
      </SubmitForm>

      <div v-if="multiColumns.length > 0" class="account_operation_table">
        <div class="table_container">
          <div class="table_header" :style="tableHeaderStyle">
            <div
              v-for="(column, index) in multiColumns"
              :key="column.prop"
              class="header_cell sortable"
              :class="{
                column_selected: selectedColumnIndex === index,
                sort_active:
                  sortConfig.column === column.prop && !!sortConfig.direction,
              }"
              :style="{
                width: `${getColumnWidth(index)}px`,
                minWidth: `${getColumnWidth(index)}px`,
              }"
              @click="handleHeaderClick(column, index)"
              @contextmenu="handleHeaderRightClick($event, column, index)"
            >
              <span class="column_label">
                <span v-if="column.required" class="required_asterisk">*</span>
                {{ column.label }}
                <template v-if="getColumnControlTip(column)">
                  <el-tooltip placement="top">
                    <template #content>
                      <span>{{ getColumnControlTip(column) }}</span>
                    </template>
                    <el-icon class="column_tip_icon"
                      ><QuestionFilled
                    /></el-icon>
                  </el-tooltip>
                </template>
              </span>
              <span
                class="sort_icon"
                :title="t('common.sort', '排序')"
                @click.stop="handleSort(column, index)"
              >
                <el-icon v-if="getSortIconState(column.prop) === 'asc'">
                  <CaretTop />
                </el-icon>
                <el-icon v-else-if="getSortIconState(column.prop) === 'desc'">
                  <CaretBottom />
                </el-icon>
                <el-icon v-else>
                  <Sort />
                </el-icon>
              </span>
            </div>
          </div>

          <div class="accounts_container">
            <AccountOperationItem
              v-for="(sched, index) in scheduleParams"
              :ref="(el) => setAccountItemRef(el, index)"
              :key="String(sched.accountId)"
              :account="sched"
              :app-id="resolvedAppId"
              :column-widths="columnWidths"
              :expanded="sched.expanded !== false"
              :index="index"
              :multi-columns="multiColumns"
              :platform="resolvedAppName"
              :selected-column-index="selectedColumnIndex"
              entry="batch_operation"
              @batch-fill-data="handleBatchFillData"
              @clear-column-selection="handleClearColumnSelection"
              @execution-count-change="handleExecutionCountChange"
              @execution-rows-change="handleExecutionRowsChange"
              @hide-context-menu="hideContextMenu"
              @toggle-expanded="handleToggleExpanded"
            />
          </div>
        </div>
      </div>

      <ContextMenu
        ref="contextMenuRef"
        :is-placeholders="
          !(
            currentRightClickColumn &&
            ['input', 'textarea', 'date', 'datetime'].includes(
              currentRightClickColumn.type,
            )
          )
        "
        :visible="contextMenuVisible"
        :x="contextMenuX"
        :y="contextMenuY"
        @batch-add="handleBatchAdd"
        @batch-delete-placeholders="handleBatchDeletePlaceholders"
        @clear-all-placeholders="handleClearAllPlaceholders"
        @clear-selected-placeholders="handleClearSelectedPlaceholders"
        @clear-selection="clearSelection"
        @select-all="selectAllRows"
      />

      <div class="submit_actions">
        <ComplianceAiButton :controller="submitFormRef?.unifiedAi" />
        <el-button
          v-if="pageRiskCount > 0"
          @click="pageComplianceDrawer.openDrawer()"
        >
          {{ $t('compliance.viewCount', { count: pageRiskCount }) }}
        </el-button>
        <el-button
          type="primary"
          :loading="submitLoading"
          :disabled="selectedAccountIds.length === 0"
          @click="handleSubmit"
        >
          {{ t('account.batchOperation.submitBatchOp', '提交批量操作') }}
        </el-button>
      </div>
    </div>
  </div>
</template>

<style lang="less" scoped>
.batch_operation_wrap {
  display: flex;
  gap: 12px;
  min-height: 0;

  .batch_account_list {
    width: 230px;
  }

  .batch_operation_content {
    flex: 1;
    min-width: 0;
    padding-left: 10px;
    padding-right: 16px;
    overflow-y: auto;
    overflow-x: hidden;

    .execution_date {
      display: flex;
      align-items: center;
      gap: 8px;
      white-space: nowrap;
      margin-bottom: 20px;

      :deep(.el-date-editor) {
        width: 400px;
        margin-right: 10px;
      }
    }

    /* 间隔时间滑块：给两端把手/刻度留出空间，并展示当前值 */
    .interval_slider {
      display: flex;
      align-items: center;
      gap: 16px;
      width: 100%;
      padding-top: 4px;

      .interval_slider_control {
        flex: 1;
        min-width: 0;
        padding: 0 16px;
      }

      .interval_current {
        flex-shrink: 0;
        min-width: 56px;
        white-space: nowrap;
        color: var(--el-color-primary);
        font-weight: 500;
      }
    }

    /* 与旧项目一致：label 固定宽度 + 可换行，完整显示长文案 */
    :deep(.el-form-item) {
      align-items: flex-start;
      margin-bottom: 16px;
    }

    :deep(.el-form-item__label) {
      height: auto;
      line-height: 22px;
      padding-right: 8px;
      white-space: normal;
      word-break: break-word;
    }

    :deep(.label-box) {
      justify-content: flex-end;
      flex-wrap: wrap;
      max-width: 100%;
      white-space: normal;
      word-break: break-word;
      text-align: right;
    }

    :deep(.el-form-item__content) {
      flex: 1;
      min-width: 0;
    }

    .red {
      color: var(--el-color-danger);
    }

    .account_operation_table {
      margin-top: 20px;

      .accounts_container {
        min-height: 100px;
      }

      .table_container {
        border: 1px solid var(--el-border-color);
        border-radius: 6px;
        overflow-x: auto;
        overflow-y: visible;
        width: 100%;
      }

      .table_header {
        display: grid;
        width: max-content;
        min-width: 100%;
        box-sizing: border-box;
        background: var(--el-fill-color-light);
        font-weight: 600;
        color: var(--el-text-color-primary);
        padding-left: 18px;
        user-select: none;

        .header_cell {
          padding: 8px;
          display: flex;
          align-items: center;
          justify-content: center;
          flex-shrink: 0;
          position: relative;
          min-height: 40px;
          user-select: none;
          cursor: default;
          background: var(--el-fill-color-light);
          box-sizing: border-box;

          .column_label {
            display: flex;
            align-items: center;
            justify-content: center;
            gap: 4px;
            max-width: 100%;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;

            .required_asterisk {
              color: var(--el-color-danger);
              font-weight: bold;
              flex-shrink: 0;
            }

            .column_tip_icon {
              margin-left: 4px;
              color: var(--el-color-danger);
              cursor: pointer;
              font-size: 14px;
              flex-shrink: 0;
            }
          }

          &.sortable {
            cursor: pointer;
            transition: background-color 0.3s;

            &:hover {
              background: var(--el-fill-color);
            }
          }

          .sort_icon {
            color: var(--el-text-color-secondary);
            font-size: 14px;
            cursor: pointer;
            margin-left: 8px;
            padding: 2px;
            border-radius: 2px;
            transition: all 0.3s ease;
            opacity: 0.6;
            flex-shrink: 0;
            display: inline-flex;
            align-items: center;

            &:hover {
              color: var(--el-color-primary);
              background: var(--el-fill-color);
              opacity: 1;
            }
          }

          &.column_selected {
            background: var(--el-color-primary-light-9) !important;
            color: var(--el-color-primary);
            font-weight: 600;

            .sort_icon {
              color: var(--el-color-primary);
              opacity: 1;
            }
          }

          &.sort_active .sort_icon {
            color: var(--el-color-primary) !important;
            opacity: 1 !important;
            font-weight: bold;
          }
        }
      }

      :deep(.account-operation-item) {
        border-bottom: 1px solid var(--el-border-color-lighter);

        &:last-child {
          border-bottom: none;
        }

        .row-header {
          cursor: pointer;

          .account-name {
            margin-right: 16px;
          }
        }
      }
    }
  }

  .submit_actions {
    margin-top: 24px;
    padding: 16px;
    display: flex;
    justify-content: center;
  }
}
</style>

<style lang="less">
.batch-operation-submit-success-msgbox .el-message-box__btns {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 8px;
}

.batch-operation-submit-success-msgbox
  .el-message-box__btns
  .el-button
  + .el-button {
  margin-left: 0;
}
</style>
