<script lang="ts" setup>
import type { SystemScheduleAccScheduleParams } from '#/api';

import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue';
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Pane, Splitpanes } from 'splitpanes';

import {
  addSystemScheduleCacheApi,
  batchUpdateScheduleApi,
  batchUpdateScheduleTimeApi,
  deleteSystemScheduleApi,
  deleteSystemScheduleCacheApi,
  deleteSystemScheduleConflictApi,
  getSystemScheduleAccScheduleApi,
  getSystemScheduleBoardLoadApi,
  getSystemScheduleConflictApi,
  postSystemScheduleCacheHoldApi,
  updateSystemScheduleApi,
} from '#/api';
import AppIcon from '#/components/AppIcon/index.vue';
import LocationForm from '#/components/LocationForm/index.vue';
import ResolutionRatio from '#/components/ResolutionRatio/index.vue';
import RightArrowCollapse from '#/components/RightArrowCollapse/index.vue';
import ScheduleCardRow from '#/components/ScheduleCardRow/index.vue';
import ScheduleStagingPanel from '#/components/ScheduleStagingPanel/index.vue';
import LiteScreen from '#/components/LiteScreen/index.vue';
import ScrcpyAll from '#/components/Scrcpy/WebAdb/index.vue';
import UploadApk from '#/components/upload/apk/index.vue';
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import {
  batchRunCloudAction,
  resolveCloudDeviceId,
} from '#/utils/cloud-script';
import { pinnedOccurrencesOf } from '#/utils/detach-origins';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import {
  clearMatrixHandoff,
  writeMatrixHandoff,
} from '#/store/modules/AccountPromotionScrcpy';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import BatchOperation from '#/views/Account/components/BatchOperation/index.vue';
import BatchPosting from '#/views/Account/components/BatchPosting/index.vue';
import Fullcalendar from '#/views/Task/component/Fullcalendar/index.vue';
import { scheduleSaveFormat } from '#/views/Task/component/Fullcalendar/scheduleSaveFormat';

import SmallScreenSettings from './components/SmallScreenSettings/index.vue';
import LegacyDateSidePanel from './LegacyDateSidePanel.vue';

import 'dayjs/locale/zh-cn';

import 'splitpanes/dist/splitpanes.css';

dayjs.extend(utc);
dayjs.extend(timezone);
dayjs.locale('zh-cn');

type AccountRow = Record<string, any> & {
  accountId?: number | string;
  deviceId?: number | string;
  deviceIp?: string;
  id?: number | string;
};

type OpenPayload = {
  accountId?: number | string;
  accountInfo?: AccountRow;
  parentTaskId: number | string;
  selectedRows?: AccountRow[];
  taskScopeAccountIds?: Array<number | string>;
};

const fullCalendarStore = useFullCalendarStore();
const promotionScrcpyStore = useAccountPromotionScrcpyStore();
const route = useRoute();
const router = useRouter();
const fullcalendarRef = ref();
/** 仅日程暂存区面板，用于判断「拖进暂存」落点（勿包含下方日历，否则日历内松手会误进暂存） */
const stagingPanelDropRef = ref<HTMLElement | null>(null);
const batchPostingAccountId = ref<number | string>('');

const visible = ref(false);
const activeTab = ref<'batchOperation' | 'batchPosting' | 'scheduleBoard'>(
  'scheduleBoard',
);
const conflictLoading = ref(false);
const fullcalendarShow = ref(false);
const taskScopeAccountIds = ref<Array<number | string>>([]);
const selectedAccountIds = ref<Array<number | string>>([]);
const filterAccountIds = ref<Array<number | string>>([]);
const lastCheckedIds = ref<Array<number | string>>([]);
const accountRows = ref<AccountRow[]>([]);
/** 板卡负载：按「日期 + 时间格」的占用/满载时间戳（≥limit 锁定；0<N<limit 置灰） */
const boardSlotStates = ref<{ locked: number[]; occupied: number[] }>({
  locked: [],
  occupied: [],
});
const calendarValue = ref(new Date());
const miniYear = ref(dayjs().year());
const miniMonth = ref(dayjs().month() + 1);
const rawScheduleRecords = ref<any[]>([]);
const rawConflictRows = ref<any[]>([]);
const rawStagingRows = ref<any[]>([]);
const accountInfo = ref<AccountRow>({});
const externalVersion = ref(0);
const conflictExpandedKey = ref<string[]>([]);
const stagingExpandedKey = ref<string[]>([]);
const rangeStart = ref('');
const rangeEnd = ref('');
const rangeStartMs = ref<null | number>(null);
const rangeEndMs = ref<null | number>(null);
const lastRangeKey = ref('');
const promotionHydrating = ref(false);
const scheduleDataVersion = ref(0);
let eventsMemoKey = '';
let eventsMemoResult: any[] = [];

const yearOptions = Array.from(
  { length: 11 },
  (_, index) => dayjs().year() - 5 + index,
);
const monthOptions = Array.from({ length: 12 }, (_, index) => index + 1);

function isSameId(a: unknown, b: unknown) {
  if (a === null || a === undefined || b === null || b === undefined) {
    return false;
  }
  return `${a}` === `${b}`;
}
function toIdKey(value: unknown) {
  return `${value ?? ''}`;
}
let filterSyncTimer: null | number = null;
let rangeLoadTimer: null | number = null;
let tzReloadTimer: null | number = null;
const FILTER_SYNC_DELAY_MS = 200;
const RANGE_LOAD_DELAY_MS = 200;
function syncFilterAccountIds(options?: { immediate?: boolean }) {
  const commit = () => {
    filterAccountIds.value = [...selectedAccountIds.value];
    filterSyncTimer = null;
  };
  if (options?.immediate) {
    commit();
    return;
  }
  if (filterSyncTimer !== null) {
    clearTimeout(filterSyncTimer);
    filterSyncTimer = null;
  }
  // 高频勾选时合并重计算，避免连续触发 FullCalendar/冲突区/暂存区卡顿。
  filterSyncTimer = window.setTimeout(commit, FILTER_SYNC_DELAY_MS);
}

/** ? `views/Account/index.vue` ???? `/account/:appId` ????? id??? meta ??? originId? */
function parseAppIdFromAccountPath(path: string) {
  const m = path.replace(/\/+$/, '').match(/\/account\/([^/]+)$/i);
  return m?.[1];
}

const selectedRowsInScope = computed(() =>
  accountRows.value.filter((row) =>
    filterAccountIds.value.some((id) => isSameId(id, row.id ?? row.accountId)),
  ),
);
const selectedAccountIdSet = computed(
  () => new Set(filterAccountIds.value.map((id) => toIdKey(id))),
);
const selectedDeviceIdSet = computed(
  () => new Set(selectDeviceIds.value.map((id) => toIdKey(id))),
);
const activeFilterAccountId = computed(
  () => filterAccountIds.value[0] ?? selectedAccountIds.value[0] ?? '',
);
const accountRowMap = computed(() => {
  const map = new Map<string, AccountRow>();
  accountRows.value.forEach((row) => {
    const id = row.id ?? row.accountId;
    if (id !== null && id !== undefined && id !== '') {
      map.set(toIdKey(id), row);
    }
  });
  return map;
});
const resolvedAppId = computed(() => {
  const fromRoute = parseAppIdFromAccountPath(route.path);
  if (fromRoute) return fromRoute as number | string;
  // Q19 合并到 /Account 后没有平台路由参数，从当前操作账号/选中行取应用
  return (accountInfo.value?.appId ??
    accountInfo.value?.applicationId ??
    '') as number | string;
});

const resolvedAppName = computed(() => {
  const fromAccount =
    accountInfo.value?.appName ||
    accountInfo.value?.applicationName ||
    accountInfo.value?.app_name;
  if (fromAccount) return String(fromAccount);
  return String(route.meta.title || '');
});

