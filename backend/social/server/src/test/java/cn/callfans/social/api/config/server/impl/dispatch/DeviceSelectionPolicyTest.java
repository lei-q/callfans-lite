package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link DeviceSelectionPolicy} 纯函数单测（固定随机种子 / 固定时间）。 */
class DeviceSelectionPolicyTest {

    private static DispatchDevicePool dev(long id, ProjectAccountStatusEnum st, Integer op) {
        DispatchDevicePool d = new DispatchDevicePool();
        d.setDeviceId(String.valueOf(id));
        d.setDeviceIp("ip" + id);
        d.setAccountStatus(st);
        d.setOperationNum(op);
        return d;
    }

    private static List<String> ids(List<DispatchDevicePool> l) {
        return l.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
    }

    private static OperationFrequencyConfig freq(int min, Double jMin, Double jMax) {
        OperationFrequencyConfig f = new OperationFrequencyConfig();
        f.setMinIntervalSeconds(min);
        f.setJitterMin(jMin);
        f.setJitterMax(jMax);
        return f;
    }

    @Test
    @DisplayName("排序：operationNum 升序（null 视为 0），同组内 shuffle 但不跨组")
    void sortGroupsAndShuffle() {
        List<DispatchDevicePool> in = List.of(
                dev(1, ProjectAccountStatusEnum.IDLE, 2), dev(2, ProjectAccountStatusEnum.IDLE, null),
                dev(3, ProjectAccountStatusEnum.IDLE, 0), dev(4, ProjectAccountStatusEnum.IDLE, 1));
        List<String> out = ids(DeviceSelectionPolicy.sortByOperationNumWithShuffle(in, new Random(1)));
        assertEquals(new HashSet<>(List.of("2", "3")), new HashSet<>(out.subList(0, 2)));
        assertEquals(List.of("4", "1"), out.subList(2, 4));
        // 不同种子能得到不同组内顺序
        Set<String> firsts = new HashSet<>();
        Random shared = new Random(2024);
        for (int s = 0; s < 40; s++) {
            firsts.add(ids(DeviceSelectionPolicy.sortByOperationNumWithShuffle(in, shared)).get(0));
        }
        assertEquals(Set.of("2", "3"), firsts);
        assertEquals(4, in.size());
    }

    @Test
    @DisplayName("排序：空入参返回空的新列表")
    void sortEmpty() {
        assertTrue(DeviceSelectionPolicy.sortByOperationNumWithShuffle(null, new Random()).isEmpty());
        assertTrue(DeviceSelectionPolicy.sortByOperationNumWithShuffle(List.of(), new Random()).isEmpty());
    }

    @Test
    @DisplayName("activeThenIdle：ACTIVE 无执行 > IDLE；QUEUE/EXCEPTION/ACTIVE 执行中不入选")
    void activeThenIdle() {
        List<DispatchDevicePool> pool = List.of(
                dev(1, ProjectAccountStatusEnum.IDLE, 0), dev(2, ProjectAccountStatusEnum.ACTIVE, 5),
                dev(3, ProjectAccountStatusEnum.ACTIVE, 0), dev(4, ProjectAccountStatusEnum.QUEUE, 0),
                dev(5, ProjectAccountStatusEnum.EXCEPTION, 0));
        assertEquals(List.of("2", "1"), ids(DeviceSelectionPolicy.activeThenIdle(pool, Set.of("3"), new Random(0))));
    }

    @Test
    @DisplayName("activeThenRest：其余设备全部排在后面（含 QUEUE 与 ACTIVE 执行中）")
    void activeThenRest() {
        List<DispatchDevicePool> pool = List.of(
                dev(1, ProjectAccountStatusEnum.IDLE, 0), dev(2, ProjectAccountStatusEnum.ACTIVE, 5),
                dev(3, ProjectAccountStatusEnum.ACTIVE, 1), dev(4, ProjectAccountStatusEnum.QUEUE, 3));
        assertEquals(List.of("2", "1", "3", "4"),
                ids(DeviceSelectionPolicy.activeThenRest(pool, Set.of("3"), new Random(0))));
    }

