package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventEditPlanner;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目级默认策略（纯逻辑，无 I/O）：存储为 social_dispatch_project.default_strategy 的 JSON，
 * 结构与事件策略一致：{@code {behaviorStrategy:{..}, riskStrategy:{..}, contentStrategy:{..}}}，
 * 每类的内部键与 {@code social_event_strategy.content} 完全相同（见 EventEditPlanner.build*Strategy）。
 * 只对「之后新建的事件」生效，已存在事件不受影响。
 */
public final class ProjectStrategyPolicy {

    public static final String BEHAVIOR = "behaviorStrategy";
    public static final String RISK = "riskStrategy";
    public static final String CONTENT = "contentStrategy";
    private static final List<String> KEYS = List.of(BEHAVIOR, RISK, CONTENT);

    /** 事件个体数据，不从项目默认继承 */
    private static final String BEHAVIOR_EVENT_SPECIFIC = "totalDevices";
    private static final List<String> CONTENT_EVENT_SPECIFIC = List.of("topics", "topicPool");

    private ProjectStrategyPolicy() {
    }

    /** 没保存过时的默认值：直接复用 addEvent 对「全空请求」构造出的三类策略。 */
    public static Map<String, Object> defaultStrategy() {
        DispatchEventAddDTO empty = new DispatchEventAddDTO();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(BEHAVIOR, EventEditPlanner.buildBehaviorStrategy(empty));
        m.put(RISK, EventEditPlanner.buildRiskStrategy(empty));
        m.put(CONTENT, EventEditPlanner.buildContentStrategy(empty));
        return m;
    }

    private static final List<String> FLAT_BEHAVIOR = List.of("entryRhythm", "exitRhythm", "operationFrequency",
            "customOperationFrequency", "executeCycle", "customCycle", "expansionMode", "dynamicResponse", "deviceSelection");
    private static final List<String> FLAT_RISK = List.of("actionFailureRate", "blockStrategy", "deviceExclusion",
            "abnormalDeviceRecord", "circuitBreaker", "deviceException");
    private static final List<String> FLAT_CONTENT = List.of("interactionMode", "interactionIntimacy", "topicControl",
            "matchTag", "topicDeviceType", "topicDeviceAssign", "topicPoolType");

