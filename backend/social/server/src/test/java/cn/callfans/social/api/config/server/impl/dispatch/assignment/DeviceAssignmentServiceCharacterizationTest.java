package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.QUEUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 第 2 阶段特征测试：固化 {@link DeviceAssignmentService#assignDevices} 当前行为（重构前后都必须通过）。
 * <p>
 * 使用 {@link FakeDispatchDb} 作为内存假库，生产代码里真实构造的 Wrapper 会被解析执行。
 */
class DeviceAssignmentServiceCharacterizationTest {

    private FakeDispatchDb db;
    private DeviceAssignmentService service;
    private ApplicationEventPublisher publisher;
    private DispatchEvent event;
    private DispatchProject project;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        service = new DeviceAssignmentService();
        publisher = mock(ApplicationEventPublisher.class);
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "dispatchProjectRepository", db.projectRepo);
        FakeDispatchDb.inject(service, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "dispatchTopicDeviceRepository", db.topicRepo);
        FakeDispatchDb.inject(service, "deviceStatusService", db.statusService(publisher));
        FakeDispatchDb.inject(service, "deviceBusyPolicy", db.busyPolicy());
        event = db.event(EventTypeEnum.EVENT);
        project = db.project();
    }

    private static OperationFrequencyConfig freq100s() {
        OperationFrequencyConfig f = new OperationFrequencyConfig();
        f.setMinIntervalSeconds(100);
        f.setJitterMin(1.0);
        f.setJitterMax(1.0);
        return f;
    }

    private static Set<String> set(String... ids) {
        return new HashSet<>(List.of(ids));
    }

    private List<String> assign(int count, String mode, OperationFrequencyConfig f) {
        return service.assignDevices(event, project, count, mode, f);
    }

    // ================================================================ 1. 事件绑定设备分支

    @Nested
    @DisplayName("事件绑定设备分支")
    class BoundBranch {

        @BeforeEach
        void bind() {
            db.addDevice(1, IDLE, 3);
            db.addDevice(2, IDLE, 0);
            db.addDevice(3, IDLE, 1);
            db.addDevice(4, DISABLED, 2);
            db.addDevice(9, IDLE, 0); // 未绑定，不应出现
            for (long id : new long[]{1, 2, 3, 4}) db.bind(id);
        }

        @Test
        @DisplayName("排除本事件已分配过的设备，按 operationNum 升序，排除 DISABLED（P6a/B4 改），数量不足时全返回")
        void excludesAlreadyAssignedAndKeepsOrder() {
            db.addTask(2, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            List<String> r = assign(10, "RANDOM", null);
            // P6a/B4 改：旧期望 ["3","4","1"]（DISABLED 的 4 也放行）；新：DISABLED 被排除 → ["3","1"]
            assertEquals(List.of("3", "1"), r);
        }

        @Test
        @DisplayName("按 count 截取，仅将实际分配的设备置 ACTIVE")
        void truncatesToCountAndMarksOnlyAssigned() {
            db.addTask(2, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            List<String> r = assign(2, "RANDOM", null);
            // P6a/B4 改：旧期望 ["3","4"]（DISABLED 的 4 仍返回派发）；新：4 被排除，截取到 count=2 → ["3","1"]
            assertEquals(List.of("3", "1"), r);
            assertEquals(1, db.statusUpdates.size());
            assertEquals("ACTIVE", db.statusUpdates.get(0).getValue());
            assertEquals(set("3", "1"), new HashSet<>(db.statusUpdates.get(0).getKey()));
            assertEquals(ACTIVE, db.statusOf(3));
            assertEquals(ACTIVE, db.statusOf(1));
            assertEquals(DISABLED, db.statusOf(4));
            assertEquals(IDLE, db.statusOf(2));
        }

        @Test
        @DisplayName("绑定设备全部已分配过：返回空且不更新状态")
        void allAlreadyAssigned() {
            for (long id : new long[]{1, 2, 3, 4}) {
                db.addTask(id, FakeDispatchDb.EVENT_ID, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
            }
            assertTrue(assign(5, "RANDOM", null).isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }

        @Test
        @DisplayName("绑定设备不在设备池：返回空")
        void boundDeviceMissingInPool() {
            db.pool.clear();
            assertTrue(assign(5, "RANDOM", null).isEmpty());
        }

        @Test
        @DisplayName("绑定分支优先于话题分支和设备池分支")
        void boundWinsOverTopicAndPool() {
            db.topicBind(9);
            List<String> r = assign(10, "RANDOM", null);
            // P6a/B4 改：旧期望 {1,3,4,2}（含 DISABLED 的 4）；新：4 被排除
            assertEquals(set("1", "3", "2"), new HashSet<>(r));
        }
    }

    // ================================================================ 2. 话题分支

    @Nested
    @DisplayName("话题分支")
    class TopicBranch {

        @BeforeEach
        void topic() {
            db.addDevice(1, ACTIVE, 5);   // ACTIVE 无执行
            db.addDevice(2, ACTIVE, 1);   // ACTIVE 但有 IN_EXECUTION（其它事件）
            db.addDevice(3, ACTIVE, 2);   // ACTIVE 无执行
            db.addDevice(4, IDLE, 0);
            db.addDevice(5, IDLE, 0);
            db.addDevice(6, QUEUE, 3);
            db.addDevice(7, IDLE, 0);     // 不在话题设备里
            for (long id = 1; id <= 6; id++) db.topicBind(id);
            db.addTask(2, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        }

        @Test
        @DisplayName("排序：ACTIVE 且无 IN_EXECUTION 优先；其余按 operationNum 升序；同 opNum 组内随机；count 不限制")
        void orderingRule() {
            for (int i = 0; i < 20; i++) {
                setUp();
                topic();
                List<String> r = assign(1, "RANDOM", null);
                assertEquals(6, r.size());
                assertEquals(List.of("3", "1"), r.subList(0, 2));
                assertEquals(set("4", "5"), new HashSet<>(r.subList(2, 4)));
                assertEquals(List.of("2", "6"), r.subList(4, 6));
            }
        }

        @Test
        @DisplayName("同 opNum 组内会被随机打散（多次运行出现两种顺序）")
        void shuffleWithinSameOpNum() {
            Set<String> firstOfGroup = new HashSet<>();
            for (int i = 0; i < 60; i++) {
                setUp();
                topic();
                firstOfGroup.add(assign(1, "RANDOM", null).get(2));
            }
            assertEquals(set("4", "5"), firstOfGroup);
        }

        @Test
        @DisplayName("排除本事件已分配过的设备 ID 与设备 IP")
        void excludesAssignedIdsAndIps() {
            db.addTask(3, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            // 设备 4 的 IP 与 5 相同：已分配 5，则 4 因 IP 一并被排除
            db.pool.get(3).setDeviceIp("10.0.0.5");
            db.addTask(5, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            List<String> r = assign(10, "RANDOM", null);
            assertEquals(set("1", "2", "6"), new HashSet<>(r));
        }

        @Test
        @DisplayName("操作频率：冷却内的设备被剔除，冷却外保留；选中后置 ACTIVE")
        void frequencyFilter() {
            db.addTask(1, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(30), LocalDateTime.now().minusSeconds(10));
            db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(400), LocalDateTime.now().minusSeconds(200));
            List<String> r = assign(10, "RANDOM", freq100s());
            // 设备 2 在 setUp 中有刚触发的 IN_EXECUTION 任务（无 finishTime，按 triggerTime 计冷却）-> 同样在冷却内
            assertEquals(set("3", "4", "5", "6"), new HashSet<>(r));
            assertEquals(ACTIVE, db.statusOf(4));
            assertEquals(IDLE, db.statusOf(7));
        }

        @Test
        @DisplayName("进程内冷却缓存：同一实例第二次分配同批设备被挡住")
        void localCacheBlocksSecondAssign() {
            OperationFrequencyConfig f = freq100s();
            // 设备 2 因刚触发的 IN_EXECUTION 任务本就在冷却内，实际分配 5 台
            assertEquals(5, assign(10, "RANDOM", f).size());
            assertTrue(assign(10, "RANDOM", f).isEmpty());
        }

        @Test
        @DisplayName("operationFreq 为 null 时不记录本地冷却缓存，可重复分配")
        void noLocalCacheWithoutFreq() {
            assertEquals(6, assign(10, "RANDOM", null).size());
            assertEquals(6, assign(10, "RANDOM", null).size());
        }

        @Test
        @DisplayName("operationFreq 为 null 时从 BEHAVIOR_STRATEGY 兜底加载")
        void freqFallbackFromStrategy() {
            db.strategy(EventStrategyEnum.BEHAVIOR_STRATEGY, Map.of("operationFrequency",
                    Map.of("minIntervalSeconds", 100, "jitterMin", 1.0, "jitterMax", 1.0)));
            db.addTask(1, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(30), LocalDateTime.now().minusSeconds(10));
            List<String> r = assign(10, "RANDOM", null);
            assertEquals(set("3", "4", "5", "6"), new HashSet<>(r));
        }

        @Test
        @DisplayName("话题设备都不在设备池：返回空，且不回落到设备池分支")
        void topicDevicesMissingInPool() {
            db.pool.removeIf(d -> Integer.parseInt(d.getDeviceId()) <= 6);
            assertTrue(assign(10, "RANDOM", null).isEmpty());
        }

        @Test
        @DisplayName("话题设备全部已分配过：返回空，不回落设备池")
        void topicAllAssigned() {
            for (long id = 1; id <= 6; id++) {
                db.addTask(id, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            }
            assertTrue(assign(10, "RANDOM", null).isEmpty());
            assertEquals(IDLE, db.statusOf(7));
        }
    }

    // ================================================================ 3. 设备池分支

    @Nested
    @DisplayName("设备池分支（非 RANDOM_DEVICE：findAvailableDevices）")
    class PoolBranch {

        @Test
        @DisplayName("候选只含 ACTIVE(无执行)+IDLE；DISABLED/QUEUE/EXCEPTION/ACTIVE 执行中均被排除")
        void candidateStates() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, ACTIVE, 0);
            db.addDevice(3, ACTIVE, 0);   // IN_EXECUTION
            db.addDevice(4, DISABLED, 0); // 含手动禁用后落库为 DISABLED 的设备
            db.addDevice(5, QUEUE, 0);
            db.addDevice(6, EXCEPTION, 0);
            db.addTask(3, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
            List<String> r = assign(10, "RANDOM", null);
            assertEquals(set("1", "2"), new HashSet<>(r));
            // ACTIVE 无执行优先于 IDLE
            assertEquals("2", r.get(0));
        }

        @Test
        @DisplayName("选中的设备被置为 ACTIVE 并推送一次设备池变更事件")
        void selectedBecomeActive() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 1);
            db.addDevice(3, IDLE, 2);
            List<String> r = assign(2, "RANDOM", null);
            assertEquals(List.of("1", "2"), r);
            assertEquals(ACTIVE, db.statusOf(1));
            assertEquals(ACTIVE, db.statusOf(2));
            assertEquals(IDLE, db.statusOf(3));
            assertEquals("ACTIVE", db.statusUpdates.get(0).getValue());
            org.mockito.Mockito.verify(publisher).publishEvent(org.mockito.ArgumentMatchers.any(Object.class));
        }

        @Test
        @DisplayName("count 大于候选数：返回全部候选")
        void countGreaterThanCandidates() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 0);
            assertEquals(set("1", "2"), new HashSet<>(assign(9, "RANDOM", null)));
        }

        @Test
        @DisplayName("候选为空：返回空且不更新状态")
        void emptyCandidates() {
            assertTrue(assign(3, "RANDOM", null).isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }

        @Test
        @DisplayName("全部在冷却内：返回空")
        void allInCooldown() {
            for (long id = 1; id <= 3; id++) {
                db.addDevice(id, IDLE, 0);
                db.addTask(id, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(10));
            }
            assertTrue(assign(3, "RANDOM", freq100s()).isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }

        @Test
        @DisplayName("冷却边界：超过间隔的设备放行，未结束任务按 triggerTime 兜底计冷却")
        void cooldownBoundary() {
            db.addDevice(1, IDLE, 0); // finish 200s 前 -> 放行
            db.addDevice(2, IDLE, 0); // finish 10s 前 -> 冷却
            db.addDevice(3, IDLE, 0); // 无 finish，trigger 20s 前 -> 冷却
            db.addDevice(4, IDLE, 0); // 无 finish，trigger 250s 前 -> 放行
            db.addDevice(5, IDLE, 0); // 无任务 -> 放行
            db.addTask(1, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(300), LocalDateTime.now().minusSeconds(200));
            db.addTask(2, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(10));
            // P2B 决定6：IDLE 设备若有 IN_EXECUTION 任务现在会被「忙」过滤排除；这里用 BE_EXECUTED（未结束、无 finishTime）
            // 保持本用例「按 triggerTime 兜底计冷却」的意图不变。IDLE+IN_EXECUTION 被排除另见 DeviceAssignmentDecisionsTest。
            db.addTask(3, 999L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now().minusSeconds(20), null);
            db.addTask(4, 999L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now().minusSeconds(250), null);
            List<String> r = assign(10, "RANDOM", freq100s());
            assertEquals(set("1", "4", "5"), new HashSet<>(r));
        }

        @Test
        @DisplayName("进程内冷却缓存：第一次分配后，第二次（DB 无任务记录）仍被本地缓存挡住")
        void localCache() {
            db.addDevice(1, IDLE, 0);
            OperationFrequencyConfig f = freq100s();
            assertEquals(List.of("1"), assign(1, "RANDOM", f));
            assertTrue(assign(1, "RANDOM", f).isEmpty());
        }

        @Test
        @DisplayName("本事件已分配过的设备（按 ID 或 IP）被排除")
        void excludesEventAssigned() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 0);
            db.addDevice(3, IDLE, 0);
            db.pool.get(2).setDeviceIp("10.0.0.1");
            db.addTask(1, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
            assertEquals(List.of("2"), assign(5, "RANDOM", null));
        }

        // ---- 抽取模式 ----

        private void fiveIdle() {
            for (long id = 1; id <= 5; id++) db.addDevice(id, IDLE, (int) id - 1);
        }

        @Test
        @DisplayName("RANDOM：按 operationNum 升序取前 count 个")
        void extractRandom() {
            fiveIdle();
            assertEquals(List.of("1", "2", "3"), assign(3, "RANDOM", null));
        }

        @Test
        @DisplayName("extractMode 为 null 时默认走 RANDOM")
        void extractNullDefaultsToRandom() {
            fiveIdle();
            assertEquals(List.of("1", "2"), assign(2, null, null));
        }

        @Test
        @DisplayName("ROUND_ROBIN：无游标时从设备 ID 最小的开始（P2B 起为真轮转；原描述「次数少优先」已过时，此用例结果恰好不变）")
        void extractRoundRobin() {
            fiveIdle();
            assertEquals(List.of("1", "2"), assign(2, "ROUND_ROBIN", null));
        }

        @Test
        @DisplayName("WEIGHTED：返回 count 台、不重复、均来自候选")
        void extractWeighted() {
            fiveIdle();
            for (int i = 0; i < 30; i++) {
                setUp();
                fiveIdle();
                List<String> r = assign(3, "WEIGHTED", null);
                assertEquals(3, r.size());
                assertEquals(3, new HashSet<>(r).size());
                assertTrue(set("1", "2", "3", "4", "5").containsAll(r));
            }
        }

        @Test
        @DisplayName("WEIGHTED：count >= 候选数时原样返回全部（不重排）")
        void weightedCountCoversAll() {
            fiveIdle();
            assertEquals(List.of("1", "2", "3", "4", "5"), assign(5, "WEIGHTED", null));
        }

        @Test
        @DisplayName("未知 extractMode 回落到 RANDOM")
        void unknownModeFallsBackToRandom() {
            fiveIdle();
            assertEquals(List.of("1", "2"), assign(2, "WHATEVER", null));
        }

        @Test
        @DisplayName("count <= 候选数时，候选原顺序返回（ACTIVE 无执行在前，IDLE 在后）")
        void candidatesOrderPreservedWhenCountCoversAll() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, ACTIVE, 9);
            assertEquals(List.of("2", "1"), assign(2, "RANDOM", null));
        }
    }

    // ================================================================ 4. RANDOM_DEVICE 模式（水位 / 事件 / 风控）

    @Nested
    @DisplayName("RANDOM_DEVICE 模式")
    class RandomDeviceMode {

        private static final String MODE = "RANDOM_DEVICE";

        @Test
        @DisplayName("EVENT 触发：候选 = ACTIVE(无执行) + IDLE；EXCEPTION 默认被排除")
        void eventTriggerCandidates() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, ACTIVE, 0);
            db.addDevice(3, EXCEPTION, 0);
            db.addDevice(4, DISABLED, 0);
            assertEquals(set("1", "2"), new HashSet<>(assign(10, MODE, null)));
        }

        @Test
        @DisplayName("风控 deviceExclusion=false：异常设备并入候选，且与其他设备一样经过冷却过滤（P2B 决定3：不再绕过）")
        void exceptionAllowedWhenExclusionFalse() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(3, EXCEPTION, 0);
            db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(10));
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", false));
            // 旧期望 {1,3}（EXCEPTION 设备 3 在冷却内仍被补入）；新期望 {1}
            assertEquals(set("1"), new HashSet<>(assign(10, MODE, freq100s())));
        }

        @Test
        @DisplayName("风控 deviceExclusion=true：异常设备排除")
        void exceptionExcludedWhenExclusionTrue() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(3, EXCEPTION, 0);
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", true));
            assertEquals(List.of("1"), assign(10, MODE, null));
        }

        @Test
        @DisplayName("风控配置用的是 deviceException.excludeEnabled 键时被识别（P2B 决定1；原先不识别、固定按默认排除）")
        void newStyleRiskKeyIsRecognized() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(3, EXCEPTION, 0);
            db.strategy(EventStrategyEnum.RISK_STRATEGY,
                    Map.of("deviceException", Map.of("excludeEnabled", false)));
            // 旧期望 [1]；新期望 {1,3}
            assertEquals(set("1", "3"), new HashSet<>(assign(10, MODE, null)));
        }

        @Test
        @DisplayName("全部异常且排除开启：返回空")
        void allExceptionExcluded() {
            db.addDevice(3, EXCEPTION, 0);
            db.addDevice(4, EXCEPTION, 0);
            assertTrue(assign(10, MODE, null).isEmpty());
        }

        @Test
        @DisplayName("全部异常且 deviceExclusion=false：全部放行")
        void allExceptionAllowed() {
            db.addDevice(3, EXCEPTION, 0);
            db.addDevice(4, EXCEPTION, 0);
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", false));
            assertEquals(set("3", "4"), new HashSet<>(assign(10, MODE, null)));
        }

        @Test
        @DisplayName("水位触发：候选 = 非 ACTIVE 非 DISABLED 且无 IN_EXECUTION；EXCEPTION/QUEUE 可用，不做异常过滤")
        void waterLevelTrigger() {
            event = db.event(EventTypeEnum.WATER_LEVEL);
            db.addDevice(1, ACTIVE, 0);
            db.addDevice(2, IDLE, 0);    // 有 IN_EXECUTION -> 排除
            db.addDevice(3, QUEUE, 0);
            db.addDevice(4, EXCEPTION, 0);
            db.addDevice(5, DISABLED, 0);
            db.addDevice(6, IDLE, 0);
            db.addTask(2, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", true));
            assertEquals(set("3", "4", "6"), new HashSet<>(assign(10, MODE, null)));
        }

        @Test
        @DisplayName("非 EVENT/WATER_LEVEL 触发类型（如 MANUAL）：走 findAvailableDevices")
        void otherTriggerUsesFindAvailable() {
            event = db.event(EventTypeEnum.MANUAL);
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, ACTIVE, 0);
            db.addDevice(3, QUEUE, 0);
            assertEquals(set("1", "2"), new HashSet<>(assign(10, MODE, null)));
        }
    }

    // ================================================================ 5. assignRandomDevices

    @Test
    @DisplayName("assignRandomDevices：排除外部传入的设备 ID，其余逻辑同设备池分支")
    void assignRandomDevicesExcludesGivenIds() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, IDLE, 1);
        db.addDevice(3, IDLE, 2);
        List<String> r = service.assignRandomDevices(event, project, 5, set("1"), "RANDOM", null);
        assertEquals(List.of("2", "3"), r);
        assertEquals(ACTIVE, db.statusOf(2));
        assertEquals(IDLE, db.statusOf(1));
    }

    @Test
    @DisplayName("assignRandomDevices：不走事件绑定分支")
    void assignRandomDevicesIgnoresBinding() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, IDLE, 1);
        db.bind(1);
        List<String> r = service.assignRandomDevices(event, project, 5, Set.of(), "RANDOM", null);
        assertEquals(List.of("1", "2"), r);
    }

    @Test
    @DisplayName("releaseDevices / markDevicesActive：状态切换")
    void markAndRelease() {
        db.addDevice(1, IDLE, 0);
        service.markDevicesActive(List.of("1"), FakeDispatchDb.PROJECT_ID);
        assertEquals(ACTIVE, db.statusOf(1));
    }
}
