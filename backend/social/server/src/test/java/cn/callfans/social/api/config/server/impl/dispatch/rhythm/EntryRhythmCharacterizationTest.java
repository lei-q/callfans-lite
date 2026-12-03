package cn.callfans.social.api.config.server.impl.dispatch.rhythm;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 特征测试：固化 {@code EventExecutionService.assignWithRhythm} 入场节奏
 * （S_SHAPE / LINEAR / PULSE）所用公式的输出。
 * <p>金标由重构前 assignWithRhythm 内联公式的逐字拷贝（{@link LegacyImpl}）生成。
 */
class EntryRhythmCharacterizationTest {
    // 旧实现（LegacyImpl）与新实现（CalculatorImpl）都必须匹配同一份金标

    private static final String GOLDEN = "entry-rhythm.golden";

    /** 节奏计算的原语集合：旧实现（内联公式拷贝）与新 RhythmCalculator 都实现它 */
    interface Impl {
        /** {useEventTime(1/0), totalDurationSec, localStartEpoch} */
        long[] window(long evStart, long evEnd, Integer cfgDuration, long nowSec);

        double sShapeK(Double cfg, long totalDurationSec);

        double sShapeT0(Double cfg, long totalDurationSec);

        int sShapeTarget(int totalDevices, double k, double t0, long elapsed);

        int sShapeMaxBatch(int totalDevices);

        int linearTarget(int totalDevices, long elapsed, long totalDurationSec);

        int[] pulseWaveSizes(int totalDevices, int waveCount, Integer increment);

        int pulseJitter(int waveSize, double r);

        int miniBatchSize(int totalDevices, Random rnd);

        int pulseWaveCount(int totalDevices, Random rnd);
    }

    /** 重构前 assignWithRhythm / miniBatchSize / calculatePulseWaveCount 里公式的逐字拷贝 */
    static final class LegacyImpl implements Impl {
        @Override
        public long[] window(long evStartEpoch, long evEndEpoch, Integer cfgDuration, long nowSec) {
            boolean useEventTime = evEndEpoch > evStartEpoch;
            long totalDurationSec = useEventTime ? (evEndEpoch - evStartEpoch)
                    : (cfgDuration != null ? cfgDuration : 60);
            long localStartEpoch = evStartEpoch > 0 ? evStartEpoch : nowSec;
            return new long[]{useEventTime ? 1 : 0, totalDurationSec, localStartEpoch};
        }

        @Override
        public double sShapeK(Double cfg, long totalDurationSec) {
            return cfg != null ? cfg : 6.0 / totalDurationSec;
        }

        @Override
        public double sShapeT0(Double cfg, long totalDurationSec) {
            return cfg != null ? cfg : totalDurationSec / 2.0;
        }

        @Override
        public int sShapeTarget(int totalDevices, double k, double t0, long elapsed) {
            double fCurr = totalDevices / (1 + Math.exp(-k * (elapsed - t0)));
            return (int) Math.round(fCurr);
        }

        @Override
        public int sShapeMaxBatch(int totalDevices) {
            return (int) Math.ceil(Math.sqrt(totalDevices));
        }

        @Override
        public int linearTarget(int totalDevices, long elapsed, long totalDurationSec) {
            double fCurr = (double) totalDevices * elapsed / totalDurationSec;
            return (int) Math.round(fCurr);
        }

        @Override
        public int[] pulseWaveSizes(int totalDevices, int waveCount, Integer increment) {
            int[] waveSizes = new int[waveCount];
            if (increment != null && increment > 0) {
                double d = increment;
                double sumExtra = d * waveCount * (waveCount - 1) / 2.0;
                double a = (totalDevices - sumExtra) / waveCount;
                for (int w = 0; w < waveCount; w++) {
                    double ideal = a + w * d;
                    int size = (int) Math.round(ideal);
                    if (size < 1) size = 1;
                    waveSizes[w] = size;
                }
                int currentSum = Arrays.stream(waveSizes).sum();
                int diff = totalDevices - currentSum;
                if (diff != 0) {
                    for (int i = waveCount - 1; i >= 0 && diff != 0; i--) {
                        int adjust = Math.min(diff, waveSizes[i] > 1 ? waveSizes[i] - 1 : 0);
                        waveSizes[i] += adjust;
                        diff -= adjust;
                    }
                    if (diff != 0) {
                        waveSizes[waveCount - 1] += diff;
                        if (waveSizes[waveCount - 1] < 1) waveSizes[waveCount - 1] = 1;
                    }
                }
            } else {
                int base = totalDevices / waveCount;
                int rem = totalDevices % waveCount;
                for (int w = 0; w < waveCount; w++) {
                    waveSizes[w] = base + (w < rem ? 1 : 0);
                }
            }
            return waveSizes;
        }

