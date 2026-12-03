package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy.EventRiskVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 固化风控判断的口径（比较符、样本门槛、默认值），与重构前各调用点一致 */
class RiskPolicyTest {

    @Test
    void minSampleIsMaxOf3AndPlanned() {
        assertEquals(3, RiskPolicy.minFailureSample(0));
        assertEquals(3, RiskPolicy.minFailureSample(2));
        assertEquals(3, RiskPolicy.minFailureSample(3));
        assertEquals(10, RiskPolicy.minFailureSample(10));
    }

    @Test
    void eventVerdictUsesGreaterOrEqualAndSampleGate() {
        // 样本不足
        assertEquals(EventRiskVerdict.INSUFFICIENT_SAMPLE, RiskPolicy.evaluateEvent(2, 2, 2, 0.2));
        assertEquals(EventRiskVerdict.INSUFFICIENT_SAMPLE, RiskPolicy.evaluateEvent(5, 9, 10, 0.2));
        // 恰好等于阈值：触发（>=）
        assertEquals(EventRiskVerdict.TRIGGERED, RiskPolicy.evaluateEvent(2, 10, 10, 0.2));
        assertEquals(EventRiskVerdict.BELOW_THRESHOLD, RiskPolicy.evaluateEvent(1, 10, 10, 0.2));
    }

    @Test
    void rpaRateHasNoSampleGate() {
        assertFalse(RiskPolicy.isRateAtOrAboveThreshold(1, 0, 0.2));
        assertFalse(RiskPolicy.isRateAtOrAboveThreshold(1, -1, 0.2));
        assertTrue(RiskPolicy.isRateAtOrAboveThreshold(1, 5, 0.2));
        assertFalse(RiskPolicy.isRateAtOrAboveThreshold(1, 6, 0.2));
    }

    @Test
    void deviceThresholds() {
        assertFalse(RiskPolicy.isDeviceFailureReached(4));
        assertTrue(RiskPolicy.isDeviceFailureReached(5));
        assertFalse(RiskPolicy.isDeviceFailureReached(3, null));
        assertTrue(RiskPolicy.isDeviceFailureReached(3, 3));
        assertFalse(RiskPolicy.isDeviceFailureReached(2, 3));
    }

    @Test
    void thresholdAndActionTypeDefaults() {
        RiskConfig cfg = RiskConfig.fromMap(null);
        cfg.applyDefaults();
        // 决定 1/2：缺省阈值 0.2、缺省动作 GLOBAL_PAUSE（applyDefaults 与 RiskPolicy 一致）
        assertEquals(0.2, RiskPolicy.resolveFailureRateThreshold(cfg), 1e-12);
        assertEquals(0.2, RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD, 1e-12);
        assertEquals(0.2, cfg.getCircuitBreaker().getFailureRateThreshold(), 1e-12);
        assertEquals("GLOBAL_PAUSE", cfg.getCircuitBreaker().getActionType());
        assertEquals("GLOBAL_PAUSE", RiskPolicy.DEFAULT_ACTION_TYPE);
        assertEquals("GLOBAL_PAUSE", RiskPolicy.resolveActionType(cfg, 1L));
        RiskConfig noDefaults = new RiskConfig();
        assertEquals(0.2, RiskPolicy.resolveFailureRateThreshold(noDefaults), 1e-12);
        assertEquals("GLOBAL_PAUSE", RiskPolicy.resolveActionType(noDefaults, 1L));

        // 已保存的显式配置不被默认值覆盖
        Map<String, Object> m = new HashMap<>();
        m.put("actionFailureRate", 35.0);
        RiskConfig cfg2 = RiskConfig.fromMap(m);
        cfg2.applyDefaults();
        assertEquals(0.35, RiskPolicy.resolveFailureRateThreshold(cfg2), 1e-12);
        Map<String, Object> cbMap = new HashMap<>();
        cbMap.put("failureRateThreshold", 0.3);
        cbMap.put("actionType", "GLOBAL_PAUSE_DECAY_EXIT");
        Map<String, Object> m4 = new HashMap<>();
        m4.put("circuitBreaker", cbMap);
        RiskConfig cfg4 = RiskConfig.fromMap(m4);
        cfg4.applyDefaults();
        assertEquals(0.3, RiskPolicy.resolveFailureRateThreshold(cfg4), 1e-12);
        assertEquals("GLOBAL_PAUSE_DECAY_EXIT", RiskPolicy.resolveActionType(cfg4, 1L));

        Map<String, Object> m3 = new HashMap<>();
        m3.put("blockStrategy", "GLOBAL_EXIT");
        RiskConfig cfg3 = RiskConfig.fromMap(m3);
        cfg3.applyDefaults();
        assertEquals("GLOBAL_EXIT", RiskPolicy.resolveActionType(cfg3, 1L));
    }

