/**
 * WebSocket 重连退避计算（纯函数，可单测）
 *
 * delay = min(base * 2^attempt, max)，再乘以 [1-jitter, 1+jitter] 的随机系数，
 * 结果仍不超过 max，避免多连接同时重连（惊群）。
 *
 * 约定：调用方在重连路径中不得清零 attempt，仅在 onopen（连接成功）时清零。
 */
export const WS_BASE_DELAY = 1000;
export const WS_MAX_DELAY = 30_000;

export function calcBackoffDelay(
  attempt: number,
  options: {
    base?: number;
    jitter?: number;
    max?: number;
    random?: () => number;
  } = {},
): number {
  const {
    base = WS_BASE_DELAY,
    jitter = 0.2,
    max = WS_MAX_DELAY,
    random = Math.random,
  } = options;
  const exp = Math.min(base * 2 ** Math.max(0, attempt), max);
  const factor = 1 - jitter + random() * jitter * 2;
  return Math.min(Math.max(Math.round(exp * factor), 0), max);
}
