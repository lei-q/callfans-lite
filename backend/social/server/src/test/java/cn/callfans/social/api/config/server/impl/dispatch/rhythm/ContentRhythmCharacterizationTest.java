package cn.callfans.social.api.config.server.impl.dispatch.rhythm;

import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.ContentRhythmEnum;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 特征测试：固化 {@code ContentScheduleService} 内容节奏（延迟数组 / 总时长 T / 默认波数）的输出。
 * 金标在重构前由旧的 private 实现生成，重构后同一份金标必须仍然通过。
 */
class ContentRhythmCharacterizationTest {

    private static final String GOLDEN = "content-rhythm.golden";

    private final ContentScheduleService service =
            Mockito.mock(ContentScheduleService.class, Mockito.CALLS_REAL_METHODS);

    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = ContentScheduleService.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(service, args);
    }

    private int delay(ContentScheduleConfig cfg, int idx, int total, long t) throws Exception {
        return (int) call("computeDelaySeconds",
                new Class<?>[]{ContentScheduleConfig.class, int.class, int.class, long.class},
                cfg, idx, total, t);
    }

    private long duration(ContentScheduleConfig cfg, int totalToFire, DispatchEvent ev) throws Exception {
        return (long) call("computeTotalDurationSec",
                new Class<?>[]{ContentScheduleConfig.class, int.class, DispatchEvent.class},
                cfg, totalToFire, ev);
    }

    private int rounds(int n) throws Exception {
        return (int) call("getDefaultRounds", new Class<?>[]{int.class}, n);
    }

    private static Map<String, Object> p(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private Map<String, String> scenarios() throws Exception {
        Map<String, String> out = new TreeMap<>();

        Object[][] rhythms = {
                {"null", null, null},
                {"IMMEDIATE", ContentRhythmEnum.IMMEDIATE, null},
                {"LINEAR", ContentRhythmEnum.LINEAR, null},
                {"WAVE-default", ContentRhythmEnum.WAVE_INCREMENT, null},
                {"WAVE-r3-i7", ContentRhythmEnum.WAVE_INCREMENT, p("rounds", 3, "waveInterval", 7)},
                {"WAVE-r50", ContentRhythmEnum.WAVE_INCREMENT, p("rounds", 50)},
                {"WAVE-rstr4-ineg", ContentRhythmEnum.WAVE_INCREMENT, p("rounds", "4", "waveInterval", -1)},
                {"WAVE-rbad", ContentRhythmEnum.WAVE_INCREMENT, p("rounds", "abc", "waveInterval", 0)},
                {"S-novariant", ContentRhythmEnum.S_LINEAR, null},
                {"S-A", ContentRhythmEnum.S_LINEAR, p("variant", "A")},
                {"S-B", ContentRhythmEnum.S_LINEAR, p("variant", "B")},
                {"S-C", ContentRhythmEnum.S_LINEAR, p("variant", "C")},
                {"S-c", ContentRhythmEnum.S_LINEAR, p("variant", "c")},
                {"S-b", ContentRhythmEnum.S_LINEAR, p("variant", "b")},
                {"S-x", ContentRhythmEnum.S_LINEAR, p("variant", "x")},
                {"S-blank", ContentRhythmEnum.S_LINEAR, p("variant", "  ")},
                {"S-nonstring", ContentRhythmEnum.S_LINEAR, p("variant", 5)},
        };
        int[] totals = {0, 1, 2, 3, 5, 10, 11, 37, 120, 301};
        long[] ts = {0, 1, 30, 60, 222, 720};
        for (Object[] r : rhythms) {
            @SuppressWarnings("unchecked")
            ContentScheduleConfig cfg = ContentScheduleConfig.builder()
                    .rhythm((ContentRhythmEnum) r[1]).params((Map<String, Object>) r[2]).build();
            for (int n : totals) {
                for (long t : ts) {
                    int[] arr = new int[n];
                    for (int i = 0; i < n; i++) arr[i] = delay(cfg, i, n, t);
                    out.put("delay|" + r[0] + "|N=" + n + "|T=" + t, Arrays.toString(arr));
                }
            }
        }

        // 总时长 T
        DispatchEvent noTime = new DispatchEvent();
        DispatchEvent withTime = new DispatchEvent();
        withTime.setStartTime(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        withTime.setEndTime(LocalDateTime.of(2026, 1, 1, 10, 25, 30));
        DispatchEvent reversed = new DispatchEvent();
        reversed.setStartTime(LocalDateTime.of(2026, 1, 1, 10, 30, 0));
        reversed.setEndTime(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        DispatchEvent tiny = new DispatchEvent();
        tiny.setStartTime(LocalDateTime.of(2026, 1, 1, 10, 0, 0));
        tiny.setEndTime(LocalDateTime.of(2026, 1, 1, 10, 0, 20));
        Object[][] evs = {{"noTime", noTime}, {"withTime", withTime}, {"reversed", reversed}, {"tiny", tiny}};
        Integer[] mins = {null, 0, -3, 5, 120};
        Integer[] dens = {null, 0, -1, 1, 7, 10, 25};
        int[] fires = {-1, 0, 1, 7, 25, 100, 999};
        for (Object[] ev : evs) {
            for (Integer m : mins) {
                for (Integer d : dens) {
                    for (int f : fires) {
                        ContentScheduleConfig cfg = ContentScheduleConfig.builder()
                                .durationMinutes(m).interactionDensity(d).build();
                        out.put("duration|" + ev[0] + "|min=" + m + "|den=" + d + "|fire=" + f,
                                String.valueOf(duration(cfg, f, (DispatchEvent) ev[1])));
                    }
                }
            }
        }

        // 默认波数
        StringBuilder sb = new StringBuilder();
        for (int n : new int[]{-5, 0, 1, 9, 10, 11, 29, 30, 31, 99, 100, 101, 299, 300, 301, 5000}) {
            sb.append(n).append("->").append(rounds(n)).append(';');
        }
        out.put("defaultRounds", sb.toString());
        return out;
    }

    /** 重构后直接调用纯函数 RhythmCalculator，必须与同一份金标一致 */
    @Test
    void calculatorMatchesGolden() throws Exception {
        Map<String, String> golden = GoldenFile.load(GOLDEN);
        Map<String, String> viaService = scenarios();
        // 通过 service 私有方法得到的结果（已委托给 RhythmCalculator）与金标逐项一致
        for (Map.Entry<String, String> e : golden.entrySet()) {
            assertEquals(e.getValue(), viaService.get(e.getKey()), e.getKey());
        }
        // 直接调用 RhythmCalculator：抽查所有 delay 场景
        for (ContentRhythmEnum r : ContentRhythmEnum.values()) {
            for (int n : new int[]{1, 2, 10, 37, 120}) {
                int[] arr = new int[n];
                for (int i = 0; i < n; i++) arr[i] = RhythmCalculator.contentDelaySeconds(r, null, i, n, 222);
                String key = "delay|" + (r == ContentRhythmEnum.IMMEDIATE ? "IMMEDIATE"
                        : r == ContentRhythmEnum.LINEAR ? "LINEAR"
                        : r == ContentRhythmEnum.S_LINEAR ? "S-novariant" : "WAVE-default")
                        + "|N=" + n + "|T=222";
                assertEquals(golden.get(key), Arrays.toString(arr), key);
            }
        }
    }

    @Test
    void contentRhythmMatchesGolden() throws Exception {
        Map<String, String> actual = scenarios();
        if (GoldenFile.dumpIfRequested(GOLDEN, actual)) return;
        Map<String, String> golden = GoldenFile.load(GOLDEN);
        assertEquals(golden.size(), actual.size(), "scenario count");
        for (Map.Entry<String, String> e : golden.entrySet()) {
            assertEquals(e.getValue(), actual.get(e.getKey()), e.getKey());
        }
    }
}
