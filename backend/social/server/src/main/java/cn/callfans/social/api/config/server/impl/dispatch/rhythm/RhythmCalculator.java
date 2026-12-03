package cn.callfans.social.api.config.server.impl.dispatch.rhythm;

import cn.callfans.social.api.config.api.enums.ContentRhythmEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.hutool.core.util.StrUtil;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.function.IntSupplier;

/**
 * 调度中心「节奏」纯函数集合（无 Spring / Redis / DB 依赖，可单测）。
 *
 * <p>集中了两类节奏：
 * <ul>
 *     <li><b>入场节奏</b>（{@code EventExecutionService.assignWithRhythm}）：S_SHAPE / LINEAR / PULSE 的
 *         起止时间解析、每秒累计目标、脉冲波大小分配、批大小 / 波数分档；</li>
 *     <li><b>内容节奏</b>（{@code ContentScheduleService}）：总时长 T、每台设备的派发延迟、默认波数。</li>
 * </ul>
 *
 * <p>内容节奏算法与前端 {@code rhythmCalculator.ts} 对齐（见各方法说明）。
 * 本类是对原内联实现的原样抽取，输出与抽取前逐值一致
 * （由 {@code EntryRhythmCharacterizationTest} / {@code ContentRhythmCharacterizationTest} 金标守护）。
 */
public final class RhythmCalculator {

    /** 脉冲每波随机抖动幅度：±20%（即 jitter = 1 + (r - 0.5) * 0.4） */
    public static final double PULSE_JITTER_SPAN = DispatchConstants.PULSE_JITTER_SPAN;
    /** 脉冲波间隔缺省秒数；内容节奏 WAVE_INCREMENT 的 waveInterval 缺省值同为 10 */
    public static final int DEFAULT_WAVE_INTERVAL_SECONDS = DispatchConstants.DEFAULT_WAVE_INTERVAL_SECONDS;
    /** 入场节奏缺省总时长（秒），事件未配置起止时间且节奏未指定时使用 */
    public static final int DEFAULT_ENTRY_DURATION_SECONDS = DispatchConstants.DEFAULT_ENTRY_DURATION_SECONDS;
    /** 内容节奏互动密度缺省值（条/分钟） */
    public static final int DEFAULT_INTERACTION_DENSITY = DispatchConstants.DEFAULT_INTERACTION_DENSITY;

    private RhythmCalculator() {
    }

    // ------------------------------------------------------------------
    // 入场节奏：时间窗口
    // ------------------------------------------------------------------

    /**
     * 入场节奏的时间窗口。
     *
     * @param evStartEpoch     事件开始时间（epoch 秒），无则 0
     * @param evEndEpoch       事件结束时间（epoch 秒），无则 0
     * @param useEventTime     是否使用事件起止时间（结束 &gt; 开始）
     * @param totalDurationSec 节奏总时长 T（秒）
     * @param localStartEpoch  节奏计时起点（epoch 秒）：有事件开始时间则取之，否则取调用时刻
     */
    public record Window(long evStartEpoch, long evEndEpoch, boolean useEventTime,
                         long totalDurationSec, long localStartEpoch) {
    }

    /** LocalDateTime（系统时区）转 epoch 秒，null 返回 0 */
    public static long epochSecondsOrZero(LocalDateTime time) {
        return time != null ? time.atZone(ZoneId.systemDefault()).toEpochSecond() : 0;
    }

    /**
     * 解析 S_SHAPE / LINEAR 的起止时间与总时长：事件有有效起止区间则以其为准，
     * 否则取节奏配置的 {@code totalDurationSeconds}，再缺省 {@value #DEFAULT_ENTRY_DURATION_SECONDS}s。
     */
    public static Window resolveWindow(long evStartEpoch, long evEndEpoch,
                                       Integer configuredDurationSeconds, long nowEpochSec) {
        boolean useEventTime = evEndEpoch > evStartEpoch;
        long totalDurationSec = useEventTime ? (evEndEpoch - evStartEpoch)
                : (configuredDurationSeconds != null ? configuredDurationSeconds : DEFAULT_ENTRY_DURATION_SECONDS);
        long localStartEpoch = evStartEpoch > 0 ? evStartEpoch : nowEpochSec;
        return new Window(evStartEpoch, evEndEpoch, useEventTime, totalDurationSec, localStartEpoch);
    }

