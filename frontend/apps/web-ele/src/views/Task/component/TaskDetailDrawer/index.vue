<script lang="ts" setup>
import type { TaskLogRow, TaskRow } from '../../task-table-config';

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

import { $t } from '@vben/locales';

import { Close } from '@element-plus/icons-vue';
import dayjs from 'dayjs';
import { ElDrawer } from 'element-plus';

import { getTaskLogPageApi } from '#/api';
import { summarizeAiTask } from '#/api/core/ai-bot';
import AiSolveButton from '#/components/AiSolve/AiSolveButton.vue';
import {
  getRecordingSettings,
} from '#/api/core/recording-settings';
import { listTaskRecordings, type TaskRecording } from '#/api/core/task-recording';
import { renderMarkdown } from '#/components/AiBot/markdown';
import { formatProcessUrl } from '#/utils/asset-url';

import {
  canTaskLogExecuteNow,
  isTaskLogFailed,
  isTaskLogRunning,
  resolveTaskLogStatusKey,
} from '../../task-log-nav';
import { failureText } from '../../task-failure';
import FilePreview from './FilePreview.vue';

const props = withDefaults(
  defineProps<{
    /** 抽屉模式传 true/false；任务详情页内嵌时不传 */
    modelValue?: boolean;
    task: null | TaskRow;
  }>(),
  // 关键：Boolean prop 缺省时 Vue 会默认成 false；显式 undefined 才能区分「未传 = 页面内嵌」和「传了 false = 关闭抽屉」
  { modelValue: undefined },
);

const emit = defineEmits<{
  editSchedule: [row: TaskLogRow];
  executeNow: [row: TaskLogRow];
  'update:modelValue': [value: boolean];
  viewLog: [row: TaskLogRow];
}>();

type DocItem = NonNullable<TaskLogRow['taskDocuments']>[number];
type PicItem = NonNullable<TaskLogRow['taskPics']>[number];
type DeviceFilter = 'ALL' | 'FAIL' | 'SUCCESS' | 'WAIT';

/** 单页拉取条数；一次任务最多加载这么多条设备明细，避免超长列表卡顿 */
const LOG_FETCH_SIZE = 500;
const LOG_FETCH_MAX = 2000;

/** 存在未结束设备时的刷新间隔 */
const REFRESH_INTERVAL = 5000;

/** 传入 modelValue 时按抽屉渲染；未传时作为任务详情页正文直接平铺 */
const drawerMode = computed(() => props.modelValue !== undefined);
const visible = computed({
  get: () => props.modelValue ?? true,
  set: (value) => emit('update:modelValue', value),
});
const wrapperComponent = computed(() => (drawerMode.value ? ElDrawer : 'div'));
const wrapperProps = computed(() =>
  drawerMode.value
    ? {
        modelValue: visible.value,
        'onUpdate:modelValue': (value: boolean) => (visible.value = value),
        closeOnPressEscape: !previewVisible.value,
        withHeader: false,
        class: 'task-detail-drawer',
        size: '1080px',
      }
    : { class: 'tdd-page' },
);

const activeTab = ref<'info' | 'logs' | 'recordings'>('logs');
const loading = ref(false);
const logs = ref<TaskLogRow[]>([]);
/** 用日志 id 保持选中设备，轮询刷新后顺序变化也不会错位 */
const selectedId = ref('');
const deviceFilter = ref<DeviceFilter>('ALL');
const deviceKeyword = ref('');

/** 文档预览弹窗 */
const previewVisible = ref(false);
const previewDocument = ref<DocItem | null>(null);

let refreshTimer: null | ReturnType<typeof setInterval> = null;
/** 防止上一轮刷新未返回时重复发起请求 */
let refreshing = false;

function statusKey(row: Partial<TaskLogRow>) {
  return resolveTaskLogStatusKey(row);
}

function statusClass(row: Partial<TaskLogRow>) {
  const key = statusKey(row);
  return key ? `tdd-status--${key.toLowerCase()}` : '';
}

function taskStatusClass(task: null | TaskRow) {
  if (!task) return '';
  const key = resolveTaskLogStatusKey(task as Partial<TaskLogRow>);
  return key ? `tdd-status--${key.toLowerCase()}` : '';
}

const stats = computed(() => {
  const total = logs.value.length;
  let success = 0;
  let fail = 0;
  let pending = 0;
  logs.value.forEach((row) => {
    const key = statusKey(row);
    if (key === 'SUCCESS') {
      success += 1;
    } else if (key === 'FAIL') {
      fail += 1;
    } else if (['BE_EXECUTED', 'IN_EXECUTION', 'IN_QUEUE'].includes(key)) {
      pending += 1;
    }
  });
  return {
    total,
    success,
    fail,
    pending,
    rate: total > 0 ? Math.round((success / total) * 100) : 0,
  };
});

function formatTaskPayload(value: unknown) {
  if (value === null || value === undefined || value === '') return '';
  if (typeof value === 'string') return value;
  try {
    return JSON.stringify(value, null, 2).slice(0, 4000);
  } catch {
    return String(value);
  }
}

/** 任务级参数/结果可能来自不同历史字段，统一兼容展示。 */
const taskParamsText = computed(() => {
  const task = props.task as any;
  const log = logs.value[0] as any;
  return formatTaskPayload(
    task?.taskParams ??
      task?.params ??
      task?.taskContent ??
      task?.content ??
      log?.taskParams ??
      log?.params ??
      log?.taskContent,
  );
});

const taskResultText = computed(() => {
  const task = props.task as any;
  const log = logs.value[0] as any;
  return formatTaskPayload(
    task?.taskResult ??
      task?.resultData ??
      task?.result ??
      task?.output ??
      log?.taskResult ??
      log?.resultData ??
      log?.result,
  );
});

const filteredLogs = computed(() => {
  const keyword = deviceKeyword.value.trim().toLowerCase();
  return logs.value.filter((item) => {
    const key = statusKey(item);
    const matchStatus = (() => {
      if (deviceFilter.value === 'ALL') return true;
      if (deviceFilter.value === 'WAIT') {
        return ['BE_EXECUTED', 'IN_EXECUTION', 'IN_QUEUE'].includes(key);
      }
      return key === deviceFilter.value;
    })();
    const matchKeyword =
      !keyword ||
      `${item.deviceIp || ''} ${item.deviceAliases || ''}`
        .toLowerCase()
        .includes(keyword);
    return matchStatus && matchKeyword;
  });
});