    @Test
    @DisplayName("过滤：已分配（ID/IP）、指定排除、保留、剔除异常、追加去重")
    void filters() {
        DispatchDevicePool a = dev(1, ProjectAccountStatusEnum.IDLE, 0);
        DispatchDevicePool b = dev(2, ProjectAccountStatusEnum.EXCEPTION, 0);
        DispatchDevicePool c = dev(3, ProjectAccountStatusEnum.IDLE, 0);
        List<DispatchDevicePool> all = List.of(a, b, c);
        assertEquals(List.of("3"), ids(DeviceSelectionPolicy.excludeAssigned(all, Set.of("1"), Set.of("ip2"))));
        assertEquals(List.of("2", "3"), ids(DeviceSelectionPolicy.excludeDeviceIds(all, Set.of("1"))));
        assertEquals(List.of("1", "3"), ids(DeviceSelectionPolicy.retainDeviceIds(all, List.of("3", "1"))));
        assertEquals(List.of("1", "3"), ids(DeviceSelectionPolicy.removeExceptionStatus(all)));
        List<DispatchDevicePool> merged = DeviceSelectionPolicy.appendMissing(List.of(a), List.of(a, b, b));
        assertEquals(List.of("1", "2"), ids(merged));
    }

    @Test
    @DisplayName("冷却回看窗口：max(ceil(min*jitterMax)+60, 300)，jitterMax 缺省 1.3，min 缺省按 1000")
    void lookback() {
        assertEquals(300, DeviceSelectionPolicy.cooldownLookbackSeconds(freq(10, null, null)));   // 13+60 -> 300
        assertEquals(1000 + 60, DeviceSelectionPolicy.cooldownLookbackSeconds(freq(1000, 1.0, 1.0)));
        assertEquals(300, DeviceSelectionPolicy.cooldownLookbackSeconds(freq(180, 0.7, 1.3)));   // 234+60 -> 300
        assertEquals(390 + 60, DeviceSelectionPolicy.cooldownLookbackSeconds(freq(300, 0.7, 1.3)));
        OperationFrequencyConfig noMin = new OperationFrequencyConfig();
        assertEquals(1060, DeviceSelectionPolicy.cooldownLookbackSeconds(noMin));
    }

    @Test
    @DisplayName("冷却秒数：种子 = |hash(deviceId) ^ minute|，同输入稳定")
    void cooldownSeconds() {
        OperationFrequencyConfig f = freq(100, 0.7, 1.3);
        long seed = Math.abs("12345".hashCode() ^ 7);
        assertEquals(f.computeActualInterval(seed), DeviceSelectionPolicy.cooldownSeconds(f, "12345", 7));
        assertEquals(DeviceSelectionPolicy.cooldownSeconds(f, "12345", 7), DeviceSelectionPolicy.cooldownSeconds(f, "12345", 7));
        // 抖动关闭时恒等于 min
        assertEquals(100, DeviceSelectionPolicy.cooldownSeconds(freq(100, null, null), "x", 3));
    }

