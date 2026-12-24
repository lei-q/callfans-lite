import type {
  EnableSubmitVO,
  EnableTaskStatus,
  EnableTaskSummaryVO,
  EnableTaskVO,
} from '#/api/core/platform-asset';

import { computed, reactive, ref } from 'vue';

import { useUserStore } from '@vben/stores';

import { ElMessage } from 'element-plus';

import {
  getEnableTaskApi,
  getEnableTasksApi,
} from '#/api/core/platform-asset';

const TERMINAL_STATUSES: ReadonlySet<EnableTaskStatus> = new Set([
  'FAILED',
  'SUCCESS',
  'UNKNOWN',
]);

const POLL_INTERVAL_DIALOG = 1000;
const POLL_INTERVAL_BACKGROUND = 3000;
const MAX_BACKOFF_DELAY = 8000;
const ACK_STORAGE_PREFIX = 'association:enable:ackTasks:';
const ACK_STORAGE_LIMIT = 50;
const TASK_LIST_LIMIT = 20;

export type EnableConfirmOutcome =
  | { message?: string; ok: false }
  | { ok: true; submit: EnableSubmitVO };

type EnableTaskInFlight = EnableTaskSummaryVO | EnableTaskVO;

type TerminalTaskInfo = Pick<
  EnableTaskVO,
  'failReason' | 'status' | 'taskId' | 'totalCount'
>;

const state = reactive({
  confirmDevices: [] as any[],
  details: {} as Record<string, EnableTaskVO>,
  dialogMode: 'confirm' as 'confirm' | 'task',
  dialogTaskId: null as null | string,
  dialogVisible: false,
  loadingList: false,
  order: [] as string[],
  progressMax: {} as Record<string, number>,
  refreshFailed: {} as Record<string, boolean>,
  submitError: '',
  submitting: false,
  summaries: {} as Record<string, EnableTaskSummaryVO>,
});

const timers = new Map<string, number>();
const failures = new Map<string, number>();
const inflight = new Set<string>();
const completedNotified = new Set<string>();
const listeners = new Set<(task: EnableTaskInFlight) => void>();

const ackTaskIds = ref<string[]>([]);
let confirmPayload: {
  deviceEnables: any[];
  onConfirm: (deviceEnables: any[]) => Promise<EnableConfirmOutcome>;
} | null = null;
let initializedUserId: null | string = null;
let visibilityBound = false;
let runGeneration = 0;

function isTerminalStatus(status?: EnableTaskStatus) {
  return Boolean(status && TERMINAL_STATUSES.has(status));
}

function isActiveStatus(status?: EnableTaskStatus) {
  return Boolean(status && !TERMINAL_STATUSES.has(status));
}

function clampPercent(value: unknown) {
  const num = Number(value ?? 0);
  if (!Number.isFinite(num)) return 0;
  return Math.min(100, Math.max(0, Math.round(num)));
}

function currentUserId() {
  const store = useUserStore();
  return store.userInfo?.userId || store.userInfo?.username || 'unknown';
}

function loadAckTaskIds() {
  if (typeof window === 'undefined') return [];
  try {
    const raw = window.localStorage.getItem(
      `${ACK_STORAGE_PREFIX}${currentUserId()}`,
    );
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .map((item) => String(item ?? ''))
      .filter(Boolean)
      .slice(-ACK_STORAGE_LIMIT);
  } catch {
    return [];
  }
}

function persistAckTaskIds() {
  if (typeof window === 'undefined') return;
  try {
    window.localStorage.setItem(
      `${ACK_STORAGE_PREFIX}${currentUserId()}`,
      JSON.stringify(ackTaskIds.value),
    );
  } catch {
    // 本地存储不可用时只保留内存态
  }
}

function isUnauthorizedError(error: unknown) {
  if (!error || typeof error !== 'object') return false;
  const err = error as {
    isBusiness401?: boolean;
    response?: { data?: { code?: number }; status?: number };
  };
  return (
    err.isBusiness401 === true ||
    err.response?.status === 401 ||
    Number(err.response?.data?.code) === 401
  );
}

function businessCode(error: unknown) {
  if (!error || typeof error !== 'object') return 0;
  const err = error as { response?: { data?: { code?: number } } };
  return Number(err.response?.data?.code ?? 0);
}

