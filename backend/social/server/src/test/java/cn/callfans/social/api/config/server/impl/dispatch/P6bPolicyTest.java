package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("unchecked")
class P6bPolicyTest {

    // ---------------------------------------------------------------- B8 EventFinalStatusPolicy

    @Test
    @DisplayName("B8·终态：失败率=(FAIL+TIMEOUT)/(总-CANCEL)，≥阈值 FAILED，低于阈值但有失败 FINISHED")
    void finalStatusThreshold() {
        // 10 个里 1 个失败 = 10% < 20% → FINISHED
        assertEquals(ProjectEventStatusEnum.FINISHED, EventFinalStatusPolicy.resolve(9, 1, 0, 0, 0.2));
        // 恰好 20% → FAILED（≥）
        assertEquals(ProjectEventStatusEnum.FAILED, EventFinalStatusPolicy.resolve(8, 1, 1, 0, 0.2));
        // TIMEOUT 同样算失败
        assertEquals(ProjectEventStatusEnum.FAILED, EventFinalStatusPolicy.resolve(0, 0, 3, 0, 0.2));
        // 全部成功
        assertEquals(ProjectEventStatusEnum.FINISHED, EventFinalStatusPolicy.resolve(5, 0, 0, 0, 0.2));
        // 自定义阈值 50%
        assertEquals(ProjectEventStatusEnum.FINISHED, EventFinalStatusPolicy.resolve(6, 4, 0, 0, 0.5));
        assertEquals(ProjectEventStatusEnum.FAILED, EventFinalStatusPolicy.resolve(5, 5, 0, 0, 0.5));
    }

    @Test
    @DisplayName("B8·终态：CANCEL 不进分母；全部 CANCEL → CANCELLED；没有任何任务（纯水位事件）→ FINISHED")
    void finalStatusCancelExcluded() {
        // 1 失败 / (1 失败 + 9 成功) = 10%，另有 10 个 CANCEL 不计入 → FINISHED（若计入分母更低，若不排除则不同：2 失败 + 18 cancel）
        assertEquals(ProjectEventStatusEnum.FAILED, EventFinalStatusPolicy.resolve(8, 2, 0, 100, 0.2));
        assertEquals(ProjectEventStatusEnum.CANCELLED, EventFinalStatusPolicy.resolve(0, 0, 0, 7, 0.2));
        assertEquals(ProjectEventStatusEnum.FINISHED, EventFinalStatusPolicy.resolve(0, 0, 0, 0, 0.2));
        assertEquals(0.1, EventFinalStatusPolicy.failureRate(9, 1, 0), 1e-9);
        assertEquals(0.0, EventFinalStatusPolicy.failureRate(0, 0, 0), 1e-9);
    }

    @Test
    @DisplayName("B8·终态：按任务集合统计 + 风控策略阈值解析（actionFailureRate 百分数 / 小数 / 缺失默认 0.2）")
    void finalStatusFromTasksAndThreshold() {
        List<DispatchJobTask> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) tasks.add(task(TaskStatusEnum.SUCCESS));
        tasks.add(task(TaskStatusEnum.FAIL));
        tasks.add(task(TaskStatusEnum.CANCEL));
        assertEquals(ProjectEventStatusEnum.FINISHED, EventFinalStatusPolicy.resolve(tasks, 0.2), "1/9=11%");
        tasks.add(task(TaskStatusEnum.TIMEOUT));
        assertEquals(ProjectEventStatusEnum.FAILED, EventFinalStatusPolicy.resolve(tasks, 0.2), "2/10=20%");

