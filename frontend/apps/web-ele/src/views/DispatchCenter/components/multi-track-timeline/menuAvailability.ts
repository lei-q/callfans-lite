/**
 * 事件右键菜单「暂停 / 启用」可用性（纯函数）
 *
 * - 启用：仅 PAUSED 可启用（后端 continueEvent 只接受 PAUSED）；
 *   CANCELLED / FINISHED / FAILED 等不显示；
 *   PAUSED 但已过期（endTime < now）→ 置灰并提示先修改结束时间（续期后即可启用）。
 * - 暂停：仅运行中（STARTED）且未过期的事件可用。
 * - 其它编辑能力不受影响（仍可查看、复制、编辑时间）。
 */
export type MenuItemState = 'disabled' | 'enabled' | 'hidden';

export interface EventMenuAvailabilityInput {
  /** 事件结束时间（毫秒）；缺失 / 非正数视为未知，按未过期处理 */
  endTime?: null | number;
  now: number;
  status?: null | string;
}

export interface EventMenuAvailability {
  enable: MenuItemState;
  /** enable 为 disabled 时的原因（用于 i18n 提示） */
  enableDisabledReason?: 'expired';
  pause: MenuItemState;
}

export function isExpiredByEndTime(
  endTime: null | number | undefined,
  now: number,
): boolean {
  return typeof endTime === 'number' && endTime > 0 && now > endTime;
}

export function getEventMenuAvailability(
  input: EventMenuAvailabilityInput,
): EventMenuAvailability {
  const status = input.status ?? 'NOT_STARTED';
  const expired = isExpiredByEndTime(input.endTime, input.now);

  const pause: MenuItemState =
    status === 'STARTED' && !expired ? 'enabled' : 'hidden';

  if (status !== 'PAUSED') return { pause, enable: 'hidden' };
  return expired
    ? { pause, enable: 'disabled', enableDisabledReason: 'expired' }
    : { pause, enable: 'enabled' };
}