function extractErrorMessage(error: unknown) {
  if (!error || typeof error !== 'object') return '';
  const err = error as {
    message?: unknown;
    response?: { data?: { msg?: unknown } };
  };
  const dataMsg = err.response?.data?.msg;
  if (typeof dataMsg === 'string' && dataMsg) return dataMsg;
  return typeof err.message === 'string' ? err.message : '';
}

function toSummary(detail: EnableTaskVO): EnableTaskSummaryVO {
  return {
    batchId: detail.batchId,
    completedSteps: detail.completedSteps,
    costMs: detail.costMs,
    createTime: detail.createTime,
    failReason: detail.failReason,
    failStage: detail.failStage,
    finishTime: detail.finishTime,
    operatorName: detail.operatorName,
    processedCount: detail.processedCount,
    progressPercent: detail.progressPercent,
    rollbackStatus: detail.rollbackStatus,
    stage: detail.stage,
    status: detail.status,
    taskId: String(detail.taskId),
    totalCount: detail.totalCount,
    totalSteps: detail.totalSteps,
  };
}

function isDialogFor(taskId: string) {
  return (
    state.dialogVisible &&
    state.dialogMode === 'task' &&
    state.dialogTaskId === taskId
  );
}

function pollInterval(taskId: string) {
  return isDialogFor(taskId) ? POLL_INTERVAL_DIALOG : POLL_INTERVAL_BACKGROUND;
}

function stopPolling(taskId: string) {
  clearTimeout(timers.get(taskId));
  timers.delete(taskId);
}

function stopAllPolling() {
  runGeneration += 1;
  for (const timer of timers.values()) clearTimeout(timer);
  timers.clear();
}

function schedulePoll(taskId: string, delay: number) {
  stopPolling(taskId);
  if (typeof document !== 'undefined' && document.hidden) return;
  const status =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  if (!isActiveStatus(status)) return;
  timers.set(
    taskId,
    window.setTimeout(() => {
      timers.delete(taskId);
      void pollTask(taskId);
    }, delay),
  );
}

function ensurePolling(taskId: string) {
  if (timers.has(taskId) || inflight.has(taskId)) return;
  const status =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  if (!isActiveStatus(status)) return;
  schedulePoll(taskId, POLL_INTERVAL_BACKGROUND);
}

function notifyTerminal(task: TerminalTaskInfo) {
  if (task.status === 'SUCCESS') {
    ElMessage.success({
      message: `正式启用成功，共 ${task.totalCount ?? 0} 台设备`,
      duration: 3000,
    });
    return;
  }
  if (task.status === 'FAILED') {
    ElMessage.error({
      message: `正式启用失败：${task.failReason || ''}`,
      duration: 5000,
    });
    return;
  }
  ElMessage.warning({
    message: '正式启用任务结果未知，请到设备列表确认',
    duration: 5000,
  });
}

function handleTerminalReached(
  taskId: string,
  task: EnableTaskInFlight,
  prevStatus?: EnableTaskStatus,
) {
  stopPolling(taskId);
  failures.delete(taskId);
  state.refreshFailed[taskId] = false;
  if (!isActiveStatus(prevStatus) || completedNotified.has(taskId)) {
    return;
  }
  completedNotified.add(taskId);
  if (!isDialogFor(taskId)) {
    notifyTerminal(task);
  }
  for (const listener of listeners) {
    try {
      listener(task);
    } catch (error) {
      console.error('[association] 启用任务终态回调失败:', error);
    }
  }
}

function applyDetail(detail: EnableTaskVO) {
  const taskId = String(detail.taskId);
  const prevStatus =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  const nextDetail: EnableTaskVO = { ...detail, taskId };
  state.details[taskId] = nextDetail;
  state.summaries[taskId] = toSummary(nextDetail);
  if (!state.order.includes(taskId)) {
    state.order.unshift(taskId);
  }
  if (isActiveStatus(nextDetail.status)) {
    state.progressMax[taskId] = Math.max(
      state.progressMax[taskId] ?? 0,
      clampPercent(nextDetail.progressPercent),
    );
  } else {
    handleTerminalReached(taskId, nextDetail, prevStatus);
  }
}

function registerFailure(taskId: string) {
  const count = (failures.get(taskId) ?? 0) + 1;
  failures.set(taskId, count);
  if (count >= 3) {
    state.refreshFailed[taskId] = true;
  }
  const delay = Math.min(MAX_BACKOFF_DELAY, 2000 * 2 ** (count - 1));
  schedulePoll(taskId, delay);
}