    // ------------------------------------------------------------------
    // 入场节奏：S_SHAPE   f(t) = N / (1 + exp(-k (t - t0)))
    // ------------------------------------------------------------------

    /** S 曲线陡峭度 k：配置优先，缺省 6/T */
    public static double sShapeSteepness(Double configured, long totalDurationSec) {
        return configured != null ? configured : 6.0 / totalDurationSec;
    }

    /** S 曲线中点 t0：配置优先，缺省 T/2 */
    public static double sShapeMidpoint(Double configured, long totalDurationSec) {
        return configured != null ? configured : totalDurationSec / 2.0;
    }

    /** 经过 {@code elapsedSec} 秒时的累计目标台数 round(f(t)) */
    public static int sShapeCumulativeTarget(int totalDevices, double k, double t0, long elapsedSec) {
        double fCurr = totalDevices / (1 + Math.exp(-k * (elapsedSec - t0)));
        return (int) Math.round(fCurr);
    }

    /** S 曲线单次下发上限 ceil(√N)（同时用于超时兜底的批大小） */
    public static int sShapeMaxBatch(int totalDevices) {
        return (int) Math.ceil(Math.sqrt(totalDevices));
    }

    // ------------------------------------------------------------------
    // 入场节奏：LINEAR   f(t) = N * t / T
    // ------------------------------------------------------------------

    /** 经过 {@code elapsedSec} 秒时的累计目标台数（四舍五入；注释/文档里写的 floor 与实现不符，实现为 round） */
    public static int linearCumulativeTarget(int totalDevices, long elapsedSec, long totalDurationSec) {
        double fCurr = (double) totalDevices * elapsedSec / totalDurationSec;
        return (int) Math.round(fCurr);
    }

    // ------------------------------------------------------------------
    // 入场节奏：PULSE
    // ------------------------------------------------------------------

    /**
     * 各波基础大小（未加随机抖动）。
     * <ul>
     *     <li>{@code increment > 0}：等差数列，首项 a = (N - d·W(W-1)/2)/W，第 w 波 a + w·d，
     *         每波至少 1，再从后往前补差使总和等于 N；</li>
     *     <li>否则均分，余数分给前几波。</li>
     * </ul>
     */
    public static int[] pulseWaveSizes(int totalDevices, int waveCount, Integer increment) {
        int[] waveSizes = new int[waveCount];

        if (increment != null && increment > 0) {
            // 等差数列：首项 a，公差 d = increment，总和 N
            double d = increment;
            double sumExtra = d * waveCount * (waveCount - 1) / 2.0;
            double a = (totalDevices - sumExtra) / waveCount;
            // 转为整数，并确保每波至少1台
            for (int w = 0; w < waveCount; w++) {
                double ideal = a + w * d;
                int size = (int) Math.round(ideal);
                if (size < 1) size = 1;
                waveSizes[w] = size;
            }
            // 调整使总和等于 totalDevices（从最后一波往前分摊差异）
            int currentSum = Arrays.stream(waveSizes).sum();
            int diff = totalDevices - currentSum;
            if (diff != 0) {
                for (int i = waveCount - 1; i >= 0 && diff != 0; i--) {
                    int adjust = Math.min(diff, waveSizes[i] > 1 ? waveSizes[i] - 1 : 0); // 避免小于1
                    waveSizes[i] += adjust;
                    diff -= adjust;
                }
                // 如果仍有差异，暴力调整
                if (diff != 0) {
                    waveSizes[waveCount - 1] += diff;
                    if (waveSizes[waveCount - 1] < 1) waveSizes[waveCount - 1] = 1;
                }
            }
        } else {
            // 均分
            int base = totalDevices / waveCount;
            int rem = totalDevices % waveCount;
            for (int w = 0; w < waveCount; w++) {
                waveSizes[w] = base + (w < rem ? 1 : 0);
            }
        }
        return waveSizes;
    }