        @Override
        public int pulseJitter(int waveSize, double r) {
            double jitter = 1.0 + (r - 0.5) * 0.4;
            return Math.max(1, (int) Math.round(waveSize * jitter));
        }

        @Override
        public int miniBatchSize(int totalDevices, Random rnd) {
            if (totalDevices <= 10) return 1 + rnd.nextInt(2);
            if (totalDevices <= 30) return 2 + rnd.nextInt(2);
            if (totalDevices <= 100) return 3 + rnd.nextInt(3);
            if (totalDevices <= 300) return 5 + rnd.nextInt(6);
            return 10 + rnd.nextInt(11);
        }

        @Override
        public int pulseWaveCount(int totalDevices, Random rnd) {
            if (totalDevices <= 10) return 1 + rnd.nextInt(2);
            if (totalDevices <= 30) return 2 + rnd.nextInt(2);
            if (totalDevices <= 100) return 3 + rnd.nextInt(3);
            if (totalDevices <= 300) return 5 + rnd.nextInt(6);
            return 10 + rnd.nextInt(11);
        }
    }

    /** 重构后：委托 RhythmCalculator */
    static final class CalculatorImpl implements Impl {
        @Override
        public long[] window(long evStart, long evEnd, Integer cfgDuration, long nowSec) {
            RhythmCalculator.Window w = RhythmCalculator.resolveWindow(evStart, evEnd, cfgDuration, nowSec);
            return new long[]{w.useEventTime() ? 1 : 0, w.totalDurationSec(), w.localStartEpoch()};
        }

        @Override
        public double sShapeK(Double cfg, long totalDurationSec) {
            return RhythmCalculator.sShapeSteepness(cfg, totalDurationSec);
        }

        @Override
        public double sShapeT0(Double cfg, long totalDurationSec) {
            return RhythmCalculator.sShapeMidpoint(cfg, totalDurationSec);
        }

        @Override
        public int sShapeTarget(int totalDevices, double k, double t0, long elapsed) {
            return RhythmCalculator.sShapeCumulativeTarget(totalDevices, k, t0, elapsed);
        }

        @Override
        public int sShapeMaxBatch(int totalDevices) {
            return RhythmCalculator.sShapeMaxBatch(totalDevices);
        }

        @Override
        public int linearTarget(int totalDevices, long elapsed, long totalDurationSec) {
            return RhythmCalculator.linearCumulativeTarget(totalDevices, elapsed, totalDurationSec);
        }

        @Override
        public int[] pulseWaveSizes(int totalDevices, int waveCount, Integer increment) {
            return RhythmCalculator.pulseWaveSizes(totalDevices, waveCount, increment);
        }

        @Override
        public int pulseJitter(int waveSize, double r) {
            return RhythmCalculator.pulseJitteredSize(waveSize, r);
        }

        @Override
        public int miniBatchSize(int totalDevices, Random rnd) {
            return RhythmCalculator.miniBatchSize(totalDevices, rnd);
        }

        @Override
        public int pulseWaveCount(int totalDevices, Random rnd) {
            return RhythmCalculator.pulseWaveCount(totalDevices, rnd);
        }
    }

    /** 模拟 S_SHAPE 循环：每秒一次、设备总能分配到；返回每秒派发量，超时后接批大小补发 */
    static String simulateSShape(Impl impl, int n, Double cfgK, Double cfgT0, long t) {
        double k = impl.sShapeK(cfgK, t);
        double t0 = impl.sShapeT0(cfgT0, t);
        List<Integer> series = new ArrayList<>();
        int assigned = 0;
        long elapsed = 0;
        while (assigned < n) {
            if (elapsed >= t) {
                int maxBatch = impl.sShapeMaxBatch(n);
                List<Integer> tail = new ArrayList<>();
                while (assigned < n) {
                    int b = Math.min(n - assigned, maxBatch);
                    tail.add(b);
                    assigned += b;
                }
                series.add(-1); // 标记进入超时兜底
                series.addAll(tail);
                break;
            }
            int target = impl.sShapeTarget(n, k, t0, elapsed);
            int delta = target - assigned;
            int dispatched = 0;
            if (delta > 0) {
                delta = Math.min(delta, n - assigned);
                int maxBatch = impl.sShapeMaxBatch(n);
                if (delta > maxBatch) delta = maxBatch;
                if (delta > 0) {
                    dispatched = delta;
                    assigned += delta;
                }
            }
            series.add(dispatched);
            elapsed++;
        }
        return "k=" + k + ",t0=" + t0 + ";" + series;
    }