const effectiveScrcpyDevices = computed(() => {
  const seen = new Set<string>();
  return promotionScrcpyStore.checkDeviceList.filter((d) => {
    if (!d?.deviceId && !d?.deviceIp) return false;
    const key = String(d.deviceId ?? d.deviceIp);
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
});

const selectDeviceIds = computed(() =>
  selectedRowsInScope.value
    .map((item) => item.deviceId)
    .filter((id) => id !== undefined && id !== null && id !== ''),
);

function toMillis(value: any) {
  if (value === null || value === undefined || value === '') return 0;
  if (typeof value === 'number') return value < 1e12 ? value * 1000 : value;
  const parsed = Number(value);
  if (!Number.isNaN(parsed)) return parsed < 1e12 ? parsed * 1000 : parsed;
  return dayjs(value).valueOf();
}

function toDateTime(value?: string) {
  if (!value) return '';
  return dayjs(value).format('YYYY-MM-DD HH:mm:ss');
}

function formatAccountText(item: Record<string, any>) {
  const ip = item.deviceIp || '';
  const nick = item.nickName ? `（${item.nickName}）` : '';
  return `${ip}${nick}`;
}

function toCalendarDateTime(value: any) {
  const ms = toMillis(value);
  if (!ms) return '';
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  return dayjs(ms).tz(tz).format('YYYY-MM-DD HH:mm:ss');
}
const scrcpyRefs = ref<Record<string, any>>({});

function registerScrcpyRef(deviceId: number | string | undefined, el: any) {
  if (!el || deviceId === undefined || deviceId === null) return;
  scrcpyRefs.value[String(deviceId)] = el;
}

function parseRangeBoundaryForScheduleApi(value: string, calTz: string) {
  const v = (value || '').trim();
  if (!v) return dayjs(Number.NaN);
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/.test(v)) {
    return dayjs.tz(v, 'YYYY-MM-DD HH:mm:ss', calTz);
  }
  return dayjs(v);
}

function syncMiniYearMonth(date: Date) {
  const d = dayjs(date);
  miniYear.value = d.year();
  miniMonth.value = d.month() + 1;
}

function presetVisibleWeekRangeFromCalendarValue() {
  const defaultTimezone = LOCAL_TIMEZONE;
  const calTz = fullCalendarStore.timeZone.value || defaultTimezone;
  const ymd = dayjs(calendarValue.value).format('YYYY-MM-DD');
  const ref = dayjs.tz(ymd, 'YYYY-MM-DD', calTz);
  const dow = ref.day();
  const offsetMon = dow === 0 ? -6 : 1 - dow;
  const weekStart = ref.add(offsetMon, 'day').startOf('day');
  const weekEndExclusive = weekStart.add(7, 'day').startOf('day');
  rangeStartMs.value = weekStart.valueOf();
  rangeEndMs.value = weekEndExclusive.valueOf();
  rangeStart.value = weekStart.format('YYYY-MM-DD HH:mm:ss');
  rangeEnd.value = weekEndExclusive.format('YYYY-MM-DD HH:mm:ss');
  lastRangeKey.value = `${weekStart.valueOf()}|${weekEndExclusive.valueOf()}`;
}

function getStagingUniqueColor(item: any, index = 0) {
  const seed = `${item.cacheId || ''}-${item.scheduleId || item.id || ''}-${index}`;
  let hash = 0;
  for (let i = 0; i < seed.length; i++) {
    hash = (hash << 5) - hash + (seed.codePointAt(i) || 0);
    hash = Math.trunc(hash);
  }
  const hex = (Math.abs(hash) % 16_777_215).toString(16).padStart(6, '0');
  return `#${hex}`;
}

function getReadableTextColor(bgColor?: string) {
  const raw = (bgColor || '').trim();
  const hex = raw.replace('#', '');
  if (!/^[\dA-F]{6}$/i.test(hex)) return '#fff';
  const r = Number.parseInt(hex.slice(0, 2), 16);
  const g = Number.parseInt(hex.slice(2, 4), 16);
  const b = Number.parseInt(hex.slice(4, 6), 16);
  const luminance = 0.299 * r + 0.587 * g + 0.114 * b;
  return luminance > 186 ? '#1f1f1f' : '#fff';
}

/** 与旧项目 dateUtils.generateRecurringEvents 一致：循环子任务用 0.3 透明度浅色 */
function toRepeatEventRgbaColor(hexColor?: string, alpha = 0.3) {
  const raw = String(hexColor || '#409eff').trim();
  if (raw.startsWith('rgba')) return raw;
  const hex = raw.replace('#', '');
  if (!/^[\dA-F]{6}$/i.test(hex)) return `rgba(64, 158, 255, ${alpha})`;
  const r = Number.parseInt(hex.slice(0, 2), 16);
  const g = Number.parseInt(hex.slice(2, 4), 16);
  const b = Number.parseInt(hex.slice(4, 6), 16);
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}

function buildBaseSchedule(item: any, defaultAccountId: number | string) {
  const startMs = toMillis(item.start ?? item.executionTime);
  const durationMinutes = item.durationTime || 10;
  const endMs = toMillis(item.end) || startMs + durationMinutes * 60 * 1000;
  const repeatEndMs = toMillis(item.repeatEndTime ?? item.endTime);
  const resolvedAccountId = item.accountId ?? defaultAccountId;
  return {
    ...item,
    accountId: resolvedAccountId,
    end: endMs,
    id: item.scheduleId ?? item.id ?? `${resolvedAccountId}-${startMs}`,
    repeatEndTime: repeatEndMs || undefined,
    scheduleType: item.scheduleType || 'SINGLE',
    start: startMs,
    title:
      item.scheduleName || item.title || item.planName || $t('task.taskName'),
  };
}

function generateRecurringEvents(
  baseEvent: any,
  startMs: number,
  endMs: number,
) {
  if (!baseEvent.repeatEndTime || baseEvent.scheduleType === 'SINGLE')
    return [];
  const generated: any[] = [];
  const eventDuration = Math.max(
    5 * 60 * 1000,
    baseEvent.end - baseEvent.start,
  );
  // 后端「脱离」掉的期次（毫秒时间戳），这些期次不再挂在源日程上
  const detachedOccurrences = new Set<number>(
    (Array.isArray(baseEvent.detachedOccurrences)
      ? baseEvent.detachedOccurrences
      : []
    ).map((item: any) => Number(item)),
  );
  // 后端在脱离项被移动后会把 detachedOccurrences 跟着改（原期次于是又出现），
  // 这里再并上前端本地记住的「原始期次」做兜底
  for (const pinned of pinnedOccurrencesOf(baseEvent.id)) {
    detachedOccurrences.add(pinned);
  }
  let current = baseEvent.start;
  let guard = 0;

  while (current <= baseEvent.repeatEndTime && guard < 2000) {
    guard += 1;
    const currentStart = current;
    const currentEnd = current + eventDuration;
    const inRange =
      (currentStart >= startMs && currentStart <= endMs) ||
      (currentEnd >= startMs && currentEnd <= endMs) ||
      (currentStart <= startMs && currentEnd >= endMs);
    // 已脱离的期次跳过（见《循环日程脱离对接文档》2.1）
    if (
      inRange &&
      currentStart !== baseEvent.start &&
      !detachedOccurrences.has(currentStart)
    ) {
      const baseColour =
        baseEvent.taskColour || baseEvent.backgroundColor || '#409eff';
      const repeatColour = toRepeatEventRgbaColor(baseColour);
      generated.push({
        ...baseEvent,
        end: currentEnd,
        id: `${baseEvent.id}-repeat-${guard}`,
        repeatParentId: baseEvent.id,
        start: currentStart,
        taskColour: repeatColour,
        backgroundColor: repeatColour,
        borderColor: repeatColour,
        color: repeatColour,
        // 后面的循环子日程是「还没执行」的，不能继承父级这一次的执行状态
        taskStatus: undefined,
        taskStatusEnum: undefined,
        taskId: undefined,
        rpaTaskId: undefined,
        rpaJobId: undefined,
      });
    }
    switch (baseEvent.scheduleType) {
      case 'DAY': {
        current = dayjs(current).add(1, 'day').valueOf();
        break;
      }
      case 'MINUTE': {
        const intervalMinutes = baseEvent.repeatInterval || 0;
        current += eventDuration + intervalMinutes * 60 * 1000;
        break;
      }
      case 'MONTH': {
        current = dayjs(current).add(1, 'month').valueOf();
        break;
      }
      case 'WEEK': {
        current = dayjs(current).add(7, 'day').valueOf();
        break;
      }
      default: {
        break;
      }
    }
  }
  return generated;
}

function mapScheduleToEvents(
  records: any[],
  defaultAccountId: number | string,
) {
  const calTz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  let startMs = dayjs().startOf('week').valueOf();
  let endMs = dayjs().endOf('week').valueOf();
  if (
    rangeStartMs.value !== null &&
    rangeStartMs.value !== undefined &&
    rangeEndMs.value !== null &&
    rangeEndMs.value !== undefined
  ) {
    startMs = rangeStartMs.value;
    endMs = rangeEndMs.value;
  } else if (rangeStart.value && rangeEnd.value) {
    const a = parseRangeBoundaryForScheduleApi(rangeStart.value, calTz);
    const b = parseRangeBoundaryForScheduleApi(rangeEnd.value, calTz);
    if (a.isValid() && b.isValid()) {
      startMs = a.valueOf();
      endMs = b.valueOf();
    }
  }

  const result: any[] = [];
  records.forEach((item) => {
    const base = buildBaseSchedule(item, defaultAccountId);
    if (!base.start || !base.end) return;
    [base, ...generateRecurringEvents(base, startMs, endMs)].forEach((evt) => {
      result.push({
        ...evt,
        end: toMillis(evt.end),
        start: toMillis(evt.start),
      });
    });
  });
  return result;
}

function filterRecordsBySelectedAccounts(records: any[] = []) {
  return records.filter(
    (el: any) =>
      selectedAccountIdSet.value.has(toIdKey(el.accountId)) ||
      selectedDeviceIdSet.value.has(toIdKey(el.deviceId)),
  );
}

function formatConflictRows(rows: any[] = []) {
  return rows.map((item: any) => {
    const base = buildBaseSchedule(item, activeFilterAccountId.value);
    return {
      ...item,
      ...base,
      end: toCalendarDateTime(base.end),
      start: toCalendarDateTime(base.start),
    };
  });
}

const conflicts = computed(() =>
  formatConflictRows(
    rawConflictRows.value.filter((el: any) =>
      selectedAccountIdSet.value.has(toIdKey(el.accountId)),
    ),
  ),
);

const staging = computed(() => normalizeStagingList(rawStagingRows.value));

const events = computed(() => {
  const key = [
    filterAccountIds.value.map((id) => toIdKey(id)).join(','),
    fullCalendarStore.timeZone.value ?? '',
    rangeStartMs.value ?? '',
    rangeEndMs.value ?? '',
    scheduleDataVersion.value,
  ].join('|');
  if (key === eventsMemoKey) return eventsMemoResult;
  eventsMemoKey = key;
  eventsMemoResult = mapScheduleToEvents(
    filterRecordsBySelectedAccounts(rawScheduleRecords.value),
    activeFilterAccountId.value,
  );
  return eventsMemoResult;
});

function normalizeStagingList(list: any[] = []) {
  return (Array.isArray(list) ? list : [])
    .filter(
      (item) =>
        item &&
        item.cacheId &&
        item.accountId &&
        selectedAccountIdSet.value.has(toIdKey(item.accountId)),
    )
    .map((item, index) => {
      const accountRow = accountRowMap.value.get(toIdKey(item.accountId)) || {};
      const taskColour = item.taskColour || getStagingUniqueColor(item, index);
      return {
        ...item,
        id: item.scheduleId,
        deviceIp: accountRow.deviceIp,
        nickName: accountRow.nickName,
        fromScheduleStaging: true,
        sourceType: 'staging',
        taskColour,
        textColor: item.textColor || getReadableTextColor(taskColour),
      };
    });
}

async function loadScheduleCache() {
  if (taskScopeAccountIds.value.length === 0) return;
  try {
    const response: any = await postSystemScheduleCacheHoldApi({
      accountIds: taskScopeAccountIds.value,
    });
    rawStagingRows.value = response?.data ? response.data : [];
  } catch {
    rawStagingRows.value = [];
  }
}

async function loadConflicts() {
  if (taskScopeAccountIds.value.length === 0) return;
  conflictLoading.value = true;
  try {
    const response: any = await getSystemScheduleConflictApi({
      accountIds: taskScopeAccountIds.value,
    });
    rawConflictRows.value = response?.data ? response.data : [];
  } catch {
    rawConflictRows.value = [];
  } finally {
    conflictLoading.value = false;
  }
}

async function delConflict(row: Record<string, any>) {
  try {
    await ElMessageBox.confirm(
      $t('account.promotion.deleteConflictConfirm'),
      $t('common.tip'),
      {
        cancelButtonText: $t('common.cancel'),
        confirmButtonText: $t('common.confirm'),
        type: 'warning',
      },
    );
    await deleteSystemScheduleConflictApi(JSON.parse(JSON.stringify(row)));
    ElMessage.success($t('common.operationSuccess'));
    await loadConflicts();
  } catch {
    /* ???? */
  }
}

/** 请求序号 + 范围标记：只接收最后一次请求、且范围未发生变化的响应 */
let loadEventsSeq = 0;

function currentLoadRangeKey() {
  return `${rangeStartMs.value ?? ''}|${rangeEndMs.value ?? ''}|${rangeStart.value ?? ''}|${rangeEnd.value ?? ''}`;
}

async function loadEvents() {
  if (taskScopeAccountIds.value.length === 0) return;
  const seq = ++loadEventsSeq;
  const reqRangeKey = currentLoadRangeKey();
  try {
    const defaultTimezone = LOCAL_TIMEZONE;
    const timeFormat = 'YYYY-MM-DD HH:mm:ss';
    const calTz = fullCalendarStore.timeZone.value || defaultTimezone;
    const body: SystemScheduleAccScheduleParams = {
      accountIds: taskScopeAccountIds.value,
    };

    let startM: null | ReturnType<typeof dayjs> = null;
    let endM: null | ReturnType<typeof dayjs> = null;
    if (
      rangeStartMs.value !== null &&
      rangeStartMs.value !== undefined &&
      rangeEndMs.value !== null &&
      rangeEndMs.value !== undefined
    ) {
      startM = dayjs(rangeStartMs.value);
      endM = dayjs(rangeEndMs.value);
    } else if (rangeStart.value && rangeEnd.value) {
      const s = parseRangeBoundaryForScheduleApi(rangeStart.value, calTz);
      const e = parseRangeBoundaryForScheduleApi(rangeEnd.value, calTz);
      if (s.isValid() && e.isValid()) {
        startM = s;
        endM = e;
      }
    }
    if (startM && endM && startM.isValid() && endM.isValid()) {
      body.startTime = startM.valueOf();
      body.endTime = endM.valueOf();
      body.ZhUtcStart = startM.tz(defaultTimezone).format(timeFormat);
      body.TgUtcStart = startM.tz(calTz).format(timeFormat);
      body.ZhUtcEnd = endM.tz(defaultTimezone).format(timeFormat);
      body.TgUtcEnd = endM.tz(calTz).format(timeFormat);
    }

    const response: any = await getSystemScheduleAccScheduleApi(body);
    // 切换范围时旧请求可能后到；范围已变时也不能用旧范围的数据覆盖，否则会按新范围画出旧数据
    if (seq !== loadEventsSeq || reqRangeKey !== currentLoadRangeKey()) return;
    rawScheduleRecords.value = response?.data ? response.data : [];
    scheduleDataVersion.value += 1;
    // 板卡负载与日程共用同一账号集合 + 时间窗口
    void loadBoardSlotStates();
  } catch {
    // 保留旧数据，避免请求失败时右侧区域闪空。
  }
}

function scheduleCalendarResize() {
  nextTick(() => {
    fullcalendarRef.value?.updateSize?.();
    requestAnimationFrame(() => {
      fullcalendarRef.value?.updateSize?.();
    });
  });
}

async function refreshScheduleBoardData() {
  try {
    await Promise.all([loadConflicts(), loadScheduleCache(), loadEvents()]);
  } catch {
    /* noop */
  } finally {
    scheduleCalendarResize();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
  }
}

/**
 * 跳转「任务管理」：
 * ① 优先带左侧勾选的账号对应的设备；
 * ② 没勾选时，退而用右键命中的那条日程的设备（右键菜单入口会传进来）。
 * 交接方式与矩阵总览「下一步操作 → 任务管理」一致（pinia + sessionStorage），
 * 任务页进去后点「选中」即可按 deviceIds 过滤。
 */
/** 日历时间格步长（与 board-load 的 slotMinutes 一致） */
const NODE_SLOT_MS = 10 * 60 * 1000;

/**
 * 板卡负载：/system-schedule/board-load 返回每块板卡在每个时间格里的任务数。
 * taskCount ≥ 5 → 斜杠锁定（禁止新建）；0 < taskCount < 5 → 置灰。
 */
async function loadBoardSlotStates() {
  const accountIds = taskScopeAccountIds.value;
  // 没有账号或还没拿到日历时间窗口时不查，避免发一个没有起止时间的请求
  if (
    !accountIds.length ||
    rangeStartMs.value == null ||
    rangeEndMs.value == null
  ) {
    boardSlotStates.value = { locked: [], occupied: [] };
    return;
  }
  const defaultTimezone = LOCAL_TIMEZONE;
  const timeFormat = 'YYYY-MM-DD HH:mm:ss';
  const calTz = fullCalendarStore.timeZone.value || defaultTimezone;
  const startM = dayjs(rangeStartMs.value);
  const endM = dayjs(rangeEndMs.value);
  const response: any = await getSystemScheduleBoardLoadApi({
    accountIds,
    endTime: endM.valueOf(),
    slotMinutes: NODE_SLOT_MS / 60000,
    startTime: startM.valueOf(),
    TgUtcEnd: endM.tz(calTz).format(timeFormat),
    TgUtcStart: startM.tz(calTz).format(timeFormat),
    ZhUtcEnd: endM.tz(defaultTimezone).format(timeFormat),
    ZhUtcStart: startM.tz(defaultTimezone).format(timeFormat),
  });
  const boards: any[] = response?.data || [];
  // 后端已按窗口展开每一次实际执行，slotStart 就是"某天某刻"，直接按毫秒定位格子
  const locked = new Set<number>();
  const occupied = new Set<number>();
  for (const board of boards) {
    const limit = Number(board?.limit) || 5;
    for (const slot of board?.slots || []) {
      const slotMs = dayjs(slot.slotStart).valueOf();
      if (!Number.isFinite(slotMs)) continue;
      const count = Number(slot.taskCount) || 0;
      if (count >= limit) locked.add(slotMs);
      else if (count > 0) occupied.add(slotMs);
    }
  }
  boardSlotStates.value = {
    locked: [...locked],
    occupied: [...occupied],
  };
}

function goTaskManage(payload?: {
  accountId?: number | string;
  deviceIp?: string;
}) {
  const devices: Array<{ deviceId: number | string; deviceIp?: string }> = [];
  for (const row of accountRows.value) {
    const checked = selectedAccountIds.value.some(
      (id) => id == (row.id ?? row.accountId),
    );
    if (!checked || !row.deviceId) continue;
    devices.push({ deviceId: row.deviceId, deviceIp: row.deviceIp });
  }

  // 没勾选账号 → 用右键那条日程对应的账号
  if (!devices.length && payload) {
    const hit = accountRows.value.find(
      (row) =>
        (payload.accountId != null &&
          (row.id ?? row.accountId) == payload.accountId) ||
        (payload.deviceIp && row.deviceIp === payload.deviceIp),
    );
    if (hit?.deviceId) {
      devices.push({ deviceId: hit.deviceId, deviceIp: hit.deviceIp });
    }
  }

  if (!devices.length) {
    ElMessage.warning($t('account.warnings.bindDeviceFirst'));
    return;
  }

  promotionScrcpyStore.setPendingMatrixTask({ devices });
  writeMatrixHandoff('task', { devices });

  const resolved = router.resolve({ path: '/Task' });
  const win = window.open(resolved.href, '_blank');
  if (!win) {
    // 被浏览器拦截时不要把交接数据留着，避免下次进任务页莫名带上设备
    promotionScrcpyStore.setPendingMatrixTask(null);
    clearMatrixHandoff('task');
    ElMessage.warning($t('account.promotion.popupBlocked'));
    return;
  }
  // 新标签页已经读到数据，清掉当前页这份
  promotionScrcpyStore.setPendingMatrixTask(null);
  clearMatrixHandoff('task');
}

async function onRangeChange(payload: {
  end?: string;
  endMs?: number;
  start?: string;
  startMs?: number;
}) {
  const startMs =
    typeof payload.startMs === 'number'
      ? payload.startMs
      : dayjs(payload.start || '').valueOf();
  const endMs =
    typeof payload.endMs === 'number'
      ? payload.endMs
      : dayjs(payload.end || '').valueOf();
  if (Number.isNaN(startMs) || Number.isNaN(endMs)) return;
  const rangeKey = `${startMs}|${endMs}`;
  if (promotionHydrating.value) {
    lastRangeKey.value = rangeKey;
    rangeStartMs.value = startMs;
    rangeEndMs.value = endMs;
    rangeStart.value = payload.start ?? '';
    rangeEnd.value = payload.end ?? '';
    return;
  }
  if (rangeKey === lastRangeKey.value) return;
  lastRangeKey.value = rangeKey;
  rangeStartMs.value = startMs;
  rangeEndMs.value = endMs;
  rangeStart.value = payload.start ?? '';
  rangeEnd.value = payload.end ?? '';
  if (rangeLoadTimer !== null) {
    clearTimeout(rangeLoadTimer);
    rangeLoadTimer = null;
  }
  rangeLoadTimer = window.setTimeout(() => {
    rangeLoadTimer = null;
    void loadEvents();
  }, RANGE_LOAD_DELAY_MS);
}

async function persistSchedule(
  operationType: string,
  record: Record<string, any>,
) {
  const accountId = record.accountId ?? selectedAccountIds.value[0];
  const durationMinutes = record.durationTime || 10;
  const paramsForSave: Record<string, any> = { ...record, accountId };
  delete paramsForSave.stagingId;
  delete paramsForSave.fromScheduleStaging;
  delete paramsForSave.sourceType;
  const taskSchedule = scheduleSaveFormat(
    paramsForSave,
    fullCalendarStore.timeZone.value,
    durationMinutes,
  );
  const data: Record<string, any> = { accountId, taskSchedule };

  if (operationType === 'draggable') {
    data.accIds = [accountId];
  } else if (['addEvent', 'copyEvent', 'cutEvent'].includes(operationType)) {
    data.accIds = [...selectedAccountIds.value];
  } else {
    data.accountId = accountId;
  }

  if (
    data.taskSchedule?.taskCategory === 'DEVICE_RESTART' ||
    data.taskSchedule?.taskCategory === 'DATA_COLLECTION'
  ) {
    delete data.accountId;
    delete data.taskSchedule.accountId;
  }

  try {
    await updateSystemScheduleApi(data);
    ElMessage.success($t('task.operationSuccess'));
    await Promise.all([loadEvents(), loadConflicts()]);
    externalVersion.value += 1;
  } catch {
    //
  }
}

async function onScheduleSave(payload: {
  operationType: string;
  record: Record<string, any>;
}) {
  await persistSchedule(payload.operationType, payload.record);
}

/** 循环日程「脱离 / 取消脱离」成功后刷新看板：源日程的期次与脱离项都会变 */
async function onDetachChanged() {
  await Promise.all([loadEvents(), loadConflicts()]);
  externalVersion.value += 1;
  await nextTick();
  fullcalendarRef.value?.forceRefresh?.();
}

/**
 * 批量编辑任务参数：一次 batch/update，把所有选中日程的 id 一起传。
 * patch 是弹框里的整套参数（空值为 null，等于清空），没填名称时不改名。
 */
async function persistBatchParams(
  records: Record<string, any>[],
  patch: Record<string, any>,
) {
  if (records.length === 0) return;
  const anchor = records[0]!;
  const accountId = anchor.accountId ?? selectedAccountIds.value[0];
  const merged: Record<string, any> = { ...anchor, ...patch, accountId };
  delete merged.stagingId;
  delete merged.fromScheduleStaging;
  delete merged.sourceType;
  const taskSchedule = scheduleSaveFormat(
    merged,
    fullCalendarStore.timeZone.value,
    anchor.durationTime || 10,
  );
  // 身份字段不下发，后端以库里记录为准
  delete taskSchedule.id;
  delete taskSchedule.scheduleId;
  delete taskSchedule.taskId;
  // 没填任务名称就不下发，避免把各条日程的名字统一成第一条的
  if (!patch.scheduleName && !patch.title) {
    delete taskSchedule.scheduleName;
    delete taskSchedule.title;
  }

  try {
    await batchUpdateScheduleApi({
      scheduleIds: records.map((record) => record.scheduleId ?? record.id),
      taskSchedule,
    });
    ElMessage.success($t('task.operationSuccess'));
  } catch {
    // 失败原因（如同类校验不通过）由请求层统一提示
  }
  await Promise.all([loadEvents(), loadConflicts()]);
  // 只改参数时时间没变，日历的指纹比对会跳过刷新，这里强制重建一次
  await nextTick();
  fullcalendarRef.value?.forceRefresh?.();
  externalVersion.value += 1;
}

async function onBatchScheduleSave(payload: {
  deltaMinutes: number;
  operationType: string;
  patch?: Record<string, any>;
  records: Record<string, any>[];
}) {
  // 批量编辑任务参数：按弹框里的值覆盖每条日程
  if (payload.operationType === 'editBatchParams') {
    await persistBatchParams(payload.records ?? [], payload.patch ?? {});
    return;
  }

  console.log('[batchSave-Legacy] payload received:', {
    operationType: payload.operationType,
    deltaMinutes: payload.deltaMinutes,
    recordsCount: payload.records.length,
    records: payload.records.map((r) => ({
      id: r.id,
      start: r.start,
      end: r.end,
      parentId: r.parentId,
      repeatParentId: r.repeatParentId,
      taskCategory: r.taskCategory,
    })),
  });

  const scheduleIds = payload.records
    .map((r) => r.id)
    .filter((id) => id != null && id !== '');

  console.log('[batchSave-Legacy] extracted scheduleIds:', scheduleIds);

  if (scheduleIds.length === 0) {
    console.log('[batchSave-Legacy] ABORT: no scheduleIds');
    return;
  }

  try {
    const apiPayload = {
      mode: 'SHIFT' as const,
      scheduleIds,
      deltaMinutes: payload.deltaMinutes,
    };
    console.log('[batchSave-Legacy] API request:', JSON.stringify(apiPayload));

    const res = await batchUpdateScheduleTimeApi(apiPayload);
    console.log('[batchSave-Legacy] API response:', JSON.stringify(res));

    const { successCount, failures } = res?.data || {};
    if (failures?.length) {
      console.warn('[batchSave-Legacy] partial failure:', failures);
      // 直接展示后端返回的原因（如「新执行时间不能早于当前时间」），比数「成功几个失败几个」更直观
      const failMessages = [
        ...new Set(
          (failures as Array<Record<string, any>>)
            .map((item) => String(item?.message || '').trim())
            .filter(Boolean),
        ),
      ];
      const failText = failMessages.length
        ? failMessages.join('；')
        : $t('fullcalendar.batchResultPartial', {
            success: successCount ?? 0,
            fail: failures.length,
          });
      if ((successCount ?? 0) > 0) {
        ElMessage.warning(failText);
      } else {
        ElMessage.error(failText);
      }
    } else {
      ElMessage.success($t('task.operationSuccess'));
    }
    await Promise.all([loadEvents(), loadConflicts()]);
    externalVersion.value += 1;
    await nextTick();
    fullcalendarRef.value?.forceRefresh?.();
  } catch (error) {
    console.error('[batchSave-Legacy] API error:', error);
    await Promise.all([loadEvents(), loadConflicts()]);
    externalVersion.value += 1;
    await nextTick();
    fullcalendarRef.value?.forceRefresh?.();
  }
}

async function onDeleteSchedule(payload: {
  scheduleIds: Array<number | string>;
}) {
  try {
    await deleteSystemScheduleApi(payload);
    ElMessage.success($t('task.operationSuccess'));
    await Promise.all([loadEvents(), loadConflicts()]);
    externalVersion.value += 1;
  } catch {
    //
  }
}

async function onExternalDrop(payload: any) {
  if (payload.conflictDelete) {
    await deleteSystemScheduleConflictApi(payload.conflictDelete).catch(
      () => null,
    );
  }

  const source = payload?.dragged || {};
  const record = {
    ...source,
    accountId: source.accountId || selectedAccountIds.value[0],
    end: payload?.end,
    start: payload?.start,
    title: source.title || payload?.title || $t('task.taskName'),
  };
  await persistSchedule('draggable', record);

  if (source.sourceType === 'staging' && source.cacheId) {
    await deleteSystemScheduleCacheApi({
      accountId: source.accountId || selectedAccountIds.value[0],
      cacheId: source.cacheId,
    }).catch(() => null);
    await loadScheduleCache();
  }
}

async function handleStagingAdded(payload: { scheduleId: number | string }) {
  await addSystemScheduleCacheApi({ scheduleIds: [payload.scheduleId] }).catch(
    () => null,
  );
  await loadEvents();
  await loadScheduleCache();
}

function toExternalEvent(item: any, sourceType: 'conflict' | 'staging') {
  const row =
    accountRows.value.find((r) => isSameId(r.id, item.accountId)) || {};
  const taskColour = item.taskColour || '#f56c6c';
  return {
    ...item,
    accountId: item.accountId || selectedAccountIds.value[0],
    deviceIp: item.deviceIp || row.deviceIp || accountInfo.value.deviceIp,
    durationTime: item.durationTime || 5,
    end: toDateTime(item.end),
    nickName: item.nickName || row.nickName || '',
    sourceType,
    start: toDateTime(item.start),
    taskColour,
    textColor: item.textColor || getReadableTextColor(taskColour),
    title: item.title || item.planName || $t('task.taskName'),
    ...(sourceType === 'staging' ? { fromScheduleStaging: true } : {}),
  };
}

async function setScropt(params: Record<string, unknown>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各设备投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = promotionScrcpyStore.checkDeviceList
      .filter(
        (el: any) =>
          el?.check || promotionScrcpyStore.largeDeviceIds.has(el.deviceId),
      )
      .map((el: any) => ({
        deviceId: el.deviceId,
        name: String(el.deviceName ?? el.deviceNum ?? el.deviceId),
      }));
    const result = await captureGroupScreenshots(
      targets,
      (deviceId) => scrcpyRefs.value[String(deviceId)],
    );
    if (!result.downloaded) {
      ElMessage.warning($t('scrcpy.screenshotFailed'));
    } else if (result.failed.length > 0) {
      ElMessage.warning(
        $t('scrcpy.groupScreenshotFailed', {
          count: result.failed.length,
          names: `${result.failed.slice(0, 3).join(', ')}${result.failed.length > 3 ? '...' : ''}`,
        }),
      );
    }
    return;
  }

  const cloudDevIds: string[] = [];
  const realDevices: typeof promotionScrcpyStore.checkDeviceList = [];
  const failedNames: string[] = [];

  // ① 分拣
  for (const el of promotionScrcpyStore.checkDeviceList) {
    const checked =
      el?.check ||
      (el.deviceId != null &&
        promotionScrcpyStore.largeDeviceIds.has(el.deviceId));
    if (!checked) continue;

    const viewer = resolveViewerKind(el as any);
    if (viewer === 'vmaos') {
      const id = resolveCloudDeviceId(el);
      if (id) cloudDevIds.push(id);
      else failedNames.push((el as any).deviceName || String(el.deviceId));
    } else {
      realDevices.push(el);
    }
  }

  // ② 云机 / 真机 并行执行
  const cloudPromise =
    cloudDevIds.length > 0
      ? batchRunCloudAction(cloudDevIds, op, params as any).catch((err) => {
          console.error(`[推广群控] 云机批量请求异常 (${op}):`, err);
          return null;
        })
      : Promise.resolve(null);

  const realPromise =
    realDevices.length > 0
      ? (async () => {
          for (const el of realDevices) {
            const ref = scrcpyRefs.value[String(el.deviceId)];
            try {
              await ref?.scrcpyCustomizeFn?.(op, params);
            } catch (err) {
              failedNames.push((el as any).deviceName || String(el.deviceId));
              console.error(`[推广群控] 真机 ${el.deviceId} 操作失败:`, err);
            }
          }
        })()
      : Promise.resolve();

  const [cloudResult] = await Promise.all([cloudPromise, realPromise]);

  // ③ 云机失败汇总
  if (cloudDevIds.length > 0 && cloudResult && cloudResult.successCount > 0) {
    for (const item of cloudResult.deviceResults) {
      if (
        item.success === false ||
        item.status === -1 ||
        item.status === -2 ||
        item.status === -3
      ) {
        const name =
          promotionScrcpyStore.checkDeviceList.find(
            (d) => resolveCloudDeviceId(d) === item.deviceId,
          )?.deviceName || String(item.deviceId);
        failedNames.push(name);
      }
    }
  } else if (cloudDevIds.length > 0 && !cloudResult) {
    failedNames.push(
      ...cloudDevIds.map((id) => {
        const d = promotionScrcpyStore.checkDeviceList.find(
          (x) => resolveCloudDeviceId(x) === id,
        );
        return String((d as any)?.deviceName ?? id);
      }),
    );
  } else if (cloudDevIds.length > 0 && cloudResult?.successCount === 0) {
    console.warn(
      `[推广群控] 操作 ${op} 无云机实现，跳过 ${cloudDevIds.length} 台`,
    );
  }

  // ④ 汇总
  if (failedNames.length > 0) {
    ElMessage.warning(
      $t('scrcpy.groupOperationFailed', {
        count: failedNames.length,
        names: `${failedNames.slice(0, 3).join(', ')}${failedNames.length > 3 ? '...' : ''}`,
      }),
    );
  }
}

