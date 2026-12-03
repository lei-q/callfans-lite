/**
 * DispatchCenter 通用工具函数
 */
import { $t } from '@vben/locales';

/**
 * 直播间结束续播窗口的默认时长（分钟）
 *
 * 续播窗口时长取自项目详情的 liveRoomOverCountdownMinutes 字段（单位：分钟）；
 * 后端暂未返回该字段时，统一使用此默认值兜底（模拟填充 15 分钟）。
 *
 * TODO: 后端返回 liveRoomOverCountdownMinutes 后，兜底逻辑自动失效，无需改动调用方。
 */
export const DEFAULT_LIVE_OVER_COUNTDOWN_MINUTES = 15;

/**
 * 归一化续播时长（分钟）
 *
 * 详情返回的 liveRoomOverCountdownMinutes 可能是字符串 / null / 非法值，统一转为正整数分钟数；
 * 非法（空、0、负数、NaN）时回退为 DEFAULT_LIVE_OVER_COUNTDOWN_MINUTES。
 *
 * @param value - 详情接口的 liveRoomOverCountdownMinutes 字段原始值
 * @returns 续播窗口时长（分钟，正整数）
 */
export function normalizeCountdownMinutes(value: unknown): number {
  const num =
    typeof value === 'string' ? Number.parseFloat(value) : Number(value);
  return Number.isFinite(num) && num > 0
    ? Math.floor(num)
    : DEFAULT_LIVE_OVER_COUNTDOWN_MINUTES;
}

/**
 * 格式化项目状态为 Element Plus 样式
 *
 * 用于在任务列表中展示项目状态，根据状态值返回不同的标签类型。
 */
export function formatProjectStatus(status: string): string {
  switch (status) {
    case 'CONFIGURING': // 配置中
      return 'primary';
    case 'EXECUTING': // 执行中
      return 'success';
    case 'FINISHED': // 已结束
      return 'danger';
    case 'PAUSED': // 暂停
      return 'danger';
    default:
      return 'primary';
  }
}

/**
 * 格式化毫秒为可读时间字符串（带国际化单位）
 *
 * 用于展示剩余时间与已执行时间，ms <= 0 时返回「0分钟」文案。
 */
export function formatDuration(ms: number): string {
  if (ms <= 0) return $t('dispatchCenter.dashboard.zeroMinutes');
  const totalSec = Math.floor(ms / 1000);
  const days = Math.floor(totalSec / 86400);
  const hours = Math.floor((totalSec % 86400) / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  const parts: string[] = [];
  if (days > 0) parts.push(`${days}${$t('dispatchCenter.dashboard.unitDay')}`);
  if (hours > 0)
    parts.push(`${hours}${$t('dispatchCenter.dashboard.unitHour')}`);
  if (minutes > 0 || parts.length === 0)
    parts.push(`${minutes}${$t('dispatchCenter.dashboard.unitMinute')}`);
  return parts.join('');
}

/** 剩余时间显示「xx分钟xx秒」格式的阈值：15 分钟（毫秒） */
const REMAINING_SECONDS_THRESHOLD_MS = 15 * 60 * 1000;

/**
 * 格式化剩余时间倒计时
 *
 * 剩余时间在 10 分钟（含）以内时，精确到秒展示为「xx分钟xx秒」；
 * 超过 10 分钟时回退到 formatDuration 的 天/时/分 格式。
 * 仅应在 ms > 0 时调用（ms <= 0 由调用方处理为「已结束」）。
 */
export function formatRemainingDuration(ms: number): string {
  if (ms > REMAINING_SECONDS_THRESHOLD_MS) {
    return formatDuration(ms);
  }
  const totalSec = Math.floor(ms / 1000);
  const minutes = Math.floor(totalSec / 60);
  // 秒数补零到两位，保持视觉统一（如 10分钟00秒、9分钟05秒）
  const seconds = String(totalSec % 60).padStart(2, '0');
  return $t('dispatchCenter.dashboard.remainingCountdown', {
    minutes,
    seconds,
  });
}

/**
 * 决定任务列表加载后应选中的项目（纯函数）
 *
 * 优先级：调用方显式指定且存在于列表（如刚创建/复制的项目）→ 缓存的有效选择 → 最近创建的项目 → null
 */
export function pickSelectedProject(
  list: Array<{
    createTime?: string;
    crateTime?: string;
    projectId: string;
    startTime?: string;
  }>,
  options: { cached?: null | string; preferId?: null | string } = {},
): null | string {
  const { cached, preferId } = options;
  if (preferId && list.some((item) => item.projectId === preferId)) {
    return preferId;
  }
  if (cached && list.some((item) => item.projectId === cached)) {
    return cached;
  }
  const time = (item: (typeof list)[number]) =>
    new Date(item.crateTime || item.createTime || item.startTime || 0).getTime() || 0;
  const recent = [...list].sort((a, b) => time(b) - time(a))[0];
  return recent?.projectId ?? null;
}

/**
 * 解析「目标链接」点击后要打开的地址（纯函数）
 *
 * - 只放行 http / https；javascript: / data: / blob: / mailto: / file: 等其它协议返回 unsafe
 * - // 开头补全 https；形如 www.a.com / localhost:8080 的补全 https://
 * - 其余当作搜索关键词，走百度搜索
 */
export function resolveTargetUrl(
  input: unknown,
): null | { kind: 'open'; url: string } | { kind: 'unsafe' } {
  if (input === null || input === undefined) return null;
  const raw = String(input).trim();
  if (!raw) return null;

  if (/^https?:\/\//i.test(raw)) return { kind: 'open', url: raw };

  const hasScheme = /^[a-z][\d+.a-z-]*:/i.test(raw);
  const isHostPort = /^[^\s/:]+:\d+(?:[/?#]|$)/.test(raw);
  if (hasScheme && !isHostPort) return { kind: 'unsafe' };

  if (raw.startsWith('//')) return { kind: 'open', url: `https:${raw}` };

  if (/^[^\s/]+\.[^\s/]+/.test(raw) || isHostPort) {
    return { kind: 'open', url: `https://${raw}` };
  }
  return {
    kind: 'open',
    url: `https://www.baidu.com/s?wd=${encodeURIComponent(raw)}`,
  };
}
