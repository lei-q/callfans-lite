import type {
  EnableRollbackStatus,
  EnableStage,
  EnableStepStatus,
  EnableTaskStatus,
} from '#/api/core/platform-asset';

const TERMINAL_STATUSES: ReadonlySet<EnableTaskStatus> = new Set([
  'FAILED',
  'SUCCESS',
  'UNKNOWN',
]);

const STAGE_LABELS: Record<EnableStage, string> = {
  accountBind: '账号绑定',
  done: '完成',
  proxyBind: '代理绑定',
  proxyEnable: '代理启用',
};

const STEP_LABELS: Record<EnableStepStatus, string> = {
  FAILED: '失败',
  PENDING: '等待中',
  RUNNING: '执行中',
  SKIPPED: '跳过',
  SUCCESS: '成功',
};

const STATUS_LABELS: Record<EnableTaskStatus, string> = {
  FAILED: '失败',
  PENDING: '排队中',
  RUNNING: '执行中',
  SUCCESS: '成功',
  UNKNOWN: '结果未知',
};

const STATUS_TAG_TYPES: Record<
  EnableTaskStatus,
  'danger' | 'info' | 'primary' | 'success' | 'warning'
> = {
  FAILED: 'danger',
  PENDING: 'info',
  RUNNING: 'primary',
  SUCCESS: 'success',
  UNKNOWN: 'warning',
};

const ROLLBACK_LABELS: Record<EnableRollbackStatus, string> = {
  FAILED: '回滚失败',
  NONE: '无需回滚',
  PARTIAL: '部分回滚',
  SUCCESS: '已回滚',
};

export function isEnableTaskTerminal(status?: EnableTaskStatus) {
  return Boolean(status && TERMINAL_STATUSES.has(status));
}

export function parseEnableTaskTime(text?: null | string) {
  if (!text) return 0;
  const time = new Date(text.replace(' ', 'T')).getTime();
  return Number.isFinite(time) ? time : 0;
}

export function formatEnableDuration(ms: number) {
  const totalSeconds = Math.max(0, Math.floor(ms / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

export function getEnableStageLabel(stage?: null | string) {
  if (!stage) return '';
  return STAGE_LABELS[stage as EnableStage] ?? stage;
}

export function getEnableStepLabel(status?: EnableStepStatus | null) {
  if (!status) return '-';
  return STEP_LABELS[status] ?? status;
}

export function getEnableStepTagType(
  status?: EnableStepStatus | null,
): 'danger' | 'info' | 'primary' | 'success' | 'warning' {
  if (status === 'SUCCESS') return 'success';
  if (status === 'FAILED') return 'danger';
  if (status === 'RUNNING') return 'primary';
  if (status === 'SKIPPED') return 'warning';
  return 'info';
}

export function getEnableRollbackLabel(status?: EnableRollbackStatus | null) {
  if (!status) return ROLLBACK_LABELS.NONE;
  return ROLLBACK_LABELS[status] ?? status;
}

export function getEnableTaskStatusLabel(status?: EnableTaskStatus | null) {
  if (!status) return '';
  return STATUS_LABELS[status] ?? status;
}

export function getEnableTaskStatusTagType(
  status?: EnableTaskStatus | null,
): 'danger' | 'info' | 'primary' | 'success' | 'warning' {
  return status ? STATUS_TAG_TYPES[status] : 'info';
}