const activeLog = computed(() => {
  return (
    filteredLogs.value.find((item) => String(item.id) === selectedId.value) ||
    null
  );
});

const activeTaskPics = computed(() =>
  (activeLog.value?.taskPics ?? []).flatMap((item, index) => {
    const url = formatProcessUrl(item.file);
    if (!url) return [];
    // 上传接口将 OSS 对象名写入 fileOriginalName，原始展示名写入 fileName。
    const name = item.fileName?.trim() ?? '';
    const prefix = /^IMG[_-](\d+)[_-]?/i.exec(name);
    const caption = name
      .slice(prefix?.[0].length ?? 0)
      .replace(/\.[a-z\d]+$/i, '')
      .replace(/image定位/gi, '图片定位')
      .replaceAll('_', ' ')
      .trim();
    const position = Number(prefix?.[1]) || index + 1;
    const label = $t('task.screenshotPosition', { position });
    return [{ url, position, label: caption ? `${label} · ${caption}` : label }];
  }).sort((left, right) => left.position - right.position),
);
const activeTaskPicUrls = computed(() => activeTaskPics.value.map(({ url }) => url));
const activeTaskDocuments = computed(
  () => activeLog.value?.taskDocuments || [],
);
const activeResultDocuments = computed(
  () => activeLog.value?.resultDocuments || [],
);
const activeAiRecords = computed(() =>
  activeLog.value ? aiRecordsOf(activeLog.value) : [],
);
const activeAiPhotos = computed(() =>
  activeAiRecords.value.flatMap((record) => aiPhotosOf(record)),
);
const activeKeyResults = computed(() =>
  parseKeyResult(activeLog.value?.taskJsonContents),
);

const deviceFilterOptions = computed(() => [
  { label: $t('task.statusAll'), value: 'ALL' as const },
  { label: $t('task.successCount'), value: 'SUCCESS' as const },
  { label: $t('task.failCount'), value: 'FAIL' as const },
  { label: $t('task.statusWait'), value: 'WAIT' as const },
]);

function aiPhotoUrlList(pics: PicItem[]) {
  return pics.map((item) => formatProcessUrl(item.file));
}

type AiRecord = {
  aiLog?: null | string;
  aiPhotos?: NonNullable<TaskLogRow['aiPhotos']>;
  createTime?: null | string;
};

/**
 * 一次任务可能多次上送 AI 诊断：优先读 aiLogRecords（老 → 新），
 * 历史数据没有该字段时回退到 aiLog / aiPhotos。
 */
function aiRecordsOf(row: Partial<TaskLogRow>): AiRecord[] {
  let list: AiRecord[] = (row.aiLogRecords || []).filter(
    (item) =>
      (item.aiLog && String(item.aiLog).trim().length > 0) ||
      (item.aiPhotos?.length ?? 0) > 0,
  );
  if (list.length === 0 && (row.aiLog || (row.aiPhotos?.length ?? 0) > 0)) {
    list = [{ aiLog: row.aiLog, aiPhotos: row.aiPhotos, createTime: null }];
  }
  return list;
}

function aiPhotosOf(record: AiRecord) {
  return (record.aiPhotos || []).filter((item) => !!item?.file);
}

function aiRecordTime(record: AiRecord) {
  if (!record.createTime) return '';
  const time = dayjs(record.createTime);
  return time.isValid()
    ? time.format('MM-DD HH:mm:ss')
    : String(record.createTime);
}

type KeyResultField = {
  key: string;
  label: string;
  order?: number;
  type?: string;
};
type KeyResultRecord = Record<string, unknown>;
type KeyResultTable = {
  fields: KeyResultField[];
  records: KeyResultRecord[];
};

/**
 * 解析关键结果数据源 taskJsonContents。
 * 兼容 JSON 字符串、字符串数组、对象等形态，结构为 { fields, records }。
 */
function parseKeyResult(raw: unknown): KeyResultTable | null {
  const list = Array.isArray(raw) ? raw : [raw];
  const fields = new Map<string, KeyResultField>();
  const records: KeyResultRecord[] = [];

  list.forEach((item) => {
    let value = item;
    if (typeof value === 'string') {
      const text = value.trim();
      if (!text) return;
      try {
        value = JSON.parse(text);
      } catch {
        return;
      }
    }
    if (!value || typeof value !== 'object') return;

    const payload = value as { fields?: unknown; records?: unknown };
    if (Array.isArray(payload.fields)) {
      payload.fields.forEach((field, index) => {
        if (!field || typeof field !== 'object') return;
        const config = field as KeyResultField;
        if (!config.key || fields.has(config.key)) return;
        const order = Number(config.order);
        fields.set(config.key, {
          ...config,
          order: Number.isFinite(order) ? order : index,
        });
      });
    }
    if (Array.isArray(payload.records)) {
      payload.records.forEach((record) => {
        if (record && typeof record === 'object') {
          records.push(record as KeyResultRecord);
        }
      });
    }
  });

  if (fields.size === 0) return null;
  return {
    fields: [...fields.values()].sort(
      (a, b) => (a.order ?? 0) - (b.order ?? 0),
    ),
    records,
  };
}

/**
 * 后端文本可能包含真实换行、字面量 \n / \r\n 或 <br /> 等换行标识，
 * 统一转换成真实换行符，配合 pre-wrap 展示换行效果。
 */
function normalizeLineBreaks(value: unknown): string {
  if (value === null || value === undefined || value === '') return '-';
  return String(value)
    .replaceAll(/<br\s*\/?>/gi, '\n')
    .replaceAll(/\\r\\n|\\r|\\n/g, '\n')
    .replaceAll(/\r\n?/g, '\n');
}

/** 关键结果单元格展示：时间格式化、附件取地址、对象降级为文本 */
function keyResultText(value: unknown, type?: string): string {
  if (value === null || value === undefined || value === '') return '-';
  if (Array.isArray(value)) {
    return value.map((item) => keyResultText(item, type)).join(', ');
  }
  if (typeof value === 'object') {
    const file = value as Record<string, unknown>;
    return normalizeLineBreaks(file.url || file.file || file.fileName || '-');
  }
  if (type === 'date' || type === 'datetime') {
    const numeric = typeof value === 'number' || /^\d+$/.test(String(value));
    const time = dayjs(numeric ? Number(value) : String(value));
    if (time.isValid()) {
      return time.format(
        type === 'date' ? 'YYYY-MM-DD' : 'YYYY-MM-DD HH:mm:ss',
      );
    }
  }
  return normalizeLineBreaks(value);
}

