/**
 * 设备电源状态 — 自动重连前置检查
 *
 * 职责：
 * 1. 调用 /social/device/power-status 查询单台设备的实时电源状态；
 * 2. 解析 powerState / inProgress / overtime，输出重连决策；
 * 3. 接口异常、响应异常一律降级为 unknown → proceed，避免阻塞原有重连主流程。
 *
 * 异常降级是本模块的第一原则：
 *   后端抖动、网络超时、返回体缺 data / code 非成功码 → 全部视为"未知状态"，
 *   让调用方继续执行原有重连逻辑，不因为前置检查本身的不稳定卡死整个投屏。
 */

import type { DevicePowerStatusItem } from '#/api/core/device';

import { getDevicePowerStatusApi } from '#/api/core/device';

/** 重连决策 */
export type ReconnectDecision =
  /** 放弃重连（STOPPING 关机中 / OFFLINE 已关机） */
  | 'abort'
  /** 开机中：暂不请求 adb 状态接口，延迟一轮再查 power-status */
  | 'defer'
  /** 继续执行原有重连逻辑（ONLINE / 接口异常降级） */
  | 'proceed';

/** 前置检查的聚合结果 */
export interface PowerStatusCheckResult {
  /** 重连决策 */
  decision: ReconnectDecision;
  /** 是否命中「开机超时」（powerState=STARTING 且 overtime=true），需提示「启动较慢，请稍候」 */
  overtime: boolean;
  /** 后端返回的原始条目，接口异常时为 null */
  item: DevicePowerStatusItem | null;
  /** 是否走了异常降级（调用方可据此打 debug 日志） */
  degraded: boolean;
}

/** 关机类状态：设备正在关机或已关机，不需要触发重连 */
const NO_RECONNECT_STATES = new Set<string>(['OFFLINE', 'STOPPING']);

/** 把两个 deviceId 规范化后比较（避免 number / string 混入导致匹配失败） */
function sameDeviceId(a: unknown, b: unknown): boolean {
  if (a === undefined || a === null || b === undefined || b === null)
    return false;
  return String(a).trim() === String(b).trim();
}

/**
 * 查询单台设备的电源状态条目。
 *
 * 内部调用批量接口，从中匹配当前设备的那一条；
 * 任何异常（网络、超时、响应缺 data、code 非 200）都返回 null。
 */
async function fetchSingleItem(
  deviceId: null | number | string | undefined,
): Promise<DevicePowerStatusItem | null> {
  if (deviceId === undefined || deviceId === null || deviceId === '')
    return null;
  try {
    const res = await getDevicePowerStatusApi([deviceId]);
    if (!res || typeof res !== 'object') return null;
    // 后端约定 code=200 表示成功（social 接口）
    if (res.code !== 200) return null;
    const list = res.data;
    if (!Array.isArray(list)) {
      console.warn('[power-status] 响应缺少 data 数组，降级放行:', res);
      return null;
    }
    if (list.length === 0) return null;
    return list.find((it) => sameDeviceId(it?.deviceId, deviceId)) ?? null;
  } catch (error) {
    console.warn(
      '[power-status] 查询失败，降级放行:',
      error instanceof Error ? error.message : error,
    );
    return null;
  }
}

/**
 * 根据后端返回的单台条目做重连决策。
 *
 * 决策规则（只看 powerState）：
 *   - STOPPING（关机中）/ OFFLINE（已关机） → abort，不重连；
 *   - STARTING（开机中）                   → defer，不请求 adb 状态，10s 后重查；
 *   - ONLINE（在线）                       → proceed，触发重连；
 *   - inProgress=false 时 powerState 即数据库存储值，规则相同。
 *
 * @param item       后端条目，null 表示接口异常降级或设备 ID 为空
 * @returns          重连决策 + 开机超时标记 + 是否降级
 */
export function evaluateReconnect(
  item: DevicePowerStatusItem | null,
): PowerStatusCheckResult {
  // 接口异常降级：放行原有逻辑，不阻塞
  if (!item) {
    return {
      decision: 'proceed',
      overtime: false,
      item: null,
      degraded: true,
    };
  }

  const state = String(item.powerState ?? '').toUpperCase();
  // overtime 只对「开机中」有意义，关机中超时不提示「启动较慢」
  const overtime = state === 'STARTING' && item.overtime === true;

  if (NO_RECONNECT_STATES.has(state)) {
    return { decision: 'abort', overtime, item, degraded: false };
  }
  // 开机中：设备还未就绪，先不建连，延迟一轮等待状态稳定
  if (state === 'STARTING') {
    return { decision: 'defer', overtime, item, degraded: false };
  }
  // ONLINE 或其它未知值（保护扩展枚举）：触发重连
  return { decision: 'proceed', overtime, item, degraded: false };
}

/** 同一设备的并发查询复用（开机瞬间可能被外壳/内层同时触发） */
const inflightRequests = new Map<string, Promise<PowerStatusCheckResult>>();
/** 短时缓存：避免「挂载查询 + 状态变更查询」在几百毫秒内重复打接口 */
const recentResults = new Map<
  string,
  { at: number; result: PowerStatusCheckResult }
>();
const CACHE_TTL_MS = 2000;

/** 清空缓存（设备电源操作后需要拿到最新状态时调用） */
export function invalidatePowerStatusCache(deviceId?: number | string): void {
  if (deviceId === undefined || deviceId === null) {
    recentResults.clear();
    return;
  }
  recentResults.delete(String(deviceId).trim());
}

/**
 * 单设备电源状态前置检查（WebAdb 建连 / 重连共用入口）。
 *
 * 组合 fetchSingleItem + evaluateReconnect：
 *   - 接口异常 → degrade=proceed，不阻塞；
 *   - STOPPING / OFFLINE → abort，不触发重连；
 *   - STARTING / ONLINE   → proceed，触发重连。
 *
 * 同设备 2 秒内复用结果、并发请求合并，避免一次点击触发多次请求。
 *
 * @param deviceId 目标设备 ID（允许 undefined，此时直接降级为 proceed）
 * @param options 可选配置
 * @param options.force 跳过缓存强制请求（电源操作后等需要最新状态的场景）
 */
export async function checkDevicePowerStatus(
  deviceId: null | number | string | undefined,
  options?: { force?: boolean },
): Promise<PowerStatusCheckResult> {
  if (deviceId === undefined || deviceId === null || deviceId === '') {
    return evaluateReconnect(null);
  }
  const key = String(deviceId).trim();

  if (!options?.force) {
    const cached = recentResults.get(key);
    if (cached && Date.now() - cached.at < CACHE_TTL_MS) {
      return cached.result;
    }
    const pending = inflightRequests.get(key);
    if (pending) return pending;
  }

  const task = (async () =>
    evaluateReconnect(await fetchSingleItem(deviceId)))();
  inflightRequests.set(key, task);
  try {
    const result = await task;
    const now = Date.now();
    recentResults.set(key, { at: now, result });
    // 顺手清理过期条目，避免页面长时间运行后 Map 无限增长
    for (const [cachedKey, cached] of recentResults) {
      if (now - cached.at >= CACHE_TTL_MS) recentResults.delete(cachedKey);
    }
    return result;
  } finally {
    // force 会覆盖同一 key 的 in-flight，只有仍属于本次任务时才删除
    if (inflightRequests.get(key) === task) inflightRequests.delete(key);
  }
}
