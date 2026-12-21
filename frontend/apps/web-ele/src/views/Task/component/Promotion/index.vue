<script lang="ts" setup>
import type { SystemScheduleAccScheduleParams } from '#/api';

import { computed, nextTick, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Pane, Splitpanes } from 'splitpanes';

import {
  addSystemScheduleCacheApi,
  deleteSystemScheduleApi,
  deleteSystemScheduleCacheApi,
  deleteSystemScheduleConflictApi,
  getSystemScheduleAccScheduleApi,
  getSystemScheduleConflictApi,
  postSystemScheduleCacheHoldApi,
  batchUpdateScheduleTimeApi,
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
import { resolveViewerKind } from '#/components/Scrcpy/WebAdb/utils/viewer-kind';
import UploadApk from '#/components/upload/apk/index.vue';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { useAccountPromotionScrcpyStore } from '#/store/modules/AccountPromotionScrcpy';
import {
  captureGroupScreenshots,
  isScreenshotToComputerOp,
} from '#/utils/scrcpy-screenshot';

import { toRepeatEventRgbaColor } from '../Fullcalendar/calendarHelpers';
import Fullcalendar from '../Fullcalendar/index.vue';
import { scheduleSaveFormat } from '../Fullcalendar/scheduleSaveFormat';
import DateSidePanel from './DateSidePanel.vue';

import 'dayjs/locale/zh-cn';

import 'splitpanes/dist/splitpanes.css';

dayjs.extend(utc);
dayjs.extend(timezone);
dayjs.locale('zh-cn');

const fullCalendarStore = useFullCalendarStore();
const promotionScrcpyStore = useAccountPromotionScrcpyStore();

const scrcpyRefs = new Map<number | string, InstanceType<typeof ScrcpyAll>>();

function registerScrcpyRef(deviceId: number | string, el: unknown) {
  if (el && typeof el === 'object') {
    scrcpyRefs.set(deviceId, el as InstanceType<typeof ScrcpyAll>);
  } else {
    scrcpyRefs.delete(deviceId);
  }
}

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

const selectDeviceIds = computed(() => {
  const checked = selectedAccountIds.value;
  return effectiveScrcpyDevices.value
    .filter((el: any) =>
      checked.some((id) => id == el.accountId || id == el.id),
    )
    .map((el: any) => el.deviceId)
    .filter((id: any) => id !== undefined && id !== null && id !== '');
});

async function setScropt(params: Record<string, unknown>) {
  const op = String(params.operation ?? '');

  // 截图到电脑：纯前端截取各设备投屏画面，统一打包 ZIP（云机 / 真机同一套逻辑）
  if (isScreenshotToComputerOp(op)) {
    const targets = promotionScrcpyStore.checkDeviceList
      .filter(
        (el: any) =>
          el?.check || promotionScrcpyStore.largeDeviceIds.has(el.deviceId),
      )
      .map((el: any) => {
        const key = el.deviceId ?? el.deviceIp ?? el.id;
        return {
          deviceId: key as number | string,
          name: String(el.deviceName ?? el.deviceNum ?? key ?? ''),
        };
      })
      .filter(
        (target) => target.deviceId !== undefined && target.deviceId !== null,
      );
    const result = await captureGroupScreenshots(targets, (deviceId) =>
      scrcpyRefs.get(deviceId),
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

  const list = promotionScrcpyStore.checkDeviceList;
  list.forEach((el) => {
    const checked =
      el?.check ||
      (el.deviceId != null &&
        promotionScrcpyStore.largeDeviceIds.has(el.deviceId));
    if (!checked) return;
    const key = el.deviceId ?? el.deviceIp ?? el.id;
    if (key === undefined || key === null) return;
    const comp = scrcpyRefs.get(key as number | string);
    comp?.scrcpyCustomizeFn(params.operation as never, params);
  });
}

function batchRefreshSuccess(params: Record<string, unknown>) {
  const list = promotionScrcpyStore.checkDeviceList;
  list.forEach((el) => {
    const checked =
      el?.check ||
      (el.deviceId != null &&
        promotionScrcpyStore.largeDeviceIds.has(el.deviceId));
    if (!checked) return;
    const key = el.deviceId ?? el.deviceIp ?? el.id;
    if (key === undefined || key === null) return;
    const comp = scrcpyRefs.get(key as number | string);
    comp?.handleHoverRefreshSuccess();
  });
}

type OpenPayload = {
  accountId?: number | string;
  accountInfo?: Record<string, any>;
  parentTaskId: number | string;
  taskScopeAccountIds?: Array<number | string>;
};

type CalendarEvent = {
  accountId?: number | string;
  end?: string;
  id?: string;
  start?: string;
  title?: string;
};

const visible = ref(false);
/** 每次打开日程抽屉递增，强制左侧投屏组件重新挂载并重连（drawer 默认关窗不销毁子树时 deviceId watch 不会再次触发） */
const scrcpyBootstrapKey = ref(0);
const loading = ref(false);
const conflictLoading = ref(false);
const taskScopeAccountIds = ref<Array<number | string>>([]);
const selectedAccountIds = ref<Array<number | string>>([]);
const lastCheckedIds = ref<Array<number | string>>([]);
const calendarValue = ref(new Date());
const miniYear = ref(dayjs().year());
const miniMonth = ref(dayjs().month() + 1);
const events = ref<CalendarEvent[]>([]);
const conflicts = ref<any[]>([]);
const rangeStart = ref<string>('');
const rangeEnd = ref<string>('');
/** 与 FullCalendar `datesSet` 的 info.start/info.end 对齐的瞬时毫秒（避免纯日期字符串被 dayjs 当成 UTC 午夜解析错窗） */
const rangeStartMs = ref<null | number>(null);
const rangeEndMs = ref<null | number>(null);
const lastRangeKey = ref('');
const accountInfo = ref<Record<string, any>>({});
const staging = ref<any[]>([]);
const externalVersion = ref(0);
const conflictExpandedKey = ref<string[]>([]);
const stagingExpandedKey = ref<string[]>([]);
const fullcalendarRef = ref();
/** 仅日程暂存区面板，用于判断「拖进暂存」落点（勿包含下方日历） */
const stagingPanelDropRef = ref<HTMLElement | null>(null);

/** 打开抽屉初始化阶段：避免 FullCalendar `datesSet`、账号勾选同步触发重复请求 */
const promotionHydrating = ref(false);

function getStagingUniqueColor(item: any, index = 0) {
  const seed = `${item.cacheId || ''}-${item.scheduleId || item.id || ''}-${index}`;
  let hash = 0;
  for (let i = 0; i < seed.length; i++) {
    hash = (hash << 5) - hash + seed.charCodeAt(i);
    hash = Math.trunc(hash);
  }
  const hex = (Math.abs(hash) % 0xff_ff_ff).toString(16).padStart(6, '0');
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

function normalizeStagingList(list: any[] = []) {
  const checked = selectedAccountIds.value;
  return (Array.isArray(list) ? list : [])
    .filter(
      (item) =>
        item &&
        item.cacheId &&
        item.accountId &&
        checked.some((id) => id == item.accountId),
    )
    .map((item, index) => {
      const accountRow =
        promotionScrcpyStore.checkDeviceList.find(
          (acc: any) => `${acc.id}` === `${item.accountId}`,
        ) || {};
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
  const accountIds = taskScopeAccountIds.value;
  if (accountIds.length === 0) return;
  try {
    const response: any = await postSystemScheduleCacheHoldApi({ accountIds });
    const list = Array.isArray(response?.data) ? response.data : [];
    staging.value = normalizeStagingList(list);
  } catch {
    staging.value = [];
  }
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

/** 墙钟串按日历展示时区解析；ISO 串走 dayjs 默认解析（与 FC datesSet 一致） */
function parseRangeBoundaryForScheduleApi(value: string, calTz: string) {
  const v = (value || '').trim();
  if (!v) return dayjs(Number.NaN);
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/.test(v)) {
    return dayjs.tz(v, 'YYYY-MM-DD HH:mm:ss', calTz);
  }
  return dayjs(v);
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

function toMillis(value: any) {
  if (value === null || value === undefined || value === '') return 0;
  if (typeof value === 'number') {
    return value < 1e12 ? value * 1000 : value;
  }
  const parsed = Number(value);
  if (!Number.isNaN(parsed)) {
    return parsed < 1e12 ? parsed * 1000 : parsed;
  }
  return dayjs(value).valueOf();
}

/** 冲突区等展示用墙钟串；日历主数据见 mapScheduleToEvents 内传毫秒数 */
function toCalendarDateTime(value: any) {
  const ms = toMillis(value);
  if (!ms) return '';
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  return dayjs(ms).tz(tz).format('YYYY-MM-DD HH:mm:ss');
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
  rangeStartMs: number,
  rangeEndMs: number,
) {
  if (!baseEvent.repeatEndTime || baseEvent.scheduleType === 'SINGLE')
    return [];
  const events: any[] = [];
  const eventDuration = Math.max(
    5 * 60 * 1000,
    baseEvent.end - baseEvent.start,
  );
  let current = baseEvent.start;
  const repeatEnd = baseEvent.repeatEndTime;
  let guard = 0;

  while (current <= repeatEnd && guard < 2000) {
    guard += 1;
    const currentStart = current;
    const currentEnd = current + eventDuration;
    const inRange =
      (currentStart >= rangeStartMs && currentStart <= rangeEndMs) ||
      (currentEnd >= rangeStartMs && currentEnd <= rangeEndMs) ||
      (currentStart <= rangeStartMs && currentEnd >= rangeEndMs);
    if (inRange && currentStart !== baseEvent.start) {
      const baseColour =
        baseEvent.taskColour || baseEvent.backgroundColor || '#409eff';
      const repeatColour = toRepeatEventRgbaColor(baseColour);
      events.push({
        ...baseEvent,
        end: currentEnd,
        id: `${baseEvent.id}-repeat-${guard}`,
        repeatParentId: baseEvent.id,
        start: currentStart,
        taskColour: repeatColour,
        backgroundColor: repeatColour,
        borderColor: repeatColour,
        color: repeatColour,
      });
    }
    if (baseEvent.scheduleType === 'MINUTE') {
      const intervalMinutes = baseEvent.repeatInterval || 0;
      current += eventDuration + intervalMinutes * 60 * 1000;
    } else if (baseEvent.scheduleType === 'DAY') {
      current = dayjs(current).add(1, 'day').valueOf();
    } else if (baseEvent.scheduleType === 'WEEK') {
      current = dayjs(current).add(7, 'day').valueOf();
    } else if (baseEvent.scheduleType === 'MONTH') {
      current = dayjs(current).add(1, 'month').valueOf();
    } else {
      break;
    }
  }
  return events;
}

function mapScheduleToEvents(
  records: any[],
  defaultAccountId: number | string,
) {
  const calTz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  let windowStartMs = dayjs().startOf('week').valueOf();
  let windowEndMs = dayjs().endOf('week').valueOf();
  const rs = rangeStartMs.value;
  const re = rangeEndMs.value;
  if (rs != null && re != null && !Number.isNaN(rs) && !Number.isNaN(re)) {
    windowStartMs = rs;
    windowEndMs = re;
  } else if (rangeStart.value && rangeEnd.value) {
    const a = parseRangeBoundaryForScheduleApi(rangeStart.value, calTz);
    const b = parseRangeBoundaryForScheduleApi(rangeEnd.value, calTz);
    if (a.isValid() && b.isValid()) {
      windowStartMs = a.valueOf();
      windowEndMs = b.valueOf();
    }
  }
  const result: any[] = [];
  (records || []).forEach((item) => {
    const baseEvent = buildBaseSchedule(item, defaultAccountId);
    if (!baseEvent.start || !baseEvent.end) return;
    const relatedEvents = [
      baseEvent,
      ...generateRecurringEvents(baseEvent, windowStartMs, windowEndMs),
    ];
    relatedEvents.forEach((evt) => {
      // FullCalendar v6：start/end 为 **数字毫秒** 时按 UTC 瞬时解析，再由 timeZone 画到格子里；无时区偏移字符串易丢事件
      result.push({
        ...evt,
        end: toMillis(evt.end),
        start: toMillis(evt.start),
      });
    });
  });
  return result;
}

async function loadConflicts() {
  const scopeIds = taskScopeAccountIds.value;
  if (scopeIds.length === 0) return;
  const checked = selectedAccountIds.value;
  conflictLoading.value = true;
  try {
    const response: any = await getSystemScheduleConflictApi({
      accountIds: scopeIds,
    });
    const rawRows = Array.isArray(response?.data) ? response.data : [];
    const rows =
      checked.length > 0
        ? rawRows.filter((el: any) => checked.some((id) => id == el.accountId))
        : [];
    conflicts.value = rows.map((item: any) => {
      const base = buildBaseSchedule(item, checked[0] || '');
      return {
        ...item,
        ...base,
        end: toCalendarDateTime(base.end),
        start: toCalendarDateTime(base.start),
      };
    });
  } catch {
    conflicts.value = [];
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
    /* 用户取消 */
  }
}

function toExternalEvent(item: any, sourceType: 'conflict' | 'staging') {
  const start = toDateTime(item.start);
  const end = toDateTime(item.end);
  const taskColour = item.taskColour || '#f56c6c';
  return {
    ...item,
    accountId: item.accountId || selectedAccountIds.value[0],
    durationTime: item.durationTime || 5,
    end,
    sourceType,
    start,
    taskColour,
    textColor: item.textColor || getReadableTextColor(taskColour),
    title: item.title || item.planName || $t('task.taskName'),
    ...(sourceType === 'staging' ? { fromScheduleStaging: true } : {}),
  };
}

async function loadEvents() {
  if (selectedAccountIds.value.length === 0) return;
  loading.value = true;
  try {
    const defaultTimezone = LOCAL_TIMEZONE;
    const timeFormat = 'YYYY-MM-DD HH:mm:ss';
    const calTz = fullCalendarStore.timeZone.value || defaultTimezone;

    const body: SystemScheduleAccScheduleParams = {
      accountIds:
        taskScopeAccountIds.value.length > 0
          ? taskScopeAccountIds.value
          : selectedAccountIds.value,
    };
    let startM: null | ReturnType<typeof dayjs> = null;
    let endM: null | ReturnType<typeof dayjs> = null;
    const rsm = rangeStartMs.value;
    const rem = rangeEndMs.value;
    if (
      rsm != null &&
      rem != null &&
      !Number.isNaN(rsm) &&
      !Number.isNaN(rem)
    ) {
      startM = dayjs(rsm);
      endM = dayjs(rem);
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
    const records = Array.isArray(response?.data) ? response.data : [];
    const checked = selectedAccountIds.value;
    const deviceIds = selectDeviceIds.value;
    const rows = records.filter(
      (el: any) =>
        checked.some((id) => id == el.accountId) ||
        deviceIds.some((did) => did == el.deviceId),
    );
    const mapped = mapScheduleToEvents(rows, selectedAccountIds.value[0] || '');
    events.value = mapped.length > 0 ? mapped : [];
  } catch {
    events.value = [];
  } finally {
    loading.value = false;
  }
}

async function onRangeChange(payload: {
  currentDate?: Date;
  end?: string;
  endMs?: number;
  start?: string;
  startMs?: number;
}) {
  const startMs =
    typeof payload.startMs === 'number' && !Number.isNaN(payload.startMs)
      ? payload.startMs
      : dayjs(payload.start || '').valueOf();
  const endMs =
    typeof payload.endMs === 'number' && !Number.isNaN(payload.endMs)
      ? payload.endMs
      : dayjs(payload.end || '').valueOf();
  if (Number.isNaN(startMs) || Number.isNaN(endMs)) return;
  const rangeKey = `${startMs}|${endMs}`;
  /** 首次打开已由 open 拉取；hydrating 内只同步 FC 视窗，不重复请求 schedule */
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
  if (payload.currentDate) {
    calendarValue.value = payload.currentDate;
    syncMiniYearMonth(payload.currentDate);
  }
  await loadEvents();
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
  const taskSchedule = scheduleSaveFormat(
    paramsForSave,
    fullCalendarStore.timeZone.value,
    durationMinutes,
  );

  const data: Record<string, any> = { accountId, taskSchedule };

  if (operationType === 'draggable') {
    data.accIds = [accountId];
  } else if (
    operationType === 'addEvent' ||
    operationType === 'copyEvent' ||
    operationType === 'cutEvent'
  ) {
    data.accIds = [...selectedAccountIds.value];
  } else {
    data.accountId = accountId;
  }

  if (data.taskSchedule?.taskCategory == 'DEVICE_RESTART') {
    delete data.accountId;
    delete data.taskSchedule.accountId;
  }

  try {
    await updateSystemScheduleApi(data);
    ElMessage.success($t('task.operationSuccess'));
    await loadEvents();
    await loadConflicts();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
  } catch {
    /* 失败由 request 拦截器提示 */
  }
}

async function onScheduleSave(payload: {
  operationType: string;
  record: Record<string, any>;
}) {
  await persistSchedule(payload.operationType, payload.record);
}

async function onBatchScheduleSave(payload: {
  operationType: string;
  records: Record<string, any>[];
  deltaMinutes: number;
}) {
  console.log('[batchSave] payload received:', {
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

  console.log('[batchSave] extracted scheduleIds:', scheduleIds);

  if (!scheduleIds.length) {
    console.log('[batchSave] ABORT: no scheduleIds');
    return;
  }

  try {
    const apiPayload = {
      mode: 'SHIFT' as const,
      scheduleIds,
      deltaMinutes: payload.deltaMinutes,
    };
    console.log('[batchSave] API request:', JSON.stringify(apiPayload));

    const res = await batchUpdateScheduleTimeApi(apiPayload);
    console.log('[batchSave] API response:', JSON.stringify(res));

    const { successCount, failures } = res?.data || {};
    if (failures?.length) {
      console.warn('[batchSave] partial failure:', failures);
      ElMessage.warning(
        $t('fullcalendar.batchResultPartial', {
          success: successCount ?? 0,
          fail: failures.length,
        }),
      );
    } else {
      ElMessage.success($t('task.operationSuccess'));
    }
    await loadEvents();
    await loadConflicts();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
    fullcalendarRef.value?.forceRefresh?.();
  } catch (err) {
    console.error('[batchSave] API error:', err);
    await loadEvents();
    await loadConflicts();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
    fullcalendarRef.value?.forceRefresh?.();
  }
}

async function onDeleteSchedule(payload: {
  scheduleIds: Array<number | string>;
}) {
  try {
    await deleteSystemScheduleApi(payload);
    ElMessage.success($t('task.operationSuccess'));
    await loadEvents();
    await loadConflicts();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
  } catch {
    /* 失败由 request 拦截器提示 */
  }
}

async function handleStagingAdded(payload: { scheduleId: number | string }) {
  await addSystemScheduleCacheApi({ scheduleIds: [payload.scheduleId] }).catch(
    () => null,
  );
  await loadEvents();
  await loadScheduleCache();
}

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

function setMiniMonth(v: number | string) {
  miniMonth.value = Number(v);
}

function setMiniYear(v: number | string) {
  miniYear.value = Number(v);
}

async function onCalendarTimezoneApplied() {
  const tz = fullCalendarStore.timeZone.value || LOCAL_TIMEZONE;
  const today = dayjs().tz(tz);
  calendarValue.value = today.toDate();
  syncMiniYearMonth(calendarValue.value);
  await nextTick();
  fullcalendarRef.value?.updateSize?.();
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

watch(
  () => conflicts.value,
  (value) => {
    conflictExpandedKey.value = value?.length ? ['conflict'] : [];
    nextTick(() => {
      fullcalendarRef.value?.initDraggable?.();
    });
  },
  { deep: true },
);

watch(
  () => staging.value,
  (value) => {
    if (value?.length) {
      stagingExpandedKey.value = ['staging'];
    }
    nextTick(() => {
      fullcalendarRef.value?.initDraggable?.();
    });
  },
  { deep: true },
);

watch(
  () => selectedAccountIds.value,
  async (value) => {
    if (!visible.value || promotionHydrating.value) return;
    if (value.length === 0) return;
    lastCheckedIds.value = [...value];
    await loadConflicts();
    await loadScheduleCache();
    await loadEvents();
  },
  { deep: true },
);
function onAccountChange(value: Array<number | string>) {
  if (value.length === 0) {
    ElMessage.warning($t('task.selectAtLeastOneAccount'));
    selectedAccountIds.value = [...lastCheckedIds.value];
    return;
  }
  selectedAccountIds.value = value;
}

const yearOptions = Array.from(
  { length: 11 },
  (_, index) => dayjs().year() - 5 + index,
);
const monthOptions = Array.from({ length: 12 }, (_, index) => index + 1);

function syncMiniYearMonth(date: Date) {
  const d = dayjs(date);
  miniYear.value = d.year();
  miniMonth.value = d.month() + 1;
}

function onCalendarChange(value: Date) {
  if (!value) return;
  calendarValue.value = value;
  syncMiniYearMonth(value);
  fullcalendarRef.value?.gotoDate?.(dayjs(value).format('YYYY-MM-DD'));
}

function onConflictExpandedUpdate(value: string[]) {
  conflictExpandedKey.value = value;
}

function onStagingExpandedUpdate(value: string[]) {
  stagingExpandedKey.value = value;
}

async function close() {
  // 先清除 scrcpyRows 触发 Teleport 撤出，再关闭 drawer，避免 destroy-on-close 销毁 DOM 后 Teleport 报错
  promotionScrcpyStore.dismissRouteEmbeddedScrcpy();
  await nextTick();
  visible.value = false;
  rangeStartMs.value = null;
  rangeEndMs.value = null;
  taskScopeAccountIds.value = [];
  scrcpyRefs.clear();
}

async function open(payload: OpenPayload) {
  promotionHydrating.value = true;
  try {
    const info = payload.accountInfo || {};
    const rawId = payload.accountId ?? info.id ?? info.accountId ?? info.accId;
    const hasId = rawId != null && rawId !== '';

    const scopeFromPayload =
      Array.isArray(payload.taskScopeAccountIds) &&
      payload.taskScopeAccountIds.length > 0
        ? [...payload.taskScopeAccountIds]
        : [];
    taskScopeAccountIds.value =
      scopeFromPayload.length > 0
        ? scopeFromPayload
        : hasId
          ? [rawId as number | string]
          : [];

    accountInfo.value = {
      ...info,
      nickName: info.nickName || info.accountName || '',
    };

    scrcpyBootstrapKey.value += 1;
    selectedAccountIds.value = hasId ? [rawId as number | string] : [];
    lastCheckedIds.value = hasId ? [rawId as number | string] : [];
    const tz = fullCalendarStore.timeZone.value;
    calendarValue.value = dayjs.tz(dayjs(), tz).toDate();
    syncMiniYearMonth(calendarValue.value);
    promotionScrcpyStore.syncFromAccountInfo(accountInfo.value, rawId);
    lastRangeKey.value = '';
    presetVisibleWeekRangeFromCalendarValue();
    visible.value = true;
    events.value = [];
    staging.value = [];
    conflictExpandedKey.value = [];
    stagingExpandedKey.value = [];
    /** 勿在此处递增 externalVersion：会清空 FC `lastDatesSetKey`，触发多余 `range-change` 与重复 schedule 请求 */
    await loadConflicts();
    await loadScheduleCache();
    await loadEvents();
    await nextTick();
    fullcalendarRef.value?.gotoDate?.(
      dayjs(calendarValue.value).format('YYYY-MM-DD'),
    );
    /** 让 FullCalendar `datesSet` 在 hydrating 仍为 true 时跑完，避免多余 schedule 请求 */
    await nextTick();
    await nextTick();
    fullcalendarRef.value?.initDraggable?.();
  } finally {
    promotionHydrating.value = false;
  }
}

watch(
  () => ({
    acc: selectedAccountIds.value[0],
    info: accountInfo.value,
    v: visible.value,
  }),
  ({ v }) => {
    if (!v) return;
    promotionScrcpyStore.syncFromAccountInfo(
      accountInfo.value,
      selectedAccountIds.value[0],
    );
  },
  { deep: true },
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
  >
    <template #header="{ titleId, titleClass }">
      <div class="promotion-drawer-header">
        <span :id="titleId" :class="titleClass">{{
          $t('task.editScheduleTitle')
        }}</span>
        <el-alert class="schedule-sign-alert" show-icon type="warning">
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
        <Pane :min-size="18" :size="28">
          <div class="device-panel">
            <div class="left_wrap" :key="scrcpyBootstrapKey">
              <template v-for="item in effectiveScrcpyDevices" :key="item.deviceId">
              <LiteScreen
                v-if="resolveViewerKind(item as any) !== 'vmaos'"
                :device="item"
                :width-small="190"
                :width-large="360"
              />
              <ScrcpyAll
                v-else
                :ref="
                  (el) =>
                    registerScrcpyRef(
                      item.deviceId ?? item.deviceIp ?? item.id ?? '',
                      el,
                    )
                "
                :device="item"
                :is-header-btn="false"
                :show-live-manage="true"
                :show-operation-tab="true"
                :show-checkbox="false"
                :width-large="360"
                :width-small="190"
                :batch-scrcpy-refresh="batchRefreshSuccess"
                teleport-to=".device-panel"
              />
              </template>
              <div
                v-if="effectiveScrcpyDevices.length === 0"
                class="device-placeholder"
              >
                <div class="device-ip">{{ accountInfo.deviceIp || '-' }}</div>
                <div class="device-user">
                  {{ accountInfo.nickName || accountInfo.accountName || '-' }}
                </div>
                <div class="device-extra">
                  {{ accountInfo.deviceBrand || accountInfo.deviceModel || '' }}
                </div>
              </div>
            </div>
          </div>
        </Pane>
        <Pane :min-size="38" :size="72">
          <div class="schedule-panel">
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
                      background: item.taskColour || '#f56c6c',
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
                      :value="toCalendarDateTime(item.conflictTargetDate)"
                    />
                    <ScheduleCardRow
                      :label="$t('task.durationLabel')"
                      :value="`${item.durationTime}${$t('task.minutes')}`"
                    />
                    <div class="del-icon" @click.stop="delConflict(item)"></div>
                  </div>
                </div>
                <span v-else class="conflict-tip">{{
                  $t('task.noConflict')
                }}</span>
              </el-skeleton>
            </RightArrowCollapse>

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
                <DateSidePanel
                  :model-value="calendarValue"
                  :account-info="accountInfo"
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
                  ref="fullcalendarRef"
                  :account-ids="selectedAccountIds"
                  :events="events"
                  :external-version="externalVersion"
                  :loading="loading"
                  :staging-drop-el="stagingPanelDropRef"
                  :staging-list="staging"
                  enable-event-batch-delete
                  @delete-schedule="onDeleteSchedule"
                  @external-drop="onExternalDrop"
                  @range-change="onRangeChange"
                  @save-event="onScheduleSave"
                  @batch-save-event="onBatchScheduleSave"
                  @staging-added="handleStagingAdded"
                  @timezone-applied="onCalendarTimezoneApplied"
                  @today-click="onTodayClick"
                />
              </div>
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
}

.schedule-sign-alert {
  width: fit-content;
  min-width: 280px;
  margin-left: auto;
  margin-right: 0;
}

:deep(.schedule-sign-alert .el-alert__content) {
  display: flex;
  align-items: center;
}

:deep(.schedule-sign-alert .el-alert__title) {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
  padding-right: 16px;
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
  overflow: hidden;
  overflow-y: auto;
}

.left_wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-content: flex-start;
}

.device-placeholder {
  min-height: 120px;
  padding: 16px;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
  border-radius: 8px;
}

.device-placeholder .device-ip {
  margin-bottom: 8px;
  font-size: 13px;
}

.device-placeholder .device-user {
  font-size: 12px;
}

.device-placeholder .device-extra {
  margin-top: 8px;
  font-size: 12px;
  opacity: 0.85;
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
  align-items: stretch;
}

.schedule-wrap > :first-child {
  flex-shrink: 0;
}

.schedule-wrap > :last-child {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  min-width: 0;
}

.conflict-list {
  display: flex;
  align-items: center;
  gap: 10px;
  overflow-x: auto;
  overflow-y: visible;
  padding: 18px 14px;
}

.conflict-tip {
  display: block;
  width: 100%;
  padding: 8px;
  box-sizing: border-box;
  font-size: 12px;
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
  z-index: 10; /* 提高层级，避免被遮挡 */
  display: none;
  width: 18px;
  height: 18px;
  cursor: pointer;
  background: #f5222d !important; /* 强制红色背景，不被覆盖 */
  border: none;
  border-radius: 50%;
  opacity: 1 !important; /* 强制不透明 */
  transition: opacity 0.2s;
}

.conflict-item .del-icon::before,
.conflict-item .del-icon::after {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 10px; /* 加宽线条，更清晰 */
  height: 2px; /* 加粗线条 */
  content: '';
  background: #ffffff !important; /* 强制白色叉号 */
  border-radius: 1px;
  opacity: 1 !important; /* 强制叉号不透明 */
}

.conflict-item .del-icon::before {
  transform: translate(-50%, -50%) rotate(45deg);
}

.conflict-item .del-icon::after {
  transform: translate(-50%, -50%) rotate(-45deg);
}
:deep(.splitpanes__splitter) {
  position: relative;
  width: 8px;
  margin: 0;
  border: none !important;
  background: transparent !important;
}

/* 去掉中间竖向「链条」分割线，保留窄的可拖拽热区 */
:deep(.splitpanes__splitter::before),
:deep(.splitpanes__splitter::after) {
  display: none !important;
}
</style>

<style>
.promotion-drawer .el-drawer__header {
  margin-bottom: 0 !important;
}
</style>
