package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceSelectionPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 决定 5：线索转化认领设备 —— operationNum 升序（同次数打散），依次取第一个未被本轮占用的设备。 */
class ClueConvertClaimDeviceTest {

    private static DispatchDevicePool dev(String id, int op) {
        DispatchDevicePool d = new DispatchDevicePool();
        d.setDeviceId(id);
        d.setOperationNum(op);
        return d;
    }

    private static DispatchDevicePool claim(List<DispatchDevicePool> candidates, Set<String> reserved) throws Exception {
        Method m = ClueConvertDispatchJob.class.getDeclaredMethod("claimDevice", List.class, Set.class);
        m.setAccessible(true);
        return (DispatchDevicePool) m.invoke(new ClueConvertDispatchJob(), candidates, reserved);
    }

    @Test
    @DisplayName("按候选顺序认领：operationNum 最小的先被取，第二个脚本取下一个，不再整体 shuffle")
    void claimsInOrder() throws Exception {
        List<DispatchDevicePool> sorted = DeviceSelectionPolicy.sortByOperationNumWithShuffle(
                List.of(dev("1", 5), dev("2", 0), dev("3", 2), dev("4", 9)), new Random(1));
        assertEquals(List.of("2", "3", "1", "4"), sorted.stream().map(DispatchDevicePool::getDeviceId).toList());
        Set<String> reserved = ConcurrentHashMap.newKeySet();
        for (int i = 0; i < 20; i++) { // 多次运行结果恒定（旧实现每次随机）
            reserved.clear();
            assertEquals("2", claim(sorted, reserved).getDeviceId());
            assertEquals("3", claim(sorted, reserved).getDeviceId());
            assertEquals("1", claim(sorted, reserved).getDeviceId());
            assertEquals(Set.of("2", "3", "1"), reserved);
        }
    }

    @Test
    @DisplayName("跳过已被本轮占用的设备，取第一个未占用的")
    void skipsReserved() throws Exception {
        List<DispatchDevicePool> sorted = List.of(dev("2", 0), dev("3", 2), dev("1", 5));
        Set<String> reserved = ConcurrentHashMap.newKeySet();
        reserved.add("2");
        assertEquals("3", claim(sorted, reserved).getDeviceId());
    }

    @Test
    @DisplayName("本轮候选全被占满：仍允许共用（随机取一台候选），不抛异常")
    void sharesWhenAllReserved() throws Exception {
        List<DispatchDevicePool> sorted = List.of(dev("2", 0), dev("3", 2));
        Set<String> reserved = ConcurrentHashMap.newKeySet();
        reserved.addAll(List.of("2", "3"));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 60; i++) seen.add(claim(sorted, reserved).getDeviceId());
        assertTrue(Set.of("2", "3").containsAll(seen));
    }

    @Test
    @DisplayName("同 operationNum 内仍随机打散（长期分布均匀）")
    void ties() throws Exception {
        List<DispatchDevicePool> in = new ArrayList<>(List.of(dev("1", 0), dev("2", 0), dev("3", 0)));
        Set<String> firsts = new HashSet<>();
        Random r = new Random(7);
        for (int i = 0; i < 60; i++) {
            Set<String> reserved = ConcurrentHashMap.newKeySet();
            firsts.add(claim(DeviceSelectionPolicy.sortByOperationNumWithShuffle(in, r), reserved).getDeviceId());
        }
        assertEquals(Set.of("1", "2", "3"), firsts);
    }
}