    static String simulateLinear(Impl impl, int n, long t) {
        List<Integer> series = new ArrayList<>();
        int assigned = 0;
        long elapsed = 0;
        while (assigned < n) {
            if (elapsed >= t) {
                series.add(-1);
                series.add(n - assigned);
                break;
            }
            int roundTarget = impl.linearTarget(n, elapsed, t);
            int cnt = Math.min(roundTarget - assigned, n - assigned);
            int dispatched = 0;
            if (cnt > 0) {
                dispatched = cnt;
                assigned += cnt;
            }
            series.add(dispatched);
            elapsed++;
        }
        return series.toString();
    }

    private Map<String, String> scenarios(Impl impl) {
        Map<String, String> out = new TreeMap<>();

        // 起止时间窗口
        long[][] windows = {{0, 0}, {1_700_000_000L, 1_700_000_300L}, {1_700_000_300L, 1_700_000_000L},
                {1_700_000_000L, 1_700_000_000L}, {0, 1_700_000_300L}};
        Integer[] cfgs = {null, 0, 45, 600};
        for (long[] w : windows) {
            for (Integer c : cfgs) {
                out.put("window|" + w[0] + "|" + w[1] + "|cfg=" + c,
                        Arrays.toString(impl.window(w[0], w[1], c, 1_800_000_000L)));
            }
        }

        // S_SHAPE
        int[] ns = {1, 2, 3, 5, 10, 37, 100, 301};
        long[] ts = {10, 60, 300};
        for (int n : ns) {
            for (long t : ts) {
                out.put("sshape|default|N=" + n + "|T=" + t, simulateSShape(impl, n, null, null, t));
                out.put("sshape|k0.2,t0=15|N=" + n + "|T=" + t, simulateSShape(impl, n, 0.2, 15.0, t));
                out.put("sshape|k=0.05|N=" + n + "|T=" + t, simulateSShape(impl, n, 0.05, null, t));
            }
        }

        // LINEAR
        for (int n : ns) {
            for (long t : ts) {
                out.put("linear|N=" + n + "|T=" + t, simulateLinear(impl, n, t));
            }
        }

        // PULSE 波大小
        int[][] pulseCases = {{1, 1}, {5, 1}, {5, 3}, {10, 2}, {10, 10}, {37, 4}, {100, 5}, {301, 10}, {3, 5}};
        Integer[] incs = {null, 0, -2, 1, 2, 5, 20};
        for (int[] pc : pulseCases) {
            for (Integer inc : incs) {
                out.put("pulse|N=" + pc[0] + "|W=" + pc[1] + "|inc=" + inc,
                        Arrays.toString(impl.pulseWaveSizes(pc[0], pc[1], inc)));
            }
        }
        StringBuilder jit = new StringBuilder();
        for (int base : new int[]{1, 2, 5, 10, 33, 100}) {
            for (double r : new double[]{0.0, 0.1, 0.25, 0.5, 0.75, 0.9, 0.999999}) {
                jit.append(base).append('@').append(r).append("->").append(impl.pulseJitter(base, r)).append(';');
            }
        }
        out.put("pulseJitter", jit.toString());

        // 批大小 / 波数分档（固定种子）
        StringBuilder mb = new StringBuilder();
        StringBuilder pw = new StringBuilder();
        for (int n : new int[]{1, 10, 11, 30, 31, 100, 101, 300, 301, 5000}) {
            Random r1 = new Random(42L + n);
            Random r2 = new Random(4242L + n);
            mb.append(n).append(':');
            pw.append(n).append(':');
            for (int i = 0; i < 12; i++) {
                mb.append(impl.miniBatchSize(n, r1)).append(',');
                pw.append(impl.pulseWaveCount(n, r2)).append(',');
            }
            mb.append(';');
            pw.append(';');
        }
        out.put("miniBatchSize", mb.toString());
        out.put("pulseWaveCount", pw.toString());
        return out;
    }

