package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.risk.CircuitBreakerConfig;
import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * 调度中心风控判断的集中点（无状态纯函数，不访问 DB / Redis）。
 *
 * <p>只收口<b>逻辑确实等价</b>的部分：阈值默认值、actionType 规整、最小样本门槛、
 * 「失败率 ≥ 阈值」比较、设备级累计失败判断。各调用点<b>分母口径不同</b>，故分母仍由调用方决定：
 * <ul>
 *     <li>{@code EventExecutionService.evaluateAndEnforceRisk} / {@code SyncTaskStatusListen.evaluateEventRisk}：
 *         分母 = 事件下已下发任务数，带最小样本门槛 {@link #minFailureSample(int)}，取消状态<b>计入</b>分母、不计入失败；</li>
 *     <li>{@code RpaExecutionService.isRiskThresholdExceeded}：分母 = 内容策略期望总派单数
 *         （无则退化为 totalDevices），<b>无</b>样本门槛，见 {@link #isRateAtOrAboveThreshold(int, int, double)}；</li>
 *     <li>{@code RiskStrategyExecutor}：仅生成告警文案，按设备/时间窗口统计，使用
 *         {@code deviceException.failureThreshold} 配置，见 {@link #isDeviceFailureReached(long, Integer)}。</li>
 * </ul>
 */
@Slf4j
public final class RiskPolicy {

    /** 事件级失败率默认阈值（20%）。唯一来源 {@link CircuitBreakerConfig#DEFAULT_FAILURE_RATE_THRESHOLD}（api 模块，applyDefaults 使用） */
    public static final double DEFAULT_FAILURE_RATE_THRESHOLD = CircuitBreakerConfig.DEFAULT_FAILURE_RATE_THRESHOLD;
    /** 默认熔断动作：GLOBAL_PAUSE（暂停事件，可恢复） */
    public static final String DEFAULT_ACTION_TYPE = CircuitBreakerConfig.DEFAULT_ACTION_TYPE;
    /** 事件级最小样本门槛下限：样本不足 max(3, 计划设备数) 时不触发熔断 */
    public static final int MIN_FAILURE_SAMPLE_FLOOR = 3;
    /** 设备级累计失败（FAIL + TIMEOUT）达到该次数即置 EXCEPTION（SyncTaskStatusListen 硬编码口径，非 deviceException.failureThreshold） */
    public static final long DEVICE_FAILURE_COUNT_THRESHOLD = 5L;

    public static final String ACTION_GLOBAL_PAUSE = "GLOBAL_PAUSE";
    public static final String ACTION_GLOBAL_EXIT = "GLOBAL_EXIT";
    public static final String ACTION_GLOBAL_PAUSE_DECAY_EXIT = "GLOBAL_PAUSE_DECAY_EXIT";

    /**
     * 熔断触发后「该做什么」（每个 actionType 的语义，EventExecutionService / SyncTaskStatusListen 共用）：
     * <ul>
     *     <li>{@link #PAUSE}（GLOBAL_PAUSE，「全局行为暂停」）：取消未完成任务 + 事件置 PAUSED（可恢复），不触发逐设备自然衰减离场；</li>
     *     <li>{@link #PAUSE_THEN_DECAY_EXIT}（GLOBAL_PAUSE_DECAY_EXIT，「全局暂停+衰减离场」）：同 PAUSE，
     *         并对仍有 RPA 任务在场的设备逐个调度自然衰减离场；事件仍为 PAUSED（可恢复）；</li>
     *     <li>{@link #EXIT_FAILED}（GLOBAL_EXIT，「全局自然退出」）：取消未完成任务 + 在场设备自然衰减离场 +
     *         事件置 FAILED（失败原因 RISK_CONTROL_EXIT，不可恢复）。</li>
     * </ul>
     */
    public enum RiskAction {
        PAUSE,
        PAUSE_THEN_DECAY_EXIT,
        EXIT_FAILED
    }

    /** 事件级样本门槛判定结果 */
    public enum EventRiskVerdict {
        /** 样本不足，跳过 */
        INSUFFICIENT_SAMPLE,
        /** 失败率低于阈值 */
        BELOW_THRESHOLD,
        /** 失败率 ≥ 阈值，触发熔断 */
        TRIGGERED
    }

    private RiskPolicy() {
    }

    /** 事件级失败率阈值：取熔断配置；配置缺失 / ≤0 时回落默认 0.2（已保存的显式配置值原样返回） */
    public static double resolveFailureRateThreshold(RiskConfig riskConfig) {
        CircuitBreakerConfig cb = riskConfig.getCircuitBreaker();
        if (cb == null || cb.getFailureRateThreshold() == null || cb.getFailureRateThreshold() <= 0) {
            return DEFAULT_FAILURE_RATE_THRESHOLD;
        }
        return cb.getFailureRateThreshold();
    }

    /**
     * 规整用户提交的「动作失败率阈值」（项目级默认策略落库前校验用）：
     * 非数字 / NaN / ≤0 / &gt;100 一律回落默认 {@link #DEFAULT_FAILURE_RATE_THRESHOLD}；
     * (0,100] 原样保留（与 {@code RiskConfig.applyFlatOverrides} 一致：&gt;1 视为百分比，读取时再 /100，
     * 因此前端存 20 与 0.2 都被接受，落库值保持用户原始表示）。
     */
    public static double normalizeFailureRate(Object raw) {
        if (raw instanceof Number n) {
            double v = n.doubleValue();
            if (!Double.isNaN(v) && !Double.isInfinite(v) && v > 0 && v <= 100) {
                return v;
            }
        } else if (raw instanceof String str) {
            try {
                return normalizeFailureRate(Double.valueOf(str.trim()));
            } catch (NumberFormatException ignore) {
                // fall through
            }
        }
        return DEFAULT_FAILURE_RATE_THRESHOLD;
    }

    /**
     * 规整「熔断策略 blockStrategy」：接受 GLOBAL_PAUSE / GLOBAL_EXIT / GLOBAL_PAUSE_DECAY_EXIT，
     * 以及驼峰 / 小写形式（globalPause、global-exit …，忽略大小写与 _ - 空格）；其它任何值回落默认
     * {@link #DEFAULT_ACTION_TYPE}（GLOBAL_PAUSE）。取值集合与 {@code RiskConfig} 的 actionType 一致。
     */
    public static String normalizeBlockStrategy(Object raw) {
        if (raw instanceof String s) {
            String k = s.replaceAll("[_\\-\\s]", "").toLowerCase();
            switch (k) {
                case "globalpause":
                    return ACTION_GLOBAL_PAUSE;
                case "globalexit":
                    return ACTION_GLOBAL_EXIT;
                case "globalpausedecayexit":
                    return ACTION_GLOBAL_PAUSE_DECAY_EXIT;
                default:
                    break;
            }
        }
        return DEFAULT_ACTION_TYPE;
    }

    /** actionType → 触发后的动作；null / 未识别值降级为最保守的 PAUSE */
    public static RiskAction actionFor(String actionType) {
        if (ACTION_GLOBAL_EXIT.equals(actionType)) return RiskAction.EXIT_FAILED;
        if (ACTION_GLOBAL_PAUSE_DECAY_EXIT.equals(actionType)) return RiskAction.PAUSE_THEN_DECAY_EXIT;
        return RiskAction.PAUSE;
    }

    /**
     * 熔断动作类型：缺省为 {@link #DEFAULT_ACTION_TYPE}（GLOBAL_PAUSE），未知值降级为 GLOBAL_PAUSE（事件不结束、可恢复）；
     * 要失败必须显式配置 GLOBAL_EXIT。动作语义见 {@link RiskAction} / {@link #actionFor(String)}。
     */
    public static String resolveActionType(RiskConfig riskConfig, Long eventId) {
        String actionType = riskConfig.getCircuitBreaker() != null
                && riskConfig.getCircuitBreaker().getActionType() != null
                ? riskConfig.getCircuitBreaker().getActionType()
                : DEFAULT_ACTION_TYPE;
        if (!ACTION_GLOBAL_PAUSE.equals(actionType) && !ACTION_GLOBAL_EXIT.equals(actionType)
                && !ACTION_GLOBAL_PAUSE_DECAY_EXIT.equals(actionType)) {
            log.warn("未识别的 actionType={}, 降级为 GLOBAL_PAUSE, eventId={}", actionType, eventId);
            actionType = ACTION_GLOBAL_PAUSE;
        }
        return actionType;
    }

    /** 最小样本门槛 max(3, 计划设备数) */
    public static int minFailureSample(int totalDevices) {
        return Math.max(MIN_FAILURE_SAMPLE_FLOOR, totalDevices);
    }

    /** 失败率 = 失败数 / 分母（调用方保证分母 &gt; 0） */
    public static double failureRate(int failureCount, int denominator) {
        return (double) failureCount / denominator;
    }

    /**
     * 事件级评估（样本门槛 + 失败率 ≥ 阈值），供 EventExecutionService / SyncTaskStatusListen 共用。
     *
     * @param sampleSize 事件下已下发任务数
     */
    public static EventRiskVerdict evaluateEvent(int failureCount, int sampleSize, int totalDevices, double threshold) {
        if (sampleSize < minFailureSample(totalDevices)) {
            return EventRiskVerdict.INSUFFICIENT_SAMPLE;
        }
        double rate = failureRate(failureCount, sampleSize);
        return rate < threshold ? EventRiskVerdict.BELOW_THRESHOLD : EventRiskVerdict.TRIGGERED;
    }

    /** 无样本门槛的失败率比较：分母 ≤ 0 → false；失败率 ≥ 阈值 → true（RpaExecutionService 口径） */
    public static boolean isRateAtOrAboveThreshold(int failureCount, int denominator, double threshold) {
        if (denominator <= 0) return false;
        return failureRate(failureCount, denominator) >= threshold;
    }

    /** 设备级：累计失败次数达到硬编码阈值 {@value #DEVICE_FAILURE_COUNT_THRESHOLD} */
    public static boolean isDeviceFailureReached(long failureCount) {
        return failureCount >= DEVICE_FAILURE_COUNT_THRESHOLD;
    }

    /** 设备级：累计失败次数达到配置阈值（deviceException.failureThreshold）；阈值缺失 → false */
    public static boolean isDeviceFailureReached(long failureCount, Integer configuredThreshold) {
        return configuredThreshold != null && failureCount >= configuredThreshold;
    }

    // ------------------------------------------------------------------ 「排除异常设备」唯一读取入口

    /** 无任何配置时「排除异常设备」的默认值：排除。 */
    public static final boolean DEFAULT_EXCLUDE_EXCEPTION = true;

    /**
     * 「排除异常设备（EXCEPTION）」的唯一读取方法，选设备的各条路径都必须调用它，不得各自解析。
     * <p>
     * 优先级：
     * <ol>
     *     <li>{@code deviceException.excludeEnabled}（新键，嵌套）——只要存在且能解析为布尔就以它为准；</li>
     *     <li>仅当新键缺失/不可解析时，回退读旧键 {@code deviceExclusion}（扁平；前端风控表单、
     *         {@code DispatchCoreServiceImpl} 建事件时写的就是它），避免历史数据行为突变；</li>
     *     <li>两者都没有（含 content 为 null / 空 / 没有风控策略）→ {@link #DEFAULT_EXCLUDE_EXCEPTION}（排除）。</li>
     * </ol>
     *
     * @param riskContent RISK_STRATEGY 的 content；没有风控策略传 null
     * @return true=排除 EXCEPTION 设备；false=允许 EXCEPTION 设备参与
     */
    public static boolean resolveExcludeException(Map<String, Object> riskContent) {
        if (riskContent == null || riskContent.isEmpty()) {
            return DEFAULT_EXCLUDE_EXCEPTION;
        }
        Object nested = riskContent.get("deviceException");
        if (nested instanceof Map<?, ?> m) {
            Boolean v = toBoolean(m.get("excludeEnabled"));
            if (v != null) return v;
        }
        Boolean legacy = toBoolean(riskContent.get("deviceExclusion"));
        if (legacy != null) return legacy;
        return DEFAULT_EXCLUDE_EXCEPTION;
    }

    /**
     * 项目级（没有单一事件上下文，如线索转化）的「排除异常设备」口径：对项目下生效事件的风控策略逐个走
     * {@link #resolveExcludeException}，<b>任一事件要求排除即排除</b>；只有「至少有一个事件，且每个事件的风控策略都
     * 明确允许异常设备」才返回 false。没有事件 / 事件没有风控策略（元素为 null）一律按默认（排除）。
     *
     * @param contentsPerEvent 每个事件的 RISK_STRATEGY content，没有策略的事件传 null 元素；集合为 null / 空 → 排除
     */
    public static boolean resolveExcludeExceptionForEvents(java.util.Collection<Map<String, Object>> contentsPerEvent) {
        if (contentsPerEvent == null || contentsPerEvent.isEmpty()) {
            return DEFAULT_EXCLUDE_EXCEPTION;
        }
        for (Map<String, Object> content : contentsPerEvent) {
            if (resolveExcludeException(content)) {
                return true;
            }
        }
        return false;
    }

    private static Boolean toBoolean(Object o) {
        if (o instanceof Boolean b) return b;
        if (o instanceof String s) {
            if ("true".equalsIgnoreCase(s.trim())) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(s.trim())) return Boolean.FALSE;
        }
        return null;
    }
}