function omitRecordKey<T>(record: Record<string, T>, key: string) {
  const next: Record<string, T> = {};
  for (const [entryKey, value] of Object.entries(record)) {
    if (entryKey !== key) next[entryKey] = value;
  }
  return next;
}

function handleTaskNotFound(taskId: string, msg?: string) {
  stopPolling(taskId);
  failures.delete(taskId);
  state.summaries = omitRecordKey(state.summaries, taskId);
  state.details = omitRecordKey(state.details, taskId);
  state.progressMax = omitRecordKey(state.progressMax, taskId);
  state.refreshFailed = omitRecordKey(state.refreshFailed, taskId);
  state.order = state.order.filter((id) => id !== taskId);
  ElMessage.warning(msg || '启用任务不存在或已过期');
  if (isDialogFor(taskId)) {
    state.dialogVisible = false;
    state.dialogTaskId = null;
  }
}

async function fetchOnce(taskId: string) {
  if (inflight.has(taskId)) return;
  const generation = runGeneration;
  inflight.add(taskId);
  try {
    const response = await getEnableTaskApi(taskId);
    if (generation !== runGeneration) return;
    if (response?.code === 100_000 && response.data) {
      failures.delete(taskId);
      state.refreshFailed[taskId] = false;
      applyDetail(response.data);
    }
  } catch (error) {
    if (generation !== runGeneration) return;
    if (isUnauthorizedError(error)) {
      stopAllPolling();
    } else if (businessCode(error) === 400_404) {
      handleTaskNotFound(taskId, extractErrorMessage(error));
    }
  } finally {
    inflight.delete(taskId);
  }
}

async function pollTask(taskId: string) {
  const status =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  if (isTerminalStatus(status)) return;
  if (inflight.has(taskId)) return;
  const generation = runGeneration;
  inflight.add(taskId);
  try {
    const response = await getEnableTaskApi(taskId);
    if (generation !== runGeneration) return;
    if (response?.code === 100_000 && response.data) {
      failures.delete(taskId);
      state.refreshFailed[taskId] = false;
      applyDetail(response.data);
      if (!isTerminalStatus(response.data.status)) {
        schedulePoll(taskId, pollInterval(taskId));
      }
    } else {
      registerFailure(taskId);
    }
  } catch (error) {
    if (generation !== runGeneration) return;
    if (isUnauthorizedError(error)) {
      stopAllPolling();
      return;
    }
    if (businessCode(error) === 400_404) {
      handleTaskNotFound(taskId, extractErrorMessage(error));
      return;
    }
    registerFailure(taskId);
  } finally {
    inflight.delete(taskId);
  }
}

function applyTaskList(items: EnableTaskSummaryVO[]) {
  const prevStatuses: Record<string, EnableTaskStatus | undefined> = {};
  for (const id of state.order) {
    prevStatuses[id] = state.summaries[id]?.status ?? state.details[id]?.status;
  }

  const nextSummaries: Record<string, EnableTaskSummaryVO> = {};
  const nextOrder: string[] = [];
  for (const raw of items) {
    const taskId = String(raw.taskId);
    let summary: EnableTaskSummaryVO = { ...raw, taskId };
    const existingSummary = state.summaries[taskId];
    if (
      existingSummary &&
      isTerminalStatus(existingSummary.status) &&
      !isTerminalStatus(summary.status)
    ) {
      summary = existingSummary;
    }
    nextSummaries[taskId] = summary;
    nextOrder.push(taskId);
  }

  for (const id of state.order) {
    if (nextSummaries[id]) continue;
    const existing = state.summaries[id];
    if (existing && isActiveStatus(existing.status)) {
      nextSummaries[id] = existing;
      nextOrder.push(id);
    }
  }

  for (const id of Object.keys(state.summaries)) {
    if (nextSummaries[id]) continue;
    stopPolling(id);
    failures.delete(id);
    state.details = omitRecordKey(state.details, id);
    state.progressMax = omitRecordKey(state.progressMax, id);
    state.refreshFailed = omitRecordKey(state.refreshFailed, id);
  }

  state.summaries = nextSummaries;
  state.order = nextOrder;

  for (const id of nextOrder) {
    const summary = nextSummaries[id];
    if (!summary) continue;
    if (isActiveStatus(summary.status)) {
      ensurePolling(id);
      continue;
    }
    const detail = state.details[id];
    if (isDialogFor(id) && (!detail || !isTerminalStatus(detail.status))) {
      void fetchOnce(id);
    }
    handleTerminalReached(id, summary, prevStatuses[id]);
  }
}