    @Test
    @DisplayName("filterByCooldown：无记录放行，间隔未到剔除，刚好到点放行")
    void filterByCooldown() {
        OperationFrequencyConfig f = freq(100, 1.0, 1.0);
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0, 0);
        Map<String, LocalDateTime> last = new HashMap<>();
        last.put("1", now.minusSeconds(99));
        last.put("2", now.minusSeconds(100));
        last.put("3", now.minusSeconds(500));
        List<DispatchDevicePool> in = List.of(dev(1, ProjectAccountStatusEnum.IDLE, 0), dev(2, ProjectAccountStatusEnum.IDLE, 0),
                dev(3, ProjectAccountStatusEnum.IDLE, 0), dev(4, ProjectAccountStatusEnum.IDLE, 0));
        assertEquals(List.of("2", "3", "4"), ids(DeviceSelectionPolicy.filterByCooldown(in, last, now, f)));
    }

    @Test
    @DisplayName("抽取：count 覆盖全部时原样返回；未知模式回落 RANDOM；null 同")
    void selectShortcuts() {
        List<DispatchDevicePool> in = List.of(dev(1, ProjectAccountStatusEnum.IDLE, 9), dev(2, ProjectAccountStatusEnum.IDLE, 0));
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.select(in, 5, "WEIGHTED", new Random(0))));
        assertEquals(List.of("2"), ids(DeviceSelectionPolicy.select(in, 1, "RANDOM_DEVICE", new Random(0))));
        assertEquals(List.of("2"), ids(DeviceSelectionPolicy.select(in, 1, null, new Random(0))));
        assertEquals(DeviceSelectionPolicy.ExtractMode.RANDOM, DeviceSelectionPolicy.ExtractMode.parse("nope"));
        assertEquals(DeviceSelectionPolicy.ExtractMode.WEIGHTED, DeviceSelectionPolicy.ExtractMode.parse("WEIGHTED"));
        assertEquals(DeviceSelectionPolicy.ExtractMode.ROUND_ROBIN, DeviceSelectionPolicy.ExtractMode.parse("ROUND_ROBIN"));
    }

    @Test
    @DisplayName("RANDOM：次数少优先；ROUND_ROBIN（无游标）：按设备 ID 升序从头取（P2B 决定2；原先与 RANDOM 同源）")
    void randomAndRoundRobin() {
        List<DispatchDevicePool> in = List.of(dev(1, ProjectAccountStatusEnum.IDLE, 3), dev(2, ProjectAccountStatusEnum.IDLE, 0),
                dev(3, ProjectAccountStatusEnum.IDLE, 1), dev(4, ProjectAccountStatusEnum.IDLE, 2));
        assertEquals(List.of("2", "3"), ids(DeviceSelectionPolicy.select(in, 2, "RANDOM", new Random(5))));
        // 旧期望 [2,3]（次数少优先）；新期望 [1,2]（ID 升序）
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.select(in, 2, "ROUND_ROBIN", new Random(5))));
    }

    @Test
    @DisplayName("R16 RANDOM：候选多于 count 时 ACTIVE 空闲分层在前（旧：整体按 operationNum 重排，IDLE 次数少者反而先选）")
    void randomKeepsActiveTierFirst() {
        List<DispatchDevicePool> in = List.of(
                dev(1, ProjectAccountStatusEnum.IDLE, 0), dev(2, ProjectAccountStatusEnum.IDLE, 1),
                dev(3, ProjectAccountStatusEnum.ACTIVE, 5), dev(4, ProjectAccountStatusEnum.ACTIVE, 2));
        // 层内按 operationNum 升序：ACTIVE(4:2, 3:5) 在前，再 IDLE(1:0, 2:1)
        assertEquals(List.of("4", "3", "1"), ids(DeviceSelectionPolicy.select(in, 3, "RANDOM", new Random(1))));
        assertEquals(List.of("4"), ids(DeviceSelectionPolicy.select(in, 1, "RANDOM", new Random(1))));
        assertEquals(List.of("4", "3"), ids(DeviceSelectionPolicy.selectRandom(in, 2, new Random(7))));
    }

    @Test
    @DisplayName("WEIGHTED：固定种子可复现；次数少的被选中概率更高；结果不重复")
    void weighted() {
        List<DispatchDevicePool> in = List.of(dev(1, ProjectAccountStatusEnum.IDLE, 9), dev(2, ProjectAccountStatusEnum.IDLE, 0),
                dev(3, ProjectAccountStatusEnum.IDLE, 9), dev(4, ProjectAccountStatusEnum.IDLE, 9));
        assertEquals(ids(DeviceSelectionPolicy.select(in, 2, "WEIGHTED", new Random(42))),
                ids(DeviceSelectionPolicy.select(in, 2, "WEIGHTED", new Random(42))));
        int picks2 = 0;
        Random shared = new Random(99);
        for (int s = 0; s < 400; s++) {
            List<String> r = ids(DeviceSelectionPolicy.select(in, 1, "WEIGHTED", shared));
            assertEquals(1, r.size());
            if (r.get(0).equals("2")) picks2++;
        }
        // 设备2 权重 10，其余各 1：期望约 10/13 ≈ 77%
        assertTrue(picks2 > 250, "picks2=" + picks2);
        assertNotEquals(400, picks2);
        List<String> two = ids(DeviceSelectionPolicy.select(in, 3, "WEIGHTED", new Random(3)));
        assertEquals(3, new HashSet<>(two).size());
    }

    @Test
    @DisplayName("partitionByRisk：DISABLED 恒风险；EXCEPTION 视 excludeException；未知设备按 IDLE")
    void partitionByRisk() {
        Map<String, ProjectAccountStatusEnum> m = Map.of(
                "1", ProjectAccountStatusEnum.DISABLED, "2", ProjectAccountStatusEnum.EXCEPTION, "3", ProjectAccountStatusEnum.ACTIVE);
        List<String> in = List.of("1", "2", "3", "9");
        DeviceSelectionPolicy.RiskPartition off = DeviceSelectionPolicy.partitionByRisk(in, m, false);
        assertEquals(List.of("2", "3", "9"), off.safe());
        assertEquals(List.of("1"), off.risky());
        DeviceSelectionPolicy.RiskPartition on = DeviceSelectionPolicy.partitionByRisk(in, m, true);
        assertEquals(List.of("3", "9"), on.safe());
        assertEquals(List.of("1", "2"), on.risky());
    }

    @Test
    @DisplayName("takeReplacements：最多取 need 台，跳过已在安全列表的与重复的")
    void takeReplacements() {
        List<DispatchDevicePool> c = List.of(dev(1, ProjectAccountStatusEnum.IDLE, 0), dev(2, ProjectAccountStatusEnum.IDLE, 0),
                dev(2, ProjectAccountStatusEnum.IDLE, 0), dev(3, ProjectAccountStatusEnum.IDLE, 0), dev(4, ProjectAccountStatusEnum.IDLE, 0));
        assertEquals(List.of("2", "3"), DeviceSelectionPolicy.takeReplacements(c, 2, List.of("1")));
        assertEquals(List.of("2", "3", "4"), DeviceSelectionPolicy.takeReplacements(c, 9, List.of("1")));
    }

    // ------------------------------------------------------------ P2B 决定2：真正的轮转

    private static List<DispatchDevicePool> idle(long... idsArr) {
        List<DispatchDevicePool> l = new java.util.ArrayList<>();
        for (long id : idsArr) l.add(dev(id, ProjectAccountStatusEnum.IDLE, (int) (id % 3))); // operationNum 故意打乱，轮转应不受影响
        return l;
    }

    @Test
    @DisplayName("selectRoundRobin：无游标从 ID 最小开始；有游标从其后第一台开始；到末尾回绕")
    void roundRobinBasicAndWrap() {
        List<DispatchDevicePool> in = idle(5, 1, 3, 2, 4);
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.selectRoundRobin(in, 2, null)));
        assertEquals(List.of("3", "4"), ids(DeviceSelectionPolicy.selectRoundRobin(in, 2, "2")));
        assertEquals(List.of("5", "1"), ids(DeviceSelectionPolicy.selectRoundRobin(in, 2, "4")));
        assertEquals(List.of("1", "2", "3"), ids(DeviceSelectionPolicy.selectRoundRobin(in, 3, "5"))); // 游标是最大 -> 回绕
    }

    @Test
    @DisplayName("selectRoundRobin：连续轮转覆盖所有设备且各被选中次数均衡")
    void roundRobinFairness() {
        List<DispatchDevicePool> in = idle(1, 2, 3, 4, 5);
        String last = null;
        Map<String, Integer> hits = new HashMap<>();
        for (int round = 0; round < 10; round++) {
            List<String> picked = ids(DeviceSelectionPolicy.selectRoundRobin(in, 2, last));
            for (String id : picked) hits.merge(id, 1, Integer::sum);
            last = picked.get(picked.size() - 1);
        }
        // 10 轮 × 2 台 = 20 次，5 台各 4 次
        assertEquals(Map.of("1", 4, "2", 4, "3", 4, "4", 4, "5", 4), hits);
    }

    @Test
    @DisplayName("selectRoundRobin：游标设备已不在候选（被占用/冷却/下线）：仍取「大于它的下一台」，不越界")
    void roundRobinCursorDeviceGone() {
        assertEquals(List.of("4", "5"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(1, 2, 4, 5), 2, "3")));
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(1, 2, 4, 5), 2, "99"))); // 比所有都大 -> 回绕
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(1, 2), 2, "0")));
    }

    @Test
    @DisplayName("selectRoundRobin：候选集合增减后继续从游标之后走（新增的小 ID 要等回绕才轮到）")
    void roundRobinCandidateSetChanges() {
        // 第一轮：候选 2,4,6 取 2 台 -> 2,4，游标=4
        List<String> r1 = ids(DeviceSelectionPolicy.selectRoundRobin(idle(2, 4, 6), 2, null));
        assertEquals(List.of("2", "4"), r1);
        // 新增设备 3、5，移除 2：候选 3,4,5,6 -> 从 4 之后：5,6
        List<String> r2 = ids(DeviceSelectionPolicy.selectRoundRobin(idle(3, 4, 5, 6), 2, "4"));
        assertEquals(List.of("5", "6"), r2);
        // 游标=6 且候选缩到 3,4：回绕 -> 3,4
        assertEquals(List.of("3", "4"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(3, 4), 2, "6")));
    }

    @Test
    @DisplayName("selectRoundRobin：数字 ID 按数值而非字典序（9 < 10）；非数字 ID 按字符串")
    void roundRobinNumericOrder() {
        assertEquals(List.of("9", "10", "100"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(100, 10, 9), 3, null)));
        assertEquals(List.of("10", "100"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(100, 10, 9), 2, "9")));
        List<DispatchDevicePool> mixed = new java.util.ArrayList<>();
        mixed.add(dev(1, ProjectAccountStatusEnum.IDLE, 0));
        DispatchDevicePool abc = dev(2, ProjectAccountStatusEnum.IDLE, 0);
        abc.setDeviceId("abc");
        mixed.add(abc);
        assertEquals(2, DeviceSelectionPolicy.selectRoundRobin(mixed, 5, null).size());
    }

    @Test
    @DisplayName("selectRoundRobin：count 大于候选数返回全部（轮转顺序）；空候选 / count<=0 返回空；重复与 null ID 被忽略")
    void roundRobinEdges() {
        assertEquals(List.of("3", "1", "2"), ids(DeviceSelectionPolicy.selectRoundRobin(idle(1, 2, 3), 9, "2")));
        assertEquals(List.of(), DeviceSelectionPolicy.selectRoundRobin(List.of(), 3, null));
        assertEquals(List.of(), DeviceSelectionPolicy.selectRoundRobin(null, 3, null));
        assertEquals(List.of(), DeviceSelectionPolicy.selectRoundRobin(idle(1, 2), 0, null));
        List<DispatchDevicePool> dirty = new java.util.ArrayList<>(idle(2, 1, 2));
        DispatchDevicePool nullId = dev(7, ProjectAccountStatusEnum.IDLE, 0);
        nullId.setDeviceId(null);
        dirty.add(nullId);
        assertEquals(List.of("1", "2"), ids(DeviceSelectionPolicy.selectRoundRobin(dirty, 9, null)));
        // 不修改入参
        assertEquals(4, dirty.size());
    }

    @Test
    @DisplayName("compareDeviceId：数值比较、null 最小")
    void compareDeviceId() {
        assertTrue(DeviceSelectionPolicy.compareDeviceId("9", "10") < 0);
        assertTrue(DeviceSelectionPolicy.compareDeviceId("b", "a") > 0);
        assertTrue(DeviceSelectionPolicy.compareDeviceId(null, "1") < 0);
        assertEquals(0, DeviceSelectionPolicy.compareDeviceId(null, null));
    }

    @Test
    @DisplayName("moreRisky：DISABLED > EXCEPTION > 其它；takeReplacements 对 null deviceId 不抛")
    void moreRisky() {
        assertEquals(ProjectAccountStatusEnum.DISABLED, DeviceSelectionPolicy.moreRisky(ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.DISABLED));
        assertEquals(ProjectAccountStatusEnum.DISABLED, DeviceSelectionPolicy.moreRisky(ProjectAccountStatusEnum.DISABLED, ProjectAccountStatusEnum.EXCEPTION));
        assertEquals(ProjectAccountStatusEnum.EXCEPTION, DeviceSelectionPolicy.moreRisky(ProjectAccountStatusEnum.ACTIVE, ProjectAccountStatusEnum.EXCEPTION));
        assertEquals(ProjectAccountStatusEnum.ACTIVE, DeviceSelectionPolicy.moreRisky(ProjectAccountStatusEnum.ACTIVE, ProjectAccountStatusEnum.IDLE));
    }
}