/** ???? handleTodayClick + toDay????????????????? */
function onTodayClick() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const today = dayjs().tz(tz);
  calendarValue.value = today.toDate();
  syncMiniYearMonth(calendarValue.value);
  fullcalendarRef.value?.hideContextMenu?.();
  nextTick(() => {
    fullcalendarRef.value?.goToday?.();
    fullcalendarRef.value?.gotoDate?.(today.format('YYYY-MM-DD'));
  });
}

function onCalendarChange(value: Date) {
  if (!value) return;
  calendarValue.value = value;
  syncMiniYearMonth(value);
  fullcalendarRef.value?.gotoDate?.(dayjs(value).format('YYYY-MM-DD'));
}

function setMiniMonth(v: number | string) {
  miniMonth.value = Number(v);
}

function setMiniYear(v: number | string) {
  miniYear.value = Number(v);
}

function onConflictExpandedUpdate(value: string[]) {
  conflictExpandedKey.value = value;
}

function onStagingExpandedUpdate(value: string[]) {
  stagingExpandedKey.value = value;
}

/** 对齐旧项目 Promotion.toDay：同步左侧小日历；主日历 today 由 Fullcalendar 在时区切换后执行 */
function onCalendarTimezoneApplied() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const today = dayjs().tz(tz);
  calendarValue.value = today.toDate();
  syncMiniYearMonth(calendarValue.value);
  if (tzReloadTimer !== null) {
    clearTimeout(tzReloadTimer);
    tzReloadTimer = null;
  }
  tzReloadTimer = window.setTimeout(() => {
    tzReloadTimer = null;
    void loadEvents().then(() => {
      scheduleCalendarResize();
    });
  }, 150);
}

