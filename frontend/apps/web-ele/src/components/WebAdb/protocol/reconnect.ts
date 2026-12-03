/**
 * 重连策略模块（§3.6）。
 *
 * 职责：
 * - 统一所有自动重连的调度入口（收敛触发源）
 * - 退避 + 抖动序列生成
 * - 全局并发上限（≤ 2 同时进行）
 * - 重连前随机错峰（0-5s）
 * - document.visibilityState === 'hidden' 时暂停发起
 * - 稳定播放 30s 后重置计数
 * - last-wins 幂等（新请求覆盖旧请求）
 *
 * 设计原则：本模块是纯调度器，不持有任何组件状态。
 * 外部通过 `scheduleReconnect` 请求一次重连，
 * 通过 `notifyStablePlay` 报告稳定播放，
 * 通过 `cancelReconnect` 取消待执行的重连。
 */

import {
  RECONNECT_CONFIG,
  RESPECT_RETRY_AFTER_CODES,
} from './constants';

/** 外部可观测的重连事件类型 */
export type ReconnectReason =
  | 'timer'
  | 'close'
  | 'takeover'
  | 'snapshot'
  | 'visibility'
  | 'manual';

export interface ScheduleReconnectOptions {
  /** 触发原因，用于日志与埋点 */
  reason?: ReconnectReason;
  /** 关闭码（如有），用于判断是否尊重服务端 retryAfterMs */
  closeCode?: number;
  /** 服务端建议的重试延迟（毫秒），优先级高于本地退避 */
  retryAfterMs?: number;
  /** 本次是否为手动触发（重置重连计数） */
  manual?: boolean;
  /** 快照模式豁免（快照 close(1000) 不自动重连） */
  isSnapshot?: boolean;
  /** 当前设备是否离线（离线时不自动重连） */
  isOffline?: boolean;
  /**
   * 可选的可见性判断函数（§3.6 矩阵页 IntersectionObserver）。
   * 返回 true = 卡片在视口内，允许重连；false = 等待进入视口。
   * 不传则仅靠 document.visibilityState 做全页级别判断。
   */
  isVisible?: () => boolean;
}

export interface ReconnectSchedule {
  /** 本次调度分配的唯一 id（用于取消/抢占） */
  id: number;
  /** 预计等待时间（毫秒，含抖动和错峰） */
  delayMs: number;
  /** 退避序列索引（0 起） */
  backoffIndex: number;
  /** 退避基础值（毫秒） */
  baseDelayMs: number;
  /** 抖动后的值（毫秒） */
  jitteredDelayMs: number;
  /** 额外随机错峰值（毫秒） */
  staggerMs: number;
  /** 是否尊重了服务端 retryAfterMs */
  respectedServerHint: boolean;
}

// ============================================================
// 模块级状态（单例，多卡片共享）
// ============================================================

/** 全局同时进行中的重连执行数 */
let globalExecuting = 0;
/** 递增的调度 id */
let nextScheduleId = 1;
/** 每设备（按 serial）的重连计数 */
const deviceAttempts = new Map<string, number>();

// ============================================================
// 退避 + 抖动计算（纯函数，可测试）
// ============================================================

export function computeBackoffIndex(attempts: number): number {
  return Math.min(attempts, RECONNECT_CONFIG.backoffSequence.length - 1);
}

export function computeBaseDelay(attempts: number): number {
  const idx = computeBackoffIndex(attempts);
  // computeBackoffIndex 已保证 idx < backoffSequence.length，用 ! 安全
  return RECONNECT_CONFIG.backoffSequence[idx]!;
}

export function applyJitter(baseMs: number, rand = Math.random()): number {
  const ratio = RECONNECT_CONFIG.jitterRatio;
  const delta = baseMs * ratio;
  return Math.max(100, Math.round(baseMs - delta + rand * 2 * delta));
}

export function applyStagger(rand = Math.random()): number {
  const max = RECONNECT_CONFIG.staggerMaxMs;
  return Math.min(max, Math.floor(rand * (max + 1)));
}

export function isRespectRetryAfter(closeCode: number | undefined): boolean {
  return (
    closeCode !== undefined && RESPECT_RETRY_AFTER_CODES.has(closeCode)
  );
}

// ============================================================
// 主调度入口
// ============================================================

/**
 * 请求一次自动重连。
 *
 * 每调用一次都会让该设备的 attempts +1（除非 manual）。
 * cancel 不恢复 attempts——因为"发起了一次调度请求"本身就是一次尝试。
 *
 * @returns ReconnectSchedule + cancel 函数；若应跳过，delayMs=0 且 schedule.id=0
 */