async function refreshTaskList() {
  state.loadingList = true;
  try {
    const response = await getEnableTasksApi({ limit: TASK_LIST_LIMIT });
    if (response?.code === 100_000 && Array.isArray(response.data)) {
      applyTaskList(response.data);
    }
  } catch (error) {
    if (isUnauthorizedError(error)) stopAllPolling();
  } finally {
    state.loadingList = false;
  }
}

function handleVisibilityChange() {
  if (typeof document === 'undefined') return;
  if (document.hidden) {
    for (const timer of timers.values()) clearTimeout(timer);
    timers.clear();
    return;
  }
  for (const taskId of state.order) {
    const status =
      state.summaries[taskId]?.status ?? state.details[taskId]?.status;
    if (!isActiveStatus(status)) continue;
    stopPolling(taskId);
    if (!inflight.has(taskId)) {
      void pollTask(taskId);
    }
  }
}

function bindVisibility() {
  if (visibilityBound || typeof document === 'undefined') return;
  document.addEventListener('visibilitychange', handleVisibilityChange);
  visibilityBound = true;
}

function unbindVisibility() {
  if (!visibilityBound || typeof document === 'undefined') return;
  document.removeEventListener('visibilitychange', handleVisibilityChange);
  visibilityBound = false;
}

function resetRuntime() {
  stopAllPolling();
  timers.clear();
  failures.clear();
  completedNotified.clear();
  confirmPayload = null;
  state.confirmDevices = [];
  state.details = {};
  state.dialogMode = 'confirm';
  state.dialogTaskId = null;
  state.dialogVisible = false;
  state.loadingList = false;
  state.order = [];
  state.progressMax = {};
  state.refreshFailed = {};
  state.submitError = '';
  state.submitting = false;
  state.summaries = {};
  ackTaskIds.value = [];
}

async function initialize() {
  const userId = currentUserId();
  if (initializedUserId === userId) return;
  resetRuntime();
  initializedUserId = userId;
  ackTaskIds.value = loadAckTaskIds();
  bindVisibility();
  await refreshTaskList();
}

function dispose() {
  stopAllPolling();
  unbindVisibility();
  initializedUserId = null;
  resetRuntime();
}

function activateTaskDialog(taskId: string) {
  stopPolling(taskId);
  failures.delete(taskId);
  const status =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  if (isTerminalStatus(status)) {
    void fetchOnce(taskId);
  } else {
    void pollTask(taskId);
  }
}

function openConfirm(
  deviceEnables: any[],
  onConfirm: (deviceEnables: any[]) => Promise<EnableConfirmOutcome>,
) {
  confirmPayload = { deviceEnables, onConfirm };
  state.confirmDevices = deviceEnables;
  state.dialogMode = 'confirm';
  state.dialogTaskId = null;
  state.dialogVisible = true;
  state.submitError = '';
  state.submitting = false;
}

function cancelConfirm() {
  confirmPayload = null;
  state.confirmDevices = [];
  state.dialogMode = 'confirm';
  state.dialogTaskId = null;
  state.dialogVisible = false;
  state.submitError = '';
  state.submitting = false;
}

function openTask(taskId: string) {
  const normalizedId = String(taskId);
  state.dialogMode = 'task';
  state.dialogTaskId = normalizedId;
  state.dialogVisible = true;
  state.submitError = '';
  state.submitting = false;
  confirmPayload = null;
  state.confirmDevices = [];
  if (state.progressMax[normalizedId] === undefined) {
    state.progressMax[normalizedId] = 0;
  }
  activateTaskDialog(normalizedId);
}

function trackSubmittedTask(submit: EnableSubmitVO) {
  const taskId = String(submit.taskId);
  if (!state.summaries[taskId]) {
    state.summaries[taskId] = {
      batchId: submit.batchId,
      completedSteps: 0,
      costMs: null,
      createTime: submit.createTime,
      failReason: null,
      failStage: null,
      finishTime: null,
      operatorName: null,
      processedCount: 0,
      progressPercent: 0,
      rollbackStatus: 'NONE',
      stage: null,
      status: submit.status,
      taskId,
      totalCount: 0,
      totalSteps: 0,
    };
    if (!state.order.includes(taskId)) {
      state.order.unshift(taskId);
    }
  }
  state.progressMax[taskId] = state.progressMax[taskId] ?? 0;
  state.dialogMode = 'task';
  state.dialogTaskId = taskId;
  state.dialogVisible = true;
  state.submitError = '';
  confirmPayload = null;
  state.confirmDevices = [];
  activateTaskDialog(taskId);
}