function onAccountChange(value: Array<number | string>) {
  if (value.length === 0) {
    ElMessage.warning($t('task.selectAtLeastOneAccount'));
    selectedAccountIds.value = [...lastCheckedIds.value];
    syncFilterAccountIds();
    return;
  }
  selectedAccountIds.value = value;
  lastCheckedIds.value = [...value];
  syncFilterAccountIds();
  if (activeTab.value === 'batchPosting' && value.length === 1) {
    batchPostingAccountId.value = value[0] as number | string;
  }
}

function switchToTab(
  tab: 'batchOperation' | 'batchPosting' | 'scheduleBoard',
  nextSelectedAccountIds?: Array<number | string>,
) {
  if (
    tab === 'scheduleBoard' &&
    Array.isArray(nextSelectedAccountIds) &&
    nextSelectedAccountIds.length > 0
  ) {
    const normalized = accountRows.value
      .map((row) => row.id ?? row.accountId)
      .filter(
        (id): id is number | string =>
          id !== null && id !== undefined && id !== '',
      )
      .filter((id) =>
        nextSelectedAccountIds.some((selectedId) => isSameId(selectedId, id)),
      );
    if (normalized.length > 0) {
      selectedAccountIds.value = [...normalized];
      lastCheckedIds.value = [...normalized];
      syncFilterAccountIds({ immediate: true });
    }
  }
  if (tab === 'batchPosting') {
    // 对齐老项目 batchPostingClick：仅从日程看板进入时校验只能勾选一个账号
    if (
      activeTab.value === 'scheduleBoard' &&
      selectedAccountIds.value.length !== 1
    ) {
      ElMessage.warning($t('account.promotion.selectOnlyOne'));
      return;
    }
    if (selectedAccountIds.value.length === 0) {
      ElMessage.warning($t('account.promotion.selectOneForBatchPosting'));
      return;
    }
    batchPostingAccountId.value = selectedAccountIds.value[0] as
      | number
      | string;
  }
  activeTab.value = tab;
  if (tab === 'scheduleBoard') {
    if (!fullcalendarShow.value) fullcalendarShow.value = true;
    nextTick(() => {
      scheduleCalendarResize();
    });
  }
}

