package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ContentFirePlanner 的分配 / 计划生成（纯逻辑，无 I/O）。 */
class ContentFirePlannerTest {

    private static DispatchTopic topic(long pk, String biz, String content, int ratio) {
        DispatchTopic t = new DispatchTopic();
        t.setId(pk);
        t.setEventId(7L);
        t.setTopicId(biz);
        t.setTopicName("n-" + biz);
        t.setContent(content);
        t.setTopicRatio(ratio);
        return t;
    }

    private static DispatchTopicDevice dev(String id) {
        DispatchTopicDevice d = new DispatchTopicDevice();
        d.setDeviceId(id);
        return d;
    }

    private static DispatchEvent event() {
        DispatchEvent e = new DispatchEvent();
        e.setId(7L);
        LocalDateTime st = LocalDateTime.of(2026, 1, 1, 10, 0);
        e.setStartTime(st);
        e.setEndTime(st.plusMinutes(10));
        return e;
    }

    private static Map.Entry<String, LegacyTopicRow> pair(String device, DispatchTopic t) {
        return new java.util.AbstractMap.SimpleEntry<>(device, new LegacyTopicRow(t, null));
    }

    @Test
    @DisplayName("expandRows：话题绑 N 台 -> N 行；未绑设备 -> 1 行（topicDevice=null）")
    void expandRows() {
        DispatchTopic a = topic(1, "a", "x", 50);
        DispatchTopic b = topic(2, "b", "x", 50);
        Map<Long, List<DispatchTopicDevice>> m = new HashMap<>();
        m.put(1L, List.of(dev("1"), dev("2")));
        List<LegacyTopicRow> rows = ContentFirePlanner.expandRows(List.of(a, b), m);
        assertEquals(3, rows.size());
        assertEquals("1", rows.get(0).getDeviceId());
        assertEquals("2", rows.get(1).getDeviceId());
        assertEquals(null, rows.get(2).getDeviceId());
    }

    @Test
    @DisplayName("allocate·命中 override：话题总数按设备均分，余数补前几台（5 次 / 3 台 -> 2,2,1）")
    void allocateOverrideHit() {
        DispatchTopic a = topic(1, "a", "x\ny", 100);
        List<Map.Entry<String, LegacyTopicRow>> pairs = List.of(pair("1", a), pair("2", a), pair("3", a));
        ContentFirePlanner.Allocation r = ContentFirePlanner.allocate(pairs,
                new HashMap<>(Map.of("a", 5)), new ContentScheduleConfig(), event());
        assertEquals(5, r.totalToFire());
        assertEquals(2, r.expansionByDeviceTopic().get("1:1"));
        assertEquals(2, r.expansionByDeviceTopic().get("2:1"));
        assertEquals(1, r.expansionByDeviceTopic().get("3:1"));
    }

    @Test
    @DisplayName("allocate·主键 key 也能命中 override（历史 addEvent 用主键当 key）")
    void allocateOverrideByPk() {
        DispatchTopic a = topic(11, "a", "x", 100);
        ContentFirePlanner.Allocation r = ContentFirePlanner.allocate(List.of(pair("1", a)),
                new HashMap<>(Map.of("11", 4)), new ContentScheduleConfig(), event());
        assertEquals(4, r.totalToFire());
    }

    @Test
    @DisplayName("allocate·override 非空但未命中：按密度公式重算并回写 override；ratio=0 的话题按 0 派")
    void allocateOverrideMissRecompute() {
        DispatchTopic a = topic(1, "a", "x", 50);
        DispatchTopic z = topic(2, "z", "x", 0);
        ContentScheduleConfig cfg = new ContentScheduleConfig();
        cfg.setInteractionDensity(2);
        Map<String, Integer> override = new HashMap<>(Map.of("other", 9));
        ContentFirePlanner.Allocation r = ContentFirePlanner.allocate(
                List.of(pair("1", a), pair("2", z)), override, cfg, event());
        // floor(2 x 10 x 50 / 100) = 10；z 无占比 -> 0
        assertEquals(10, r.totalToFire());
        assertEquals(10, r.expansionByDeviceTopic().get("1:1"));
        assertEquals(0, r.expansionByDeviceTopic().get("2:2"));
        assertEquals(10, override.get("a"));
    }