async function submitConfirm() {
  const payload = confirmPayload;
  if (!payload || state.submitting) return;
  state.submitting = true;
  state.submitError = '';
  try {
    const outcome = await payload.onConfirm(payload.deviceEnables);
    if (!outcome.ok) {
      state.submitError = outcome.message || '正式启用失败';
      return;
    }
    trackSubmittedTask(outcome.submit);
  } catch (error) {
    if (isUnauthorizedError(error)) {
      cancelConfirm();
      return;
    }
    state.submitError = extractErrorMessage(error) || '正式启用失败';
  } finally {
    state.submitting = false;
  }
}

function backgroundRun() {
  if (state.dialogMode !== 'task') {
    cancelConfirm();
    return;
  }
  const taskId = state.dialogTaskId;
  const status = taskId
    ? (state.summaries[taskId]?.status ?? state.details[taskId]?.status)
    : undefined;
  state.dialogVisible = false;
  state.dialogTaskId = null;
  if (taskId && isActiveStatus(status)) {
    ElMessage.info({
      message: '任务已转到后台执行，可在右上角「启用任务」查看进度',
      duration: 2500,
    });
  }
}

function acknowledge(taskId: string) {
  const normalizedId = String(taskId);
  if (!ackTaskIds.value.includes(normalizedId)) {
    ackTaskIds.value = [...ackTaskIds.value, normalizedId].slice(
      -ACK_STORAGE_LIMIT,
    );
    persistAckTaskIds();
  }
  if (state.dialogTaskId === normalizedId) {
    state.dialogVisible = false;
    state.dialogTaskId = null;
  }
}

function requestClose() {
  if (state.dialogMode === 'confirm') {
    cancelConfirm();
    return;
  }
  const taskId = state.dialogTaskId;
  if (!taskId) {
    state.dialogVisible = false;
    return;
  }
  const status =
    state.summaries[taskId]?.status ?? state.details[taskId]?.status;
  if (isTerminalStatus(status)) {
    acknowledge(taskId);
  } else {
    backgroundRun();
  }
}

function retryTask(taskId: string) {
  const normalizedId = String(taskId);
  failures.delete(normalizedId);
  state.refreshFailed[normalizedId] = false;
  stopPolling(normalizedId);
  if (isTerminalStatus(state.summaries[normalizedId]?.status)) {
    void fetchOnce(normalizedId);
    return;
  }
  void pollTask(normalizedId);
}

function onTerminal(listener: (task: EnableTaskInFlight) => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

function displayPercent(task: EnableTaskSummaryVO | EnableTaskVO) {
  if (task.status === 'SUCCESS') return 100;
  if (task.status === 'PENDING') return 0;
  const backendValue = clampPercent(task.progressPercent);
  if (isTerminalStatus(task.status)) return backendValue;
  return Math.max(backendValue, state.progressMax[String(task.taskId)] ?? 0);
}

function isTaskUnread(taskId: string) {
  const summary = state.summaries[taskId];
  return Boolean(
    summary &&
      isTerminalStatus(summary.status) &&
      !ackTaskIds.value.includes(String(taskId)),
  );
}

const runningCount = computed(
  () =>
    state.order.filter((id) => isActiveStatus(state.summaries[id]?.status))
      .length,
);

const unreadCount = computed(
  () =>
    state.order.filter((id) => {
      const status = state.summaries[id]?.status;
      return isTerminalStatus(status) && !ackTaskIds.value.includes(String(id));
    }).length,
);

const badgeCount = computed(() => runningCount.value + unreadCount.value);

const activeTaskDetail = computed(() => {
  const taskId = state.dialogTaskId;
  if (!taskId) return undefined;
  return state.details[taskId];
});

const activeTaskSummary = computed(() => {
  const taskId = state.dialogTaskId;
  if (!taskId) return undefined;
  return state.summaries[taskId];
});

export function useEnableTaskCenter() {
  return {
    acknowledge,
    activeTaskDetail,
    activeTaskSummary,
    backgroundRun,
    badgeCount,
    cancelConfirm,
    displayPercent,
    dispose,
    initialize,
    isTaskUnread,
    openConfirm,
    openTask,
    refreshTaskList,
    requestClose,
    retryTask,
    state,
    submitConfirm,
    onTerminal,
  };
}
