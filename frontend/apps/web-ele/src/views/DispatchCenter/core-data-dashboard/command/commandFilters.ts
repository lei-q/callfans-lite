/**
 * 指令监视台：结果归类 / 过滤（纯函数，可单测）
 */
export type CommandResult = 'cancel' | 'fail' | 'pending' | 'running' | 'success';

/** 后端 taskStatus → 结果类别 */
export function classifyCommandStatus(status?: null | string): CommandResult {
  switch (String(status ?? '').toUpperCase()) {
    case 'CANCEL':
    case 'CANCELED':
    case 'CANCELLED': {
      return 'cancel';
    }
    case 'FAIL':
    case 'FAILED': {
      return 'fail';
    }
    case 'IN_EXECUTION': {
      return 'running';
    }
    case 'SUCCESS': {
      return 'success';
    }
    default: {
      return 'pending';
    }
  }
}

/** 失败 / 取消 视为异常 */
export function isAbnormalCommand(status?: null | string): boolean {
  const r = classifyCommandStatus(status);
  return r === 'fail' || r === 'cancel';
}

/** 失败原因：兼容后端可能使用的几种字段名；没有则返回空串 */
export function getFailReason(item: Record<string, any>): string {
  const v =
    item.failReason ??
    item.failMsg ??
    item.errorMsg ??
    item.errorMessage ??
    item.remark ??
    '';
  return typeof v === 'string' ? v : String(v ?? '');
}

export interface CommandFilterState {
  deviceId?: null | number | string;
  eventId?: null | number | string;
  onlyAbnormal?: boolean;
}

export function applyCommandFilter<T extends Record<string, any>>(
  list: readonly T[],
  f: CommandFilterState,
): T[] {
  const hasEvent = f.eventId !== undefined && f.eventId !== null && f.eventId !== '';
  const hasDevice = f.deviceId !== undefined && f.deviceId !== null && f.deviceId !== '';
  if (!f.onlyAbnormal && !hasEvent && !hasDevice) return list as T[];
  return list.filter((item) => {
    if (f.onlyAbnormal && !isAbnormalCommand(item.taskStatus)) return false;
    if (hasEvent && String(item.eventId) !== String(f.eventId)) return false;
    if (hasDevice && String(item.deviceId) !== String(f.deviceId)) return false;
    return true;
  });
}

/**
 * 计算新推送到来后的展示上限：
 * - 过滤条件 / 项目变化（resetKey 改变）→ 回到首批
 * - 仅数据推送（长度变化）→ 保持用户已加载的条数（不被重置为首批）；列表变短则收敛到列表长度
 */
export function nextDisplayLimit(
  current: number,
  pageSize: number,
  total: number,
  resetKeyChanged: boolean,
): number {
  if (resetKeyChanged) return pageSize;
  if (total === 0) return pageSize;
  return Math.max(pageSize, Math.min(current, Math.max(total, pageSize)));
}