type MediaKind = 'audio' | 'file' | 'image' | 'video';
type MediaItem = { kind: MediaKind; name: string; url: string };

const MEDIA_EXT: Array<[Exclude<MediaKind, 'file'>, RegExp]> = [
  ['image', /\.(?:avif|bmp|gif|jpe?g|png|svg|webp)$/i],
  ['video', /\.(?:avi|m4v|mkv|mov|mp4|ogv|webm)$/i],
  ['audio', /\.(?:aac|flac|m4a|mp3|oga|wav)$/i],
];

function mediaKindOf(url: string, type?: string, name = ''): MediaKind {
  if (type === 'audio' || type === 'image' || type === 'video') return type;
  if (url.startsWith('data:image/')) return 'image';
  if (url.startsWith('data:video/')) return 'video';
  if (url.startsWith('data:audio/')) return 'audio';
  // 部分 OSS 地址没有扩展名，从原始文件名兜底判断
  const paths = [url, name].map((item) => item.split(/[?#]/)[0] || '');
  for (const path of paths) {
    for (const [kind, reg] of MEDIA_EXT) {
      if (reg.test(path)) return kind;
    }
  }
  return 'file';
}

/** 浏览器可直接访问的地址（http/https/data/blob 或应用相对路径） */
function isOpenableUrl(url: string) {
  return /^(?:https?:\/\/|data:|blob:|\/)/i.test(url);
}

/**
 * 提取关键结果单元格里的附件（图片 / 视频 / 音频 / 普通文件）。
 * 支持字符串、附件对象及数组；本地磁盘路径浏览器无法访问，降级为文本。
 */
function keyResultMedia(value: unknown, type?: string): MediaItem[] {
  if (value === null || value === undefined || value === '') return [];
  const list = Array.isArray(value) ? value : [value];
  const isAttachment =
    type === 'attachment' ||
    type === 'audio' ||
    type === 'file' ||
    type === 'image' ||
    type === 'video';
  const hasObject = list.some(
    (item) => item !== null && typeof item === 'object',
  );
  if (!isAttachment && !hasObject) return [];

  const items: MediaItem[] = [];
  list.forEach((item) => {
    let hint = '';
    let name = '';
    let raw = '';
    let itemType = type;
    if (typeof item === 'string') {
      const text = item.trim();
      // 附件可能被序列化成 JSON 字符串，先尝试解析
      if (text.startsWith('{') || text.startsWith('[')) {
        try {
          items.push(...keyResultMedia(JSON.parse(text), type));
          return;
        } catch {
          // 非合法 JSON，按普通字符串处理
        }
      }
      raw = text;
    } else if (item && typeof item === 'object') {
      const file = item as Record<string, unknown>;
      raw = String(file.url || file.file || '');
      hint = String(file.file || '');
      name = String(file.fileName || file.name || file.fileOriginalName || '');
      itemType = String(file.type || type || '');
    }
    // 本地磁盘路径 / 非可访问地址浏览器无法打开
    if (!raw || /^[a-z]:[\\/]/i.test(raw) || raw.startsWith('file:')) return;
    const kind = mediaKindOf(raw, itemType, name || hint);
    // 普通文件必须是可直接访问的地址，避免点击打开无效窗口
    if (kind === 'file' && !isOpenableUrl(raw)) return;
    items.push({
      kind,
      name: name || raw.split('/').pop() || raw,
      url: formatProcessUrl(raw) || raw,
    });
  });
  return items;
}

/** 当前单元格内所有可预览图片，供 el-image 组图预览使用 */
function keyResultImages(value: unknown, type?: string) {
  return keyResultMedia(value, type)
    .filter((item) => item.kind === 'image')
    .map((item) => item.url);
}

/** 执行耗时展示为 mm:ss，跨语言无需额外文案 */
function formatDuration(row: Partial<TaskLogRow>) {
  if (!row.startTime || !row.endTime) return '-';
  const start = dayjs(row.startTime);
  const end = dayjs(row.endTime);
  if (!start.isValid() || !end.isValid()) return '-';
  const seconds = end.diff(start, 'second');
  if (seconds <= 0) return '-';
  const minute = String(Math.floor(seconds / 60)).padStart(2, '0');
  const second = String(seconds % 60).padStart(2, '0');
  return `${minute}:${second}`;
}

/** 清理文档预览状态，避免抽屉关闭后残留（含 Markdown 预览） */
function resetPreviewState() {
  previewVisible.value = false;
  previewDocument.value = null;
}

/** 文档点击后先预览，预览弹窗内再提供下载 */
function openPreview(item: DocItem) {
  previewDocument.value = item;
  previewVisible.value = true;
}

/** 关键结果中的普通文件也走预览弹窗，避免直接新开无效窗口 */
function openKeyResultFile(media: MediaItem) {
  previewDocument.value = { file: media.url, fileName: media.name };
  previewVisible.value = true;
}

async function fetchAllLogs(taskId: number | string) {
  const all: TaskLogRow[] = [];
  let current = 1;
  let total = 0;
  do {
    const response: any = await getTaskLogPageApi({
      current,
      size: LOG_FETCH_SIZE,
      systemTaskId: taskId as any,
    });
    const payload = response?.data || response || {};
    const records: TaskLogRow[] = payload.records || [];
    total = Number(payload.total) || all.length + records.length;
    all.push(...records);
    if (records.length === 0) break;
    current += 1;
  } while (all.length < total && all.length < LOG_FETCH_MAX);
  return all;
}

/** 选中项不在当前筛选结果中时，优先落到第一台失败设备 */
function ensureSelection() {
  const list = filteredLogs.value;
  if (list.length === 0) return;
  if (list.some((item) => String(item.id) === selectedId.value)) return;
  const firstFail = list.find((item) => statusKey(item) === 'FAIL');
  selectedId.value = String((firstFail || list[0]!).id);
}

/** 任意设备处于待执行 / 排队中 / 执行中时都需要继续刷新 */
function hasRunningLogs() {
  return logs.value.some((item) => isTaskLogRunning(item));
}

function stopAutoRefresh() {
  if (refreshTimer) {
    clearInterval(refreshTimer);
    refreshTimer = null;
  }
}

function startAutoRefresh() {
  stopAutoRefresh();
  if (!hasRunningLogs()) return;
  refreshTimer = setInterval(() => void refreshLogs(), REFRESH_INTERVAL);
}

/** 轮询刷新设备状态；全部结束态后立即停止，避免无效请求 */
async function refreshLogs() {
  if (refreshing || !props.task?.id) return;
  refreshing = true;
  try {
    logs.value = await fetchAllLogs(props.task.id);
    ensureSelection();
    // 录屏在任务结束后才落库：正在看录屏页签或还没有录像时，跟着轮询一起刷新
    if (activeTab.value === 'recordings' || recordings.value.length === 0) {
      void loadRecordings();
    }
    if (!hasRunningLogs()) {
      stopAutoRefresh();
      // 任务刚结束：稍等一会儿再拉一次，接住 finish 之后才保存的录像
      setTimeout(() => {
        if ((drawerMode.value ? props.modelValue : true) && recordings.value.length === 0) {
          void loadRecordings();
        }
      }, 2000);
    }
  } catch {
    // 单次刷新失败保留现有数据，等待下一轮
  } finally {
    refreshing = false;
  }
}

async function loadData() {
  if (!props.task?.id) {
    logs.value = [];
    stopAutoRefresh();
    return;
  }
  loading.value = true;
  logs.value = [];
  try {
    logs.value = await fetchAllLogs(props.task.id);
    ensureSelection();
    // 请求期间抽屉可能已关闭：此时不能再启动轮询
    if (!drawerMode.value || props.modelValue) {
      startAutoRefresh();
    }
  } finally {
    loading.value = false;
  }
}

function selectDevice(item: TaskLogRow) {
  selectedId.value = String(item.id);
}

// ---------------- 任务执行录屏 ----------------
const recordings = ref<TaskRecording[]>([]);
const recordingsLoading = ref(false);
/** 当前保留天数（高性能设置里可改），用于页签上的「N 天后自动删除」提示 */
const recordingRetentionDays = ref(7);

async function loadRecordings() {
  if (!props.task?.id) {
    recordings.value = [];
    return;
  }
  recordingsLoading.value = true;
  try {
    const [list, settings] = await Promise.all([
      listTaskRecordings(props.task.id),
      getRecordingSettings().catch(() => null),
    ]);
    recordings.value = list;
    if (settings?.retentionDays) {
      recordingRetentionDays.value = settings.retentionDays;
    }
  } catch {
    recordings.value = [];
  } finally {
    recordingsLoading.value = false;
  }
}

/** 录像文件大小 */
function formatSize(bytes: number) {
  if (!bytes || bytes <= 0) return '-';
  const mb = bytes / 1024 / 1024;
  if (mb >= 1) return `${mb.toFixed(mb >= 100 ? 0 : 1)} MB`;
  return `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

// ---------------- AI 任务结果解读 ----------------
const summaryVisible = ref(false);
const summaryLoading = ref(false);
const summaryText = ref('');
const summaryError = ref('');
const summaryHtml = computed(() =>
  summaryText.value ? renderMarkdown(summaryText.value) : '',
);

/** 打开「AI 解读」：后端取任务详情/日志让模型总结（同一任务只生成一次，重开抽屉会重新生成） */
async function openSummary() {
  if (!props.task?.id) return;
  summaryVisible.value = true;
  if (summaryText.value) return;
  summaryLoading.value = true;
  summaryError.value = '';
  try {
    summaryText.value = await summarizeAiTask(props.task.id);
  } catch {
    summaryError.value = $t('task.aiSummary.failed');
  } finally {
    summaryLoading.value = false;
  }
}

watch(activeTab, (tab) => {
  if (tab === 'recordings' && recordings.value.length === 0) {
    void loadRecordings();
  }
});

function setDeviceFilter(value: DeviceFilter) {
  deviceFilter.value = value;
}

/** 输入搜索词时自动把状态筛选重置为「全部」，避免搜不到结果 */
function onDeviceKeywordInput(value: string) {
  if (value.trim() && deviceFilter.value !== 'ALL') {
    deviceFilter.value = 'ALL';
  }
}

function onEditSchedule() {
  if (activeLog.value) emit('editSchedule', activeLog.value);
}

function onExecuteNow() {
  if (activeLog.value) emit('executeNow', activeLog.value);
}

function onViewLog() {
  if (activeLog.value) emit('viewLog', activeLog.value);
}

watch(filteredLogs, () => ensureSelection());

watch(
  () => props.modelValue,
  (value) => {
    if (!value) {
      // 抽屉关闭立即停止轮询，并清理文档预览层，避免下次打开残留
      stopAutoRefresh();
      resetPreviewState();
      return;
    }
    // 每次打开都重置，确保从干净状态展示任务详情
    resetPreviewState();
    activeTab.value = 'logs';
    deviceFilter.value = 'ALL';
    deviceKeyword.value = '';
    selectedId.value = '';
    recordings.value = [];
    summaryVisible.value = false;
    summaryText.value = '';
    summaryError.value = '';
    void loadData();
    void loadRecordings();
  },
);

onMounted(() => {
  if (!drawerMode.value) {
    void loadData();
    void loadRecordings();
  }
});

defineExpose({ refreshLogs });

onBeforeUnmount(stopAutoRefresh);
</script>

<template>
  <component :is="wrapperComponent" v-bind="wrapperProps">
    <div v-if="task" class="tdd">
      <div class="tdd-head">
        <div class="tdd-head__line">
          <h2 class="tdd-title">{{ task.title || '-' }}</h2>
          <span class="tdd-status" :class="taskStatusClass(task)">
            {{ task.taskStatus || '-' }}
          </span>
          <el-button
            class="tdd-ai"
            :loading="summaryLoading"
            text
            type="primary"
            @click="openSummary"
          >
            {{ $t('task.aiSummary.button') }}
          </el-button>
          <el-button
            v-if="drawerMode"
            class="tdd-close"
            text
            @click="visible = false"
          >
            <el-icon><Close /></el-icon>
          </el-button>
        </div>
        <div class="tdd-meta">
          <span>
            {{ $t('task.projectName') }}：<b>{{ task.projectName || '-' }}</b>
          </span>
          <span>
            {{ $t('task.appName') }}：<b>{{ task.appName || '-' }}</b>
          </span>
          <span>
            {{ $t('task.taskType') }}：<b>{{ task.taskType || '-' }}</b>
          </span>
          <span>
            {{ $t('task.createUserName') }}：<b>{{
              task.createUserName || '-'
            }}</b>
          </span>
          <span>
            {{ $t('task.createTime') }}：<b>{{ task.createTime || '-' }}</b>
          </span>
        </div>
      </div>

      <el-tabs v-model="activeTab" class="tdd-tabs">
        <el-tab-pane name="logs">
          <template #label>
            {{ $t('task.executionDetail') }}
            <span class="tdd-tab-count">{{ stats.total }}</span>
          </template>

          <div v-loading="loading" class="tdd-body tdd-body--fill">
            <div class="tdd-summary">
              <div class="tdd-sum-item">
                <div class="tdd-sum-key">{{ $t('task.deviceTotal') }}</div>
                <div class="tdd-sum-value">{{ stats.total }}</div>
              </div>
              <div class="tdd-sum-item">
                <div class="tdd-sum-key">{{ $t('task.successCount') }}</div>
                <div class="tdd-sum-value tdd-sum-value--success">
                  {{ stats.success }}
                </div>
              </div>
              <div class="tdd-sum-item">
                <div class="tdd-sum-key">{{ $t('task.failCount') }}</div>
                <div class="tdd-sum-value tdd-sum-value--fail">
                  {{ stats.fail }}
                </div>
              </div>
              <div class="tdd-sum-item">
                <div class="tdd-sum-key">{{ $t('task.pendingCount') }}</div>
                <div class="tdd-sum-value">{{ stats.pending }}</div>
              </div>
              <div class="tdd-sum-item">
                <div class="tdd-sum-key">{{ $t('task.successRate') }}</div>
                <div class="tdd-sum-value">{{ stats.rate }}%</div>
              </div>
            </div>

            <div v-if="logs.length === 0 && !loading" class="tdd-empty">
              {{ $t('task.noExecutionDetail') }}
            </div>

            <div v-else-if="logs.length > 0" class="tdd-split">
              <div class="tdd-device-list">
                <div class="tdd-device-head">
                  <el-input
                    v-model="deviceKeyword"
                    :placeholder="$t('task.searchDevicePlaceholder')"
                    clearable
                    size="small"
                    @input="onDeviceKeywordInput"
                  />
                  <div class="tdd-chips">
                    <button
                      v-for="option in deviceFilterOptions"
                      :key="option.value"
                      class="tdd-chip"
                      :class="{
                        'tdd-chip--active': deviceFilter === option.value,
                      }"
                      type="button"
                      @click="setDeviceFilter(option.value)"
                    >
                      {{ option.label }}
                    </button>
                  </div>
                </div>
                <div class="tdd-device-scroll">
                  <div
                    v-for="item in filteredLogs"
                    :key="item.id"
                    class="tdd-device-item"
                    :class="{
                      'tdd-device-item--active': String(item.id) === selectedId,
                    }"
                    @click="selectDevice(item)"
                  >
                    <div class="tdd-device-line">
                      <span class="tdd-device-ip">{{
                        item.deviceIp || '-'
                      }}</span>
                      <span class="tdd-status" :class="statusClass(item)">
                        {{ item.taskStatus || '-' }}
                      </span>
                    </div>
                    <div class="tdd-device-line tdd-device-sub">
                      <span
                        class="tdd-device-alias"
                        :title="item.deviceAliases"
                      >
                        {{ item.deviceAliases || '-' }}
                      </span>
                      <span>{{ formatDuration(item) }}</span>
                    </div>
                  </div>
                  <div v-if="filteredLogs.length === 0" class="tdd-empty">
                    {{ $t('task.noMatchedDevice') }}
                  </div>
                </div>
              </div>

              <div class="tdd-device-detail">
                <template v-if="activeLog">
                  <div class="tdd-detail-head">
                    <span class="tdd-device-ip">{{
                      activeLog.deviceIp || '-'
                    }}</span>
                    <span class="tdd-device-alias">
                      {{ activeLog.deviceAliases || '-' }}
                    </span>
                    <span class="tdd-status" :class="statusClass(activeLog)">
                      {{ activeLog.taskStatus || '-' }}
                    </span>
                  </div>

                  <div
                    v-if="isTaskLogFailed(activeLog) || statusKey(activeLog) === 'TIMEOUT'"
                    class="tdd-fail-banner"
                  >
                    {{ $t('task.failReason') }}：{{
                      normalizeLineBreaks(failureText({ ...activeLog, taskStatusEnum: statusKey(activeLog) }))
                    }}
                  </div>

                  <div class="tdd-kvs">
                    <div class="tdd-kv">
                      <div class="tdd-kv-key">{{ $t('task.startTime') }}</div>
                      <div class="tdd-kv-value">
                        {{ activeLog.startTime || '-' }}
                      </div>
                    </div>
                    <div class="tdd-kv">
                      <div class="tdd-kv-key">{{ $t('task.endTime') }}</div>
                      <div class="tdd-kv-value">
                        {{ activeLog.endTime || '-' }}
                      </div>
                    </div>
                    <div class="tdd-kv">
                      <div class="tdd-kv-key">{{ $t('task.duration') }}</div>
                      <div class="tdd-kv-value">
                        {{ formatDuration(activeLog) }}
                      </div>
                    </div>
                  </div>

                  <div class="tdd-section">
                    <div class="tdd-section-label">
                      {{ $t('task.taskPics') }}
                      <span class="tdd-pill">{{ activeTaskPics.length }}</span>
                    </div>
                    <div v-if="activeTaskPics.length > 0" class="tdd-thumbs">
                      <div
                        v-for="(item, index) in activeTaskPics"
                        :key="index"
                        class="tdd-thumb-group"
                      >
                        <el-image
                          class="tdd-thumb"
                          fit="cover"
                          preview-teleported
                          :initial-index="index"
                          :preview-src-list="activeTaskPicUrls"
                          :src="item.url"
                          :alt="item.label"
                        />
                        <span class="tdd-thumb-caption" :title="item.label">
                          {{ item.label }}
                        </span>
                      </div>
                    </div>
                    <span v-else class="tdd-muted">-</span>
                  </div>

                  <div
                    v-if="activeResultDocuments.length > 0"
                    class="tdd-section"
                  >
                    <div class="tdd-section-label">
                      {{ $t('task.resultDocuments') }}
                      <span class="tdd-pill">
                        {{ activeResultDocuments.length }}
                      </span>
                    </div>
                    <div class="tdd-docs">
                      <el-tooltip
                        v-for="(item, index) in activeResultDocuments"
                        :key="index"
                        :content="item.fileName || '-'"
                        placement="top"
                      >
                        <a
                          class="tdd-doc"
                          href="javascript:void(0)"
                          @click.prevent="openPreview(item)"
                        >
                          <span>{{ item.fileName || '-' }}</span>
                        </a>
                      </el-tooltip>
                    </div>
                  </div>

                  <div class="tdd-section">
                    <div class="tdd-section-label">
                      {{ $t('task.taskDocuments') }}
                      <span class="tdd-pill">
                        {{ activeTaskDocuments.length }}
                      </span>
                    </div>
                    <div v-if="activeTaskDocuments.length > 0" class="tdd-docs">
                      <el-tooltip
                        v-for="(item, index) in activeTaskDocuments"
                        :key="index"
                        :content="item.fileName || '-'"
                        placement="top"
                      >
                        <a
                          class="tdd-doc"
                          href="javascript:void(0)"
                          @click.prevent="openPreview(item)"
                        >
                          <span>{{ item.fileName || '-' }}</span>
                        </a>
                      </el-tooltip>
                    </div>
                    <span v-else class="tdd-muted">-</span>
                  </div>

                  <div v-if="activeKeyResults" class="tdd-section">
                    <div class="tdd-section-label">
                      {{ $t('task.keyResults') }}
                      <span class="tdd-pill">
                        {{ activeKeyResults.records.length }}
                      </span>
                    </div>
                    <el-table
                      v-if="activeKeyResults.records.length > 0"
                      border
                      class="tdd-result-table"
                      max-height="360"
                      :data="activeKeyResults.records"
                      size="small"
                    >
                      <el-table-column
                        v-for="field in activeKeyResults.fields"
                        :key="field.key"
                        min-width="120"
                        :label="field.label || field.key"
                      >
                        <template #default="{ row }">
                          <div
                            v-if="
                              keyResultMedia(row[field.key], field.type)
                                .length > 0
                            "
                            class="tdd-result-media"
                          >
                            <template
                              v-for="(media, mediaIndex) in keyResultMedia(
                                row[field.key],
                                field.type,
                              )"
                              :key="mediaIndex"
                            >
                              <el-image
                                v-if="media.kind === 'image'"
                                class="tdd-result-image"
                                fit="cover"
                                preview-teleported
                                :initial-index="
                                  keyResultImages(
                                    row[field.key],
                                    field.type,
                                  ).indexOf(media.url)
                                "
                                :preview-src-list="
                                  keyResultImages(row[field.key], field.type)
                                "
                                :src="media.url"
                              />
                              <video
                                v-else-if="media.kind === 'video'"
                                class="tdd-result-video"
                                controls
                                playsinline
                                preload="metadata"
                                :src="media.url"
                              ></video>
                              <audio
                                v-else-if="media.kind === 'audio'"
                                class="tdd-result-audio"
                                controls
                                preload="metadata"
                                :src="media.url"
                              ></audio>
                              <button
                                v-else
                                class="tdd-result-file"
                                type="button"
                                :title="media.name"
                                @click="openKeyResultFile(media)"
                              >
                                <span>{{ media.name }}</span>
                              </button>
                            </template>
                          </div>
                          <span v-else class="tdd-result-text">
                            {{ keyResultText(row[field.key], field.type) }}
                          </span>
                        </template>
                      </el-table-column>
                    </el-table>
                    <span v-else class="tdd-muted">-</span>
                  </div>

                  <div class="tdd-section">
                    <div class="tdd-section-label">{{ $t('task.aiLog') }}</div>
                    <div
                      v-if="activeAiRecords.length > 0"
                      class="tdd-ai-records"
                    >
                      <div
                        v-for="(record, index) in activeAiRecords"
                        :key="index"
                        class="tdd-ai-record"
                      >
                        <div class="tdd-ai-text">
                          <span class="tdd-ai-time">{{
                            aiRecordTime(record)
                          }}</span>
                          <span>{{ normalizeLineBreaks(record.aiLog) }}</span>
                        </div>
                      </div>
                    </div>
                    <div v-else class="tdd-ai-box">
                      {{ $t('task.noAiLog') }}
                    </div>
                  </div>

                  <div class="tdd-section">
                    <div class="tdd-section-label">
                      {{ $t('task.aiPhotos') }}
                      <span class="tdd-pill">{{ activeAiPhotos.length }}</span>
                    </div>
                    <div v-if="activeAiPhotos.length > 0" class="tdd-thumbs">
                      <el-image
                        v-for="(item, index) in activeAiPhotos"
                        :key="index"
                        class="tdd-thumb"
                        fit="cover"
                        preview-teleported
                        :initial-index="index"
                        :preview-src-list="aiPhotoUrlList(activeAiPhotos)"
                        :src="formatProcessUrl(item.file)"
                      />
                    </div>
                    <span v-else class="tdd-muted">-</span>
                  </div>

                  <div class="tdd-actions">
                    <el-button
                      v-if="isTaskLogFailed(activeLog)"
                      size="small"
                      @click="onEditSchedule"
                    >
                      {{ $t('task.editSchedule') }}
                    </el-button>
                    <el-button
                      v-if="canTaskLogExecuteNow(activeLog)"
                      size="small"
                      type="primary"
                      @click="onExecuteNow"
                    >
                      {{ $t('task.executeNow') }}
                    </el-button>
                    <el-button size="small" @click="onViewLog">
                      {{ $t('task.viewRunLog') }}
                    </el-button>
                  </div>
                </template>
                <div v-else class="tdd-empty">
                  {{ $t('task.selectDevice') }}
                </div>
              </div>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane name="info" :label="$t('task.taskInfo')">
          <div class="tdd-body">
            <div class="tdd-info">
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{
                  $t('task.createUserName')
                }}</span>
                <span class="tdd-info-value">
                  {{ task.createUserName || '-' }}
                </span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.projectName') }}</span>
                <span class="tdd-info-value">{{ task.projectName || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.rpaJobId') }}</span>
                <span class="tdd-info-value">{{ task.rpaJobId || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.appName') }}</span>
                <span class="tdd-info-value">{{ task.appName || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.taskType') }}</span>
                <span class="tdd-info-value">{{ task.taskType || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.taskName') }}</span>
                <span class="tdd-info-value">{{ task.title || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.group') }}</span>
                <span class="tdd-info-value">{{ task.cellGroup || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.status') }}</span>
                <span class="tdd-info-value">{{ task.taskStatus || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.deviceCount') }}</span>
                <span class="tdd-info-value">
                  {{ stats.total }}（{{ $t('task.successCount') }}
                  {{ stats.success }} / {{ $t('task.failCount') }}
                  {{ stats.fail }} / {{ $t('task.pendingCount') }}
                  {{ stats.pending }}）
                </span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.successRate') }}</span>
                <span class="tdd-info-value">{{ stats.rate }}%</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.createTime') }}</span>
                <span class="tdd-info-value">{{ task.createTime || '-' }}</span>
              </div>
              <div class="tdd-info-row">
                <span class="tdd-info-key">{{ $t('task.failReason') }}</span>
                <span class="tdd-info-value">
                  {{ task.failReason || '-' }}
                  <AiSolveButton
                    v-if="task.failReason"
                    :message="`任务执行失败：${task.failReason}`"
                    :params="{
                      taskId: task.id,
                      title: task.title,
                      failReason: task.failReason,
                      taskStatus: task.taskStatus,
                      deviceCount: stats.total,
                    }"
                    api-path="/social/task"
                    label="AI 解决"
                    module="任务执行"
                    style="margin-left: 8px"
                  />
                </span>
              </div>
              <div class="tdd-info-row tdd-info-row--block">
                <span class="tdd-info-key">{{ $t('task.taskParams') }}</span>
                <pre v-if="taskParamsText" class="tdd-info-pre">{{
                  taskParamsText
                }}</pre>
                <span v-else class="tdd-info-value">-</span>
              </div>
              <div class="tdd-info-row tdd-info-row--block">
                <span class="tdd-info-key">{{ $t('task.taskResult') }}</span>
                <pre v-if="taskResultText" class="tdd-info-pre">{{
                  taskResultText
                }}</pre>
                <span v-else class="tdd-info-value">-</span>
              </div>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane name="recordings">
          <template #label>
            {{ $t('task.recording.tab') }}
            <span class="tdd-tab-count">{{ recordings.length }}</span>
          </template>
          <div v-loading="recordingsLoading" class="tdd-body">
            <el-alert
              v-if="recordings.length > 0"
              :closable="false"
              class="tdd-recording-alert"
              show-icon
              type="info"
              :title="
                $t('task.recording.retentionHint', {
                  days: recordingRetentionDays,
                })
              "
            />
            <div v-if="recordings.length === 0 && !recordingsLoading" class="tdd-empty">
              {{ $t('task.recording.empty') }}
            </div>
            <div v-else class="tdd-recordings">
              <div
                v-for="item in recordings"
                :key="item.id"
                class="tdd-recording"
              >
                <div class="tdd-recording__head">
                  <span class="tdd-recording__device">{{ item.device }}</span>
                  <span class="tdd-recording__part">
                    {{ $t('task.recording.part', { n: item.partNo }) }}
                  </span>
                  <span class="tdd-recording__meta">
                    {{ item.createTime }} · {{ formatSize(item.bytes) }}
                  </span>
                  <span v-if="item.expireAt" class="tdd-recording__expire">
                    {{ $t('task.recording.expireHint', { time: item.expireAt }) }}
                  </span>
                </div>
                <video
                  v-if="item.url"
                  class="tdd-recording__video"
                  :src="item.url"
                  controls
                  preload="metadata"
                />
                <div v-else class="tdd-recording__meta">
                  {{ $t('task.recording.unavailable') }}
                </div>
              </div>
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>

      <FilePreview v-model="previewVisible" :document="previewDocument" />

      <el-dialog
        v-model="summaryVisible"
        append-to-body
        :title="$t('task.aiSummary.title')"
        width="720px"
      >
        <div v-loading="summaryLoading" class="tdd-ai-summary">
          <div v-if="summaryError" class="tdd-ai-summary-error">
            {{ summaryError }}
          </div>
          <div
            v-else-if="summaryHtml"
            class="tdd-ai-summary-body"
            v-html="summaryHtml"
          ></div>
          <div v-else-if="!summaryLoading" class="tdd-empty">
            {{ $t('task.aiSummary.empty') }}
          </div>
        </div>
      </el-dialog>
    </div>
  </component>
</template>

<style scoped>
:global(.task-detail-drawer) {
  max-width: 96vw;
}

:global(.task-detail-drawer .el-drawer__body) {
  padding: 0;
  overflow: hidden;
}

.tdd-page {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.tdd {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--el-bg-color);
}

.tdd-head {
  flex: 0 0 auto;
  padding: 14px 20px 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.tdd-head__line {
  display: flex;
  gap: 8px;
  align-items: center;
}

.tdd-title {
  margin: 0;
  overflow: hidden;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tdd-close {
  margin-left: auto;
  color: var(--el-text-color-secondary);
}

.tdd-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 20px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tdd-meta b {
  font-weight: 500;
  color: var(--el-text-color-regular);
}

.tdd-status {
  display: inline-flex;
  flex: 0 0 auto;
  gap: 5px;
  align-items: center;
  font-size: 12px;
  white-space: nowrap;
}

.tdd-status::before {
  width: 6px;
  height: 6px;
  content: '';
  background: currentcolor;
  border-radius: 50%;
}

.tdd-status--success {
  color: #16a34a;
}

.tdd-status--fail {
  color: #da1e28;
}

.tdd-status--cancel {
  color: var(--el-text-color-placeholder);
}

.tdd-status--in_execution {
  color: var(--el-color-primary);
}

.tdd-status--in_queue,
.tdd-status--be_executed {
  color: #d97706;
}

.tdd-status--timeout {
  color: #d97706;
}

.tdd-tabs {
  display: flex;
  flex: 1;
  flex-direction: column-reverse;
  min-height: 0;
}

.tdd-tabs :deep(.el-tabs__header) {
  flex: 0 0 auto;
  padding: 0 20px;
  margin: 0;
}

.tdd-tabs :deep(.el-tabs__content) {
  flex: 1;
  min-height: 0;
  overflow: hidden;
}

.tdd-tabs :deep(.el-tab-pane) {
  height: 100%;
}

.tdd-tab-count {
  margin-left: 3px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.tdd-body {
  height: 100%;
  padding: 12px 16px 24px;
  overflow-y: auto;
  background: var(--el-bg-color-page);
}

.tdd-body--fill {
  display: flex;
  flex-direction: column;
  gap: 10px;
  overflow: hidden;
}

.tdd-summary {
  display: grid;
  flex: 0 0 auto;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
}

.tdd-sum-item {
  padding: 8px 10px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.tdd-sum-key {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.tdd-sum-value {
  margin-top: 2px;
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.tdd-sum-value--success {
  color: #16a34a;
}

.tdd-sum-value--fail {
  color: #da1e28;
}

.tdd-split {
  display: flex;
  flex: 1;
  gap: 12px;
  min-height: 0;
}

.tdd-device-list {
  display: flex;
  flex: 0 0 292px;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.tdd-device-head {
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.tdd-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.tdd-chip {
  padding: 2px 8px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  cursor: pointer;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
}

.tdd-chip:hover {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary);
}

.tdd-chip--active {
  font-weight: 600;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.tdd-device-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.tdd-device-item {
  padding: 8px 10px;
  cursor: pointer;
  border-bottom: 1px solid var(--el-border-color-extra-light);
}

.tdd-device-item:hover {
  background: var(--el-fill-color-light);
}

.tdd-device-item--active {
  background: var(--el-color-primary-light-9);
  box-shadow: inset 2px 0 var(--el-color-primary);
}

.tdd-device-line {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}

.tdd-device-ip {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.tdd-device-sub {
  margin-top: 3px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.tdd-device-alias {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tdd-device-detail {
  flex: 1;
  min-width: 0;
  padding: 14px 16px;
  overflow-y: auto;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.tdd-detail-head {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  padding-bottom: 10px;
  margin-bottom: 10px;
  border-bottom: 1px dashed var(--el-border-color);
}

.tdd-fail-banner {
  padding: 8px 10px;
  margin-bottom: 10px;
  font-size: 12px;
  color: #b91c1c;
  white-space: pre-wrap;
  word-break: break-word;
  background: #fef2f2;
  border: 1px solid #fecaca;
  border-radius: 6px;
}

.tdd-kvs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px 14px;
  margin-bottom: 10px;
}

.tdd-kv-key {
  margin-bottom: 2px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.tdd-kv-value {
  font-size: 12px;
  color: var(--el-text-color-primary);
  word-break: break-all;
}

.tdd-section {
  margin-top: 12px;
}

.tdd-section-label {
  display: flex;
  gap: 6px;
  align-items: center;
  margin-bottom: 6px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.tdd-pill {
  padding: 1px 6px;
  font-size: 10px;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color);
  border-radius: 10px;
}

.tdd-thumbs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.tdd-thumb {
  width: 80px;
  height: 80px;
  overflow: hidden;
  cursor: zoom-in;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}

.tdd-thumb-group {
  display: grid;
  width: 80px;
  gap: 4px;
}

.tdd-thumb-caption {
  overflow: hidden;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tdd-thumb:hover {
  border-color: var(--el-color-primary);
}

.tdd-docs {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.tdd-doc {
  display: flex;
  gap: 6px;
  align-items: center;
  padding: 5px 8px;
  overflow: hidden;
  font-size: 12px;
  color: var(--el-color-primary);
  text-decoration: none;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.tdd-doc:hover {
  border-color: var(--el-color-primary);
}

.tdd-doc span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tdd-result-text {
  display: block;
  white-space: pre-wrap;
  word-break: break-word;
}

.tdd-result-table {
  width: 100%;
}

.tdd-result-table :deep(.el-table__header th) {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
}

.tdd-result-table :deep(.el-table__cell) {
  padding: 6px 0;
  font-size: 12px;
}

.tdd-result-media {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
}

.tdd-result-image {
  width: 56px;
  height: 56px;
  overflow: hidden;
  cursor: zoom-in;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}

.tdd-result-image:hover {
  border-color: var(--el-color-primary);
}

.tdd-result-video {
  display: block;
  width: 180px;
  max-width: 100%;
  height: 110px;
  object-fit: contain;
  background: #000;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
}

.tdd-result-audio {
  width: 220px;
  max-width: 100%;
  height: 32px;
}

.tdd-result-file {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  max-width: 180px;
  padding: 4px 8px;
  overflow: hidden;
  font-family: inherit;
  font-size: 12px;
  color: var(--el-color-primary);
  text-align: left;
  cursor: pointer;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.tdd-result-file:hover {
  border-color: var(--el-color-primary);
}

.tdd-result-file span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tdd-ai-records {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tdd-ai-record {
  padding-left: 8px;
  border-left: 2px solid var(--el-border-color-lighter);
}

.tdd-ai-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
}

.tdd-ai-time {
  font-size: 11px;
  color: var(--el-text-color-secondary);
  font-variant-numeric: tabular-nums;
}

.tdd-ai-box {
  padding: 8px 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.tdd-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding-top: 10px;
  margin-top: 12px;
  border-top: 1px dashed var(--el-border-color);
}

.tdd-info {
  padding: 4px 18px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.tdd-info-row {
  display: grid;
  grid-template-columns: 110px 1fr;
  gap: 12px;
  padding: 11px 0;
  font-size: 12px;
  border-bottom: 1px solid var(--el-border-color-extra-light);
}

.tdd-info-row:last-child {
  border-bottom: none;
}

.tdd-info-key {
  color: var(--el-text-color-secondary);
}

.tdd-info-value {
  color: var(--el-text-color-primary);
  word-break: break-all;
}

.tdd-info-row--block {
  align-items: start;
}

.tdd-info-pre {
  padding: 8px;
  margin: 0;
  overflow: auto;
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-all;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}

.tdd-empty {
  padding: 40px 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.tdd-muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tdd-recordings {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 4px 0 16px;
}

.tdd-recording-alert {
  margin-bottom: 12px;
}

.tdd-recording {
  padding: 10px 12px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
}

.tdd-recording__head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.tdd-recording__device {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.tdd-recording__part {
  padding: 0 6px;
  font-size: 12px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 4px;
}

.tdd-recording__meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.tdd-recording__expire {
  margin-left: auto;
  font-size: 12px;
  color: var(--el-color-warning);
}

.tdd-recording__video {
  width: 100%;
  max-height: 520px;
  background: #000;
  border-radius: 6px;
}

.tdd-ai {
  color: var(--el-color-primary);
}

.tdd-ai-summary {
  max-height: 60vh;
  min-height: 120px;
  overflow: auto;
}

.tdd-ai-summary-body {
  font-size: 13px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
}

.tdd-ai-summary-body :deep(p) {
  margin: 0 0 8px;
}

.tdd-ai-summary-body :deep(h3),
.tdd-ai-summary-body :deep(h4),
.tdd-ai-summary-body :deep(h5) {
  margin: 10px 0 6px;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.tdd-ai-summary-body :deep(ul),
.tdd-ai-summary-body :deep(ol) {
  padding-left: 20px;
  margin: 0 0 8px;
}

.tdd-ai-summary-body :deep(code) {
  padding: 1px 4px;
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
}

.tdd-ai-summary-error {
  font-size: 13px;
  color: var(--el-color-danger);
}
</style>