    @Test
    void legacyFormulasMatchGolden() throws Exception {
        Map<String, String> actual = scenarios(new LegacyImpl());
        if (GoldenFile.dumpIfRequested(GOLDEN, actual)) return;
        Map<String, String> golden = GoldenFile.load(GOLDEN);
        assertEquals(golden.size(), actual.size(), "scenario count");
        golden.forEach((k, v) -> assertEquals(v, actual.get(k), k));
    }

    @Test
    void calculatorMatchesGolden() throws Exception {
        Map<String, String> actual = scenarios(new CalculatorImpl());
        Map<String, String> golden = GoldenFile.load(GOLDEN);
        assertEquals(golden.size(), actual.size(), "scenario count");
        golden.forEach((k, v) -> assertEquals(v, actual.get(k), k));
    }

    /** 新旧实现随机交叉校验：随机输入下输出必须逐值相等 */
    @Test
    void calculatorMatchesLegacyOnRandomInputs() {
        Impl legacy = new LegacyImpl();
        Impl calc = new CalculatorImpl();
        Random rnd = new Random(20260101L);
        for (int i = 0; i < 20000; i++) {
            int n = 1 + rnd.nextInt(400);
            int w = 1 + rnd.nextInt(15);
            Integer inc = rnd.nextBoolean() ? null : rnd.nextInt(12) - 2;
            assertEquals(Arrays.toString(legacy.pulseWaveSizes(n, w, inc)),
                    Arrays.toString(calc.pulseWaveSizes(n, w, inc)), "pulse " + n + "/" + w + "/" + inc);
            long t = 1 + rnd.nextInt(900);
            long el = rnd.nextInt(1000);
            double k = rnd.nextDouble();
            double t0 = rnd.nextDouble() * t;
            assertEquals(legacy.sShapeTarget(n, k, t0, el), calc.sShapeTarget(n, k, t0, el));
            assertEquals(legacy.linearTarget(n, el, t), calc.linearTarget(n, el, t));
            double r = rnd.nextDouble();
            assertEquals(legacy.pulseJitter(n, r), calc.pulseJitter(n, r));
            assertEquals(legacy.sShapeMaxBatch(n), calc.sShapeMaxBatch(n));
            long seed = rnd.nextLong();
            assertEquals(legacy.miniBatchSize(n, new Random(seed)), calc.miniBatchSize(n, new Random(seed)));
            assertEquals(legacy.pulseWaveCount(n, new Random(seed)), calc.pulseWaveCount(n, new Random(seed)));
        }
    }

    /** 分档范围：batch / 波数都在各档 [min, max] 内 */
    @Test
    void tierRanges() {
        int[][] tiers = {{5, 1, 2}, {10, 1, 2}, {11, 2, 3}, {30, 2, 3}, {31, 3, 5}, {100, 3, 5},
                {101, 5, 10}, {300, 5, 10}, {301, 10, 20}, {5000, 10, 20}};
        Random rnd = new Random(7);
        for (int[] t : tiers) {
            for (int i = 0; i < 300; i++) {
                int a = RhythmCalculator.miniBatchSize(t[0], rnd);
                int b = RhythmCalculator.pulseWaveCount(t[0], rnd);
                assertTrue(a >= t[1] && a <= t[2], "miniBatch N=" + t[0] + " got " + a);
                assertTrue(b >= t[1] && b <= t[2], "waveCount N=" + t[0] + " got " + b);
            }
        }
    }

    /** 脉冲波大小不变量：总和 = N（N >= W 时每波 >= 1） */
    @Test
    void pulseWaveSizesSumInvariant() {
        Random rnd = new Random(11);
        for (int i = 0; i < 5000; i++) {
            int w = 1 + rnd.nextInt(10);
            int n = w + rnd.nextInt(300);
            Integer inc = rnd.nextBoolean() ? null : 1 + rnd.nextInt(4);
            int[] sizes = RhythmCalculator.pulseWaveSizes(n, w, inc);
            assertEquals(n, Arrays.stream(sizes).sum(), "N=" + n + " W=" + w + " inc=" + inc);
            // 旧算法在 diff<0 且某波仅 1 台时会把该波减到 <1（疑似缺陷，原样保留，运行期有 max(1, ...) 兜底），故不断言每波>=1
        }
    }
}