    /**
     * 落库前规整：入参可以是分组结构 {behaviorStrategy,riskStrategy,contentStrategy}，也可以是平铺对象
     * （entryRhythm / actionFailureRate / blockStrategy / dynamicResponse ... 按键归入三类；同名时分组优先）。
     * 只保留三类 Map；非法值不落库：
     * 失败率阈值非法回落默认、blockStrategy 经 {@link RiskPolicy#normalizeBlockStrategy} 规整（驼峰/小写接受，非法回落默认）、
     * entryRhythm / exitRhythm / operationFrequency 不是对应枚举名则丢弃该键、dynamicResponse 数值字段非法则丢弃该键。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> sanitize(Map<String, Object> input) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (input == null) {
            return out;
        }
        Map<String, Object> behavior = new HashMap<>();
        Map<String, Object> risk = new HashMap<>();
        Map<String, Object> content = new HashMap<>();
        boolean any = false;
        for (String k : FLAT_BEHAVIOR) {
            if (input.containsKey(k)) { behavior.put(k, input.get(k)); any = true; }
        }
        for (String k : FLAT_RISK) {
            if (input.containsKey(k)) { risk.put(k, input.get(k)); any = true; }
        }
        for (String k : FLAT_CONTENT) {
            if (input.containsKey(k)) { content.put(k, input.get(k)); any = true; }
        }
        if (any) {
            if (!behavior.isEmpty()) out.put(BEHAVIOR, behavior);
            if (!risk.isEmpty()) out.put(RISK, risk);
            if (!content.isEmpty()) out.put(CONTENT, content);
        }
        for (String k : KEYS) {
            Object v = input.get(k);
            if (v instanceof Map<?, ?> m) {
                Map<String, Object> merged = out.get(k) instanceof Map<?, ?> prev
                        ? new HashMap<>((Map<String, Object>) prev) : new HashMap<>();
                merged.putAll((Map<String, Object>) m);
                out.put(k, merged);
            }
        }
        if (out.get(BEHAVIOR) instanceof Map<?, ?> bm) {
            sanitizeBehavior((Map<String, Object>) bm);
        }
        if (out.get(RISK) instanceof Map<?, ?> rm) {
            sanitizeRisk((Map<String, Object>) rm);
        }
        return out;
    }

    private static void sanitizeBehavior(Map<String, Object> bs) {
        retainEnumName(bs, "entryRhythm", cn.callfans.social.api.config.api.enums.EntryRhythmEnum.class);
        retainEnumName(bs, "exitRhythm", cn.callfans.social.api.config.api.enums.ExitRhythmEnum.class);
        retainEnumName(bs, "operationFrequency", cn.callfans.social.api.config.api.enums.OperationFrequencyEnum.class);
        if (bs.containsKey("dynamicResponse")) {
            Object dr = bs.get("dynamicResponse");
            if (dr instanceof Map<?, ?> m) {
                Map<String, Object> clean = new HashMap<>();
                Object metric = m.get("monitorMetric");
                if (metric instanceof String ms && !ms.isBlank()) {
                    clean.put("monitorMetric", ms.trim());
                }
                Integer max = positiveInt(m.get("maxDevices"), true);
                if (max != null) clean.put("maxDevices", max);
                Integer interval = positiveInt(m.get("adjustmentIntervalSeconds"), false);
                if (interval != null) clean.put("adjustmentIntervalSeconds", interval);
                if (clean.isEmpty()) bs.remove("dynamicResponse"); else bs.put("dynamicResponse", clean);
            } else {
                bs.remove("dynamicResponse");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void sanitizeRisk(Map<String, Object> rs) {
        if (rs.containsKey("actionFailureRate")) {
            rs.put("actionFailureRate", RiskPolicy.normalizeFailureRate(rs.get("actionFailureRate")));
        }
        if (rs.containsKey("blockStrategy")) {
            rs.put("blockStrategy", RiskPolicy.normalizeBlockStrategy(rs.get("blockStrategy")));
        }
        Object cb = rs.get("circuitBreaker");
        if (cb instanceof Map<?, ?> cbm) {
            Map<String, Object> cbc = new HashMap<>((Map<String, Object>) cbm);
            if (cbc.containsKey("failureRateThreshold")) {
                cbc.put("failureRateThreshold", RiskPolicy.normalizeFailureRate(cbc.get("failureRateThreshold")));
            }
            if (cbc.containsKey("actionType")) {
                cbc.put("actionType", RiskPolicy.normalizeBlockStrategy(cbc.get("actionType")));
            }
            rs.put("circuitBreaker", cbc);
        }
        for (String boolKey : List.of("deviceExclusion", "abnormalDeviceRecord")) {
            if (rs.containsKey(boolKey) && !(rs.get(boolKey) instanceof Boolean)) {
                Object v = rs.get(boolKey);
                if (v instanceof String str && ("true".equalsIgnoreCase(str.trim()) || "false".equalsIgnoreCase(str.trim()))) {
                    rs.put(boolKey, Boolean.valueOf(str.trim()));
                } else {
                    rs.remove(boolKey);
                }
            }
        }
    }

    private static <E extends Enum<E>> void retainEnumName(Map<String, Object> m, String key, Class<E> type) {
        if (!m.containsKey(key)) {
            return;
        }
        Object v = m.get(key);
        if (v instanceof String s) {
            try {
                m.put(key, Enum.valueOf(type, s.trim().toUpperCase()).name());
                return;
            } catch (IllegalArgumentException ignore) {
                // fall through
            }
        }
        m.remove(key);
    }

    private static Integer positiveInt(Object raw, boolean allowZero) {
        Double d = null;
        if (raw instanceof Number n) {
            d = n.doubleValue();
        } else if (raw instanceof String s) {
            try {
                d = Double.valueOf(s.trim());
            } catch (NumberFormatException ignore) {
                return null;
            }
        }
        if (d == null || d.isNaN() || d.isInfinite() || d > Integer.MAX_VALUE || d < 0 || (d == 0 && !allowZero)) {
            return null;
        }
        return d.intValue();
    }

    /** 查询返回：已保存的覆盖默认（按类整体替换）；保证三个键都在。 */
    public static Map<String, Object> resolveForQuery(Map<String, Object> saved) {
        Map<String, Object> out = defaultStrategy();
        if (saved != null) {
            for (String k : KEYS) {
                if (saved.get(k) instanceof Map<?, ?>) {
                    out.put(k, saved.get(k));
                }
            }
        }
        return out;
    }

    public static Map<String, Object> parse(String json, ObjectMapper om) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return om.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * addEvent 用：以项目默认为底，请求显式给出的键覆盖之；项目没保存过则原样返回请求构造结果。
     *
     * @param base     项目已保存的某类策略（可为 null）
     * @param explicit 由 addEvent 请求构造的该类策略
     * @param category BEHAVIOR / RISK / CONTENT，用于剔除事件个体数据
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> overlay(Object base, Map<String, Object> explicit, String category) {
        if (!(base instanceof Map<?, ?> bm) || bm.isEmpty()) {
            return explicit;
        }
        Map<String, Object> merged = new HashMap<>((Map<String, Object>) bm);
        if (BEHAVIOR.equals(category)) {
            merged.remove(BEHAVIOR_EVENT_SPECIFIC);
        } else if (CONTENT.equals(category)) {
            CONTENT_EVENT_SPECIFIC.forEach(merged::remove);
        }
        if (explicit != null) {
            merged.putAll(explicit);
        }
        return merged;
    }
}