    /**
     * 波大小随机偏移（±20%，至少 1 台）。
     *
     * @param randomUnit 取自 [0,1) 的随机数（{@code random.nextDouble()}）
     */
    public static int pulseJitteredSize(int waveSize, double randomUnit) {
        double jitter = 1.0 + (randomUnit - 0.5) * PULSE_JITTER_SPAN;
        return Math.max(1, (int) Math.round(waveSize * jitter));
    }

    // ------------------------------------------------------------------
    // 批大小 / 波数分档
    // ------------------------------------------------------------------

    /** 分档下限：≤10→1，≤30→2，≤100→3，≤300→5，其余→10 */
    public static int tierMin(int totalDevices) {
        if (totalDevices <= 10) return 1;
        if (totalDevices <= 30) return 2;
        if (totalDevices <= 100) return 3;
        if (totalDevices <= 300) return 5;
        return 10;
    }

    /** 分档随机跨度（nextInt 的 bound）：≤10→2，≤30→2，≤100→3，≤300→6，其余→11 */
    private static int tierSpan(int totalDevices) {
        if (totalDevices <= 10) return 2;
        if (totalDevices <= 30) return 2;
        if (totalDevices <= 100) return 3;
        if (totalDevices <= 300) return 6;
        return 11;
    }

    /** 脉冲波内每秒小批大小：分档下限 + 随机 */
    public static int miniBatchSize(int totalDevices, Random random) {
        return tierMin(totalDevices) + random.nextInt(tierSpan(totalDevices));
    }

    /** 脉冲缺省波数：与 {@link #miniBatchSize} 同档位（原代码两个方法函数体相同） */
    public static int pulseWaveCount(int totalDevices, Random random) {
        return tierMin(totalDevices) + random.nextInt(tierSpan(totalDevices));
    }

    /**
     * 内容节奏缺省波数（确定版，与前端 {@code getWaveRoundRange(N)[0]} 一致）：
     * ≤10→1，≤30→2，≤100→3，≤300→5，&gt;300→10。
     */
    public static int defaultRounds(int totalDevices) {
        return tierMin(totalDevices);
    }

    // ------------------------------------------------------------------
    // 内容节奏（与前端 rhythmCalculator.ts 对齐）
    // ------------------------------------------------------------------

    /**
     * 按互动密度反推总派单时长（秒）：
     * <ul>
     *     <li>显式指定 {@code durationMinutes}(&gt;0) → 直接换算成秒；</li>
     *     <li>否则 {@code T(秒) = max(1, ceil(totalToFire * 60 / density))}，density 缺省 10 条/分钟；</li>
     *     <li>{@code totalToFire <= 0} → 取 {@code defaultMinutes} 换算成秒。</li>
     * </ul>
     */
    public static long contentTotalDurationSec(Integer durationMinutes, Integer interactionDensity,
                                               int totalToFire, IntSupplier defaultMinutes) {
        if (durationMinutes != null && durationMinutes > 0) {
            return (long) durationMinutes * 60L;
        }
        int density = (interactionDensity != null && interactionDensity > 0)
                ? interactionDensity
                : DEFAULT_INTERACTION_DENSITY;
        if (totalToFire <= 0) {
            return (long) defaultMinutes.getAsInt() * 60L;
        }
        // density = totalToFire / T(min) → T(秒) = totalToFire * 60 / density
        return Math.max(1L, (long) Math.ceil(totalToFire * 60.0 / density));
    }

