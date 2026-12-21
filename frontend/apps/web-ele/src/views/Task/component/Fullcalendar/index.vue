<script lang="ts" setup>
import type { CalendarOptions } from '@fullcalendar/core';
import zhCnLocale from '@fullcalendar/core/locales/zh-cn';
import zhTwLocale from '@fullcalendar/core/locales/zh-tw';
import thLocale from '@fullcalendar/core/locales/th';
import viLocale from '@fullcalendar/core/locales/vi';
import dayGridPlugin from '@fullcalendar/daygrid';
import interactionPlugin, { Draggable } from '@fullcalendar/interaction';
import luxon3Plugin from '@fullcalendar/luxon3';
import timeGridPlugin from '@fullcalendar/timegrid';
import FullCalendar from '@fullcalendar/vue3';
import dayjs from 'dayjs';
import timezone from 'dayjs/plugin/timezone';
import utc from 'dayjs/plugin/utc';
import { storeToRefs } from 'pinia';
import {
  computed,
  nextTick,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';

import { $t } from '@vben/locales';
import { preferences } from '@vben/preferences';
import { ElMessage, ElMessageBox } from 'element-plus';

import AppIcon from '#/components/AppIcon/index.vue';
import TaskForm from '#/components/TaskForm/index.vue';
import {
  cancelDetachSystemScheduleOccurrenceApi,
  detachSystemScheduleOccurrenceApi,
  getApplicationManagementPageApi,
} from '#/api';
import { useDictStore } from '#/store';
import { useFullCalendarStore } from '#/store/fullCalendar';
import { LOCAL_TIMEZONE } from '#/store/modules/Timezone';
import { formatProcessUrl } from '#/utils/asset-url';
import { deviceColourOf } from '#/utils/device-colour';
import {
  pruneDetachOrigins,
  removeDetachOrigin,
  saveDetachOrigin,
} from '#/utils/detach-origins';

import {
  adjustToNearestMinutesDate,
  createRandomScheduleId,
  formatTimeDivision,
  randomTaskColour,
  toRepeatEventRgbaColor,
} from './calendarHelpers';
import {
  formatScheduleWallClock,
  parseScheduleInstant,
} from './scheduleSaveFormat';

dayjs.extend(utc);
dayjs.extend(timezone);

type PlainEvent = Record<string, any>;

const props = withDefaults(
  defineProps<{
    accountIds?: Array<number | string>;
    disabled?: boolean;
    /** 是否启用「Ctrl/Shift+点击 多选日程 + 批量删除」（默认关闭，避免影响其它消费方） */
    enableEventBatchDelete?: boolean;
    events?: PlainEvent[];
    externalVersion?: number;
    enableEventDrag?: boolean;
    loading?: boolean;
    offsetX?: number | string;
    stagingDropEl?: HTMLElement | null;
    stagingList?: any[];
    slotStepMinutes?: number;
    showAccountInTooltip?: boolean;
    /** 日程块是否显示「计划日程」角标（计划管理内全部为计划日程，应关闭） */
    showPlanScheduleSign?: boolean;
    /** 社媒账号日程设置页：数据采集类日程不可右键编辑（任务/计划管理页关闭） */
    lockDataCollection?: boolean;
    /** 板卡负载：按时间格统计的任务数（来自 /system-schedule/board-load） */
    boardSlotStates?: { locked: number[]; occupied: number[] };
  }>(),
  {
    accountIds: () => [],
    disabled: false,
    enableEventBatchDelete: false,
    events: () => [],
    externalVersion: 0,
    enableEventDrag: true,
    loading: false,
    offsetX: 0,
    stagingDropEl: null,
    stagingList: () => [],
    slotStepMinutes: 10,
    showAccountInTooltip: true,
    showPlanScheduleSign: true,
    lockDataCollection: false,
  },
);

const emit = defineEmits<{
  (
    event: 'delete-schedule',
    payload: { scheduleIds: Array<number | string> },
  ): void;
  (event: 'external-drop', payload: any): void;
  (
    event: 'range-change',
    payload: {
      currentDate?: Date;
      end?: string;
      endMs?: number;
      start?: string;
      startMs?: number;
    },
  ): void;
  (
    event: 'save-event',
    payload: { operationType: string; record: PlainEvent },
  ): void;
  (
    event: 'batch-save-event',
    payload: {
      deltaMinutes: number;
      operationType: string;
      patch?: Record<string, any>;
      records: PlainEvent[];
    },
  ): void;
  (
    event: 'staging-added',
    payload: {
      accountId?: number | string;
      expandStaging?: boolean;
      scheduleId: number | string;
    },
  ): void;
  /** 循环日程脱离 / 取消脱离成功后，通知父级刷新看板 */
  (event: 'detach-changed'): void;
  (event: 'timezone-applied'): void;
  (event: 'today-click'): void;
  /** 右键「跳转任务管理」：带上命中的账号/设备，交给父级做交接 */
  (
    event: 'jump-task-manage',
    payload?: { accountId?: number | string; deviceIp?: string },
  ): void;
}>();

const fullCalendarStore = useFullCalendarStore();
const { timeZone: fcTimeZoneRef } = storeToRefs(fullCalendarStore);
const dictStore = useDictStore();

const taskStatusDictChildren = computed(
  () =>
    (
      dictStore.dictInfo as Record<
        string,
        { children?: Array<{ content?: string; name?: string }> }
      >
    )?.TASK_STATUS?.children || [],
);

function formatTaskStatusText(val: unknown) {
  if (!val) return '';
  const s = String(val).trim();
  const item = taskStatusDictChildren.value.find(
    (el) => el.name === s || el.content === s,
  );
  return item?.content ?? s;
}

function resolveFullCalendarLocale(): CalendarOptions['locale'] {
  switch (preferences.app.locale) {
    case 'zh-CN':
      return zhCnLocale;
    case 'zh-TW':
      return zhTwLocale;
    case 'th-TH':
      return thLocale;
    case 'vi-VN':
      return viLocale;
    case 'en-US':
    default:
      return 'en';
  }
}

const wrapperRef = ref<HTMLElement>();
const fullCalendarRef = ref<any>();
const taskFormRef = ref<InstanceType<typeof TaskForm> | null>(null);

const calendarRecords = ref<PlainEvent[]>([]);

const copyRowInfo = ref<PlainEvent | null>(null);
/** 剪贴板里这份内容是「复制」还是「剪切」，与菜单最近一次点击无关（支持连续粘贴） */
const copyOperationType = ref<'copyEvent' | 'cutEvent'>('copyEvent');
const menuOperationType = ref<string>('');

const currentDataEvents = ref<PlainEvent | null>(null);

/** 右键点中的是循环日程的哪一期（毫秒），「脱离链接」按它定位期次 */
const occurrenceTimeMs = ref(0);

/** 快捷键复制/粘贴：记录最近一次鼠标位置，用于定位光标下的日程与时间格 */
const pointerPos = { x: 0, y: 0 };

/** 应用图标映射（appId / appName → appIcon），日历块上显示 APP logo */
const appIconMap = ref<Record<string, string>>({});
let appIconLoaded = false;

async function ensureAppIcons() {
  if (appIconLoaded) return;
  appIconLoaded = true;
  try {
    const res: any = await getApplicationManagementPageApi({
      applicationStatus: 0,
      current: 1,
      size: 10000,
    });
    const payload = res?.data ?? res ?? {};
    const list: any[] = payload.records || [];
    const map: Record<string, string> = {};
    for (const app of list) {
      // 应用管理接口字段：id / applicationName / logoPath
      const icon = formatProcessUrl(app.logoPath || '') || '';
      if (!icon) continue;
      if (app.id != null) map[String(app.id)] = icon;
      if (app.applicationName) map[`name:${app.applicationName}`] = icon;
    }
    appIconMap.value = map;
  } catch {
    // 图标拿不到就不显示，不影响日历本身
  }
}

/** 事件对应的 APP 图标 */
function appIconOf(event: any): string {
  const ext = event?.extendedProps || {};
  const byId = ext.appId != null ? appIconMap.value[String(ext.appId)] : '';
  if (byId) return byId;
  return (ext.appName ? appIconMap.value[`name:${ext.appName}`] : '') || '';
}

/**
 * 块上展示的任务类型：接口只给完整值（如「小红书养号」），
 * 这里去掉应用名（图标已表明 APP）显示成「养号」，没有应用名就原样返回。
 */
function taskTypeOf(event: any): string {
  const ext = event?.extendedProps || {};
  const type = String(ext.taskType ?? '').trim();
  const app = String(ext.appName ?? '').trim();
  return (app ? type.replace(app, '') : type).trim();
}

/**
 * 块够高才显示「任务类型」这一行：
 * 块高按真实时长算，一个时间格（10 分钟）≈42px 才放得下两行；
 * 5 分钟只有半格（≈21px），只显示标题一行，避免两行被裁掉。
 */
function showTypeLine(arg: any) {
  const ev = arg?.event;
  const startMs = ev?.start?.getTime?.() ?? 0;
  const endMs = ev?.end?.getTime?.() ?? 0;
  if (!startMs || !endMs) return true;
  return endMs - startMs >= slotStepMinutes.value * 60 * 1000;
}

const contextMenuVisible = ref(false);
const contextMenuPosition = reactive({ left: 0, top: 0 });

/** 批量删除：记录被选中的日程 id（Ctrl/Shift+点击切换，普通点击单选） */
const selectedEventIds = ref<Set<number | string>>(new Set());

/** 批量编辑：本次要作用到的日程（同类才有值） */
const batchEditRecords = ref<PlainEvent[]>([]);

/** 批量编辑不覆盖的字段：身份与时间由各条日程自己决定 */
const BATCH_IGNORE_KEYS = [
  'accountId',
  'appAccount',
  'appId',
  'appName',
  'deviceIp',
  'end',
  'endTime',
  'id',
  'nickName',
  'parentId',
  'programId',
  'repeatInterval',
  'scheduleId',
  'scheduleType',
  'start',
  'taskCategory',
  'taskId',
  'taskType',
  'timeZone',
];

/** 右键所点日程是否命中当前批量选中集合（用于决定右键菜单是否展示「批量删除」） */
const isContextEventInSelection = computed(() => {
  if (!props.enableEventBatchDelete || selectedEventIds.value.size < 2)
    return false;
  const id = currentDataEvents.value?.id;
  if (id === undefined || id === null || id === '') return false;
  return selectedEventIds.value.has(id);
});

/** 批量编辑入口：所选日程至少 2 条且全部同一任务类型 */
const canBatchEdit = computed(() => {
  if (!isContextEventInSelection.value) return false;
  const records = batchEditTargets();
  if (records.length < 2) return false;
  const kinds = new Set(
    records.map((item) => String(item.programId ?? item.taskCategory ?? '')),
  );
  return kinds.size === 1;
});

/** 批量编辑候选：选中项里去掉系统日程（设备重启等不可批量改参数） */
function batchEditTargets(): PlainEvent[] {
  return [...selectedEventIds.value]
    .map((id) => calendarRecords.value.find((item) => item.id == id))
    .filter(
      (item): item is PlainEvent =>
        !!item && !isSystemScheduleCategory(item.taskCategory),
    );
}

const foldTimeSchedule = ref(false);

const lastDatesSetKey = ref('');

watch(
  () => props.externalVersion,
  () => {
    lastDatesSetKey.value = '';
    lastAppliedEventsFingerprint = '';
  },
);

let externalDraggable: Draggable | null = null;
let applyEventsRaf = 0;
let lastAppliedEventsFingerprint = '';
let initDraggableTimer: ReturnType<typeof setTimeout> | null = null;
let rangeChangeEmitTimer: ReturnType<typeof setTimeout> | null = null;
let pendingRangeChangePayload: null | {
  currentDate?: Date;
  end?: string;
  endMs?: number;
  start?: string;
  startMs?: number;
} = null;

function buildEventsFingerprint(list: PlainEvent[]) {
  const len = list?.length ?? 0;
  if (!len) return '0';
  // 只用「长度 + 首尾事件」无法区分实例数相同的不同周（相邻周通常都是 7+7），
  // 会导致 applyExternalEventsToCalendar 误判为同一批事件而跳过绘制、日历停留在上一周；
  // 名称也要参与：改名后条数/首尾/时间都没变，只有名字变了，同样不能因此跳过重绘。
  // 所以这里对所有事件的 id + 开始时间 + 名称做稳定哈希。
  let hash = 5381;
  for (const item of list) {
    const record = item as Record<string, any>;
    const name = String(record.title || record.scheduleName || '');
    const key = `${item.id ?? ''}@${item.start ?? ''}@${name};`;
    for (const ch of key) {
      hash = Math.imul(hash, 33) + (ch.codePointAt(0) ?? 0);
    }
  }
  return `${len}|${(hash >>> 0).toString(36)}`;
}

function scheduleInitDraggable() {
  if (initDraggableTimer) clearTimeout(initDraggableTimer);
  initDraggableTimer = setTimeout(() => {
    initDraggableTimer = null;
    initDraggable();
  }, 150);
}

const dragSnapshot = ref<null | {
  end: number;
  id: number | string;
  start: number;
}>(null);
const skipStagingOnDragStop = ref(false);
let isResizing = false;

const isEdit = computed(
  () => !!(currentDataEvents.value && currentDataEvents.value.id),
);
const canEditEvents = computed(() => props.enableEventDrag && !props.disabled);

/** 循环日程（DAY/WEEK/MONTH）：只有它能「脱离」某一期 */
const REPEAT_SCHEDULE_TYPES = ['DAY', 'MONTH', 'WEEK'];

/** 右键点中的这一期能否「脱离链接」：源循环日程 + 未来期次 + 非系统类 */
const canDetachOccurrence = computed(() => {
  const rec = currentDataEvents.value;
  if (!rec || props.disabled) return false;
  if (rec.detached) return false;
  if (!REPEAT_SCHEDULE_TYPES.includes(String(rec.scheduleType || ''))) {
    return false;
  }
  if (isSystemScheduleCategory(rec.taskCategory)) return false;
  return occurrenceTimeMs.value > Date.now();
});

/** 脱离项（detached = true）可以「取消脱离」 */
const canCancelDetach = computed(() => {
  const rec = currentDataEvents.value;
  if (!rec || props.disabled) return false;
  return rec.detached === true;
});

function isSystemScheduleCategory(taskCategory?: string) {
  if (taskCategory === 'DEVICE_RESTART') return true;
  return props.lockDataCollection && taskCategory === 'DATA_COLLECTION';
}
const slotStepMinutes = computed(() => {
  const n = props.slotStepMinutes ?? 10;
  return n > 0 ? n : 10;
});

/**
 * 时间格状态：数据来自 /system-schedule/board-load 的 slots[]（后端已按天展开）。
 * 同一时间格 ≥ limit → 斜杠锁定；1~limit-1 → 置灰。与左侧勾选无关。
 */
const slotOccupancy = computed(() => {
  const occupied = new Set<number>();
  const locked = new Set<number>();
  for (const slot of props.boardSlotStates?.occupied || []) {
    if (Number.isFinite(slot)) occupied.add(Number(slot));
  }
  for (const slot of props.boardSlotStates?.locked || []) {
    if (Number.isFinite(slot)) locked.add(Number(slot));
  }
  return { locked, occupied };
});

/** 该时间格是否已排满（禁止新建） */
function isSlotLocked(start?: Date | number | string) {
  const ms = Number(start);
  if (!Number.isFinite(ms)) return false;
  const step = slotStepMinutes.value * 60 * 1000;
  return slotOccupancy.value.locked.has(Math.floor(ms / step) * step);
}

/** 生成「占用 / 锁定」的时间格背景块（按天独立着色） */
function buildSlotBackgroundEvents() {
  const step = slotStepMinutes.value * 60 * 1000;
  const { occupied, locked } = slotOccupancy.value;
  const out: any[] = [];
  // 满载格不在 occupied 里，必须取并集，否则斜杠永远画不出来
  const all = new Set<number>([...occupied, ...locked]);
  for (const start of all) {
    out.push({
      id: `slot-bg-${start}`,
      start,
      end: start + step,
      display: 'background',
      // 置灰用实色（内联优先级高于 CSS）；斜杠靠 CSS 的 background-image，底色给透明
      backgroundColor: locked.has(start) ? 'transparent' : '#eef1f5',
      borderColor: 'transparent',
      classNames: [locked.has(start) ? 'slot-bg-locked' : 'slot-bg-occupied'],
      extendedProps: { slotBackground: true },
    });
  }
  return out;
}

// 板卡负载到货后重建时间格底色（不重新应用日程，避免重入）
watch(
  () => props.boardSlotStates,
  () => {
    void nextTick(() => {
      const api = getCalendarApi();
      if (!api) return;
      const paint = () => {
        api.getEvents().forEach((evt: any) => {
          if (evt?.extendedProps?.slotBackground) evt.remove();
        });
        buildSlotBackgroundEvents().forEach((evt) => api.addEvent(evt));
      };
      if (typeof api.batchRendering === 'function') api.batchRendering(paint);
      else paint();
    });
  },
  { deep: true },
);

function hideContextMenu() {
  contextMenuVisible.value = false;
}

/**
 * 左键按下时关闭右键菜单（点在菜单内部不关，避免抢在菜单项 click 之前把它移除）。
 * FC 点击日程会重绘 DOM，导致 click 事件丢失，所以不能只依赖 document 的 click。
 */
function handleDocumentMouseDownClose(ev: MouseEvent) {
  if (!contextMenuVisible.value) return;
  if (ev.button !== 0) return;
  const target = ev.target as HTMLElement | null;
  if (target?.closest?.('.custom-contextmenu')) return;
  hideContextMenu();
}

/** 批量删除：将选中态同步到已渲染的 .fc-event 元素上（配合 eventDidMount 与 watch 使用） */
function applySelectedEventClass() {
  const root = wrapperRef.value;
  if (!root) return;
  const selected = selectedEventIds.value;
  root
    .querySelectorAll<HTMLElement>('.fc-event:not(.fc-event-mirror)')
    .forEach((el) => {
      const id = el.getAttribute('data-event-id');
      const record = id !== null ? findCalendarEvent(id) : null;
      const targetId = record?.id ?? id;
      const isSelected =
        targetId !== null &&
        targetId !== undefined &&
        selected.has(targetId as number | string);
      el.classList.toggle('is-selected', isSelected);
    });
}

watch(selectedEventIds, () => applySelectedEventClass());

/** 解析逻辑主日程 id（重复子日程归到父日程）并切换选中 */
function toggleEventSelection(eventId: unknown, jsEvent?: MouseEvent) {
  if (!props.enableEventBatchDelete || props.disabled) return;
  if (eventId === undefined || eventId === null || eventId === '') return;
  const record = findCalendarEvent(eventId);
  const targetId = record?.id ?? eventId;
  if (typeof targetId !== 'string' && typeof targetId !== 'number') return;

  console.log(
    '[toggleSelection] eventId=',
    eventId,
    'targetId=',
    targetId,
    'record?.repeatParentId=',
    record?.repeatParentId,
    'ctrlOrShift=',
    jsEvent ? jsEvent.ctrlKey || jsEvent.metaKey || jsEvent.shiftKey : false,
    'currentSelection=',
    Array.from(selectedEventIds.value),
  );

  const next = new Set(selectedEventIds.value);
  if (jsEvent && (jsEvent.ctrlKey || jsEvent.metaKey || jsEvent.shiftKey)) {
    if (next.has(targetId)) {
      next.delete(targetId);
    } else {
      next.add(targetId);
    }
  } else {
    // 普通点击：单选该日程
    next.clear();
    next.add(targetId);
  }
  selectedEventIds.value = next;
  console.log(
    '[toggleSelection] newSelection=',
    Array.from(selectedEventIds.value),
  );
}

function clearEventSelection() {
  if (selectedEventIds.value.size) {
    selectedEventIds.value = new Set();
  }
}

/* ───────────── 框选：在空白处按住拖动画框，框到哪几条就选中哪几条 ───────────── */

const marqueeRect = ref<null | {
  height: number;
  left: number;
  top: number;
  width: number;
}>(null);
let marqueeStart: null | { x: number; y: number } = null;
let marqueeDragging = false;
/** 刚完成框选：区分「点选空白格」与「框选任务块」（两者都会触发 FC select） */
let marqueeJustFinished = false;

/** 清掉 FC 点选高亮（.fc-highlight / selectMirror）；点选本身由 selectable 负责 */
function clearSlotHighlight() {
  getCalendarApi()?.unselect?.();
}

/**
 * 把「这一格的开始时间」写进 FC 自带的高亮节点里。
 * 高亮节点在滚动容器内，文字跟着它一起滚，不用另外算位置。
 */
function paintSlotTimeLabel(start?: Date | number | string) {
  const root = wrapperRef.value;
  if (!root) return;
  const label = formatDateTime(start, 'Hour');
  const apply = () => {
    const boxes = [...root.querySelectorAll<HTMLElement>('.fc-highlight')];
    for (const box of boxes) box.querySelector('.fc-slot-time')?.remove();
    if (!label) return;
    // FC 给每一列都渲染了 .fc-highlight，只有真正选中那一格的高度是「一格」
    const target = boxes.find((box) => {
      const h = box.getBoundingClientRect().height;
      return h > 0 && h <= 120;
    });
    if (!target) return;
    const span = document.createElement('span');
    span.className = 'fc-slot-time';
    span.textContent = label;
    target.appendChild(span);
  };
  nextTick(apply);
  // 同一格连点时 FC 会晚一帧重建高亮节点，把刚写进去的文字一起丢掉，帧后再补一遍
  requestAnimationFrame(() => requestAnimationFrame(apply));
}

/** 按鼠标位置算出这一格的开始时间并写进高亮 */
function labelSlotHighlight(ev: MouseEvent, target: HTMLElement) {
  const root = wrapperRef.value;
  const fcRoot = root?.querySelector('.fc') as HTMLElement | null;
  if (!root || !fcRoot) return;
  const anchor = resolveEmptyGridAnchor(target, ev, fcRoot);
  if (anchor?.start) paintSlotTimeLabel(anchor.start);
}

function setFcSelectable(enabled: boolean) {
  const allow = enabled && canEditEvents.value;
  calendarOptions.selectable = allow;
  const api = getCalendarApi();
  api?.setOption?.('selectable', allow);
}

function canStartMarquee(ev: MouseEvent) {
  const root = wrapperRef.value;
  if (!root || props.disabled || !props.enableEventBatchDelete) return false;
  if (ev.button !== 0) return false;
  const target = ev.target as HTMLElement | null;
  if (!target?.closest) return false;
  // 日程块、工具栏、表头不参与框选
  if (
    target.closest(
      '.fc-event, .fc-toolbar, .fc-header-toolbar, .fc-col-header, .fc-scrollgrid-section-header, .fc-timegrid-axis, .fc-more-link',
    )
  ) {
    return false;
  }
  // 只允许从时间网格/月视图网格空白处开始
  return !!target.closest('.fc-timegrid-body, .fc-daygrid-body');
}

function handleMarqueeMouseDown(ev: MouseEvent) {
  if (!canStartMarquee(ev)) return;
  marqueeStart = { x: ev.clientX, y: ev.clientY };
  marqueeDragging = false;
  // 按下就先藏掉 FC 的区间高亮：FC 是在 mousedown 时开始画，等拖起来再关就晚了
  wrapperRef.value?.classList.add('is-marquee-mode');
}

function handleMarqueeMouseMove(ev: MouseEvent) {
  if (!marqueeStart) return;
  const dx = Math.abs(ev.clientX - marqueeStart.x);
  const dy = Math.abs(ev.clientY - marqueeStart.y);
  if (!marqueeDragging && dx < 6 && dy < 6) return;
  // 开始框选：关掉 FC 区间选择，避免拖出跨天大紫块
  if (!marqueeDragging) {
    marqueeDragging = true;
    clearSlotHighlight();
    setFcSelectable(false);
  }

  const root = wrapperRef.value;
  if (!root) return;
  const rootRect = root.getBoundingClientRect();
  marqueeRect.value = {
    height: Math.abs(ev.clientY - marqueeStart.y),
    left: Math.min(marqueeStart.x, ev.clientX) - rootRect.left,
    top: Math.min(marqueeStart.y, ev.clientY) - rootRect.top,
    width: Math.abs(ev.clientX - marqueeStart.x),
  };
  ev.preventDefault();
}

function handleMarqueeMouseUp(ev: MouseEvent) {
  if (!marqueeStart) return;
  const wasDragging = marqueeDragging;
  marqueeStart = null;
  marqueeDragging = false;
  const rect = marqueeRect.value;
  marqueeRect.value = null;
  wrapperRef.value?.classList.remove('is-marquee-mode');

  // 空白处「单击」不是框选：清日程多选；格子高亮交给 FC selectable/selectMirror，这里补上时间文字
  if (!wasDragging) {
    clearEventSelection();
    const target = ev.target as HTMLElement | null;
    if (target?.closest) labelSlotHighlight(ev, target);
    return;
  }
  // 框选结束再恢复点选能力
  setFcSelectable(true);
  if (!rect) return;

  const root = wrapperRef.value;
  if (!root) return;
  const box = {
    bottom: rect.top + rect.height,
    left: rect.left,
    right: rect.left + rect.width,
    top: rect.top,
  };

  const picked = new Set<number | string>();
  root
    .querySelectorAll<HTMLElement>('.fc-event:not(.fc-event-mirror)')
    .forEach((el) => {
      const r = el.getBoundingClientRect();
      const rootRect = root.getBoundingClientRect();
      const local = {
        bottom: r.bottom - rootRect.top,
        left: r.left - rootRect.left,
        right: r.right - rootRect.left,
        top: r.top - rootRect.top,
      };
      const overlap = !(
        local.right < box.left ||
        local.left > box.right ||
        local.bottom < box.top ||
        local.top > box.bottom
      );
      if (!overlap) return;
      const id = el.getAttribute('data-event-id');
      const record = id ? findCalendarEvent(id) : null;
      const targetId = record?.id ?? id;
      if (targetId !== null && targetId !== undefined) {
        picked.add(targetId as number | string);
      }
    });

  const additive = ev.ctrlKey || ev.metaKey || ev.shiftKey;
  const next = additive
    ? new Set<number | string>(selectedEventIds.value)
    : new Set<number | string>();
  for (const id of picked) next.add(id);
  selectedEventIds.value = next;

  // 框选结束：FC 随后会触发 select，用标记避免清掉刚框中的日程，并清掉区间高亮
  marqueeJustFinished = true;
  clearSlotHighlight();
  setTimeout(() => {
    marqueeJustFinished = false;
  }, 0);
}

/** 批量拖动：将选中事件（除被拖的那个）按相同时间差移动，最后统一 emit */
async function batchMoveSelectedEvents(
  draggedId: number | string,
  deltaMs: number,
  draggedRecord: PlainEvent,
) {
  console.log('[batchMove] === START ===', {
    draggedId,
    deltaMs,
    deltaMinutes: Math.round(deltaMs / 60_000),
    selectedEventIds: Array.from(selectedEventIds.value),
    selectedSize: selectedEventIds.value.size,
    draggedRecord: {
      id: draggedRecord.id,
      start: draggedRecord.start,
      end: draggedRecord.end,
      repeatParentId: draggedRecord.repeatParentId,
      taskCategory: draggedRecord.taskCategory,
    },
  });

  if (!props.enableEventBatchDelete || selectedEventIds.value.size < 2) {
    console.log(
      '[batchMove] ABORT: enableEventBatchDelete=',
      props.enableEventBatchDelete,
      'selectedSize=',
      selectedEventIds.value.size,
    );
    return;
  }

  const batchRecords: PlainEvent[] = [draggedRecord];

  const draggedOriginal = calendarRecords.value.find((e) => e.id == draggedId);
  if (draggedOriginal) {
    const draggedOldStart = parseTimeMs(draggedOriginal.start);
    const draggedOldEnd = parseTimeMs(draggedOriginal.end);
    if (draggedOldStart && draggedOldEnd) {
      const draggedChildren = calendarRecords.value.filter(
        (e) => e.repeatParentId == draggedOriginal.id,
      );
      console.log(
        '[batchMove] dragged event children count=',
        draggedChildren.length,
      );
      for (const child of draggedChildren) {
        const childOldStart = parseTimeMs(child.start);
        const childOldEnd = parseTimeMs(child.end);
        if (!childOldStart || !childOldEnd) continue;

        const childNewStart = childOldStart + deltaMs;
        const childNewEnd = childOldEnd + deltaMs;

        const childFcEvt = getCalendarApi()?.getEventById(String(child.id));
        if (childFcEvt) {
          childFcEvt.setStart(childNewStart);
          childFcEvt.setEnd(childNewEnd);
        }

        child.start = childNewStart;
        child.end = childNewEnd;

        const childUpdated: PlainEvent = {
          ...child,
          start: childNewStart,
          end: childNewEnd,
        };
        childUpdated.color = computeEventColor(childUpdated);
        childUpdated.backgroundColor = computeEventColor(childUpdated);
        childUpdated.borderColor = computeEventBorderColor(childUpdated);

        console.log(
          '[batchMove] DRAGGED CHILD moved: id=',
          child.id,
          'repeatParentId=',
          child.repeatParentId,
          'newStart=',
          childNewStart,
          'newEnd=',
          childNewEnd,
        );
      }
    }
  }

  for (const selectedId of selectedEventIds.value) {
    console.log(
      '[batchMove] --- processing selectedId=',
      selectedId,
      'type=',
      typeof selectedId,
    );

    if (selectedId == draggedId) {
      console.log('[batchMove] SKIP: selectedId == draggedId');
      continue;
    }

    const record = findCalendarEvent(selectedId);
    console.log(
      '[batchMove] findCalendarEvent result:',
      record
        ? {
            id: record.id,
            repeatParentId: record.repeatParentId,
            taskCategory: record.taskCategory,
            start: record.start,
            end: record.end,
          }
        : 'NULL',
    );

    if (!record?.id) {
      console.log('[batchMove] SKIP: record not found or no id');
      continue;
    }
    if (record.repeatParentId) {
      console.log(
        '[batchMove] SKIP: has repeatParentId=',
        record.repeatParentId,
      );
      continue;
    }
    if (isSystemScheduleCategory(record.taskCategory)) {
      console.log(
        '[batchMove] SKIP: system schedule category=',
        record.taskCategory,
      );
      continue;
    }

    const oldStart = parseTimeMs(record.start);
    const oldEnd = parseTimeMs(record.end);
    if (!oldStart || !oldEnd) {
      console.log(
        '[batchMove] SKIP: invalid time oldStart=',
        oldStart,
        'oldEnd=',
        oldEnd,
      );
      continue;
    }

    const newStart = oldStart + deltaMs;
    const newEnd = oldEnd + deltaMs;

    const fcEvt = getCalendarApi()?.getEventById(String(record.id));
    if (!fcEvt) {
      console.log(
        '[batchMove] SKIP: FullCalendar event not found by id=',
        record.id,
      );
      continue;
    }

    fcEvt.setStart(newStart);
    fcEvt.setEnd(newEnd);

    record.start = newStart;
    record.end = newEnd;

    const updated: PlainEvent = { ...record, start: newStart, end: newEnd };
    updated.color = computeEventColor(updated);
    updated.backgroundColor = computeEventColor(updated);
    updated.borderColor = computeEventBorderColor(updated);

    batchRecords.push(updated);
    console.log(
      '[batchMove] INCLUDED: id=',
      record.id,
      'newStart=',
      newStart,
      'newEnd=',
      newEnd,
    );

    const children = calendarRecords.value.filter(
      (e) => e.repeatParentId == record.id,
    );
    console.log(
      '[batchMove] children for id=',
      record.id,
      'count=',
      children.length,
    );
    for (const child of children) {
      const childOldStart = parseTimeMs(child.start);
      const childOldEnd = parseTimeMs(child.end);
      if (!childOldStart || !childOldEnd) continue;

      const childNewStart = childOldStart + deltaMs;
      const childNewEnd = childOldEnd + deltaMs;

      const childFcEvt = getCalendarApi()?.getEventById(String(child.id));
      if (childFcEvt) {
        childFcEvt.setStart(childNewStart);
        childFcEvt.setEnd(childNewEnd);
      }

      child.start = childNewStart;
      child.end = childNewEnd;

      const childUpdated: PlainEvent = {
        ...child,
        start: childNewStart,
        end: childNewEnd,
      };
      childUpdated.color = computeEventColor(childUpdated);
      childUpdated.backgroundColor = computeEventColor(childUpdated);
      childUpdated.borderColor = computeEventBorderColor(childUpdated);

      console.log(
        '[batchMove] CHILD moved: id=',
        child.id,
        'repeatParentId=',
        child.repeatParentId,
        'newStart=',
        childNewStart,
        'newEnd=',
        childNewEnd,
      );
    }
  }

  console.log('[batchMove] === RESULT ===', {
    batchRecordsCount: batchRecords.length,
    batchRecordIds: batchRecords.map((r) => r.id),
    deltaMinutes: Math.round(deltaMs / 60_000),
  });

  emit('batch-save-event', {
    operationType: 'drop',
    records: batchRecords,
    deltaMinutes: Math.round(deltaMs / 60_000),
  });
}

function handleEventClick(info: any) {
  if (!props.enableEventBatchDelete || props.disabled) return;
  clearSlotHighlight();
  toggleEventSelection(info?.event?.id, info?.jsEvent);
}

/** 批量删除入口：确认后一次性 emit 所有选中 id */
async function batchDeleteSelectedEvents() {
  const ids = Array.from(selectedEventIds.value);
  if (!ids.length) return;
  try {
    await ElMessageBox.confirm(
      $t('fullcalendar.batchDeleteConfirm', { count: ids.length }),
      $t('common.prompt'),
      {
        cancelButtonText: $t('common.cancel'),
        confirmButtonText: $t('common.confirm'),
        type: 'warning',
      },
    );
  } catch {
    return;
  }
  emit('delete-schedule', { scheduleIds: ids });
  clearEventSelection();
  clearSlotHighlight();
}

function formatDateTime(value?: Date | number | string, mode?: 'Hour') {
  const tz = fcTimeZoneRef.value.value || LOCAL_TIMEZONE;
  if (value === null || value === undefined || value === '') return '';
  let ms = 0;
  if (value instanceof Date) ms = value.getTime();
  else if (typeof value === 'number') ms = value < 1e12 ? value * 1000 : value;
  else ms = parseTimeMs(value);
  if (!ms || Number.isNaN(ms)) return '';
  const d = dayjs(ms).tz(tz);
  if (mode === 'Hour') return d.format('HH:mm');
  return d.format('YYYY-MM-DD HH:mm:ss');
}

function parseTimeMs(value: any) {
  const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;
  const ms = parseScheduleInstant(value, tz);
  return Number.isNaN(ms) ? 0 : ms;
}

/** 设备配色板：同一台设备的所有任务共用一个颜色，便于多设备时区分 */
function computeEventColor(evt: PlainEvent) {
  const colour =
    deviceColourOf(evt) || evt.taskColour || evt.backgroundColor || '#409eff';
  const now = Date.now();
  const taskEnd = parseTimeMs(evt.end);
  const isRepeatChild = !!(
    evt.repeatParentId || `${evt.id || ''}`.includes('-repeat-')
  );
  let color = taskEnd >= now ? colour : '#C0C0C0';
  const repeatEnd = evt.repeatEndTime ?? evt.endTime;
  if (repeatEnd) {
    const repeatEndMs = parseTimeMs(repeatEnd);
    if (repeatEndMs >= now) color = colour;
  }
  if (isRepeatChild && taskEnd >= now) {
    color = colour.startsWith('rgba')
      ? colour
      : toRepeatEventRgbaColor(colour, 0.3);
  }
  return color;
}

const TASK_STATUS_BORDER: Record<string, string> = {
  CANCEL: 'rgba(0, 0, 0, 0.25)',
  FAIL: '#f5222d',
  SUCCESS: '#52c41a',
  TIMEOUT: '#f5222d',
};

function computeEventBorderColor(evt: PlainEvent) {
  const fill = computeEventColor(evt);
  const taskEnd = parseTimeMs(evt.end);
  if (!taskEnd || taskEnd >= Date.now()) return fill;
  const st = evt.taskStatus;
  if (
    st != null &&
    st !== '' &&
    typeof st === 'string' &&
    TASK_STATUS_BORDER[st]
  ) {
    return TASK_STATUS_BORDER[st]!;
  }
  return fill;
}

function mapToFcEvents(list: PlainEvent[]) {
  const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;
  return (list || []).map((raw) => {
    const color = computeEventColor(raw);
    const border = computeEventBorderColor(raw);
    const { id: _rid, title, start, end, ...rest } = raw;
    const startMs = parseScheduleInstant(start, tz);
    const endMs = parseScheduleInstant(end, tz);
    return {
      allDay: false,
      backgroundColor: color,
      borderColor: border,
      color,
      end: Number.isNaN(endMs) ? end : endMs,
      extendedProps: { ...rest },
      id: raw.id ?? '',
      start: Number.isNaN(startMs) ? start : startMs,
      title: title || '',
    };
  });
}

function findCalendarEvent(eventId: unknown) {
  const hit = calendarRecords.value.find((el) => el.id == eventId);
  if (!hit) return null;
  return hit.repeatParentId
    ? calendarRecords.value.find((el) => el.id == hit.repeatParentId) || hit
    : hit;
}

function checkOverlap(
  startMs: number,
  endMs: number,
  excludeId?: null | number | string,
  excludeIds?: Set<number | string>,
) {
  const accountId = props.accountIds[0];
  const siblings = calendarRecords.value.filter((e) => {
    if (e.accountId !== accountId) return false;
    if (e.id == excludeId || e.repeatParentId == excludeId) return false;
    if (excludeIds?.has(e.id) || excludeIds?.has(e.repeatParentId!))
      return false;
    return true;
  });
  return siblings.some((other) => {
    const os = parseTimeMs(other.start);
    const oe = parseTimeMs(other.end);
    return startMs < oe && endMs > os;
  });
}

function validateEventTime(
  evt: PlainEvent,
  excludeId?: null | number | string,
  batchExcludeIds?: Set<number | string>,
) {
  const startMs = parseTimeMs(evt.start);
  const endMs = parseTimeMs(evt.end);
  if (!startMs || !endMs) return false;
  return checkOverlap(
    startMs,
    endMs,
    excludeId ?? evt.id ?? null,
    batchExcludeIds,
  );
}

function getCalendarApi() {
  const inst = fullCalendarRef.value;
  if (!inst) return null;
  if (typeof inst.getApi === 'function') return inst.getApi();
  return null;
}

function updateSize() {
  getCalendarApi()?.updateSize?.();
}

function handleTodayClick() {
  hideContextMenu();
  getCalendarApi()?.today();
  emit('today-click');
}

function goToday() {
  hideContextMenu();
  getCalendarApi()?.today();
}

function handleFoldTimeClick() {
  const api = fullCalendarRef.value?.getApi?.();
  if (!api) return;
  foldTimeSchedule.value = !foldTimeSchedule.value;
  const expanded = foldTimeSchedule.value;
  calendarOptions.slotMinTime = expanded ? '00:00:00' : '08:00:00';
  const foldBtn = calendarOptions.customButtons?.foldTime;
  if (foldBtn)
    foldBtn.text = expanded
      ? $t('fullcalendar.foldTime')
      : $t('fullcalendar.expandTime');
  api.setOption('customButtons', { ...calendarOptions.customButtons });
  nextTick(() => api.scrollToTime('08:00:00'));
}

function showContextMenu(mouseEvent: MouseEvent, fcEvent: any) {
  let plain: PlainEvent =
    fcEvent &&
    fcEvent.id !== undefined &&
    fcEvent.id !== null &&
    fcEvent.id !== ''
      ? {
          ...(fcEvent.extendedProps || {}),
          end: fcEvent.endStr || fcEvent.end || '',
          id: fcEvent.id,
          start: fcEvent.startStr || fcEvent.start || '',
          title: fcEvent.title || '',
        }
      : { ...(fcEvent || {}) };

  const editObj =
    plain.id !== undefined && plain.id !== null && plain.id !== ''
      ? findCalendarEvent(plain.id)
      : null;

  // 记录右键点中的「这一期」的开始时间（脱离接口按它定位期次）
  const clickedStart = fcEvent?.startStr || fcEvent?.start;
  occurrenceTimeMs.value = clickedStart ? parseTimeMs(clickedStart) : 0;

  const menuRectHeight = !!editObj?.id ? 108 : 54;
  const menuRectWidth = 120;

  if (editObj?.id) {
    plain = { ...editObj };
    fullCalendarRef.value?.getApi?.()?.unselect?.();

    if (plain.repeatParentId) {
      const parentObj = calendarRecords.value.find(
        (el) => el.id == plain.repeatParentId,
      );
      if (parentObj) plain = { ...parentObj };
    }
  }

  currentDataEvents.value = plain;

  if (editObj?.id && isSystemScheduleCategory(plain.taskCategory)) {
    return;
  }

  let left = mouseEvent.clientX;
  let top = mouseEvent.clientY;
  const windowWidth = window.innerWidth;
  const windowHeight = window.innerHeight;

  if (left + menuRectWidth > windowWidth - 5) left -= menuRectWidth + 5;
  if (top + menuRectHeight > windowHeight - 5) top -= menuRectHeight - 5;

  const offsetX =
    typeof props.offsetX === 'number'
      ? props.offsetX
      : Number.parseFloat(String(props.offsetX || 0)) || 0;
  contextMenuPosition.left = left - offsetX;
  contextMenuPosition.top = top - 54.8 - 16;
  contextMenuVisible.value = true;
}

/** FullCalendar 的 dateClick 仅响应左键，右键需自行监听 contextmenu */
function getTimeStrForClientY(clientY: number, fcRoot: HTMLElement) {
  const slots = fcRoot.querySelector('.fc-timegrid-slots');
  if (!slots) return '08:00:00';
  const tbody = slots.querySelector('tbody');
  const rowRoot = tbody || slots;
  const rows = Array.from(rowRoot.querySelectorAll('tr'));
  for (const tr of rows) {
    const slot = tr.querySelector(
      '.fc-timegrid-slot[data-time]',
    ) as HTMLElement | null;
    if (!slot) continue;
    const r = tr.getBoundingClientRect();
    if (clientY >= r.top && clientY < r.bottom) {
      return slot.getAttribute('data-time') || '08:00:00';
    }
  }
  let nearest: { dist: number; time: string } | null = null;
  for (const tr of rows) {
    const slot = tr.querySelector(
      '.fc-timegrid-slot[data-time]',
    ) as HTMLElement | null;
    if (!slot) continue;
    const r = tr.getBoundingClientRect();
    const mid = (r.top + r.bottom) / 2;
    const dist = Math.abs(clientY - mid);
    const time = slot.getAttribute('data-time') || '08:00:00';
    if (!nearest || dist < nearest.dist) nearest = { dist, time };
  }
  return nearest?.time || '08:00:00';
}

function resolveEmptyGridAnchor(
  target: HTMLElement,
  ev: MouseEvent,
  fcRoot: HTMLElement,
): PlainEvent | null {
  const accountId = props.accountIds[0];
  const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;

  const timeCol =
    (target.closest('.fc-timegrid-col[data-date]') as HTMLElement | null) ||
    (target.closest(
      'td.fc-timegrid-col:not(.fc-timegrid-axis)',
    ) as HTMLElement | null);
  let dateStr =
    timeCol?.dataset?.date || timeCol?.getAttribute('data-date') || undefined;
  // 周视图点到空白格时命中的是整行 lane（不属于某一列），按鼠标 X 反查所在日期列
  if (!dateStr) {
    const hitCol = [
      ...fcRoot.querySelectorAll('.fc-timegrid-col[data-date]'),
    ].find((col) => {
      const rect = col.getBoundingClientRect();
      return ev.clientX >= rect.left && ev.clientX <= rect.right;
    });
    dateStr = hitCol?.getAttribute('data-date') || undefined;
  }
  if (dateStr) {
    const timePart = getTimeStrForClientY(ev.clientY, fcRoot);
    const d = dayjs.tz(`${dateStr} ${timePart}`, 'YYYY-MM-DD HH:mm:ss', tz);
    const snapped = adjustToNearestMinutesDate(
      d.toDate(),
      slotStepMinutes.value,
    );
    const startMs = snapped.getTime();
    const endMs = dayjs(startMs).add(slotStepMinutes.value, 'minute').valueOf();
    return { accountId, end: endMs, start: startMs, title: '' };
  }

  const dayCell = target.closest('.fc-daygrid-day') as HTMLElement | null;
  const dayDate = dayCell?.dataset?.date;
  if (dayDate) {
    const base = dayjs
      .tz(dayDate, 'YYYY-MM-DD', tz)
      .hour(8)
      .minute(0)
      .second(0);
    const startMs = base.valueOf();
    const endMs = base.add(slotStepMinutes.value, 'minute').valueOf();
    return { accountId, end: endMs, start: startMs, title: '' };
  }

  return null;
}

/** 用 document 捕获阶段处理，避免抽屉/滚动容器拦截；坐标用 fixed + 视口定位 */
function handleDocumentContextMenu(ev: MouseEvent) {
  const root = wrapperRef.value;
  if (!root || props.disabled) return;
  const target = ev.target as HTMLElement | null;
  if (!target || !root.contains(target)) return;

  const hitEvent = target.closest('.fc-event') as HTMLElement | null;
  if (hitEvent && !hitEvent.classList.contains('fc-event-mirror')) {
    return;
  }

  const fcRoot = root.querySelector('.fc') as HTMLElement | null;
  if (!fcRoot) return;

  const anchor = resolveEmptyGridAnchor(target, ev, fcRoot);
  if (!anchor?.start) return;

  ev.preventDefault();
  ev.stopPropagation();

  showContextMenu(ev, anchor);
}

/** 自己判定双击：FC 首次点击会重绘格子，原生 dblclick 常常不触发 */
let lastClickAt = 0;
let lastClickX = 0;
let lastClickY = 0;
/** 双击：空白格新建日程；已有日程打开编辑弹窗 */
function handleDocumentDblClick(ev: MouseEvent) {
  const root = wrapperRef.value;
  if (!root || props.disabled) return;
  if (ev.button !== 0) return;

  // 用坐标取元素：FC 重绘后 ev.target 可能已经失效
  const target = document.elementFromPoint(
    ev.clientX,
    ev.clientY,
  ) as HTMLElement | null;
  if (!target || !root.contains(target)) return;

  const now = Date.now();
  const isDouble =
    now - lastClickAt < 300 &&
    Math.abs(ev.clientX - lastClickX) < 6 &&
    Math.abs(ev.clientY - lastClickY) < 6;
  lastClickAt = now;
  lastClickX = ev.clientX;
  lastClickY = ev.clientY;
  if (!isDouble) return;
  lastClickAt = 0; // 防止三击重复触发

  // ① 双击已有日程：打开编辑弹窗（系统类日程不可编辑）
  const hitEvent = target.closest('.fc-event') as HTMLElement | null;
  if (hitEvent && !hitEvent.classList.contains('fc-event-mirror')) {
    const plain = resolveEventUnderPointer();
    if (!plain) return;
    ev.preventDefault();
    hideContextMenu();
    currentDataEvents.value = { ...plain };
    openTaskFormFromCalendar();
    return;
  }

  // ② 双击空白格：新建日程，时间取双击位置
  const fcRoot = root.querySelector('.fc') as HTMLElement | null;
  if (!fcRoot) return;

  const anchor = resolveEmptyGridAnchor(target, ev, fcRoot);
  if (!anchor?.start) return;

  ev.preventDefault();
  hideContextMenu();
  currentDataEvents.value = anchor;
  openTaskFormFromCalendar();
}

function openTaskFormFromCalendar() {
  // 单条编辑/新建：清掉批量目标，避免上一次批量弹框取消后残留
  batchEditRecords.value = [];
  const cur = currentDataEvents.value;
  if (!cur) return;
  // 满载时段（同一账号已有 5 个任务）不允许再新建；编辑已有日程不受限制
  if (!cur.id && isSlotLocked(cur.start)) {
    ElMessage.warning($t('fullcalendar.slotLocked'));
    return;
  }
  const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;
  const endTime = formatScheduleWallClock(cur.repeatEndTime ?? cur.endTime, tz);
  taskFormRef.value?.open({
    ...cur,
    accountId: cur.accountId ?? props.accountIds[0],
    endTime,
  });
}

/** 批量编辑参数：弹框不回显参数，只带应用/任务类型，用户填什么就同步什么 */
function openBatchEdit() {
  const anchor = currentDataEvents.value;
  const records = batchEditTargets();
  if (!anchor || records.length < 2) return;
  batchEditRecords.value = records;
  taskFormRef.value?.open({
    __batchMode: true,
    accountId: anchor.accountId ?? props.accountIds[0],
    appId: anchor.appId,
    programId: anchor.programId,
    taskCategory: anchor.taskCategory,
    taskType: anchor.taskType,
  });
}

function onTaskFormSubmit(taskSchedules: Record<string, any>): void {
  try {
    const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;
    const payload = { ...taskSchedules };
    const deadlineRaw = payload.endTime ?? payload.repeatEndTime;
    if (deadlineRaw) {
      const repeatMs = parseScheduleInstant(deadlineRaw, tz);
      payload.repeatEndTime = Number.isNaN(repeatMs) ? deadlineRaw : repeatMs;
    } else {
      payload.repeatEndTime = undefined;
    }
    delete payload.endTime;

    // 批量编辑：payload 里只有用户填过的字段，去掉空值后作为补丁
    const batchRecords = batchEditRecords.value;
    if (batchRecords.length > 1) {
      batchEditRecords.value = [];
      clearSlotHighlight();
      const patch: Record<string, any> = {};
      for (const [key, value] of Object.entries(payload)) {
        // 空值要保留（用户清空字段也要生效）；身份/时间字段由各条日程自己决定
        if (value === undefined) continue;
        if (BATCH_IGNORE_KEYS.includes(key)) continue;
        patch[key] = value;
      }
      // 不填任何参数也允许提交：等于把第一条的整套参数套用到所有选中日程
      emit('batch-save-event', {
        deltaMinutes: 0,
        operationType: 'editBatchParams',
        patch,
        records: batchRecords,
      });
      return;
    }

    const anchor = currentDataEvents.value || {};
    const { start, end, id } = anchor;
    const startMs = parseScheduleInstant(start, tz);
    const endMs = parseScheduleInstant(end, tz);

    const newEvent: PlainEvent = !id
      ? {
          ...payload,
          accountId:
            payload.accountId ?? anchor.accountId ?? props.accountIds[0],
          allDay: false,
          end: Number.isNaN(endMs) ? end : endMs,
          id: createRandomScheduleId(),
          start: Number.isNaN(startMs) ? start : startMs,
          taskColour: randomTaskColour(),
        }
      : {
          ...anchor,
          ...payload,
        };

    newEvent.color = computeEventColor(newEvent);
    newEvent.backgroundColor = computeEventColor(newEvent);
    newEvent.borderColor = computeEventBorderColor(newEvent);

    emit('save-event', {
      operationType: id ? 'editEvent' : 'addEvent',
      record: newEvent,
    });
    // 新建/编辑保存后撤掉「点选时间格」的高亮，避免盖住日程
    clearSlotHighlight();
  } catch {
    /* noop */
  }
}

/**
 * 时区跟系统走、界面上没有切换入口，但 store 变化处仍统一响应一遍
 * （系统时区若在运行期被改，store 重建后日历要跟着走）：同步日历时区、滚动到今天、
 * 通知父组件刷新小日历。
 */
watch(
  () => fcTimeZoneRef.value?.value,
  async (tz) => {
    const api = getCalendarApi();
    api?.setOption?.('timeZone', tz ?? LOCAL_TIMEZONE);
    await nextTick();
    api?.today?.();
    emit('timezone-applied');
  },
);

async function handleContextMenuItemClick(methodName: string) {
  if (methodName === 'pasteEvent' && !copyRowInfo.value) {
    hideContextMenu();
    return;
  }

  if (methodName !== 'pasteEvent') {
    menuOperationType.value = methodName;
  }

  if (methodName === 'cutEvent' || methodName === 'copyEvent') {
    copyRowInfo.value = JSON.parse(
      JSON.stringify(currentDataEvents.value || {}),
    );
    copyOperationType.value =
      methodName === 'cutEvent' ? 'cutEvent' : 'copyEvent';
    hideContextMenu();
    return;
  }

  hideContextMenu();

  if (methodName === 'editEvent') {
    openTaskFormFromCalendar();
    return;
  }

  if (methodName === 'batchEditParams') {
    openBatchEdit();
    return;
  }

  if (methodName === 'delEvent') {
    await delEvent();
    return;
  }

  if (methodName === 'batchDelEvent') {
    await batchDeleteSelectedEvents();
    return;
  }

  if (methodName === 'detachOccurrence') {
    await detachOccurrence();
    return;
  }

  if (methodName === 'cancelDetach') {
    await cancelDetachOccurrence();
    return;
  }

  if (methodName === 'jumpTaskManage') {
    // 带上右键命中的这条日程的账号/设备，父级在没有勾选账号时用它兜底
    const rec = currentDataEvents.value || {};
    emit('jump-task-manage', {
      accountId: rec.accountId,
      deviceIp: rec.deviceIp,
    });
    return;
  }

  if (methodName === 'pasteEvent') {
    await pasteEvent();
  }
}

async function delEvent() {
  const id = currentDataEvents.value?.id;
  if (!id) return;
  await ElMessageBox.confirm($t('task.confirmDelete'), $t('common.prompt'), {
    cancelButtonText: $t('common.cancel'),
    confirmButtonText: $t('common.confirm'),
    type: 'warning',
  });
  emit('delete-schedule', { scheduleIds: [id] });
  clearSlotHighlight();

  // 若该日程在批量选中集合中，将其移出
  if (selectedEventIds.value.has(id)) {
    const next = new Set(selectedEventIds.value);
    next.delete(id);
    selectedEventIds.value = next;
  }
}

/**
 * 循环日程「脱离」当前期：调后端 /system-schedule/detach，
 * 该期改由一条独立的单次日程执行，其余期次仍归源日程。
 */
async function detachOccurrence() {
  const rec = currentDataEvents.value;
  hideContextMenu();
  if (!rec) return;
  const scheduleId = rec.scheduleId ?? rec.id;
  if (scheduleId === undefined || scheduleId === null || scheduleId === '') {
    return;
  }
  const tz = fcTimeZoneRef.value?.value ?? LOCAL_TIMEZONE;
  const occurrenceTime = formatScheduleWallClock(occurrenceTimeMs.value, tz);
  if (!occurrenceTime) return;

  try {
    const res: any = await detachSystemScheduleOccurrenceApi({
      occurrenceTime,
      scheduleId,
    });
    // 记住「脱离生成时的期次」：后端在脱离项被移动后会把 detachedOccurrences 跟着改，
    // 导致原期次又出现在源日程上，前端渲染时用这份本地记录兜底排除
    const detachedId = res?.data ?? res?.msg;
    if (
      detachedId !== undefined &&
      detachedId !== null &&
      /^\d+$/.test(String(detachedId))
    ) {
      saveDetachOrigin(detachedId, scheduleId, occurrenceTimeMs.value);
    }
    ElMessage.success($t('fullcalendar.detachSuccess'));
    clearEventSelection();
    emit('detach-changed');
  } catch (error: any) {
    ElMessage.error(error?.message || $t('fullcalendar.detachFailed'));
  }
}

/** 取消脱离：删除脱离项，该期次回到源循环日程 */
async function cancelDetachOccurrence() {
  const rec = currentDataEvents.value;
  hideContextMenu();
  if (!rec) return;
  const detachedScheduleId = rec.scheduleId ?? rec.id;
  if (!detachedScheduleId) return;
  try {
    await cancelDetachSystemScheduleOccurrenceApi({ detachedScheduleId });
    removeDetachOrigin(detachedScheduleId);
    ElMessage.success($t('fullcalendar.detachCancelSuccess'));
    clearEventSelection();
    emit('detach-changed');
  } catch (error: any) {
    ElMessage.error(error?.message || $t('fullcalendar.detachCancelFailed'));
  }
}

async function pasteEvent() {
  const anchor = currentDataEvents.value;
  const copied = copyRowInfo.value;
  if (!copied || !anchor?.start) return;

  // 满载时段不允许粘贴新建
  if (isSlotLocked(anchor.start)) {
    ElMessage.warning($t('fullcalendar.slotLocked'));
    return;
  }

  const startMs = parseTimeMs(copied.start);
  const endMs = parseTimeMs(copied.end);
  const duration = endMs - startMs;

  const anchorMs = parseTimeMs(anchor.start);
  const nextStart = anchorMs;
  const nextEnd = anchorMs + duration;

  let taskSchedules: PlainEvent = {
    ...copied,
    end: nextEnd,
    start: nextStart,
  };

  if (copyOperationType.value === 'copyEvent') {
    taskSchedules = {
      ...taskSchedules,
      // 只重置身份字段，其余设置（颜色、计划、重复规则、应用、任务类型、标签、时长）全部原样保留
      id: createRandomScheduleId(),
      parentId: undefined,
      repeatParentId: undefined,
      scheduleId: undefined,
      // 复制出来的是「还没执行」的新日程，不能继承源日程这一次的执行状态
      taskStatus: undefined,
      taskStatusEnum: undefined,
      taskId: undefined,
      rpaTaskId: undefined,
      rpaJobId: undefined,
    };
  }

  const excludeId =
    copyOperationType.value === 'cutEvent' ? taskSchedules.id : null;
  if (validateEventTime(taskSchedules, excludeId)) {
    ElMessage.warning($t('fullcalendar.timeConflict'));
    return;
  }

  Object.assign(taskSchedules, {
    color: computeEventColor(taskSchedules),
    backgroundColor: computeEventColor(taskSchedules),
    borderColor: computeEventBorderColor(taskSchedules),
  });

  emit('save-event', {
    operationType: copyOperationType.value,
    record: taskSchedules,
  });

  // 复制/剪切的内容保留在「剪贴板」里，可以连续粘贴多次（下次复制才会覆盖）
  // 粘贴完成就撤掉「点选时间格」的高亮，否则会盖住新日程
  clearSlotHighlight();
}

/* ───────────── 快捷键：Ctrl/Cmd + C 复制、Ctrl/Cmd + V 粘贴 ───────────── */

function handleDocumentMouseMove(ev: MouseEvent) {
  pointerPos.x = ev.clientX;
  pointerPos.y = ev.clientY;
}

/** 输入框/文本域里不拦截，避免影响正常文字复制 */
function isEditableTarget(target: EventTarget | null) {
  const node = target as HTMLElement | null;
  if (!node) return false;
  const tag = (node.tagName || '').toLowerCase();
  return (
    tag === 'input' ||
    tag === 'textarea' ||
    tag === 'select' ||
    node.isContentEditable === true
  );
}

/** 光标下的日程；重复日程归到父记录，系统类日程不可复制 */
function resolveEventUnderPointer(): PlainEvent | null {
  const el = document.elementFromPoint(
    pointerPos.x,
    pointerPos.y,
  ) as HTMLElement | null;
  const hit = el?.closest('.fc-event[data-event-id]') as HTMLElement | null;
  const id = hit?.getAttribute('data-event-id');
  if (!id) return null;
  let plain: PlainEvent | null = findCalendarEvent(id);
  if (!plain) return null;
  if (plain.repeatParentId) {
    const parentObj = calendarRecords.value.find(
      (item) => item.id == plain!.repeatParentId,
    );
    if (parentObj) plain = { ...parentObj };
  }
  if (isSystemScheduleCategory(plain.taskCategory)) return null;
  return plain;
}

/** Ctrl+C：与右键「复制」写入同一份缓存；Ctrl+X：与右键「剪切」一致 */
function copyEventUnderPointer(mode: 'copyEvent' | 'cutEvent' = 'copyEvent') {
  const plain = resolveEventUnderPointer();
  if (!plain) return false;
  currentDataEvents.value = plain;
  menuOperationType.value = mode;
  copyOperationType.value = mode;
  copyRowInfo.value = JSON.parse(JSON.stringify(plain));
  hideContextMenu();
  return true;
}

/** Ctrl+V：粘贴到光标所在的时间格（与右键「粘贴到此处」一致） */
async function pasteEventAtPointer(target: HTMLElement) {
  const root = wrapperRef.value;
  const copied = copyRowInfo.value;
  if (!copied || !root) return false;
  const fcRoot = root.querySelector('.fc') as HTMLElement | null;
  if (!fcRoot) return false;

  const anchor = resolveEmptyGridAnchor(
    target,
    { clientX: pointerPos.x, clientY: pointerPos.y } as MouseEvent,
    fcRoot,
  );
  if (!anchor?.start) return false;

  // 清掉日历上的选中高亮：否则新日程会被蓝色选框盖住，看起来像「只有时间没有名字」
  getCalendarApi()?.unselect?.();

  currentDataEvents.value = anchor;
  await pasteEvent();
  return true;
}

function handleShortcutKeydown(ev: KeyboardEvent) {
  // Esc：清空框选/多选
  if (ev.key === 'Escape' && selectedEventIds.value.size > 0) {
    clearEventSelection();
    return;
  }
  if (
    props.disabled ||
    !(ev.ctrlKey || ev.metaKey) ||
    ev.altKey ||
    ev.shiftKey
  ) {
    return;
  }
  const key = (ev.key || '').toLowerCase();
  if (key !== 'c' && key !== 'v' && key !== 'x') return;
  if (isEditableTarget(ev.target)) return;

  const root = wrapperRef.value;
  if (!root) return;
  // 只在鼠标位于本日历上方时生效，避免影响页面其它区域
  const el = document.elementFromPoint(
    pointerPos.x,
    pointerPos.y,
  ) as HTMLElement | null;
  if (!el || !root.contains(el)) return;

  if (key === 'c' || key === 'x') {
    const mode = key === 'x' ? 'cutEvent' : 'copyEvent';
    if (!copyEventUnderPointer(mode)) return;
    ev.preventDefault();
    return;
  }

  if (!copyRowInfo.value) return;
  ev.preventDefault();
  void pasteEventAtPointer(el);
}

/** 落点须在「日程暂存区」面板内（由父级传入，勿包含日历区域） */
function isPointInStagingDrop(clientX: number, clientY: number) {
  const el = props.stagingDropEl;
  if (!el || typeof el.getBoundingClientRect !== 'function') return false;
  const r = el.getBoundingClientRect();
  return (
    clientX >= r.left &&
    clientX <= r.right &&
    clientY >= r.top &&
    clientY <= r.bottom
  );
}

function moveCalendarEventToStaging(fcEvent: any) {
  const raw = findCalendarEvent(fcEvent.id);
  if (!raw?.id) return;
  const exists = (props.stagingList || []).some(
    (s: any) => s.scheduleId == raw.id,
  );
  if (exists) {
    ElMessage.warning($t('fullcalendar.stagingDuplicate'));
    return;
  }
  if (isSystemScheduleCategory(raw.taskCategory)) {
    ElMessage.warning($t('fullcalendar.deviceRestartNotCopy'));
    return;
  }
  ElMessage.success($t('fullcalendar.stagingCopied'));
  emit('staging-added', {
    accountId: raw.accountId,
    expandStaging: true,
    scheduleId: raw.id,
  });
}

function handleEventDragStart(info: any) {
  if (!canEditEvents.value) {
    dragSnapshot.value = null;
    return;
  }
  hideContextMenu();
  const e = info?.event;
  if (!e?.start) {
    dragSnapshot.value = null;
    return;
  }
  dragSnapshot.value = {
    end: e.end ? e.end.getTime() : e.start.getTime(),
    id: e.id,
    start: e.start.getTime(),
  };
}

async function handleEventDragStop(info: any) {
  try {
    if (props.disabled || !dragSnapshot.value) return;
    // 等待 eventDrop 先执行并设置 skipStagingOnDragStop，避免「改时间 + 误进暂存」叠多套接口
    await nextTick();
    if (skipStagingOnDragStop.value) {
      skipStagingOnDragStop.value = false;
      return;
    }
    const { event, jsEvent } = info;
    if (!event?.start || !jsEvent) return;
    const sameSlot =
      event.start.getTime() === dragSnapshot.value.start &&
      (event.end ? event.end.getTime() : event.start.getTime()) ===
        dragSnapshot.value.end;
    if (!sameSlot) return;
    if (!isPointInStagingDrop(jsEvent.clientX, jsEvent.clientY)) return;
    await moveCalendarEventToStaging(event);
  } finally {
    dragSnapshot.value = null;
  }
}

async function handleEventDrop(info: any) {
  if (!canEditEvents.value) {
    info?.revert?.();
    return;
  }
  skipStagingOnDragStop.value = true;

  const { event, revert } = info;

  try {
    let start: Date = event.start;
    let end: Date = event.end || event.start;

    start = adjustToNearestMinutesDate(start, slotStepMinutes.value);
    end = adjustToNearestMinutesDate(end, slotStepMinutes.value);

    if (end.getTime() <= start.getTime()) {
      end = dayjs(start).add(slotStepMinutes.value, 'minute').toDate();
    }

    event.setStart(start);
    event.setEnd(end);

    const calendarEvent = findCalendarEvent(event.id) || {
      ...(event.extendedProps || {}),
      accountId: props.accountIds[0],
      id: event.id,
      scheduleId: event.id,
    };

    let tempCalendarEvent: PlainEvent = {
      ...calendarEvent,
      end: end.getTime(),
      start: start.getTime(),
    };

    const isBatchMode =
      !isResizing &&
      props.enableEventBatchDelete &&
      selectedEventIds.value.size > 1 &&
      dragSnapshot.value;

    if (
      validateEventTime(
        tempCalendarEvent,
        calendarEvent.id,
        isBatchMode ? selectedEventIds.value : undefined,
      )
    ) {
      revert();
      ElMessage.warning($t('fullcalendar.timeConflict'));
      return;
    }

    tempCalendarEvent.color = computeEventColor(tempCalendarEvent);
    tempCalendarEvent.backgroundColor = computeEventColor(tempCalendarEvent);
    tempCalendarEvent.borderColor = computeEventBorderColor(tempCalendarEvent);

    hideContextMenu();

    console.log('[handleEventDrop]', {
      eventId: event.id,
      isResizing,
      enableEventBatchDelete: props.enableEventBatchDelete,
      selectedEventIds: Array.from(selectedEventIds.value),
      selectedSize: selectedEventIds.value.size,
      hasDragSnapshot: !!dragSnapshot.value,
      dragSnapshot: dragSnapshot.value,
      isBatchMode,
      originalStart: dragSnapshot.value?.start,
      newStart: start.getTime(),
      deltaMs: dragSnapshot.value
        ? start.getTime() - dragSnapshot.value.start
        : null,
    });

    if (isBatchMode) {
      const deltaMs = start.getTime() - dragSnapshot.value!.start;
      await batchMoveSelectedEvents(event.id, deltaMs, tempCalendarEvent);
    } else {
      emit('save-event', { operationType: 'drop', record: tempCalendarEvent });
    }
  } catch {
    revert();
  }
}

async function handleEventResize(info: any) {
  isResizing = true;
  try {
    await handleEventDrop(info);
  } finally {
    isResizing = false;
  }
}

async function onEventReceive(info: any) {
  try {
    const draggedData = JSON.parse(
      info.draggedEl.getAttribute('data-event') || '{}',
    );
    const defaultData = JSON.parse(JSON.stringify(draggedData));
    const { start, end } = info.event;

    let merged: PlainEvent = {
      ...draggedData,
      end,
      start,
    };

    if (validateEventTime(merged)) {
      info.revert();
      ElMessage.warning($t('fullcalendar.timeConflict'));
      return;
    }

    if (isSystemScheduleCategory(merged.taskCategory)) {
      info.revert();
      ElMessage.warning($t('fullcalendar.deviceRestartNotCopy'));
      return;
    }

    if (
      defaultData.fromScheduleStaging ||
      defaultData.sourceType === 'staging'
    ) {
      merged = {
        ...merged,
        parentId: undefined,
        repeatParentId: undefined,
        planId: 0,
        scheduleId: undefined,
      };
    } else {
      emit('external-drop', {
        conflictDelete: defaultData,
        dragged: merged,
        end: merged.end,
        start: merged.start,
        title: merged.title,
      });
      info.revert();
      return;
    }

    emit('external-drop', {
      dragged: merged,
      end: merged.end,
      start: merged.start,
      title: merged.title,
    });
  } catch {
    /* noop */
  } finally {
    info.revert();
  }
}

function initDraggable() {
  if (externalDraggable) {
    externalDraggable.destroy();
    externalDraggable = null;
  }

  const container =
    wrapperRef.value?.closest('.schedule-panel') ||
    wrapperRef.value?.closest('.schedule_board_wrap') ||
    document.querySelector('.schedule-panel') ||
    document.querySelector('.schedule_board_wrap');

  if (!container) return;

  externalDraggable = new Draggable(container as HTMLElement, {
    eventData: (eventEl: any) => {
      try {
        const raw = JSON.parse(eventEl?.dataset?.event || '{}');
        const rawDuration = raw.durationTime ?? slotStepMinutes.value;
        const durationMinutes =
          Number.isFinite(+rawDuration) && +rawDuration > 0
            ? +rawDuration
            : slotStepMinutes.value;
        return {
          ...raw,
          duration: formatTimeDivision(durationMinutes, 's'),
        };
      } catch {
        return {};
      }
    },
    itemSelector: '.external-event, .external_event',
  });
}

/**
 * FC 的 dayMaxEvents 只能是全局数字，无法实现「同一天 ≤2 条全展示，>2 条只展示 1 条」。
 * 月视图不设 dayMaxEvents（全部渲染进 DOM），再在下一帧按格子折叠并挂上自定义「+N more」（点击跳转当日视图）。
 */
const MONTH_CELL_EXPAND_MAX = 2;
const MONTH_CELL_COLLAPSED_ROWS = 1;

let monthDensityPatchRaf = 0;

function scheduleMonthDensityPatch() {
  if (monthDensityPatchRaf) cancelAnimationFrame(monthDensityPatchRaf);
  monthDensityPatchRaf = requestAnimationFrame(() => {
    monthDensityPatchRaf = 0;
    patchMonthDayDensity();
  });
}

function patchMonthDayDensity() {
  const wrap = wrapperRef.value;
  const api = fullCalendarRef.value?.getApi?.();
  if (!wrap || api?.view?.type !== 'dayGridMonth') return;

  const moreWord =
    typeof calendarOptions.moreLinkText === 'string'
      ? calendarOptions.moreLinkText
      : 'more';

  wrap
    .querySelectorAll<HTMLElement>(
      '.fc-dayGridMonth-view .fc-daygrid-day[data-date]',
    )
    .forEach((cell) => {
      const eventsRoot = cell.querySelector<HTMLElement>(
        '.fc-daygrid-day-events',
      );
      if (!eventsRoot) return;

      eventsRoot
        .querySelectorAll<HTMLElement>('.fc-month-density-more')
        .forEach((el) => el.remove());

      const harnesses = Array.from(
        eventsRoot.querySelectorAll<HTMLElement>(
          '.fc-daygrid-event-harness:not(.fc-event-mirror)',
        ),
      );

      harnesses.forEach((h) => h.style.removeProperty('display'));

      const nativeMore = eventsRoot.querySelector<HTMLElement>(
        '.fc-daygrid-more-link:not(.fc-month-density-more)',
      );
      if (nativeMore) nativeMore.style.removeProperty('display');

      const n = harnesses.length;
      if (n <= MONTH_CELL_EXPAND_MAX) return;

      harnesses.forEach((h, i) => {
        h.style.display = i < MONTH_CELL_COLLAPSED_ROWS ? '' : 'none';
      });

      if (nativeMore) nativeMore.style.display = 'none';

      const hiddenCnt = n - MONTH_CELL_COLLAPSED_ROWS;
      const a = document.createElement('a');
      a.className = 'fc-more-link fc-daygrid-more-link fc-month-density-more';
      a.href = '#';
      a.textContent = `+${hiddenCnt} ${moreWord}`;
      a.addEventListener('click', (e) => {
        e.preventDefault();
        const dateStr = cell.getAttribute('data-date');
        if (!dateStr) return;
        api.gotoDate(dateStr);
        api.changeView('timeGridDay');
      });
      eventsRoot.appendChild(a);
    });
}

const calendarOptions = reactive<CalendarOptions>({
  allDaySlot: false,
  buttonText: {
    day: $t('fullcalendar.btnDay'),
    month: $t('fullcalendar.btnMonth'),
    today: $t('fullcalendar.btnToday'),
    week: $t('fullcalendar.btnWeek'),
  },
  customButtons: {
    foldTime: {
      click: handleFoldTimeClick,
      text: $t('fullcalendar.expandTime'),
    },
    today: {
      click: handleTodayClick,
      text: $t('fullcalendar.btnToday'),
    },
  },
  datesSet: (info: any) => {
    const rangeKey = `${info?.view?.type || ''}|${info?.startStr || ''}|${info?.endStr || ''}`;
    const currentDate =
      typeof info?.view?.calendar?.getDate === 'function'
        ? info.view.calendar.getDate()
        : undefined;
    if (rangeKey !== lastDatesSetKey.value) {
      lastDatesSetKey.value = rangeKey;
      pendingRangeChangePayload = {
        currentDate,
        end: info.endStr,
        endMs: info.end ? info.end.getTime() : undefined,
        start: info.startStr,
        startMs: info.start ? info.start.getTime() : undefined,
      };
      if (rangeChangeEmitTimer) clearTimeout(rangeChangeEmitTimer);
      rangeChangeEmitTimer = setTimeout(() => {
        rangeChangeEmitTimer = null;
        const payload = pendingRangeChangePayload;
        pendingRangeChangePayload = null;
        if (payload) emit('range-change', payload);
      }, 160);
    }
    scheduleMonthDensityPatch();
  },
  displayEventTime: false,
  droppable: true,
  editable: canEditEvents.value,
  eventDurationEditable: canEditEvents.value,
  eventDragStart: handleEventDragStart,
  eventDragStop: handleEventDragStop,
  eventDidMount: (arg: any) => {
    arg.el.setAttribute('data-event-id', String(arg.event?.id ?? ''));
    if (props.enableEventBatchDelete) {
      const record = findCalendarEvent(arg.event?.id);
      const targetId = record?.id ?? arg.event?.id;
      if (targetId != null && selectedEventIds.value.has(targetId)) {
        arg.el.classList.add('is-selected');
      }
    }
    arg.el.addEventListener('contextmenu', (e: MouseEvent) => {
      e.preventDefault();
      e.stopPropagation();
      showContextMenu(e, arg.event);
    });
    if (arg.view?.type === 'dayGridMonth') scheduleMonthDensityPatch();
  },
  eventClick: handleEventClick,
  eventAllow: () => canEditEvents.value,
  eventDrop: handleEventDrop,
  eventReceive: onEventReceive,
  eventResize: handleEventResize,
  eventStartEditable: canEditEvents.value,
  events: [],
  firstDay: 1,
  headerToolbar: {
    center: 'title',
    left: 'prev,next today foldTime',
    right: 'dayGridMonth,timeGridWeek,timeGridDay',
  },
  initialView: 'timeGridWeek',
  locale: resolveFullCalendarLocale(),
  navLinks: true,
  plugins: [luxon3Plugin, dayGridPlugin, timeGridPlugin, interactionPlugin],
  scrollTime: '08:00:00',
  scrollTimeReset: false,
  select: () => {
    hideContextMenu();
    // 框选任务块也会触发 select：此时保留多选结果，并清掉 FC 区间高亮
    if (marqueeJustFinished || marqueeDragging) {
      clearSlotHighlight();
      return;
    }
    if (props.enableEventBatchDelete) clearEventSelection();
  },
  /**
   * 只允许「点选约一格」的量级；拖出大范围留给框选任务块，避免周视图拖出跨天紫块。
   */
  selectAllow: (info) => {
    if (marqueeDragging || marqueeJustFinished) return false;
    const start = info.start?.getTime?.() ?? 0;
    const end = info.end?.getTime?.() ?? 0;
    if (!start || !end || end <= start) return false;
    const maxMs = slotStepMinutes.value * 60 * 1000 * 1.5;
    return end - start <= maxMs;
  },
  selectMinDistance: 0,
  /* 不用 selectMirror：它是一个真实事件元素，会盖在已有日程块上（老数据半格时尤其明显）。
     点选高亮用 FC 的 .fc-highlight（在背景层，不会盖住日程），时间文字写进高亮节点里 */
  selectMirror: false,
  selectable: canEditEvents.value,
  slotDuration: formatTimeDivision(slotStepMinutes.value, 's'),
  slotEventOverlap: true,
  slotLabelInterval: '01:00:00',
  slotMaxTime: '24:00:00',
  slotMinTime: '08:00:00',
  weekNumberCalculation: 'ISO',
  weekNumbers: true,
  weekText: 'W',
  weekends: true,
  timeZone: fcTimeZoneRef.value.value,
});

/** setOption 后需保留 today/foldTime 的 click，避免「今天」按钮无响应 */
function refreshToolbarButtons() {
  calendarOptions.customButtons = {
    foldTime: {
      click: handleFoldTimeClick,
      text: foldTimeSchedule.value
        ? $t('fullcalendar.foldTime')
        : $t('fullcalendar.expandTime'),
    },
    today: {
      click: handleTodayClick,
      text: $t('fullcalendar.btnToday'),
    },
  };
  getCalendarApi()?.setOption?.('customButtons', {
    ...calendarOptions.customButtons,
  });
}

function applyCalendarLocaleOptions() {
  calendarOptions.locale = resolveFullCalendarLocale();
  calendarOptions.buttonText = {
    day: $t('fullcalendar.btnDay'),
    month: $t('fullcalendar.btnMonth'),
    today: $t('fullcalendar.btnToday'),
    week: $t('fullcalendar.btnWeek'),
  };
  calendarOptions.weekText = 'W';
  calendarOptions.moreLinkText = 'more';
  const foldBtn = calendarOptions.customButtons?.foldTime;
  if (foldBtn) {
    foldBtn.text = foldTimeSchedule.value
      ? $t('fullcalendar.foldTime')
      : $t('fullcalendar.expandTime');
  }
  const todayBtn = calendarOptions.customButtons?.today;
  if (todayBtn) {
    todayBtn.text = $t('fullcalendar.btnToday');
  }
  refreshToolbarButtons();

  const api = fullCalendarRef.value?.getApi?.();
  if (api) {
    api.setOption('locale', calendarOptions.locale);
    api.setOption('buttonText', { ...calendarOptions.buttonText });
    api.setOption('customButtons', { ...calendarOptions.customButtons });
    api.setOption('weekText', 'W');
    api.setOption('moreLinkText', 'more');
  }
  nextTick(scheduleMonthDensityPatch);
}

function applyExternalEventsToCalendar(list: PlainEvent[]) {
  const src = (list || []) as PlainEvent[];
  // 自愈：脱离项已被删除/取消时清掉本地「原始期次」记录，避免源日程那一期一直被藏住
  pruneDetachOrigins(src);
  const fingerprint = buildEventsFingerprint(src);
  if (
    fingerprint === lastAppliedEventsFingerprint &&
    calendarRecords.value.length === src.length
  ) {
    return;
  }
  lastAppliedEventsFingerprint = fingerprint;
  calendarRecords.value = src.map((item) => ({ ...item }));
  const mapped = mapToFcEvents(calendarRecords.value);
  // 时间格底色：占用 / 满载（背景事件，按「日期 + 时间」独立着色）
  const withBackground = [...mapped, ...buildSlotBackgroundEvents()];
  calendarOptions.events = withBackground;

  clearEventSelection();

  if (applyEventsRaf) cancelAnimationFrame(applyEventsRaf);
  applyEventsRaf = requestAnimationFrame(() => {
    applyEventsRaf = 0;
    const api = getCalendarApi();
    if (!api) return;
    const paint = () => {
      api.removeAllEvents();
      withBackground.forEach((evt) => api.addEvent(evt));
      scheduleMonthDensityPatch();
    };
    if (typeof api.batchRendering === 'function') {
      api.batchRendering(paint);
    } else {
      paint();
    }
  });
}

watch(
  () => props.events,
  (next) => {
    applyExternalEventsToCalendar((next || []) as PlainEvent[]);
  },
  { immediate: true },
);

watch(
  canEditEvents,
  (allow) => {
    calendarOptions.editable = allow;
    // 点选空白格用 FC selectable（高亮在背景层）；框选任务块自定义 marquee
    calendarOptions.selectable = allow;
    calendarOptions.eventStartEditable = allow;
    calendarOptions.eventDurationEditable = allow;
    const api = fullCalendarRef.value?.getApi?.();
    if (api) {
      api.setOption('editable', allow);
      api.setOption('selectable', allow);
      api.setOption('eventStartEditable', allow);
      api.setOption('eventDurationEditable', allow);
      api.setOption('eventAllow', () => allow);
    }
  },
  { immediate: true },
);

watch(
  () => fcTimeZoneRef.value.value,
  (tz) => {
    calendarOptions.timeZone = tz;
    nextTick(scheduleMonthDensityPatch);
  },
  { immediate: true },
);

watch(
  () => preferences.app.locale,
  () => nextTick(() => applyCalendarLocaleOptions()),
);

function gotoDate(value: string) {
  getCalendarApi()?.gotoDate?.(value);
}

watch(
  () => props.externalVersion,
  () => scheduleInitDraggable(),
);

watch(
  () => slotStepMinutes.value,
  (step) => {
    const duration = formatTimeDivision(step, 's');
    calendarOptions.slotDuration = duration;
    fullCalendarRef.value?.getApi?.()?.setOption?.('slotDuration', duration);
  },
  { immediate: true },
);

let calendarResizeObserver: ResizeObserver | null = null;

onMounted(() => {
  document.addEventListener('click', hideContextMenu);
  // 点日历块时 FC 会重绘、click 事件可能丢失，用 mousedown 兜底关闭右键菜单
  document.addEventListener('mousedown', handleDocumentMouseDownClose, true);
  document.addEventListener('contextmenu', handleDocumentContextMenu, true);
  document.addEventListener('mouseup', handleDocumentDblClick, true);
  document.addEventListener('mousemove', handleDocumentMouseMove, true);
  document.addEventListener('keydown', handleShortcutKeydown, true);
  // 框选：在网格空白处按下拖动
  wrapperRef.value?.addEventListener('mousedown', handleMarqueeMouseDown);
  document.addEventListener('mousemove', handleMarqueeMouseMove);
  document.addEventListener('mouseup', handleMarqueeMouseUp);
  void ensureAppIcons();
  nextTick(() => {
    scheduleInitDraggable();
    applyCalendarLocaleOptions();
    updateSize();
    requestAnimationFrame(() => updateSize());
    if (wrapperRef.value && typeof ResizeObserver !== 'undefined') {
      calendarResizeObserver = new ResizeObserver(() => updateSize());
      calendarResizeObserver.observe(wrapperRef.value);
    }
  });
});

onBeforeUnmount(() => {
  if (applyEventsRaf) cancelAnimationFrame(applyEventsRaf);
  if (initDraggableTimer) clearTimeout(initDraggableTimer);
  if (rangeChangeEmitTimer) clearTimeout(rangeChangeEmitTimer);
  if (monthDensityPatchRaf) cancelAnimationFrame(monthDensityPatchRaf);
  calendarResizeObserver?.disconnect();
  calendarResizeObserver = null;
  document.removeEventListener('click', hideContextMenu);
  document.removeEventListener('mousedown', handleDocumentMouseDownClose, true);
  document.removeEventListener('contextmenu', handleDocumentContextMenu, true);
  document.removeEventListener('mouseup', handleDocumentDblClick, true);
  document.removeEventListener('mousemove', handleDocumentMouseMove, true);
  document.removeEventListener('keydown', handleShortcutKeydown, true);
  wrapperRef.value?.removeEventListener('mousedown', handleMarqueeMouseDown);
  document.removeEventListener('mousemove', handleMarqueeMouseMove);
  document.removeEventListener('mouseup', handleMarqueeMouseUp);
  if (externalDraggable) {
    externalDraggable.destroy();
    externalDraggable = null;
  }
});

/** 强制从 props.events 重新渲染日历（跳过指纹检查），用于批量操作后修正视觉状态 */
function forceRefresh() {
  lastAppliedEventsFingerprint = '';
  const src = (props.events || []) as PlainEvent[];
  calendarRecords.value = src.map((item) => ({ ...item }));
  const mapped = mapToFcEvents(calendarRecords.value);
  // 时间格底色：占用 / 满载（背景事件，按「日期 + 时间」独立着色）
  const withBackground = [...mapped, ...buildSlotBackgroundEvents()];
  calendarOptions.events = withBackground;
  const api = getCalendarApi();
  if (api) {
    const paint = () => {
      api.removeAllEvents();
      mapped.forEach((evt) => api.addEvent(evt));
    };
    if (typeof api.batchRendering === 'function') {
      api.batchRendering(paint);
    } else {
      paint();
    }
  }
}

defineExpose({
  goToday,
  gotoDate,
  hideContextMenu,
  initDraggable: scheduleInitDraggable,
  updateSize,
  forceRefresh,
});
</script>

<template>
  <div ref="wrapperRef" v-loading="loading" class="task-calendar-wrap">
    <FullCalendar ref="fullCalendarRef" :options="calendarOptions">
      <template #eventContent="arg">
        <!-- 点选空白格 selectMirror：只显示时间，跟着格子滚动 -->
        <div v-if="arg.isMirror" class="arg-box">
          <b>{{ formatDateTime(arg.event.start, 'Hour') }}</b>
        </div>
        <el-tooltip
          v-else-if="arg.event.id"
          placement="top-start"
          :show-after="0"
          :hide-after="0"
          popper-class="task-fc-event-tooltip-popper"
        >
          <template #content>
            <div class="fc-event-tooltip">
              <div
                v-if="
                  showAccountInTooltip &&
                  !isSystemScheduleCategory(
                    arg.event.extendedProps?.taskCategory,
                  )
                "
                class="fc-event-tooltip__row"
              >
                <span class="fc-event-tooltip__label">{{
                  $t('task.accountLabel')
                }}</span>
                <span class="fc-event-tooltip__value">
                  <span>{{ arg.event.extendedProps?.deviceIp || '-' }}</span>
                  <template v-if="arg.event.extendedProps?.nickName">
                    <span>（{{ arg.event.extendedProps.nickName }}）</span>
                  </template>
                </span>
              </div>
              <div class="fc-event-tooltip__row">
                <span class="fc-event-tooltip__label">{{
                  $t('task.scheduleNameLabel')
                }}</span>
                <span class="fc-event-tooltip__value">{{
                  arg.event.title
                }}</span>
              </div>
              <div
                v-if="arg.event.extendedProps?.taskType"
                class="fc-event-tooltip__row"
              >
                <span class="fc-event-tooltip__label">{{
                  $t('task.taskType')
                }}</span>
                <span class="fc-event-tooltip__value">{{
                  arg.event.extendedProps.taskType
                }}</span>
              </div>
              <div class="fc-event-tooltip__row">
                <span class="fc-event-tooltip__label">{{
                  $t('task.executeTimeLabel')
                }}</span>
                <span class="fc-event-tooltip__value">{{
                  formatDateTime(arg.event.start)
                }}</span>
              </div>
              <div
                v-if="arg.event.extendedProps?.repeatEndTime"
                class="fc-event-tooltip__row"
              >
                <span class="fc-event-tooltip__label">{{
                  $t('task.timeRangeLabel')
                }}</span>
                <span class="fc-event-tooltip__value">
                  {{
                    formatDateTime(
                      arg.event.extendedProps?.scheduleStart || arg.event.start,
                    )
                  }}
                  <span>
                    {{
                      formatDateTime(arg.event.extendedProps?.repeatEndTime)
                    }}</span
                  >
                </span>
              </div>
              <div
                v-if="arg.event.extendedProps?.taskStatus"
                class="fc-event-tooltip__row"
              >
                <span class="fc-event-tooltip__label">{{
                  $t('task.status')
                }}</span>
                <span class="fc-event-tooltip__value">{{
                  formatTaskStatusText(arg.event.extendedProps.taskStatus)
                }}</span>
              </div>
            </div>
          </template>
          <div class="arg-box">
            <AppIcon
              name="icon-down"
              class="iconfont icon sign"
              v-if="
                showPlanScheduleSign &&
                arg.event.extendedProps?.planId &&
                arg.event.extendedProps?.planId != 0
              "
            />
            <img
              v-if="appIconOf(arg.event)"
              class="fc-app-logo"
              :src="appIconOf(arg.event)"
              alt=""
            />
            <template v-if="arg.view?.type === 'dayGridMonth'">
              <b>{{ formatDateTime(arg.event.start, 'Hour') }}</b>
              <i>{{ arg.event.title }}</i>
            </template>
            <div v-else class="fc-text">
              <span v-if="showTypeLine(arg)" class="fc-line fc-line--type">{{
                taskTypeOf(arg.event) || arg.event.title
              }}</span>
              <span class="fc-line fc-line--title">{{ arg.event.title }}</span>
            </div>
          </div>
        </el-tooltip>
        <div v-else class="arg-box">
          <AppIcon
            name="icon-down"
            class="iconfont icon sign"
            v-if="
              showPlanScheduleSign &&
              arg.event.extendedProps?.planId &&
              arg.event.extendedProps?.planId != 0
            "
          />
          <img
            v-if="appIconOf(arg.event)"
            class="fc-app-logo"
            :src="appIconOf(arg.event)"
            alt=""
          />
          <template v-if="arg.view?.type === 'dayGridMonth'">
            <b>{{ formatDateTime(arg.event.start, 'Hour') }}</b>
            <i>{{ arg.event.title }}</i>
          </template>
          <div v-else class="fc-text">
            <span v-if="showTypeLine(arg)" class="fc-line fc-line--type">{{
              taskTypeOf(arg.event) || arg.event.title
            }}</span>
            <span class="fc-line fc-line--title">{{ arg.event.title }}</span>
          </div>
        </div>
      </template>
    </FullCalendar>

    <!-- 框选：按住拖动画框，多选任务块 -->
    <div
      v-if="marqueeRect"
      class="fc-marquee"
      :style="{
        height: `${marqueeRect.height}px`,
        left: `${marqueeRect.left}px`,
        top: `${marqueeRect.top}px`,
        width: `${marqueeRect.width}px`,
      }"
    ></div>

    <Teleport to="body">
      <div
        v-if="!disabled && contextMenuVisible"
        class="custom-contextmenu"
        :style="{
          left: `${contextMenuPosition.left}px`,
          top: `${contextMenuPosition.top}px`,
        }"
      >
        <ul>
          <li
            v-if="isContextEventInSelection"
            @click="handleContextMenuItemClick('batchDelEvent')"
          >
            {{ $t('fullcalendar.batchDelete') }}
          </li>
          <li
            v-if="canBatchEdit"
            @click="handleContextMenuItemClick('batchEditParams')"
          >
            {{ $t('fullcalendar.batchEdit') }}
          </li>
          <li
            v-if="canDetachOccurrence"
            @click="handleContextMenuItemClick('detachOccurrence')"
          >
            {{ $t('fullcalendar.detach') }}
          </li>
          <li
            v-if="canCancelDetach"
            @click="handleContextMenuItemClick('cancelDetach')"
          >
            {{ $t('fullcalendar.detachCancel') }}
          </li>
          <li
            v-show="
              isEdit &&
              !isSystemScheduleCategory(currentDataEvents?.taskCategory)
            "
            @click="handleContextMenuItemClick('editEvent')"
          >
            {{ $t('fullcalendar.editSchedule') }}
          </li>
          <li
            v-show="
              isEdit &&
              !isSystemScheduleCategory(currentDataEvents?.taskCategory)
            "
            @click="handleContextMenuItemClick('delEvent')"
          >
            {{ $t('fullcalendar.delete') }}
          </li>
          <li
            v-show="
              isEdit &&
              !isSystemScheduleCategory(currentDataEvents?.taskCategory) &&
              !currentDataEvents?.repeatParentId
            "
            @click="handleContextMenuItemClick('cutEvent')"
          >
            {{ $t('fullcalendar.cut') }}
          </li>
          <li
            v-show="
              isEdit &&
              !isSystemScheduleCategory(currentDataEvents?.taskCategory) &&
              !currentDataEvents?.repeatParentId
            "
            @click="handleContextMenuItemClick('copyEvent')"
          >
            {{ $t('fullcalendar.copy') }}
          </li>
          <li v-show="!isEdit" @click="handleContextMenuItemClick('editEvent')">
            {{ $t('fullcalendar.newSchedule') }}
          </li>
          <li
            v-show="!isEdit"
            :class="{ disable: !copyRowInfo }"
            @click="handleContextMenuItemClick('pasteEvent')"
          >
            {{ $t('fullcalendar.pasteHere') }}
          </li>
          <!-- 与矩阵总览「下一步操作 → 任务管理」同一套交接：带上当前账号/设备 -->
          <li @click="handleContextMenuItemClick('jumpTaskManage')">
            {{ $t('account.promotion.jumpTaskManage') }}
          </li>
        </ul>
      </div>
    </Teleport>

    <TaskForm ref="taskFormRef" @submit-success="onTaskFormSubmit" />
  </div>