async function handleBatchPostingSubmitted() {
  await refreshScheduleBoardData();
}

function handleBatchOperationRefresh() {
  // 不阻塞 tab 切换：先让 UI 完成切换，再后台刷新
  const run = async () => {
    await refreshScheduleBoardData();
  };
  if (typeof requestIdleCallback === 'function') {
    requestIdleCallback(() => void run(), { timeout: 800 });
  } else {
    setTimeout(() => void run(), 0);
  }
}

function close() {
  // 先清除 scrcpyRows 触发 Teleport 撤出，再关闭 drawer，避免 destroy-on-close 销毁 DOM 后 Teleport 报错
  promotionScrcpyStore.clearActivityScrcpyContext();
  visible.value = false;
  if (filterSyncTimer !== null) {
    clearTimeout(filterSyncTimer);
    filterSyncTimer = null;
  }
  if (rangeLoadTimer !== null) {
    clearTimeout(rangeLoadTimer);
    rangeLoadTimer = null;
  }
  if (tzReloadTimer !== null) {
    clearTimeout(tzReloadTimer);
    tzReloadTimer = null;
  }
  // 先关抽屉动画，下一帧再卸日历/投屏，避免点 X 阻塞主线程。
  requestAnimationFrame(() => {
    fullcalendarShow.value = false;
    rangeStartMs.value = null;
    rangeEndMs.value = null;
    taskScopeAccountIds.value = [];
    filterAccountIds.value = [];
    eventsMemoKey = '';
    eventsMemoResult = [];
  });
  window.setTimeout(() => {
    if (visible.value) return;
    rawScheduleRecords.value = [];
    rawConflictRows.value = [];
    rawStagingRows.value = [];
    accountRows.value = [];
    scheduleDataVersion.value += 1;
    promotionScrcpyStore.clearActivityScrcpyContext();
  }, 280);
}

