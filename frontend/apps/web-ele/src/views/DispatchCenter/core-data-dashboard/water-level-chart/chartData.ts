/**
 * 水位图表数据处理（纯函数）
 *
 * 由 index.vue 抽出，逻辑保持不变：时间解析、目标水位阶梯序列、阶梯时间点并入 X 轴，
 * 以及 yAxis 上限 / "当前时间"标线位置 / dataZoom 初始范围的计算。
 *
 * @module water-level-chart/chartData
 */

/**
 * 与水位图 WS 时间解析保持一致，避免阶梯拐角偏移
 */
export function parseChartTime(value?: null | string): number {
  if (!value) return Number.NaN;
  const dt = new Date(String(value).trim().replace(' ', 'T'));
  return dt.getTime();
}

/** 图表 X 轴展示用 HH:mm */
export function formatAxisTimeLabel(value?: string) {
  const match = String(value ?? '').match(/\d{4}-\d{2}-\d{2}\s+(\d{2}:\d{2})/);
  if (match) return match[1]!;
  const hm = String(value ?? '').match(/\d{2}:\d{2}/);
  return hm ? hm[0] : String(value ?? '');
}

export function toMinuteKey(t: number) {
  return Math.floor(t / 60_000);
}

/**
 * 按阶梯点位生成目标水位序列：
 * 对每个图表时间点，取 timePoint <= 该时刻的最新阶梯水位；
 * 若该时刻之前还没有阶梯，则显示 0。
 * 无阶梯数据时回退到单一 waterLevel。
 */
export function buildTargetLevelSeries(
  datetimes: Array<Date | null | undefined>,
  steps: Array<{ timePoint?: string; waterLevel?: number }>,
  fallbackWaterLevel?: number,
): number[] {
  const sorted = [...(steps ?? [])]
    .map((item) => ({
      t: parseChartTime(item.timePoint),
      v: Number(item.waterLevel),
    }))
    .filter((item) => Number.isFinite(item.t) && Number.isFinite(item.v))
    .sort((a, b) => a.t - b.t);

  if (sorted.length === 0) {
    const fallback = Number(fallbackWaterLevel) || 0;
    return datetimes.map(() => fallback);
  }

  return datetimes.map((d) => {
    if (!d) return Number(fallbackWaterLevel) || 0;
    const ts = d.getTime();
    let level: null | number = null;
    for (const step of sorted) {
      if (step.t <= ts) level = step.v;
      else break;
    }
    // 该时刻之前没有阶梯时，显示 0
    if (level == null) {
      level = 0;
    }
    return level;
  });
}

/** 把阶梯时间点补进图表 X 轴，避免 WS 未覆盖的时间段（如 21:59）画不出来 */
export function mergeStepTimesIntoChart(
  timePoints: string[],
  datetimes: (Date | null)[],
  liveData: (null | number)[],
  deviceData: (null | number)[],
  naturalFlowData: (null | number)[],
  steps: Array<{ timePoint?: string }>,
) {
  const entries = timePoints.map((label, i) => ({
    label,
    time: datetimes[i]?.getTime() ?? parseChartTime(label),
    live: liveData[i] ?? null,
    device: deviceData[i] ?? null,
    natural: naturalFlowData[i] ?? null,
  }));

  const existingMinuteKeys = new Set(
    entries
      .map((e) => e.time)
      .filter((t) => Number.isFinite(t))
      .map((t) => toMinuteKey(t)),
  );

  for (const step of steps ?? []) {
    const t = parseChartTime(step.timePoint);
    if (!Number.isFinite(t)) continue;
    const minuteKey = toMinuteKey(t);
    if (existingMinuteKeys.has(minuteKey)) continue;
    existingMinuteKeys.add(minuteKey);
    entries.push({
      label: formatAxisTimeLabel(step.timePoint)
        ? `${String(step.timePoint).slice(0, 10)} ${formatAxisTimeLabel(step.timePoint)}`
        : String(step.timePoint),
      time: t,
      live: null,
      device: null,
      natural: null,
    });
  }

  entries.sort((a, b) => a.time - b.time);

  return {
    timePoints: entries.map((e) => e.label),
    datetimes: entries.map((e) => new Date(e.time)),
    liveData: entries.map((e) => e.live),
    deviceData: entries.map((e) => e.device),
    naturalFlowData: entries.map((e) => e.natural),
  };
}

/** yAxis 上限：目标水位、阶梯水位与各序列最大值的 1.25 倍（四舍五入） */
export function computeYAxisMax(
  waterLevel: number | undefined,
  targetLevelData: number[],
  ...seriesList: Array<Array<null | number> | undefined>
): number {
  const seriesMax = Math.max(
    waterLevel || 0,
    ...targetLevelData,
    ...seriesList.flatMap((list) => (list ?? []).filter((v) => v != null)),
  );
  return Math.round(seriesMax * 1.25);
}

/** "当前时间"在数据中的位置：返回首个晚于 now 的下标，及是否应展示 markLine */
export function computeNowMarkLine(
  datetimes: Array<Date | null | undefined>,
  now: Date,
): { allFuture: boolean; nowIdx: number; showMarkLine: boolean } {
  const count = datetimes.length;
  const nowIdx = datetimes.findIndex((d) => d && d > now);
  const allFuture = datetimes.every((d) => d && d > now);
  return {
    allFuture,
    nowIdx,
    showMarkLine: nowIdx > 0 && nowIdx < count && !allFuture,
  };
}

/** 可见窗口（点数）：数据超过该值时默认只显示最后这些点 */
export const DEFAULT_ZOOM_WINDOW = 30;

/**
 * dataZoom 初始范围（百分比）
 * 优先使用用户操作后捕获的范围；否则数据多于窗口时显示最后 windowSize 个点。
 * 不取整：数据量大时取整会导致 start/end 重合（窗口坍缩为 0）。
 */
export function computeZoomRange(
  count: number,
  captured: null | { end: number; start: number },
  windowSize = DEFAULT_ZOOM_WINDOW,
): { endPct: number; minSpanPct: number; startPct: number } {
  let startPct = 0;
  let endPct = 100;
  if (captured) {
    startPct = captured.start;
    endPct = captured.end;
  } else if (count > windowSize) {
    startPct = ((count - windowSize) / count) * 100;
    endPct = 100;
  }
  // minSpan 至少为 1 个数据点对应的百分比，且不低于 0.5 防止缩放到 0 宽度
  const minSpanPct = Math.max(0.5, (1 / count) * 100);
  return { endPct, minSpanPct, startPct };
}
