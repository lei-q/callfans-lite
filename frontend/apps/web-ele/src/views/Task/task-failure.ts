import { $t } from '@vben/locales';

const categories = [
  'DEVICE',
  'AUTOMATION',
  'ELEMENT',
  'NETWORK',
  'SCRIPT',
  'TIMEOUT',
  'OTHER',
  'UNKNOWN',
];
const codes = new Set([
  'AdbConnectError',
  'DeviceSlotAcquireError',
  'RpaDispatchError',
  'ElementNotFoundError',
  'SessionUnavailableError',
  'WebDriverException',
  'ImportError',
  'RuntimeError',
  'TimeoutError',
]);

export function failureOptions() {
  return categories.map((value) => ({
    label: $t(`task.failureCategories.${value}`),
    value,
  }));
}

export function failureRows(counts: Record<string, number>) {
  return failureOptions()
    .map((item) => ({ ...item, count: Number(counts[item.value]) || 0 }))
    .filter((item) => item.count > 0)
    .sort((a, b) => b.count - a.count);
}

export function failureText(row: {
  failReason?: string;
  failureCategory?: string;
  taskStatus?: string;
  taskStatusEnum?: string;
}) {
  const status = row.taskStatusEnum || row.taskStatus;
  const reason = (row.failReason || '')
    .replace(/\[\{[\s\S]*?\}\]\s*/g, '')
    .trim();
  if (!reason) {
    if (status === 'TIMEOUT' || row.failureCategory === 'TIMEOUT') {
      return $t('task.failureErrors.TimeoutError');
    }
    return status === 'FAIL' || row.failureCategory
      ? $t('task.failureCategories.UNKNOWN')
      : '-';
  }
  if (codes.has(reason))
    return `${$t(`task.failureErrors.${reason}`)} (${reason})`;
  if (
    row.failureCategory &&
    categories.includes(row.failureCategory) &&
    /^[\w.]+(?:Error|Exception)$/.test(reason)
  ) {
    return `${$t(`task.failureCategories.${row.failureCategory}`)} (${reason})`;
  }
  return reason;
}
