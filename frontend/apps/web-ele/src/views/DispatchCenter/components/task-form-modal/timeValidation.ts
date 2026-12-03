/**
 * 项目起止时间校验（纯函数，新建 / 编辑共用）
 *
 * 规则：
 * 1. 起止时间必须完整且可解析；
 * 2. 开始时间必须早于结束时间；
 * 3. 结束时间必须晚于当前时间（新建与编辑均适用）；
 * 4. 开始时间 <= 当前时间时自动改为当前时间（已在执行的项目 editRunning 不可改开始时间，保持原值），
 *    修正后须再次满足 start < end。
 */
export type ProjectTimeMode = 'create' | 'edit' | 'editRunning';

export type ProjectTimeErrorKey =
  | 'errorEndBeforeNow'
  | 'errorIncompleteTime'
  | 'errorStartAfterEnd';

export type ProjectTimeResult =
  | {
      /** 开始时间是否被自动改为当前时间 */
      corrected: boolean;
      ok: true;
      /** 最终开始时间（毫秒） */
      startMs: number;
    }
  | { errorKey: ProjectTimeErrorKey; ok: false };

function toMs(v: Date | null | number | string | undefined): number {
  if (v === null || v === undefined || v === '') return Number.NaN;
  if (typeof v === 'number') return v;
  if (v instanceof Date) return v.getTime();
  // 兼容 'YYYY-MM-DD HH:mm:ss'（Safari 需要 T 分隔）
  const t = new Date(v).getTime();
  return Number.isNaN(t) ? new Date(v.replace(' ', 'T')).getTime() : t;
}

export function validateProjectTimes(
  start: Date | null | number | string | undefined,
  end: Date | null | number | string | undefined,
  now: number,
  mode: ProjectTimeMode,
): ProjectTimeResult {
  const st = toMs(start);
  const et = toMs(end);
  if (Number.isNaN(st) || Number.isNaN(et)) {
    return { ok: false, errorKey: 'errorIncompleteTime' };
  }
  if (st >= et) {
    return { ok: false, errorKey: 'errorStartAfterEnd' };
  }
  // 结束时间必须晚于当前时间（先于开始时间修正判断，避免修正后出现 start > end）
  if (et <= now) {
    return { ok: false, errorKey: 'errorEndBeforeNow' };
  }
  if (mode !== 'editRunning' && st <= now) {
    // 修正为当前时间后仍须 start < end（上面已保证 et > now）
    return { ok: true, startMs: now, corrected: true };
  }
  return { ok: true, startMs: st, corrected: false };
}

/** 时间选择器禁用今天之前的日期（开始 / 结束时间共用） */
export function isPastDay(time: Date, now: number = Date.now()): boolean {
  const today = new Date(now);
  today.setHours(0, 0, 0, 0);
  return time.getTime() < today.getTime();
}
