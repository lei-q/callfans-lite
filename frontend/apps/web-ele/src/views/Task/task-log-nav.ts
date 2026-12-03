/**
 * 任务日志状态解析：兼容 taskStatusEnum、字典多语言文案与历史别名。
 */
import type { TaskLogRow } from './task-table-config';

import { useDictStore } from '#/store/dict';

const KNOWN_STATUS_KEYS = new Set([
  'BE_EXECUTED',
  'CANCEL',
  'FAIL',
  'IN_EXECUTION',
  'IN_QUEUE',
  'SUCCESS',
  'TIMEOUT',
]);

const TASK_LOG_STATUS_ALIAS: Record<string, string[]> = {
  BE_EXECUTED: [
    'BE_EXECUTED',
    '待执行',
    '待執行',
    'To Be Executed',
    'รอดำเนินการ',
    'Chờ thực hiện',
  ],
  FAIL: [
    'FAIL',
    'FAILED',
    '失败',
    '失敗',
    'Fail',
    'Failed',
    'ล้มเหลว',
    'Thất bại',
  ],
  SUCCESS: ['SUCCESS', '成功', 'Success', 'สำเร็จ', 'Thành công'],
  CANCEL: ['CANCEL', '已取消', 'Cancelled', 'ยกเลิก', 'Đã hủy'],
  TIMEOUT: ['TIMEOUT', '超时', '超時', 'Timeout', 'หมดเวลา', 'Hết thời gian'],
  IN_EXECUTION: [
    'IN_EXECUTION',
    '执行中',
    '執行中',
    'In Execution',
    'กำลังดำเนินการ',
    'Đang thực hiện',
  ],
  IN_QUEUE: [
    'IN_QUEUE',
    '排队中',
    '排隊中',
    'In Queue',
    'อยู่ในคิว',
    'Đang xếp hàng',
  ],
};

type StatusOption = { content?: string; name?: string };

function normalizeStatusText(value: string): string {
  return value.trim().normalize('NFC').toLowerCase();
}

function getTaskStatusOptions(): StatusOption[] {
  try {
    const dictStore = useDictStore();
    return (
      (dictStore.dictInfo as Record<string, { children?: StatusOption[] }>)
        ?.TASK_STATUS?.children || []
    );
  } catch {
    return [];
  }
}

function matchStatusKey(raw: string): string {
  const normalizedRaw = normalizeStatusText(raw);
  if (!normalizedRaw) return '';

  if (KNOWN_STATUS_KEYS.has(raw)) return raw;

  const fromDict = getTaskStatusOptions().find(
    (item) =>
      normalizeStatusText(item.name || '') === normalizedRaw ||
      normalizeStatusText(item.content || '') === normalizedRaw,
  );
  if (fromDict?.name && KNOWN_STATUS_KEYS.has(fromDict.name)) {
    return fromDict.name;
  }

  for (const [key, aliases] of Object.entries(TASK_LOG_STATUS_ALIAS)) {
    if (normalizeStatusText(key) === normalizedRaw) return key;
    if (aliases.some((alias) => normalizeStatusText(alias) === normalizedRaw)) {
      return key;
    }
  }

  return raw;
}

export function resolveTaskLogStatusKey(row: Partial<TaskLogRow>): string {
  const enumVal = String(row.taskStatusEnum || '').trim();
  if (enumVal) {
    if (KNOWN_STATUS_KEYS.has(enumVal)) return enumVal;
    const resolvedEnum = matchStatusKey(enumVal);
    if (KNOWN_STATUS_KEYS.has(resolvedEnum)) return resolvedEnum;
  }

  const raw = String(row.taskStatus || enumVal || '').trim();
  if (!raw) return '';

  const resolved = matchStatusKey(raw);
  if (KNOWN_STATUS_KEYS.has(resolved)) return resolved;
  return resolved;
}

/** 未结束状态：待执行 / 排队中 / 执行中，需要继续轮询刷新 */
const RUNNING_STATUS_KEYS = new Set(['BE_EXECUTED', 'IN_EXECUTION', 'IN_QUEUE']);

export function isTaskLogRunning(row: Partial<TaskLogRow>): boolean {
  return RUNNING_STATUS_KEYS.has(resolveTaskLogStatusKey(row));
}

export function isTaskLogFailed(row: Partial<TaskLogRow>): boolean {
  return resolveTaskLogStatusKey(row) === 'FAIL';
}

export function canTaskLogExecuteNow(row: Partial<TaskLogRow>): boolean {
  return ['BE_EXECUTED', 'FAIL','CANCEL'].includes(resolveTaskLogStatusKey(row));
}

export function getTaskLogPageTaskId(row: Partial<TaskLogRow>): string | number | undefined {
  const r = row as Record<string, any>;
  if (r.rpaTaskId != null && r.rpaTaskId !== '') return r.rpaTaskId;
  if (r.rpa_task_id != null && r.rpa_task_id !== '') return r.rpa_task_id;
  // 任务刚开始、还没回填 rpaTaskId 时，用作业号推出（Lite 本地执行器：任务号 = 作业号-序号）
  if (r.rpaJobId != null && r.rpaJobId !== '') return `${r.rpaJobId}-1`;
  if (r.id != null && r.id !== '') return r.id;
  return undefined;
}
