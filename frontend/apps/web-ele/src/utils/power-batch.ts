import type { AiboxPowerBatchDevice } from '#/api';

/** queued 超过该时长后标记「排队中，可重试」 */
export const QUEUED_RETRY_DELAY_MS = 20_000;

export function queuedElapsedMs(
  device: AiboxPowerBatchDevice,
  startedAt: number,
  now: number,
) {
  const base =
    device.updatedAt && device.updatedAt > 0 ? device.updatedAt : startedAt;
  return Math.max(0, now - base);
}

/**
 * 可重试口径：
 * - failed：盒子明确拒绝 / 缺配置 / 不可达
 * - ipTimeout：设备已启动但 5 分钟未分配地址
 * - queued：被 task is blocking / 无空闲槽位拒绝，超过 20s 后允许手动重试
 */
export function isPowerBatchDeviceRetryable(
  device: AiboxPowerBatchDevice,
  startedAt: number,
  now: number,
) {
  if (device.state === 'failed') return true;
  if (device.reason === 'ipTimeout') return true;
  if (device.state === 'queued') {
    return queuedElapsedMs(device, startedAt, now) >= QUEUED_RETRY_DELAY_MS;
  }
  return false;
}