    /**
     * 第 {@code index} 台（共 {@code total} 台）设备的派发延迟秒数，对齐前端 {@code rhythmCalculator.ts}：
     * <ul>
     *     <li>{@code IMMEDIATE}：delay=0；</li>
     *     <li>{@code LINEAR}：{@code round(T * i / max(1, N-1))}（前端 linearDelays）；</li>
     *     <li>{@code WAVE_INCREMENT}：{@code rounds} 均分，第 r 波延迟 {@code r * waveInterval}；</li>
     *     <li>{@code S_LINEAR}（前端 S_SHAPE / logisticDelays）：逆 logistic
     *         {@code t = T/2 - ln(N/y - 1)/k}，y = i+1；variant A/B k=6/T，C k=12/T；B 归一化到 [0,T]。</li>
     * </ul>
     *
     * @param rhythm null 时按 S_LINEAR
     * @param params null 时视为空
     */
    public static int contentDelaySeconds(ContentRhythmEnum rhythm, Map<String, Object> params,
                                          int index, int total, long totalDurationSec) {
        if (total <= 1 || index <= 0) return 0;
        final long T = Math.max(1L, totalDurationSec);

        ContentRhythmEnum r = rhythm != null ? rhythm : ContentRhythmEnum.S_LINEAR;
        Map<String, Object> p = params != null ? params : Map.of();

        switch (r) {
            case IMMEDIATE -> {
                // 立即执行 = 并发：所有设备同一时刻派发
                return 0;
            }
            case LINEAR -> {
                // delay[i] = round(T * i / max(1, N-1))，与前端 linearDelays 完全一致
                return (int) Math.round((double) T * index / Math.max(1, total - 1));
            }
            case WAVE_INCREMENT -> {
                int rounds = posIntOr(p.get("rounds"), defaultRounds(total));
                int waveInterval = posIntOr(p.get("waveInterval"), DEFAULT_WAVE_INTERVAL_SECONDS);
                rounds = Math.min(rounds, total);
                int base = total / rounds;
                int extra = total % rounds;
                // 第 r 波 count = base + (r < extra ? 1 : 0)；第 r 波所有设备 delay = r * waveInterval
                int cumulative = 0;
                for (int w = 0; w < rounds; w++) {
                    int count = base + (w < extra ? 1 : 0);
                    if (index < cumulative + count) {
                        return w * waveInterval;
                    }
                    cumulative += count;
                }
                return (rounds - 1) * waveInterval; // 防御 fallback
            }
            case S_LINEAR -> {
                // 与前端 logisticDelays 对齐：variant A/B → k=6/T，variant C → k=12/T
                String variant = "B";
                Object variantObj = p.get("variant");
                if (variantObj instanceof String s && StrUtil.isNotBlank(s)) {
                    variant = s;
                }
                double steepness = "C".equalsIgnoreCase(variant) ? 12.0 : 6.0;
                double k = steepness / T;
                double t0 = T / 2.0;
                int y = index + 1; // 1-based 累积目标台数
                double ratio = (double) total / y - 1;
                double t;
                if (ratio <= 0) {
                    t = T;
                } else {
                    t = t0 - (1.0 / k) * Math.log(ratio);
                }
                t = Math.max(0.0, Math.min((double) T, t));

                // B 方案归一化：拉伸到 [0, T]
                if ("B".equalsIgnoreCase(variant) && total > 1) {
                    double tMin = Math.max(0.0, t0 - (1.0 / k) * Math.log(total - 1));
                    double tMax = T;
                    double scale = (tMax - tMin) > 0 ? T / (tMax - tMin) : 1.0;
                    t = Math.round((t - tMin) * scale);
                    t = Math.max(0.0, Math.min((double) T, t));
                }
                return (int) t;
            }
            default -> {
                return 0;
            }
        }
    }

    /** params 取正整数，null / 非数字 / &lt;=0 时回落默认值 */
    static int posIntOr(Object o, int defaultValue) {
        Integer v = toInt(o);
        return (v != null && v > 0) ? v : defaultValue;
    }

    /** Number → intValue；其他对象尝试 parseInt；失败返回 null */
    public static Integer toInt(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