</template>

<style scoped>
.task-calendar-wrap {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.task-calendar-wrap :deep(.el-loading-mask) {
  /* 保留 loading 动画，但不拦截任何鼠标操作 */
  pointer-events: none;
  background-color: transparent !important;
}

.task-calendar-wrap :deep(.el-loading-spinner) {
  pointer-events: none;
  display: none !important;
}

.task-calendar-wrap :deep(.fc) {
  flex: 1;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.task-calendar-wrap :deep(.fc .fc-view-harness:not(.fc-view-harness-passive)) {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

/* 隐藏 FullCalendar 内部滚动条（仍可滚轮滚动），避免时间轴旁露出竖条 */
.task-calendar-wrap :deep(.fc-scroller),
.task-calendar-wrap :deep(.fc-scroller-harness),
.task-calendar-wrap :deep(.fc-scroller-liquid-absolute),
.task-calendar-wrap :deep(.fc-scrollgrid) {
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.task-calendar-wrap :deep(.fc-scroller::-webkit-scrollbar),
.task-calendar-wrap :deep(.fc-scroller-harness::-webkit-scrollbar),
.task-calendar-wrap :deep(.fc-scrollgrid::-webkit-scrollbar) {
  display: none;
  width: 0;
  height: 0;
}

:deep(.fc) {
  /* 工具栏按钮：统一用主题色实心；当前选中的视图按钮用深一档区分 */
  --fc-button-bg-color: var(--el-color-primary, #409eff);
  --fc-button-border-color: var(--el-color-primary, #409eff);
  --fc-button-text-color: #fff;
  --fc-button-hover-bg-color: var(--el-color-primary, #409eff);
  --fc-button-hover-border-color: var(--el-color-primary, #409eff);
  --fc-button-hover-text-color: #fff;
  --fc-button-active-bg-color: var(--el-color-primary-dark-2, #337ecc);
  --fc-button-active-border-color: var(--el-color-primary-dark-2, #337ecc);
  --fc-button-active-text-color: #fff;
  --fc-button-padding-x: 0.75em;
  --fc-button-padding-y: 0.42em;
  --fc-today-bg-color: color-mix(
    in srgb,
    var(--el-color-primary, #409eff) 8%,
    transparent
  );
  /* 点选时间格：实心主题色（时间文字见 .fc-slot-time） */
  --fc-highlight-color: var(--el-color-primary, #409eff);
}

/* 点选高亮：一行文字（该格开始时间）垂直居中；铺满整列，别留右边缝 */
.task-calendar-wrap :deep(.fc-highlight) {
  right: 0;
  left: 0 !important;
  display: flex;
  align-items: center;
  width: auto !important;
  border-radius: 2px;
  /* 高亮是纯装饰：不参与命中，否则第二次点同一格时命中的是它自己，算不出格子时间 */
  pointer-events: none;
}

/* 点选时 FC 的 selectMirror 会带一圈 1px 白描边，贴在实心高亮上很扎眼，去掉 */
.task-calendar-wrap :deep(.fc-event-mirror) {
  box-shadow: none !important;
  border-color: var(--el-color-primary, #409eff) !important;
  border-radius: 2px !important;
}

.task-calendar-wrap :deep(.fc-slot-time) {
  padding-left: 6px;
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
  color: #fff;
  white-space: nowrap;
}

/* 框选任务块时藏掉 FC 的区间高亮，只留自定义虚线框 */
.task-calendar-wrap.is-marquee-mode :deep(.fc-highlight) {
  display: none !important;
}

/* 悬停不变色；当前选中的视图按钮悬停也保持深一档 */
.task-calendar-wrap :deep(.fc .fc-button:hover) {
  background: var(--el-color-primary, #409eff) !important;
  border-color: var(--el-color-primary, #409eff) !important;
  color: #fff !important;
}

.task-calendar-wrap :deep(.fc .fc-button-active:hover) {
  background: var(--el-color-primary-dark-2, #337ecc) !important;
  border-color: var(--el-color-primary-dark-2, #337ecc) !important;
}

/* 点过按钮后的聚焦状态：去掉浏览器默认的黑框，改成主题色光圈 */
.task-calendar-wrap :deep(.fc .fc-button:focus),
.task-calendar-wrap :deep(.fc .fc-button:focus-visible) {
  outline: none !important;
  box-shadow: 0 0 0 2px var(--el-color-primary-light-7, rgb(64 158 255 / 35%)) !important;
}

.task-calendar-wrap :deep(.fc .fc-button:active) {
  border-color: var(--el-color-primary, #409eff) !important;
}

/* 列头「周一…」/ 左上角轴标签 / 左侧时间刻度「8时 9时…」：统一用主题色 */
:deep(.fc .fc-col-header-cell-cushion),
:deep(.fc .fc-timegrid-axis-cushion),
.task-calendar-wrap :deep(.fc .fc-timegrid-slot-label-cushion) {
  color: var(--el-color-primary, #409eff) !important;
  text-decoration: none !important;
}

:deep(.fc .fc-col-header-cell-cushion:hover) {
  color: #66b1ff !important;
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .fc-daygrid-week-number) {
  background-color: #eef1f6 !important;
  border-radius: 2px;
  color: #909399 !important;
  font-weight: 500;
  padding: 1px 5px;
  text-decoration: none !important;
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .fc-daygrid-week-number:hover) {
  color: #606266 !important;
}

/* FC 默认给「非当月」整角加 opacity，这里改由字色区分，避免发虚难认 */
.task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-day-other .fc-daygrid-day-top) {
}

.task-calendar-wrap
  :deep(
    .fc-dayGridMonth-view
      .fc-daygrid-day:not(.fc-day-other)
      .fc-daygrid-day-number
  ) {
  color: var(--el-color-primary, #409eff) !important;
  font-weight: 500;
  text-decoration: none !important;
}

.task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-day-other .fc-daygrid-day-number) {
  color: #a8b4c4 !important;
  font-weight: 400;
  text-decoration: none !important;
}

html.dark
  .task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-daygrid-week-number) {
  background-color: var(--el-fill-color-dark) !important;
  color: var(--el-text-color-regular) !important;
}

html.dark
  .task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-daygrid-week-number:hover) {
  color: var(--el-text-color-primary) !important;
}

html.dark
  .task-calendar-wrap
  :deep(
    .fc-dayGridMonth-view
      .fc-daygrid-day:not(.fc-day-other)
      .fc-daygrid-day-number
  ) {
  color: var(--el-color-primary) !important;
}

html.dark
  .task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-day-other .fc-daygrid-day-number) {
  color: var(--el-text-color-secondary) !important;
}

/* 暗色周/日视图：网格线适中可见，避免纯白线刺眼 */
html.dark .task-calendar-wrap :deep(.fc),
body.dark .task-calendar-wrap :deep(.fc),
.dark .task-calendar-wrap :deep(.fc) {
  --fc-page-bg-color: var(--el-bg-color, #141414);
  --fc-border-color: #3d4a5c;
  --fc-neutral-bg-color: rgb(255 255 255 / 6%);
  --fc-neutral-text-color: rgb(255 255 255 / 65%);
  --fc-today-bg-color: color-mix(
    in srgb,
    var(--el-color-primary, #409eff) 10%,
    transparent
  );
  --fc-highlight-color: color-mix(
    in srgb,
    var(--el-color-primary, #409eff) 12%,
    transparent
  );
  --fc-non-business-color: rgb(255 255 255 / 5%);
  --fc-button-bg-color: var(--el-fill-color-blank, #141414);
  --fc-button-border-color: var(--el-border-color, #4c4d4f);
  --fc-button-text-color: var(--el-text-color-regular, #cfd3dc);
  --fc-button-hover-bg-color: var(--el-color-primary-light-9, #18222c);
  --fc-button-hover-border-color: var(--el-color-primary-light-5, #2a598a);
  --fc-button-hover-text-color: var(--el-color-primary, #409eff);
  --fc-button-active-bg-color: var(--el-color-primary, #409eff);
  --fc-button-active-border-color: var(--el-color-primary, #409eff);
  --fc-button-active-text-color: #fff;
}

html.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion),
html.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion),
body.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion),
body.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion),
.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion),
.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion) {
  color: rgb(255 255 255 / 72%) !important;
}

html.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion:hover),
html.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion:hover),
body.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion:hover),
body.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion:hover),
.dark .task-calendar-wrap :deep(.fc .fc-col-header-cell-cushion:hover),
.dark .task-calendar-wrap :deep(.fc .fc-timegrid-axis-cushion:hover) {
  color: var(--el-color-primary-light-3, #79bbff) !important;
}

html.dark .task-calendar-wrap :deep(.fc-col-header-cell),
html.dark .task-calendar-wrap :deep(.fc-timegrid-axis),
html.dark .task-calendar-wrap :deep(.fc-scrollgrid),
html.dark .task-calendar-wrap :deep(.fc-scrollgrid-section > *),
body.dark .task-calendar-wrap :deep(.fc-col-header-cell),
body.dark .task-calendar-wrap :deep(.fc-timegrid-axis),
.dark .task-calendar-wrap :deep(.fc-col-header-cell),
.dark .task-calendar-wrap :deep(.fc-timegrid-axis) {
  background: var(--el-bg-color, #141414);
  border-color: #3d4a5c;
}

html.dark .task-calendar-wrap :deep(.fc-timegrid-slot),
body.dark .task-calendar-wrap :deep(.fc-timegrid-slot),
.dark .task-calendar-wrap :deep(.fc-timegrid-slot) {
  border-top-color: #3d4a5c;
}

html.dark .task-calendar-wrap :deep(.fc-timegrid-slot-minor),
body.dark .task-calendar-wrap :deep(.fc-timegrid-slot-minor),
.dark .task-calendar-wrap :deep(.fc-timegrid-slot-minor) {
  border-top-color: #2a3340;
}

/* 时间格占用状态：有任务 → 浅灰；同一时间格已排满 5 个 → 斜杠锁定 */
/* 时间格底色是纯装饰，必须让点击穿透，否则会挡住点格选时间/双击新建 */
.task-calendar-wrap :deep(.fc-timegrid-col-bg) {
  pointer-events: none;
}

.task-calendar-wrap :deep(.fc-bg-event.slot-bg-occupied),
.task-calendar-wrap :deep(.fc-bg-event.slot-bg-locked) {
  pointer-events: none;
}

.task-calendar-wrap :deep(.fc-bg-event.slot-bg-occupied) {
  background-color: #eef1f5;
  opacity: 1;
}

.task-calendar-wrap :deep(.fc-bg-event.slot-bg-locked) {
  background-image: repeating-linear-gradient(
    -45deg,
    rgb(0 0 0 / 7%) 0 6px,
    transparent 6px 12px
  );
}

html.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-occupied),
body.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-occupied),
.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-occupied) {
  background-color: rgb(255 255 255 / 8%);
  opacity: 1;
}

html.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-locked),
body.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-locked),
.dark .task-calendar-wrap :deep(.fc-bg-event.slot-bg-locked) {
  background-image: repeating-linear-gradient(
    -45deg,
    rgb(255 255 255 / 10%) 0 6px,
    transparent 6px 12px
  );
  opacity: 1;
}

html.dark .task-calendar-wrap :deep(.fc-timegrid-col),
html.dark .task-calendar-wrap :deep(.fc-timegrid-divider),
html.dark .task-calendar-wrap :deep(.fc-daygrid-day),
body.dark .task-calendar-wrap :deep(.fc-timegrid-col),
.dark .task-calendar-wrap :deep(.fc-timegrid-col) {
  border-color: #3d4a5c;
}

html.dark .task-calendar-wrap :deep(.fc-scrollgrid td),
html.dark .task-calendar-wrap :deep(.fc-scrollgrid th),
body.dark .task-calendar-wrap :deep(.fc-scrollgrid td),
body.dark .task-calendar-wrap :deep(.fc-scrollgrid th),
.dark .task-calendar-wrap :deep(.fc-scrollgrid td),
.dark .task-calendar-wrap :deep(.fc-scrollgrid th) {
  border-color: #3d4a5c;
}

html.dark .task-calendar-wrap :deep(.fc-timegrid-now-indicator-line),
body.dark .task-calendar-wrap :deep(.fc-timegrid-now-indicator-line),
.dark .task-calendar-wrap :deep(.fc-timegrid-now-indicator-line) {
  border-color: rgb(245 108 108 / 55%);
}

html.dark .task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box b),
html.dark .task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box i),
body.dark .task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box b),
.dark .task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box b) {
  color: rgb(255 255 255 / 78%) !important;
}

:deep(.fc .fc-button) {
  height: 32px;
  border-radius: 2px;
  font-size: 14px;
  line-height: 1;
}

:deep(.fc .fc-toolbar.fc-header-toolbar) {
  margin-bottom: 10px;
}

/* 批量删除：被选中的日程高亮 */
.task-calendar-wrap :deep(.fc-event.is-selected) {
  outline: 2px solid var(--el-color-primary, #409eff) !important;
  outline-offset: 1px;
  filter: brightness(1.05);
}

:deep(.fc .fc-toolbar-title) {
  color: var(--el-text-color-primary);
}

.arg-box {
  width: 100%;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  /* 默认：月视图等浅色块上仍用主题色字；时间轴视图见下方覆盖为白字 */
  color: var(--el-color-primary, #409eff) !important;
}

.arg-box .sign {
  margin-right: 5px;
  font-size: 10px;
  color: #00ffff !important;
}

/* 日历块上的 APP 图标 */
/* 框选的矩形（拖拽时显示） */
.task-calendar-wrap .fc-marquee {
  position: absolute;
  z-index: 30;
  pointer-events: none;
  border: 1px dashed var(--el-color-primary, #409eff);
  border-radius: 2px;
  background: color-mix(
    in srgb,
    var(--el-color-primary, #409eff) 12%,
    transparent
  );
}

/* 点选 mirror：主题色实心条 + 白字时间，滚动时仍贴在时间格上 */
.task-calendar-wrap :deep(.fc-event-mirror) {
  background: var(--el-color-primary, #409eff) !important;
  border-color: var(--el-color-primary, #409eff) !important;
}

.task-calendar-wrap :deep(.fc-event-mirror .arg-box),
.task-calendar-wrap :deep(.fc-event-mirror .arg-box b) {
  color: #fff !important;
}

.task-calendar-wrap :deep(.fc-app-logo) {
  display: inline-block;
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  margin-right: 5px;
  object-fit: contain;
  vertical-align: -2px;
  border-radius: 3px;
}

/* 时间轴块：左边 logo 垂直居中，右边两行（行1 任务类型、行2 任务标题） */
.task-calendar-wrap :deep(.fc-timegrid-event .arg-box) {
  display: flex;
  align-items: center;
  gap: 2px;
  width: 100%;
  font-size: 11px;
  line-height: 1.2;
}

.task-calendar-wrap :deep(.fc-timegrid-event .fc-text) {
  display: flex;
  flex: 1;
  flex-direction: column;
  justify-content: center;
  min-width: 0;
}

.task-calendar-wrap :deep(.fc-timegrid-event .fc-line) {
  display: block;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.task-calendar-wrap :deep(.fc-timegrid-event .fc-line--type) {
  font-size: 11px;
  opacity: 0.95;
}

.task-calendar-wrap :deep(.fc-timegrid-event .fc-line--title) {
  font-size: 12px;
  font-weight: 600;
}

/* 时间轴行加高：一个时间格（10 分钟）= 2.6em ≈ 42px */
.task-calendar-wrap :deep(.fc-timegrid-slot) {
  height: 2.6em;
}

/* 块高度按真实时长走：10 分钟占满一格（42px），5 分钟就是半格（21px），不强制撑高 */
.task-calendar-wrap :deep(.fc-timegrid-event .fc-event-main) {
  height: 100%;
  overflow: hidden;
}

.task-calendar-wrap :deep(.fc-timegrid-event .arg-box),
.task-calendar-wrap :deep(.fc-timegrid-event .arg-box b),
.task-calendar-wrap :deep(.fc-timegrid-event .arg-box i:not(.sign)),
.task-calendar-wrap :deep(.fc-timegrid-event .arg-box .fc-line) {
  color: #fff !important;
}

/* 时间轴视图的日程块内边距收紧，文字垂直居中 */
.task-calendar-wrap :deep(.fc-timegrid-event .fc-event-main) {
  display: flex;
  align-items: center;
  padding: 0 2px;
}

.arg-box b {
  margin-right: 4px;
}

/* 任务类型（块上「任务 + 名称」里的「任务」） */
/* 任务类型：跟在日程名称后面的括号，如「以后还会（养号）」 */
.arg-box .fc-task-type {
  opacity: 0.85;
}

.task-calendar-wrap :deep(.fc-timegrid-event .arg-box .fc-task-type) {
  color: #fff !important;
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box .fc-task-type) {
  color: #20486f !important;
}

html.dark
  .task-calendar-wrap
  :deep(.fc-dayGridMonth-view .arg-box .fc-task-type) {
  color: rgb(255 255 255 / 78%) !important;
}

/* 月视图：列表色块透明；时间/标题深蓝 + 标题斜体；+more 用 FC 变量去掉灰底并压低字色（对齐 social_media_web 示意） */
.task-calendar-wrap :deep(.fc-dayGridMonth-view) {
  --fc-more-link-bg-color: transparent;
  /* 与当月「几日」同色系的蓝，略浅一档以区分正文日程 */
  --fc-more-link-text-color: var(--el-color-primary, #409eff);
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .fc-daygrid-event) {
  background-color: transparent !important;
  border-width: 0 !important;
  margin-top: 1px;
}

.task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-daygrid-event .fc-event-main) {
  padding-left: 2px;
  padding-right: 2px;
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box b) {
  color: var(--el-color-primary, #409eff) !important;
  font-weight: 700;
}

.task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box i) {
  font-style: italic;
  color: var(--el-color-primary, #409eff) !important;
}

.task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-more-link.fc-daygrid-more-link) {
  /* font-weight: 500; */
  color: var(--el-color-primary, #409eff) !important;
}

html.dark
  .task-calendar-wrap
  :deep(.fc-dayGridMonth-view .fc-more-link.fc-daygrid-more-link) {
  color: var(--el-color-primary-light-3) !important;
}

html.dark .task-calendar-wrap :deep(.fc-dayGridMonth-view .arg-box b) {
  font-weight: 600;
}

html.dark .task-calendar-wrap .arg-box .sign,
body.dark .task-calendar-wrap .arg-box .sign,
.dark .task-calendar-wrap .arg-box .sign {
  color: #5ec4c4 !important;
}

.task-calendar-wrap :deep(.fc-more-popover .fc-popover-body) {
  max-height: 150px;
  overflow: hidden auto;
}

.custom-contextmenu {
  position: fixed;
  z-index: 10050;
  background-color: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  box-shadow: var(--el-box-shadow-light, 0 6px 16px rgb(0 0 0 / 18%));
}

.custom-contextmenu ul {
  margin: 0;
  padding: 4px 0;
  list-style: none;
}

.custom-contextmenu li {
  width: 120px;
  padding: 6px 12px;
  font-size: 14px;
  color: var(--el-text-color-primary);
  cursor: pointer;
}

.custom-contextmenu li:hover {
  color: #fff;
  background: var(--el-color-primary);
}

/* 「跳转任务管理」和其它菜单项样式保持一致，不做特殊处理 */

.custom-contextmenu li.disable {
  color: var(--el-text-color-disabled);
  cursor: not-allowed;
}

.custom-contextmenu li.disable:hover {
  color: var(--el-text-color-disabled);
  background: var(--el-fill-color-light);
}
</style>

<style lang="less">
/* el-tooltip 挂载到 body，popper-class 须单独写样式 */
.task-fc-event-tooltip-popper.el-popper {
  max-width: min(320px, 90vw);
}

.task-fc-event-tooltip-popper .fc-event-tooltip {
  font-size: 12px;
  line-height: 1.45;
  padding: 2px 0;
}

.task-fc-event-tooltip-popper .fc-event-tooltip__row {
  align-items: flex-start;
  display: flex;
  gap: 8px;
  margin-bottom: 6px;
}

.task-fc-event-tooltip-popper .fc-event-tooltip__row:last-child {
  margin-bottom: 0;
}

.task-fc-event-tooltip-popper .fc-event-tooltip__label {
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}

.task-fc-event-tooltip-popper .fc-event-tooltip__value {
  flex: 1;
  min-width: 0;
  word-break: break-word;
}
</style>