function onBrowserPopState() {
  if (visible.value) close();
}

onMounted(() => {
  window.addEventListener('popstate', onBrowserPopState);
});

onBeforeUnmount(() => {
  window.removeEventListener('popstate', onBrowserPopState);
  promotionScrcpyStore.setPromotionDrawerActive(false);
});

onBeforeRouteLeave(() => {
  if (visible.value) close();
});

async function open(payload: OpenPayload) {
  promotionHydrating.value = true;
  promotionScrcpyStore.setPromotionDrawerActive(true);
  try {
    const rows = (payload.selectedRows || [])
      .filter((item) => item?.deviceIdx && item.deviceIdx !== '-')
      .map((item) => ({
        ...item,
        accountId: item.id ?? item.accountId,
      }));
    accountRows.value = rows;
    const first = rows[0] || payload.accountInfo || {};
    const firstId = first.id ?? first.accountId ?? payload.accountId;
    const scopeIds = payload.taskScopeAccountIds?.length
      ? payload.taskScopeAccountIds
      : rows
          .map((item) => item.id ?? item.accountId)
          .filter((id): id is number | string => !!id);

    taskScopeAccountIds.value = scopeIds;
    accountInfo.value = first;
    selectedAccountIds.value =
      firstId !== null && firstId !== undefined && firstId !== ''
        ? [firstId]
        : [];
    filterAccountIds.value = [...selectedAccountIds.value];
    lastCheckedIds.value = [...selectedAccountIds.value];
    batchPostingAccountId.value = selectedAccountIds.value[0] as
      | number
      | string;
    activeTab.value = 'scheduleBoard';

    // 对齐老项目：日程页进入时只渲染设备列表，不做批量勾选；
    // 否则展开单台大屏后，关机/开机/重启会误按“批量设备”执行。
    promotionScrcpyStore.checkDeviceList = rows.map((item) => ({
      ...item,
      check: false,
      deviceId: item.deviceId,
    }));
    promotionScrcpyStore.checkDeviceID = [];
    promotionScrcpyStore.scrcpyRows = [];

    const tz = fullCalendarStore.timeZone.value;
    calendarValue.value = dayjs.tz(dayjs(), tz).toDate();
    syncMiniYearMonth(calendarValue.value);
    lastRangeKey.value = '';
    presetVisibleWeekRangeFromCalendarValue();
    conflictExpandedKey.value = [];
    stagingExpandedKey.value = [];

    // 对齐旧项目：先展示抽屉并挂载日历，后台拉数；避免 await 接口期间右侧留白。
    visible.value = true;
    await nextTick();
    fullcalendarShow.value = true;
    await nextTick();
    fullcalendarRef.value?.gotoDate?.(
      dayjs(calendarValue.value).format('YYYY-MM-DD'),
    );
    scheduleCalendarResize();
  } finally {
    promotionHydrating.value = false;
  }
  void refreshScheduleBoardData();
}