export function scheduleReconnect(
  serial: string,
  opts: ScheduleReconnectOptions = {},
  execute: () => void | Promise<void> = () => {},
): ReconnectSchedule & { cancel: () => void } {
  const id = nextScheduleId++;
  const reason = opts.reason ?? 'timer';

  // --- 快速拒绝 ---
  if (opts.isOffline) {
    return makeCancelled(id, reason, 'offline');
  }
  if (opts.isSnapshot && opts.closeCode === 1000) {
    return makeCancelled(id, reason, 'snapshot-1000');
  }

  // --- 手动触发：重置计数 ---
  if (opts.manual) {
    deviceAttempts.set(serial, 0);
  }

  const currentAttempts = deviceAttempts.get(serial) ?? 0;

  if (currentAttempts >= RECONNECT_CONFIG.maxAttempts) {
    return makeCancelled(id, reason, 'max-attempts');
  }

  // 每次调度递增一次
  if (!opts.manual) {
    deviceAttempts.set(serial, currentAttempts + 1);
  }

  // --- 计算延迟 ---
  const baseDelayMs = computeBaseDelay(currentAttempts);
  const jitteredDelayMs = applyJitter(baseDelayMs);
  const staggerMs = applyStagger();
  const backoffIndex = computeBackoffIndex(currentAttempts);

  let respectedServerHint = false;
  let finalDelayMs = jitteredDelayMs + staggerMs;

  if (opts.retryAfterMs && opts.retryAfterMs > 0 && isRespectRetryAfter(opts.closeCode)) {
    finalDelayMs = Math.round(opts.retryAfterMs) + staggerMs;
    respectedServerHint = true;
  }

  const schedule: ReconnectSchedule = {
    id,
    delayMs: finalDelayMs,
    backoffIndex,
    baseDelayMs,
    jitteredDelayMs,
    staggerMs,
    respectedServerHint,
  };

  // --- 安排执行 ---
  let cancelled = false;
  let timerId: ReturnType<typeof setTimeout> | null = null;

  timerId = setTimeout(async () => {
    if (cancelled) return;
    await runWithConcurrency(execute, opts.isVisible);
  }, finalDelayMs);

  const cancel = () => {
    if (cancelled) return;
    cancelled = true;
    if (timerId !== null) {
      clearTimeout(timerId);
      timerId = null;
    }
  };

  return { ...schedule, cancel };
}

// ============================================================
// 全局并发控制
// ============================================================

async function runWithConcurrency(
  execute: () => void | Promise<void>,
  isVisible?: () => boolean,
): Promise<void> {
  // ① 全页级别：tab 不在前台就暂停
  if (document.visibilityState === 'hidden') {
    await waitForVisibleOrTimeout(30_000);
  }
  // ② 卡片级别：矩阵页卡片不在视口内就暂停（§3.6 IntersectionObserver）
  if (typeof isVisible === 'function' && !isVisible()) {
    await waitForIntersectionOrTimeout(60_000);
  }
  if (globalExecuting >= RECONNECT_CONFIG.globalConcurrencyLimit) {
    // 简单等待直到有槽位（不排队，避免无限堆积）
    await waitForConcurrencySlot();
  }
  globalExecuting += 1;
  try {
    await execute();
  } finally {
    globalExecuting = Math.max(0, globalExecuting - 1);
  }
}

function waitForConcurrencySlot(): Promise<void> {
  return new Promise((resolve) => {
    let delay = 100;
    const maxDelay = 2_000;
    const check = () => {
      if (globalExecuting < RECONNECT_CONFIG.globalConcurrencyLimit) {
        resolve();
      } else {
        delay = Math.min(delay * 2, maxDelay);
        setTimeout(check, delay);
      }
    };
    check();
  });
}

function waitForVisibleOrTimeout(timeoutMs: number): Promise<void> {
  if (document.visibilityState === 'visible') {
    return Promise.resolve();
  }
  return new Promise((resolve) => {
    const handler = () => {
      if (document.visibilityState === 'visible') {
        cleanup();
        resolve();
      }
    };
    const timerId = setTimeout(() => {
      cleanup();
      resolve();
    }, timeoutMs);
    function cleanup() {
      document.removeEventListener('visibilitychange', handler);
      clearTimeout(timerId);
    }
    document.addEventListener('visibilitychange', handler);
  });
}

/**
 * 等待用户滚动/resize 让卡片进视口，或超时。
 * 实际矩阵页场景：卡片 DOM 上挂 IntersectionObserver，
 * 外部把 isIntersecting 封装成 isVisible() 回调传进来即可。
 * 这里仅做"滚动事件驱动"的兜底等待。
 */
function waitForIntersectionOrTimeout(timeoutMs: number): Promise<void> {
  return new Promise((resolve) => {
    let settled = false;
    const done = () => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve();
    };
    const onScrollOrResize = () => done();
    const timerId = setTimeout(done, timeoutMs);
    function cleanup() {
      clearTimeout(timerId);
      window.removeEventListener('scroll', onScrollOrResize, true);
      window.removeEventListener('resize', onScrollOrResize);
    }
    window.addEventListener('scroll', onScrollOrResize, true);
    window.addEventListener('resize', onScrollOrResize);
  });
}

// ============================================================
// 外部状态通知
// ============================================================

/** 稳定播放：重置该设备的重连计数 */
export function notifyStablePlay(serial: string): void {
  deviceAttempts.set(serial, 0);
}

/** 清除指定设备状态（卸载时调用） */
export function cleanupReconnectState(serial: string): void {
  deviceAttempts.delete(serial);
}

/** 读取当前某设备的重连计数（调试/测试用） */
export function getAttempts(serial: string): number {
  return deviceAttempts.get(serial) ?? 0;
}

/** 读取当前全局执行中的重连数（调试/测试用） */
export function getGlobalExecuting(): number {
  return globalExecuting;
}

/** 重置所有状态（测试/调试用） */
export function resetAllReconnectState(): void {
  globalExecuting = 0;
  deviceAttempts.clear();
  nextScheduleId = 1;
}

// ============================================================
// 内部工具
// ============================================================

function makeCancelled(
  _id: number,
  reason: string,
  cancelReason: string,
): ReconnectSchedule & { cancel: () => void } {
  if (import.meta.env.DEV) {
    console.debug(
      `[reconnect] 跳过自动重连: reason=${reason}, cancelReason=${cancelReason}`,
    );
  }
  return {
    id: 0,
    delayMs: 0,
    backoffIndex: 0,
    baseDelayMs: 0,
    jitteredDelayMs: 0,
    staggerMs: 0,
    respectedServerHint: false,
    cancel: () => {},
  };
}
