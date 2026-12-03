package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 内容策略「计划 / 取文本」纯计算特征测试（第 3 阶段改动前基线）。
 * 通过 {@link Subject} 适配层调用，重构后只需调整适配层，期望值不变。
 */
class ContentPlanCharacterizationTest {

    private Subject s;
    /** 假 Redis：key -> Set（模拟 SADD / SMEMBERS / DEL）。 */
    private Map<String, Set<Object>> redis;
    private SetOperations<String, Object> setOps;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redis = new HashMap<>();
        RedisTemplate<String, Object> tpl = mock(RedisTemplate.class);
        setOps = mock(SetOperations.class);
        when(tpl.opsForSet()).thenReturn(setOps);
        when(setOps.members(anyString())).thenAnswer(inv -> {
            Set<Object> v = redis.get(inv.<String>getArgument(0));
            return v == null ? new HashSet<>() : new HashSet<>(v);
        });
        when(setOps.add(anyString(), any())).thenAnswer(inv -> {
            Object[] vals = inv.getArguments();
            Set<Object> set = redis.computeIfAbsent((String) vals[0], k -> new HashSet<>());
            for (int i = 1; i < vals.length; i++) {
                if (vals[i] instanceof Object[] arr) set.addAll(List.of(arr)); else set.add(vals[i]);
            }
            return 1L;
        });
        when(tpl.delete(anyString())).thenAnswer(inv -> {
            redis.remove(inv.<String>getArgument(0));
            return true;
        });
        DispatchEventRepository evRepo = mock(DispatchEventRepository.class);
        when(evRepo.getService()).thenReturn(mock(IService.class));
        s = new Subject(tpl, evRepo);
    }

    private static DispatchTopic topic(long pk, String bizId, String content, int ratio) {
        DispatchTopic t = new DispatchTopic();
        t.setId(pk);
        t.setEventId(7L);
        t.setTopicId(bizId);
        t.setTopicName("name-" + bizId);
        t.setContent(content);
        t.setTopicRatio(ratio);
        return t;
    }

    private static DispatchTopicDevice dev(String id) {
        DispatchTopicDevice d = new DispatchTopicDevice();
        d.setDeviceId(id);
        return d;
    }

    private static ContentScheduleConfig cfg(Integer density) {
        ContentScheduleConfig c = new ContentScheduleConfig();
        c.setInteractionDensity(density);
        return c;
    }

    private static DispatchEvent eventMinutes(int minutes) {
        DispatchEvent e = new DispatchEvent();
        e.setId(7L);
        LocalDateTime st = LocalDateTime.of(2026, 1, 1, 10, 0);
        e.setStartTime(st);
        e.setEndTime(st.plusMinutes(minutes));
        return e;
    }

    // =========================================================== computeQuantityByDensity

    @Test
    @DisplayName("密度公式：floor(density x 周期分钟 x 占比 / 100)；周期取事件起止分钟数")
    void densityFormula() {
        Map<String, Integer> r = s.density(cfg(3), List.of(topic(1, "a", "x", 50), topic(2, "b", "x", 50)), eventMinutes(2));
        assertEquals(Map.of("a", 3, "b", 3), r);
        // floor：10 x 10 x 33 / 100 = 33
        assertEquals(Map.of("a", 33), s.density(cfg(10), List.of(topic(1, "a", "x", 33)), eventMinutes(10)));
        // floor：3 x 2 x 33 / 100 = 1.98 -> 1
        assertEquals(Map.of("a", 1), s.density(cfg(3), List.of(topic(1, "a", "x", 33)), eventMinutes(2)));
    }

    @Test
    @DisplayName("密度公式：无配置密度 -> 默认 10；无起止时间 -> 周期 10 分钟；ratio 缺失回退 weight；算出 0 或无 topicId 的话题不入结果")
    void densityDefaultsAndFallbacks() {
        DispatchTopic noRatioWeight = topic(1, "a", "x", 0);
        noRatioWeight.setTopicRatio(null);
        noRatioWeight.setWeight(20);
        DispatchTopic zero = topic(2, "b", "x", 0);
        DispatchTopic blankId = topic(3, " ", "x", 50);
        Map<String, Integer> r = s.density(null, List.of(noRatioWeight, zero, blankId), new DispatchEvent());
        assertEquals(Map.of("a", 20), r); // 10 x 10 x 20 / 100
        assertEquals(new LinkedHashMap<String, Integer>(), s.density(cfg(5), List.of(), eventMinutes(5)));
        assertEquals(new LinkedHashMap<String, Integer>(), s.density(cfg(5), null, eventMinutes(5)));
    }

    @Test
    @DisplayName("单话题重算：与批量一致；不足 1 分钟的周期按 1 分钟")
    void singleTopicQuantity() {
        assertEquals(3, s.single(topic(1, "a", "x", 50), cfg(3), eventMinutes(2)));
        assertEquals(0, s.single(topic(1, "a", "x", 0), cfg(3), eventMinutes(2)));
        DispatchEvent shortEv = new DispatchEvent();
        shortEv.setStartTime(LocalDateTime.of(2026, 1, 1, 10, 0));
        shortEv.setEndTime(LocalDateTime.of(2026, 1, 1, 10, 0, 30));
        assertEquals(10, s.single(topic(1, "a", "x", 100), cfg(10), shortEv)); // period = max(1, 0) = 1
    }

    // =========================================================== assignDevicesToTopics

    private List<String> asText(List<Map.Entry<String, Object>> r) {
        return r.stream().map(e -> e.getKey() + "->" + s.topicIdOf(e.getValue())).collect(Collectors.toList());
    }

    @Test
    @DisplayName("强绑：同一设备跨多话题各派一行；保持话题行顺序；不在候选设备集的强绑行被忽略")
    void strongBinding() {
        DispatchTopic t1 = topic(1, "t1", "x", 50);
        DispatchTopic t2 = topic(2, "t2", "x", 50);
        List<Object> rows = List.of(
                s.row(t1, dev("A")), s.row(t1, dev("B")), s.row(t1, dev("C")),
                s.row(t2, dev("C")), s.row(t2, dev("D")), s.row(t2, dev("Z")));
        List<String> out = asText(s.assign(rows, List.of("A", "B", "C", "D")));
        assertEquals(List.of("A->t1", "B->t1", "C->t1", "C->t2", "D->t2"), out);
    }

    @Test
    @DisplayName("弱绑按比例：30/70 分 10 台 -> 3 / 7；设备在弱绑阶段不重复")
    void weakByRatio() {
        List<Object> rows = List.of(s.row(topic(1, "a", "x", 30), null), s.row(topic(2, "b", "x", 70), null));
        List<String> devs = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        List<Map.Entry<String, Object>> r = s.assign(rows, devs);
        assertEquals(10, r.size());
        assertEquals(new HashSet<>(devs), r.stream().map(Map.Entry::getKey).collect(Collectors.toSet()));
        assertEquals(3, r.stream().filter(e -> "a".equals(s.topicIdOf(e.getValue()))).count());
        assertEquals(7, r.stream().filter(e -> "b".equals(s.topicIdOf(e.getValue()))).count());
    }

    @Test
    @DisplayName("余数给最后一个弱绑话题：1/1/1 分 4 台 -> 1,1,2")
    void remainderToLastTopic() {
        List<Object> rows = List.of(s.row(topic(1, "a", "x", 1), null), s.row(topic(2, "b", "x", 1), null),
                s.row(topic(3, "c", "x", 1), null));
        List<Map.Entry<String, Object>> r = s.assign(rows, List.of("1", "2", "3", "4"));
        assertEquals(1, r.stream().filter(e -> "a".equals(s.topicIdOf(e.getValue()))).count());
        assertEquals(1, r.stream().filter(e -> "b".equals(s.topicIdOf(e.getValue()))).count());
        assertEquals(2, r.stream().filter(e -> "c".equals(s.topicIdOf(e.getValue()))).count());
    }

    @Test
    @DisplayName("设备不足：2 话题 50/50 只有 1 台 -> 整台落到最后一个话题")
    void fewerDevicesThanTopics() {
        List<Object> rows = List.of(s.row(topic(1, "a", "x", 50), null), s.row(topic(2, "b", "x", 50), null));
        assertEquals(List.of("1->b"), asText(s.assign(rows, List.of("1"))));
    }

    @Test
    @DisplayName("占比全 0 / 空：totalRatio 回退为话题数，share 全为 0，剩余设备全进最后一个话题")
    void zeroRatios() {
        DispatchTopic a = topic(1, "a", "x", 0);
        DispatchTopic b = topic(2, "b", "x", 0);
        b.setTopicRatio(null);
        List<String> out = asText(s.assign(List.of(s.row(a, null), s.row(b, null)), List.of("1", "2", "3")));
        assertEquals(3, out.size());
        assertTrue(out.stream().allMatch(x -> x.endsWith("->b")));
    }

    @Test
    @DisplayName("混合：强绑话题独占自己的设备，其余设备只分给弱绑话题")
    void mixedStrongAndWeak() {
        DispatchTopic a = topic(1, "a", "x", 50); // 弱绑
        DispatchTopic b = topic(2, "b", "x", 50); // 强绑 x,y
        List<Object> rows = List.of(s.row(a, null), s.row(b, dev("x")), s.row(b, dev("y")));
        List<String> out = asText(s.assign(rows, List.of("x", "y", "r1", "r2")));
        assertEquals(List.of("x->b", "y->b"), out.subList(0, 2));
        assertEquals(Set.of("r1->a", "r2->a"), new HashSet<>(out.subList(2, 4)));
    }

    @Test
    @DisplayName("全是强绑话题：未绑定的剩余设备被忽略；无话题行：返回空")
    void allStrongOrNoTopics() {
        List<Object> rows = List.of(s.row(topic(1, "a", "x", 100), dev("x")));
        assertEquals(List.of("x->a"), asText(s.assign(rows, List.of("x", "r1"))));
        assertEquals(List.of(), s.assign(List.of(), List.of("r1", "r2")));
    }

    // =========================================================== 内容行拆分

    @Test
    @DisplayName("内容按 \\n 拆行：空行保留、不 trim、尾部空行被丢弃；优先 presetTopicPoolContent；全空时回退 topicName 计 1")
    void contentLineSplitting() {
        assertEquals(3, s.countLines(topic(1, "a", "a\n\n b ", 1)));
        assertEquals(1, s.countLines(topic(1, "a", "a\n\n", 1)));   // 尾部空串被 split 丢弃
        DispatchTopic preset = topic(1, "a", "x\ny\nz", 1);
        preset.setPresetTopicPoolContent("p1\np2");
        assertEquals(2, s.countLines(preset));
        DispatchTopic empty = topic(1, "a", "  ", 1);
        assertEquals(1, s.countLines(empty));   // 回退 topicName
        empty.setTopicName(null);
        assertEquals(0, s.countLines(empty));
        assertEquals(0, s.countLines(null));
    }

    // =========================================================== pickUnusedContentLine (Redis 可用)

    @Test
    @DisplayName("Redis 可用·顺序：按行号 1..M 依次取，已用写入 dispatch:topic:used:{eventId}:{topicId}，耗尽且不复用返回 null")
    void pickOrderedWithRedis() {
        Object row = s.row(topic(1, "tp", "L1\nL2\nL3", 100), null);
        assertEquals("L1", s.pick(row, "A", 7L, 1, false));
        assertEquals("L2", s.pick(row, "A", 7L, 1, false));
        assertEquals("L3", s.pick(row, "A", 7L, 1, false));
        assertNull(s.pick(row, "A", 7L, 1, false));
        assertEquals(Set.of("dispatch:topic:used:7:tp"), redis.keySet());
        assertEquals(Set.of("1", "2", "3"), redis.get("dispatch:topic:used:7:tp"));
    }

    @Test
    @DisplayName("去重按话题维度：不同设备共享同一 Set，后到设备取下一行")
    void pickSharedAcrossDevices() {
        Object row = s.row(topic(1, "tp", "L1\nL2", 100), null);
        assertEquals("L1", s.pick(row, "A", 7L, 1, false));
        assertEquals("L2", s.pick(row, "B", 7L, 1, false));
        assertNull(s.pick(row, "C", 7L, 1, false));
        // 不同事件 / 不同话题 key 隔离
        assertEquals("L1", s.pick(row, "A", 8L, 1, false));
        assertEquals(Set.of("dispatch:topic:used:7:tp", "dispatch:topic:used:8:tp"), redis.keySet());
    }

    @Test
    @DisplayName("expansionCount=N：虚拟行号 1..M x N，物理行 = (v-1)%M+1，共 M x N 次后耗尽")
    void pickExpansion() {
        DispatchTopic t = topic(1, "tp", "L1\nL2", 100);
        t.setExpansionCount(2);
        Object row = s.row(t, null);
        List<String> got = new ArrayList<>();
        for (int i = 0; i < 4; i++) got.add(s.pick(row, "A", 7L, 2, false));
        assertEquals(List.of("L1", "L2", "L1", "L2"), got);
        assertNull(s.pick(row, "A", 7L, 2, false));
        assertEquals(Set.of("1", "2", "3", "4"), redis.get("dispatch:topic:used:7:tp"));
    }

    @Test
    @DisplayName("行号耗尽 + allowReuse=true：清空 Redis Set 后从头复用")
    void pickReuseAfterExhausted() {
        Object row = s.row(topic(1, "tp", "L1\nL2", 100), null);
        s.pick(row, "A", 7L, 1, false);
        s.pick(row, "A", 7L, 1, false);
        assertEquals("L1", s.pick(row, "A", 7L, 1, true));
        assertEquals(Set.of("1"), redis.get("dispatch:topic:used:7:tp"));
    }

    @Test
    @DisplayName("CONTINUOUS_RANDOM：每次只从未用行号里挑，M 次取遍所有行且不重复")
    void pickRandomNoRepeat() {
        DispatchTopic t = topic(1, "tp", "L1\nL2\nL3\nL4", 100);
        t.setExpansionMode("CONTINUOUS_RANDOM");
        Object row = s.row(t, null);
        Set<String> got = new HashSet<>();
        for (int i = 0; i < 4; i++) got.add(s.pick(row, "A", 7L, 1, false));
        assertEquals(Set.of("L1", "L2", "L3", "L4"), got);
        assertNull(s.pick(row, "A", 7L, 1, false));
    }

    @Test
    @DisplayName("内容为空：返回话题名（无话题名返回空串）；缺 eventId 走无去重的降级实现")
    void pickBlankAndMissingArgs() {
        DispatchTopic t = topic(1, "tp", "  ", 100);
        assertEquals("name-tp", s.pick(s.row(t, null), "A", 7L, 1, false));
        t.setTopicName(null);
        assertEquals("", s.pick(s.row(t, null), "A", 7L, 1, false));
        // 缺 eventId：不碰 Redis，走进程内降级（顺序循环）
        Object row = s.row(topic(2, "tq", "L1\nL2", 100), null);
        assertEquals("L1", s.pick(row, "A", null, 1, false));
        assertEquals("L2", s.pick(row, "A", null, 1, false));
        assertTrue(redis.isEmpty());
    }

    @Test
    @DisplayName("空行与空白行保留为内容行（调用方 isBlank 后跳过）；不 trim")
    void pickKeepsBlankLines() {
        Object row = s.row(topic(1, "tp", "a\n\n b ", 100), null);
        assertEquals("a", s.pick(row, "A", 7L, 1, false));
        assertEquals("", s.pick(row, "A", 7L, 1, false));
        assertEquals(" b ", s.pick(row, "A", 7L, 1, false));
    }

    // =========================================================== Redis 异常退化内存

    @Test
    @DisplayName("Redis 读异常：退化进程内有序计数器，顺序循环取（耗尽后回到第 1 行继续循环），不写 Redis")
    void pickFallbackOrderedWhenRedisFails() {
        when(setOps.members(anyString())).thenThrow(new RuntimeException("redis down"));
        Object row = s.row(topic(1, "tp", "L1\nL2\nL3", 100), null);
        List<String> got = new ArrayList<>();
        for (int i = 0; i < 6; i++) got.add(s.pick(row, "A", 7L, 1, false));
        assertEquals(List.of("L1", "L2", "L3", "L1", "L2", "L3"), got);
        assertTrue(redis.isEmpty());
    }

    @Test
    @DisplayName("退化内存·CONTINUOUS_RANDOM：先取遍未用再清空复用，永不返回 null")
    void pickFallbackRandomWhenRedisFails() {
        when(setOps.members(anyString())).thenThrow(new RuntimeException("redis down"));
        DispatchTopic t = topic(1, "tp", "L1\nL2\nL3", 100);
        t.setExpansionMode("CONTINUOUS_RANDOM");
        Object row = s.row(t, null);
        Set<String> firstRound = new HashSet<>();
        for (int i = 0; i < 3; i++) firstRound.add(s.pick(row, "A", 7L, 1, false));
        assertEquals(Set.of("L1", "L2", "L3"), firstRound);
        assertTrue(Set.of("L1", "L2", "L3").contains(s.pick(row, "A", 7L, 1, false)));
    }

    @Test
    @DisplayName("退化内存：cancelForEvent 清掉该事件的退化状态，重新从第 1 行开始")
    void fallbackStateClearedOnCancel() {
        when(setOps.members(anyString())).thenThrow(new RuntimeException("redis down"));
        Object row = s.row(topic(1, "tp", "L1\nL2\nL3", 100), null);
        assertEquals("L1", s.pick(row, "A", 7L, 1, false));
        assertEquals("L2", s.pick(row, "A", 7L, 1, false));
        s.cancelForEvent(7L);
        assertEquals("L1", s.pick(row, "A", 7L, 1, false));
    }

    @Test
    @DisplayName("Redis 写异常：本次仍返回内容（只记 warn），不抛异常")
    void pickRedisWriteFailureStillReturnsLine() {
        when(setOps.add(anyString(), any())).thenThrow(new RuntimeException("write fail"));
        Object row = s.row(topic(1, "tp", "L1\nL2", 100), null);
        assertEquals("L1", s.pick(row, "A", 7L, 1, false));
        assertEquals("L1", s.pick(row, "A", 7L, 1, false)); // 没记录成功 -> 再次选到同一行
    }
}