function onDrawerOpened() {
  scheduleCalendarResize();
}

watch(
  () => conflicts.value.length,
  (len) => {
    conflictExpandedKey.value = len ? ['conflict'] : [];
  },
);

watch(
  () => staging.value.length,
  (len) => {
    if (len) stagingExpandedKey.value = ['staging'];
  },
);

defineExpose({ open, close });
</script>

<template>
  <el-drawer
    v-model="visible"
    class="promotion-drawer"
    destroy-on-close
    size="100%"
    @close="close"
    @opened="onDrawerOpened"
  >
    <template #header="{ titleId, titleClass }">
      <div class="promotion-drawer-header">
        <span :id="titleId" :class="titleClass">{{
          $t('task.editScheduleTitle')
        }}</span>
        <el-alert
          class="schedule-sign-alert"
          :class="{
            'schedule-sign-alert--hidden': activeTab !== 'scheduleBoard',
          }"
          show-icon
          type="warning"
        >
          <template #title>
            <AppIcon
              name="icon-down"
              class="iconfont icon schedule-sign-icon"
            />
            <span>{{ $t('task.scheduleSign') }}</span>
          </template>
        </el-alert>
      </div>
    </template>
    <div class="promotion-wrap">
      <Splitpanes class="promotion-split" :push-other-panes="true">
        <Pane :min-size="18" :size="30">
          <div class="device-panel">
            <SmallScreenSettings />

            <div class="left-wrap">
              <template v-if="visible">
                <template v-for="item in effectiveScrcpyDevices" :key="item.deviceId">
                <LiteScreen
                  v-if="resolveViewerKind(item as any) !== 'vmaos'"
                  :device="item"
                  :realtime="!!promotionScrcpyStore.realTimeScrcpy"
                  :width-small="140"
                  :width-large="390"
                />
                <ScrcpyAll
                  v-else
                  :ref="(el) => registerScrcpyRef(item.deviceId, el)"
                  :device="item"
                  :is-header-btn="false"
                  :real-time-scrcpy="promotionScrcpyStore.realTimeScrcpy"
                  :show-live-manage="true"
                  :show-operation-tab="true"
                  :show-checkbox="false"
                  :width-large="390"
                  :width-small="140"
                  teleport-to=".device-panel"
                />
                </template>
                <div
                  v-if="effectiveScrcpyDevices.length === 0"
                  class="device-placeholder"
                >
                  {{ $t('account.warnings.bindDeviceFirst') }}
                </div>
              </template>
            </div>
          </div>
        </Pane>
        <Pane :min-size="38" :size="72">
          <div class="schedule-panel">
            <el-button-group class="top-tabs">
              <el-button
                :type="activeTab === 'scheduleBoard' ? 'primary' : 'default'"
                @click="switchToTab('scheduleBoard')"
              >
                {{ $t('account.promotion.scheduleBoard') }}
              </el-button>
              <!-- <el-button
                :type="activeTab === 'batchPosting' ? 'primary' : 'default'"
                @click="switchToTab('batchPosting')"
              >
                {{ $t('account.promotion.batchPosting') }}
              </el-button> -->
              <el-button
                :type="activeTab === 'batchOperation' ? 'primary' : 'default'"
                @click="switchToTab('batchOperation')"
              >
                {{ $t('account.promotion.batchOperation') }}
              </el-button>
            </el-button-group>

            <div
              v-show="activeTab === 'scheduleBoard'"
              class="tab-pane tab-pane--schedule"
            >
              <!-- 冲突暂存区 -->
              <RightArrowCollapse
                :expanded-key="conflictExpandedKey"
                name="conflict"
                :title="$t('task.conflictArea')"
                @update:expanded-key="onConflictExpandedUpdate"
              >
                <el-skeleton :loading="conflictLoading" animated>
                  <div v-if="conflicts.length > 0" class="conflict-list">
                    <div
                      v-for="item in conflicts"
                      :key="item.id"
                      :data-event="
                        JSON.stringify(toExternalEvent(item, 'conflict'))
                      "
                      :style="{
                        background:
                          item.taskColour || item.borderColor || '#f56c6c',
                        color: item.textColor || '#fff',
                      }"
                      class="conflict-item external-event"
                    >
                      <ScheduleCardRow
                        :label="$t('task.accountLabel')"
                        :value="formatAccountText(item)"
                      />
                      <ScheduleCardRow
                        :label="$t('task.scheduleNameLabel')"
                        :value="item.title"
                      />
                      <ScheduleCardRow
                        :label="$t('task.executeTimeLabel')"
                        :value="toDateTime(item.start)"
                      />
                      <ScheduleCardRow
                        v-if="item.conflictTargetDate"
                        :label="$t('account.promotion.conflictTime')"
                        :value="toDateTime(item.conflictTargetDate)"
                      />
                      <ScheduleCardRow
                        v-if="item.durationTime"
                        :label="$t('task.durationLabel')"
                        :value="`${item.durationTime}${$t('task.minutes')}`"
                      />
                      <div
                        class="del-icon"
                        role="button"
                        @click.stop="delConflict(item)"
                      ></div>
                    </div>
                  </div>
                  <span v-else class="conflict-tip">{{
                    $t('task.noConflict')
                  }}</span>
                </el-skeleton>
              </RightArrowCollapse>

              <!-- 日程暂存区 -->
              <div class="schedule-staging-drop-zone">
                <div
                  ref="stagingPanelDropRef"
                  class="schedule-staging-panel-drop"
                >
                  <ScheduleStagingPanel
                    :duration-unit="$t('task.minutes')"
                    :empty-text="$t('task.stagingEmpty')"
                    :expanded-key="stagingExpandedKey"
                    :format-date="toDateTime"
                    :list="staging"
                    :title="$t('task.stagingArea')"
                    @update:expanded-key="onStagingExpandedUpdate"
                  />
                </div>
                <div class="schedule-wrap">
                  <LegacyDateSidePanel
                    :model-value="calendarValue"
                    :account-options="accountRows"
                    :mini-month="miniMonth"
                    :mini-year="miniYear"
                    :month-options="monthOptions"
                    :selected-account-ids="selectedAccountIds"
                    :year-options="yearOptions"
                    @update:model-value="onCalendarChange"
                    @update:mini-month="setMiniMonth"
                    @update:mini-year="setMiniYear"
                    @update:selected-account-ids="onAccountChange"
                  />
                  <Fullcalendar
                    v-if="fullcalendarShow"
                    ref="fullcalendarRef"
                    :account-ids="filterAccountIds"
                    :board-slot-states="boardSlotStates"
                    :events="events"
                    :external-version="externalVersion"
                    :lock-data-collection="true"
                    :staging-drop-el="stagingPanelDropRef"
                    :staging-list="staging"
                    enable-event-batch-delete
                    @delete-schedule="onDeleteSchedule"
                    @external-drop="onExternalDrop"
                    @range-change="onRangeChange"
                    @save-event="onScheduleSave"
                    @batch-save-event="onBatchScheduleSave"
                    @detach-changed="onDetachChanged"
                    @staging-added="handleStagingAdded"
                    @timezone-applied="onCalendarTimezoneApplied"
                    @today-click="onTodayClick"
                    @jump-task-manage="goTaskManage"
                  />
                </div>
              </div>
            </div>

            <div
              v-show="activeTab === 'batchPosting'"
              class="tab-pane tab-pane--batch-posting batch-posting-wrap"
            >
              <el-radio-group
                v-model="batchPostingAccountId"
                class="batch-posting-account-radio"
              >
                <el-radio
                  v-for="item in accountRows"
                  :key="item.id"
                  :value="item.id"
                >
                  <span class="lab">
                    {{ item.deviceIp
                    }}<template v-if="item.nickName"
                      >（{{ item.nickName }}）</template
                    >
                  </span>
                </el-radio>
              </el-radio-group>

              <BatchPosting
                class="batch-posting-panel"
                :account-id="batchPostingAccountId"
                :active="activeTab === 'batchPosting'"
                :app-id="resolvedAppId"
                :app-name="resolvedAppName"
                @submitted="handleBatchPostingSubmitted"
              />
            </div>

            <div
              v-show="activeTab === 'batchOperation'"
              class="tab-pane tab-pane--batch-operation"
            >
              <BatchOperation
                :active="activeTab === 'batchOperation'"
                :account-list="accountRows"
                :app-id="resolvedAppId"
                :app-name="resolvedAppName"
                @refresh="handleBatchOperationRefresh"
                @switch-to-schedule-board="
                  (ids) => switchToTab('scheduleBoard', ids)
                "
              />
            </div>
          </div>
        </Pane>
      </Splitpanes>
    </div>

    <UploadApk
      page-type="accountScrcpy"
      :visible="promotionScrcpyStore.visibleAPK"
      @close="promotionScrcpyStore.closeModal('visibleAPK')"
    />
    <ResolutionRatio
      page-type="accountScrcpy"
      :visible="promotionScrcpyStore.visibleResolutionRatio"
      @close="promotionScrcpyStore.closeModal('visibleResolutionRatio')"
      @set-scropt="setScropt"
    />
    <LocationForm
      page-type="accountScrcpy"
      :visible="promotionScrcpyStore.visibleLocationForm"
      @close="promotionScrcpyStore.closeModal('visibleLocationForm')"
    />
  </el-drawer>