        assertEquals(0.2, EventFinalStatusPolicy.thresholdOf(null), 1e-9);
        assertEquals(0.2, EventFinalStatusPolicy.thresholdOf(Map.of()), 1e-9);
        assertEquals(0.5, EventFinalStatusPolicy.thresholdOf(Map.of("actionFailureRate", 50)), 1e-9);
        assertEquals(0.3, EventFinalStatusPolicy.thresholdOf(Map.of("actionFailureRate", 0.3)), 1e-9);
    }

    private static DispatchJobTask task(TaskStatusEnum st) {
        DispatchJobTask t = new DispatchJobTask();
        t.setTaskStatus(st);
        return t;
    }

    // ---------------------------------------------------------------- RiskPolicy 规整

    @Test
    @DisplayName("失败率阈值规整：(0,100] 保留，其余回落默认 0.2")
    void normalizeFailureRate() {
        assertEquals(0.2, RiskPolicy.normalizeFailureRate(null));
        assertEquals(0.2, RiskPolicy.normalizeFailureRate(0));
        assertEquals(0.2, RiskPolicy.normalizeFailureRate(-1));
        assertEquals(0.2, RiskPolicy.normalizeFailureRate(100.5));
        assertEquals(0.2, RiskPolicy.normalizeFailureRate("abc"));
        assertEquals(0.2, RiskPolicy.normalizeFailureRate(Double.NaN));
        assertEquals(0.35, RiskPolicy.normalizeFailureRate(0.35));
        assertEquals(20.0, RiskPolicy.normalizeFailureRate(20));
        assertEquals(1.0, RiskPolicy.normalizeFailureRate("1"));
    }

    @Test
    @DisplayName("熔断策略规整：GLOBAL_PAUSE/globalPause/global-exit 等映射到标准值；非法值回落 GLOBAL_PAUSE")
    void normalizeBlockStrategy() {
        assertEquals("GLOBAL_PAUSE", RiskPolicy.normalizeBlockStrategy("globalPause"));
        assertEquals("GLOBAL_PAUSE", RiskPolicy.normalizeBlockStrategy("GLOBAL_PAUSE"));
        assertEquals("GLOBAL_EXIT", RiskPolicy.normalizeBlockStrategy("global-exit"));
        assertEquals("GLOBAL_EXIT", RiskPolicy.normalizeBlockStrategy("GLOBAL_EXIT"));
        assertEquals("GLOBAL_PAUSE_DECAY_EXIT", RiskPolicy.normalizeBlockStrategy("globalPauseDecayExit"));
        assertEquals("GLOBAL_PAUSE", RiskPolicy.normalizeBlockStrategy("nope"));
        assertEquals("GLOBAL_PAUSE", RiskPolicy.normalizeBlockStrategy(null));
        assertEquals("GLOBAL_PAUSE", RiskPolicy.normalizeBlockStrategy(5));
    }

    // ---------------------------------------------------------------- 项目策略 平铺 / 分组

    @Test
    @DisplayName("项目策略·平铺对象按键归入三类；blockStrategy / 失败率 / 枚举 / dynamicResponse 规整；非法值不落库")
    void sanitizeFlatStrategy() {
        Map<String, Object> flat = new LinkedHashMap<>();
        flat.put("entryRhythm", "linear");
        flat.put("exitRhythm", "NOT_A_RHYTHM");
        flat.put("operationFrequency", "BOGUS");
        flat.put("customOperationFrequency", "5-10");
        flat.put("actionFailureRate", 999);
        flat.put("blockStrategy", "globalExit");
        flat.put("deviceExclusion", "false");
        flat.put("dynamicResponse", new LinkedHashMap<>(Map.of("monitorMetric", "online", "maxDevices", "30",
                "adjustmentIntervalSeconds", -3)));
        flat.put("garbage", 1);

        Map<String, Object> out = ProjectStrategyPolicy.sanitize(flat);
        Map<String, Object> bs = (Map<String, Object>) out.get("behaviorStrategy");
        Map<String, Object> rs = (Map<String, Object>) out.get("riskStrategy");
        assertEquals(java.util.Set.of("behaviorStrategy", "riskStrategy"), out.keySet());
        assertEquals("LINEAR", bs.get("entryRhythm"));
        assertFalse(bs.containsKey("exitRhythm"), "非法枚举名丢弃");
        assertFalse(bs.containsKey("operationFrequency"));
        assertEquals("5-10", bs.get("customOperationFrequency"));
        Map<String, Object> dr = (Map<String, Object>) bs.get("dynamicResponse");
        assertEquals("online", dr.get("monitorMetric"));
        assertEquals(30, dr.get("maxDevices"));
        assertFalse(dr.containsKey("adjustmentIntervalSeconds"), "非法数值丢弃");
        assertEquals(0.2, rs.get("actionFailureRate"));
        assertEquals("GLOBAL_EXIT", rs.get("blockStrategy"));
        assertEquals(Boolean.FALSE, rs.get("deviceExclusion"));
        assertFalse(out.containsKey("garbage"));
    }

    @Test
    @DisplayName("项目策略·分组结构同样规整；平铺与分组并存时分组优先")
    void sanitizeGroupedStrategy() {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("entryRhythm", "PULSE");
        in.put("riskStrategy", new LinkedHashMap<>(Map.of("blockStrategy", "weird", "actionFailureRate", 25)));
        in.put("behaviorStrategy", new LinkedHashMap<>(Map.of("entryRhythm", "LINEAR")));
        Map<String, Object> out = ProjectStrategyPolicy.sanitize(in);
        assertEquals("LINEAR", ((Map<String, Object>) out.get("behaviorStrategy")).get("entryRhythm"));
        Map<String, Object> rs = (Map<String, Object>) out.get("riskStrategy");
        assertEquals("GLOBAL_PAUSE", rs.get("blockStrategy"));
        assertEquals(25.0, rs.get("actionFailureRate"));
        assertTrue(ProjectStrategyPolicy.sanitize(null).isEmpty());
        assertTrue(ProjectStrategyPolicy.sanitize(Map.of("x", 1)).isEmpty());
    }

    // ---------------------------------------------------------------- B11 看板口径

    @Test
    @DisplayName("B11·看板：lead_conversion 取 CLUE 成功数（不再等于 interactions）；失败率=(FAIL+TIMEOUT)/(总-CANCEL)；throughput=最近5分钟完成数/5")
    void dashboardMetrics() {
        DispatchCoreServiceImpl.DashboardStats s =
                new DispatchCoreServiceImpl.DashboardStats(7, 25, 90, 10, 3, 40);
        assertEquals(90L, DispatchCoreServiceImpl.computeMetricValue("interactions", s));
        assertEquals(3L, DispatchCoreServiceImpl.computeMetricValue("lead_conversion", s));
        assertEquals("10.00%", DispatchCoreServiceImpl.computeMetricValue("failure_rate", s));
        assertEquals(5.0, DispatchCoreServiceImpl.computeMetricValue("throughput", s));
        assertEquals("7/40", DispatchCoreServiceImpl.computeMetricValue("water_level", s));
        assertEquals(7L, DispatchCoreServiceImpl.computeMetricValue("active_devices", s));
        DispatchCoreServiceImpl.DashboardStats zero = new DispatchCoreServiceImpl.DashboardStats(0, 0, 0, 0, 0, null);
        assertEquals("0%", DispatchCoreServiceImpl.computeMetricValue("failure_rate", zero));
        assertEquals(0L, DispatchCoreServiceImpl.computeMetricValue("lead_conversion", zero));
        assertEquals(0.0, DispatchCoreServiceImpl.computeMetricValue("throughput", zero));
        assertEquals("0/0", DispatchCoreServiceImpl.computeMetricValue("water_level", zero));
        assertEquals(0, DispatchCoreServiceImpl.computeMetricValue("unknown", zero));
        // 失败 = FAIL+TIMEOUT 已合并进 fail；0 失败时为 0.00%
        assertEquals("0.00%", DispatchCoreServiceImpl.computeMetricValue("failure_rate",
                new DispatchCoreServiceImpl.DashboardStats(0, 0, 5, 0, 0, null)));
    }
}