    @Test
    void unknownActionTypeDegradesToPause() {
        Map<String, Object> cbMap = new HashMap<>();
        cbMap.put("actionType", "FOO");
        Map<String, Object> m = new HashMap<>();
        m.put("circuitBreaker", cbMap);
        RiskConfig cfg = RiskConfig.fromMap(m);
        cfg.applyDefaults();
        assertEquals("GLOBAL_PAUSE", RiskPolicy.resolveActionType(cfg, 1L));
    }

    @Test
    void actionTypeToActionMapping() {
        assertEquals(RiskPolicy.RiskAction.PAUSE, RiskPolicy.actionFor("GLOBAL_PAUSE"));
        assertEquals(RiskPolicy.RiskAction.PAUSE_THEN_DECAY_EXIT, RiskPolicy.actionFor("GLOBAL_PAUSE_DECAY_EXIT"));
        assertEquals(RiskPolicy.RiskAction.EXIT_FAILED, RiskPolicy.actionFor("GLOBAL_EXIT"));
        // 未知 / null 降级为最保守的暂停
        assertEquals(RiskPolicy.RiskAction.PAUSE, RiskPolicy.actionFor(null));
        assertEquals(RiskPolicy.RiskAction.PAUSE, RiskPolicy.actionFor("FOO"));
    }

    // ------------------------------------------------------------ P2B 决定1：「排除异常设备」唯一读取入口

    @Test
    void excludeExceptionDefaultsToTrue() {
        assertTrue(RiskPolicy.resolveExcludeException(null));
        assertTrue(RiskPolicy.resolveExcludeException(new HashMap<>()));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("actionFailureRate", 20.0)));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceException", Map.of("failureThreshold", 3))));
    }

    @Test
    void excludeExceptionNewKeyWins() {
        assertFalse(RiskPolicy.resolveExcludeException(Map.of("deviceException", Map.of("excludeEnabled", false))));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceException", Map.of("excludeEnabled", true))));
        // 新旧键同时存在：以新键为准
        assertFalse(RiskPolicy.resolveExcludeException(
                Map.of("deviceException", Map.of("excludeEnabled", false), "deviceExclusion", true)));
        assertTrue(RiskPolicy.resolveExcludeException(
                Map.of("deviceException", Map.of("excludeEnabled", true), "deviceExclusion", false)));
    }

    @Test
    void excludeExceptionFallsBackToLegacyKeyOnlyWhenNewKeyMissing() {
        assertFalse(RiskPolicy.resolveExcludeException(Map.of("deviceExclusion", false)));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceExclusion", true)));
        // 新键所在的嵌套对象存在但没有 excludeEnabled：仍回退旧键
        assertFalse(RiskPolicy.resolveExcludeException(
                Map.of("deviceException", Map.of("failureThreshold", 3), "deviceExclusion", false)));
        // 新键值无法解析为布尔：回退旧键
        Map<String, Object> bad = new HashMap<>();
        bad.put("deviceException", Map.of("excludeEnabled", 123));
        bad.put("deviceExclusion", false);
        assertFalse(RiskPolicy.resolveExcludeException(bad));
    }

    @Test
    void excludeExceptionToleratesStringsAndGarbage() {
        assertFalse(RiskPolicy.resolveExcludeException(Map.of("deviceExclusion", "false")));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceExclusion", " TRUE ")));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceExclusion", "maybe")));
        assertTrue(RiskPolicy.resolveExcludeException(Map.of("deviceException", "notAMap")));
    }

    @Test
    @DisplayName("项目级读取口径 resolveExcludeExceptionForEvents：任一事件排除即排除；全部明确允许才放行；空 / null → 排除")
    void resolveExcludeExceptionForEvents() {
        Map<String, Object> off = Map.of("deviceException", Map.of("excludeEnabled", false));
        Map<String, Object> on = Map.of("deviceException", Map.of("excludeEnabled", true));
        assertTrue(RiskPolicy.resolveExcludeExceptionForEvents(null));
        assertTrue(RiskPolicy.resolveExcludeExceptionForEvents(java.util.List.of()));
        assertFalse(RiskPolicy.resolveExcludeExceptionForEvents(java.util.List.of(off)));
        assertFalse(RiskPolicy.resolveExcludeExceptionForEvents(java.util.List.of(off, off)));
        assertTrue(RiskPolicy.resolveExcludeExceptionForEvents(java.util.List.of(off, on)));
        assertTrue(RiskPolicy.resolveExcludeExceptionForEvents(java.util.Arrays.asList(off, null)));
    }
}