</template>

<style scoped>
.promotion-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
}

.promotion-drawer-header {
  display: flex;
  align-items: center;
  width: 100%;
  padding-right: 34px;
  min-height: 32px;
}

.schedule-sign-alert {
  width: fit-content;
  min-width: 280px;
  margin-left: auto;
}

.schedule-sign-alert--hidden {
  visibility: hidden;
  pointer-events: none;
}

.schedule-sign-icon {
  margin-right: 2px;
  font-size: 14px;
  color: #333;
}

.promotion-split {
  min-height: 0;
  height: 100%;
}

.device-panel {
  position: relative;
  height: 100%;
  padding-right: 8px;
  overflow-y: auto;
}

.left-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 20px 30px;
  align-content: flex-start;
}

.device-placeholder {
  min-height: 120px;
  padding: 16px;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
  border-radius: 8px;
}

.schedule-panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
  height: 100%;
  min-height: 0;
  min-width: 0;
  padding-left: 8px;
}

.top-tabs {
  flex-shrink: 0;
  padding-top: 4px;
}

/* 切换到批量操作时，避免按钮文字被主题变量覆盖成“看不见” */
.top-tabs :deep(.el-button) {
  min-width: 88px;
}

.top-tabs :deep(.el-button--default) {
  color: var(--el-text-color-primary) !important;
  background-color: var(--el-fill-color-blank, #fff) !important;
  border-color: var(--el-border-color) !important;
}

.top-tabs :deep(.el-button--primary) {
  color: #fff !important;
}

.tab-pane {
  display: flex;
  flex: 1 1 0;
  flex-direction: column;
  min-height: 0;
  min-width: 0;
  overflow: hidden;
}

.tab-pane--batch-posting.batch-posting-wrap {
  display: flex;
  flex: 1 1 0;
  flex-direction: row;
  gap: 16px;
  min-height: 0;
  margin-top: 12px;
  padding: 0 20px 40px;
  overflow-y: auto;
}

.tab-pane--batch-operation {
  overflow: auto;
}

.batch-posting-account-radio {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  flex-shrink: 0;
  gap: 8px;
  width: 200px;
  padding-right: 8px;
  overflow-x: hidden;
  overflow-y: auto;
}

.batch-posting-account-radio :deep(.el-radio) {
  display: flex;
  align-items: flex-start;
  width: 100%;
  height: auto;
  margin-right: 0;
  white-space: normal;
}

.batch-posting-account-radio :deep(.el-radio__input) {
  flex-shrink: 0;
  align-self: flex-start;
  margin-top: 2px;
}

.batch-posting-account-radio :deep(.el-radio__label) {
  flex: 1;
  min-width: 0;
  padding-left: 8px;
  line-height: 1.45;
  white-space: normal;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.batch-posting-account-radio .lab {
  display: block;
  width: 100%;
}

.batch-posting-panel {
  flex: 1 1 0;
  min-width: 0;
  overflow-y: auto;
}

.schedule-staging-drop-zone {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.schedule-staging-panel-drop {
  flex-shrink: 0;
}

.schedule-wrap {
  display: flex;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  margin-top: 10px;
}

.schedule-wrap > :last-child {
  display: flex;
  flex: 1;
  min-height: 0;
  min-width: 0;
}

/* ? ScheduleStagingPanel ????????? */
.conflict-list {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  min-height: 40px;
  max-height: 180px;
  padding: 18px 14px;
  overflow-x: auto;
  overflow-y: auto;
}

.conflict-tip {
  flex: 1 1 100%;
  min-width: 0;
  padding: 8px 12px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary, #909399);
  text-align: center;
}

.conflict-item {
  position: relative;
  flex-shrink: 0;
  box-sizing: border-box;
  width: 230px;
  max-width: 230px;
  padding: 5px 10px;
  font-size: 12px;
  line-height: 1.5;
  border-radius: 4px;
  cursor: grab;
  user-select: none;
  overflow: visible;
}

.conflict-item:hover .del-icon,
.conflict-item .del-icon:focus-visible {
  display: block;
}

.conflict-item .del-icon {
  position: absolute;
  top: -8px;
  right: -8px;
  z-index: 10;
  display: none;
  width: 18px;
  height: 18px;
  cursor: pointer;
  background: #f5222d;
  border: none;
  border-radius: 50%;
  opacity: 1;
}

.conflict-item .del-icon::before,
.conflict-item .del-icon::after {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 10px;
  height: 2px;
  content: '';
  background: #fff;
  border-radius: 1px;
  opacity: 1;
}

.conflict-item .del-icon::before {
  transform: translate(-50%, -50%) rotate(45deg);
}

.conflict-item .del-icon::after {
  transform: translate(-50%, -50%) rotate(-45deg);
}

.legacy-placeholder {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
  border: 1px dashed var(--el-border-color);
  border-radius: 8px;
}

.legacy-placeholder .title {
  margin-bottom: 10px;
  font-size: 16px;
  font-weight: 600;
}

.legacy-placeholder .desc {
  margin-bottom: 6px;
  font-size: 13px;
}
</style>

<style>
.promotion-drawer .el-drawer__header {
  margin-bottom: 0 !important;
}
</style>