    @Test
    @DisplayName("allocate·override 整体为空：M x N（内容行数 x expansionCount）兜底")
    void allocateFallbackMxN() {
        DispatchTopic a = topic(1, "a", "x\ny\nz", 100);
        a.setExpansionCount(2);
        ContentFirePlanner.Allocation r = ContentFirePlanner.allocate(List.of(pair("1", a), pair("2", a)),
                new HashMap<>(), new ContentScheduleConfig(), event());
        assertEquals(6, r.totalToFire());
        assertEquals(3, r.expansionByDeviceTopic().get("1:1"));
        assertEquals(3, r.expansionByDeviceTopic().get("2:1"));
    }

    @Test
    @DisplayName("allocate·无主键话题被忽略")
    void allocateSkipsTopicWithoutPk() {
        DispatchTopic a = topic(1, "a", "x", 100);
        a.setId(null);
        ContentFirePlanner.Allocation r = ContentFirePlanner.allocate(List.of(pair("1", a)),
                new HashMap<>(Map.of("a", 3)), new ContentScheduleConfig(), event());
        assertEquals(0, r.totalToFire());
    }

    private List<FirePlan> build(List<Map.Entry<String, LegacyTopicRow>> pairs, Map<String, Integer> expansion,
                                 int total, List<Boolean> reuseFlags, java.util.function.Function<Integer, String> content) {
        int[] n = {0};
        return ContentFirePlanner.buildPlans(pairs, expansion, total, 7L,
                (d, a) -> "ip-" + d, idx -> idx * 10,
                (assignment, deviceId, physicalN, allowReuse) -> {
                    reuseFlags.add(allowReuse);
                    return content.apply(n[0]++);
                }, new Random(1));
    }

    @Test
    @DisplayName("buildPlans：round-robin 每轮每台一次；每台次数 = 分配值；delay 按序号；IP 走 resolver；topic 元数据回填")
    void buildPlansRoundRobin() {
        DispatchTopic a = topic(1, "a", "x\ny\nz", 100);
        a.setInteractionIntimacy(3);
        List<Map.Entry<String, LegacyTopicRow>> pairs = List.of(pair("1", a), pair("2", a));
        Map<String, Integer> exp = new LinkedHashMap<>();
        exp.put("1:1", 2);
        exp.put("2:1", 1);
        List<Boolean> flags = new ArrayList<>();
        List<FirePlan> plans = build(pairs, exp, 3, flags, i -> "c" + i);
        assertEquals(3, plans.size());
        assertEquals(List.of(0, 10, 20), plans.stream().map(FirePlan::getDelaySeconds).collect(Collectors.toList()));
        assertEquals(List.of("c0", "c1", "c2"), plans.stream().map(FirePlan::getDispatchContent).collect(Collectors.toList()));
        assertEquals(2, plans.stream().filter(p -> "1".equals(p.getDeviceId())).count());
        assertEquals(1, plans.stream().filter(p -> "2".equals(p.getDeviceId())).count());
        assertTrue(plans.stream().allMatch(p -> p.getDeviceIp().equals("ip-" + p.getDeviceId())));
        assertEquals("a", plans.get(0).getTopicId());
        assertEquals("n-a", plans.get(0).getTopicName());
        assertEquals(3, plans.get(0).getInteractionIntimacy());
        assertEquals(100, plans.get(0).getTopicRatio());
        // M=3：round 0/1 < M 不允许复用
        assertTrue(flags.stream().noneMatch(f -> f));
    }

    @Test
    @DisplayName("buildPlans：round >= M 时 allowReuse=true；达到 totalToFire 立即停止；内容空白的 (device, round) 跳过且不占序号")
    void buildPlansReuseCapAndBlank() {
        DispatchTopic a = topic(1, "a", "only", 100); // M = 1
        List<Map.Entry<String, LegacyTopicRow>> pairs = List.of(pair("1", a));
        List<Boolean> flags = new ArrayList<>();
        List<FirePlan> plans = build(pairs, Map.of("1:1", 3), 2, flags, i -> "c" + i);
        assertEquals(2, plans.size());                 // 被 totalToFire=2 截断
        assertEquals(List.of(false, true), flags);     // round 0 不复用，round 1 (>= M=1) 复用

        List<Boolean> flags2 = new ArrayList<>();
        List<FirePlan> plans2 = build(pairs, Map.of("1:1", 3), 3, flags2, i -> i == 1 ? " " : "c" + i);
        assertEquals(2, plans2.size());                // 中间一轮空白被跳过
        assertEquals(List.of(0, 10), plans2.stream().map(FirePlan::getDelaySeconds).collect(Collectors.toList()));
    }
}
