package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 第 2 阶段补充（P2B）新增行为的测试：决定 1（排除异常设备口径）、2（ROUND_ROBIN 真轮转）、
 * 3（异常设备不再绕过过滤）、6（设备忙全局口径）。使用 {@link FakeDispatchDb}。
 */
class DeviceAssignmentDecisionsTest {

    private static final String RR = "ROUND_ROBIN";
    private static final String RANDOM_DEVICE = "RANDOM_DEVICE";
    private static final long OTHER_PROJECT = 12345L;

    private FakeDispatchDb db;
    private DeviceAssignmentService service;
    private DispatchEvent event;
    private DispatchProject project;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        service = new DeviceAssignmentService();
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "dispatchProjectRepository", db.projectRepo);
        FakeDispatchDb.inject(service, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "dispatchTopicDeviceRepository", db.topicRepo);
        FakeDispatchDb.inject(service, "deviceStatusService", db.statusService(mock(ApplicationEventPublisher.class)));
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

    private List<String> assign(int count, String mode) {
        return service.assignDevices(event, project, count, mode, null);
    }

    /** 设备在「别的项目」里有一个 IN_EXECUTION 任务（用来验证忙是全局口径）。 */
    private void busyInOtherProject(long deviceId) {
        db.addTask(deviceId, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null).setProjectId(OTHER_PROJECT);
    }

    // ================================================================ 决定 1：排除异常设备口径

    @Nested
    @DisplayName("决定1：排除异常设备（RiskPolicy.resolveExcludeException）")
    class ExcludeException {

        @BeforeEach
        void devices() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(3, EXCEPTION, 0);
        }

        @Test
        @DisplayName("没有风控策略：默认排除")
        void defaultExcludes() {
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }

        @Test
        @DisplayName("风控策略存在但没有相关键：默认排除")
        void strategyWithoutKeyExcludes() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("actionFailureRate", 20.0));
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }

        @Test
        @DisplayName("新键 excludeEnabled=true 排除（=false 放行见 CharacterizationTest.newStyleRiskKeyIsRecognized）")
        void newKey() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", true)));
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }

        @Test
        @DisplayName("旧键 deviceExclusion=false 回退生效（前端风控表单写的就是这个键）")
        void legacyKeyFallback() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", false));
            assertEquals(set("1", "3"), new HashSet<>(assign(10, RANDOM_DEVICE)));
        }

        @Test
        @DisplayName("新旧键冲突：新键 excludeEnabled=true 胜过旧键 deviceExclusion=false")
        void newKeyBeatsLegacy() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY,
                    Map.of("deviceException", Map.of("excludeEnabled", true), "deviceExclusion", false));
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }
    }

    // ================================================================ 决定 2：ROUND_ROBIN

    @Nested
    @DisplayName("决定2：ROUND_ROBIN 真轮转（设备 ID 升序、游标、回绕）")
    class RoundRobin {

        private void five() {
            for (long id = 1; id <= 5; id++) db.addDevice(id, IDLE, (int) (5 - id)); // operationNum 与 ID 反向，证明轮转不看次数
        }

        @Test
        @DisplayName("同一事件连续派发：[1,2] -> [3,4] -> [5,1] -> [2,3]，到末尾回绕")
        void rotatesAcrossCalls() {
            five();
            assertEquals(List.of("1", "2"), assign(2, RR));
            assertEquals(List.of("3", "4"), assign(2, RR));
            assertEquals(List.of("5", "1"), assign(2, RR));
            assertEquals(List.of("2", "3"), assign(2, RR));
        }

        @Test
        @DisplayName("候选集合变化：游标=4 后设备 5 被禁用、新增 6 -> 下一批从 6 开始并回绕到 1")
        void candidateSetChanges() {
            five();
            assign(2, RR);
            assign(2, RR); // 游标 = 4
            db.pool.stream().filter(d -> d.getDeviceId().equals("5")).findFirst().orElseThrow().setAccountStatus(DISABLED);
            db.addDevice(6, IDLE, 0);
            assertEquals(List.of("6", "1"), assign(2, RR));
        }

        @Test
        @DisplayName("游标指向的设备本轮不可选（忙/冷却/已分配）：从其后第一台可选设备继续，不越界")
        void cursorDeviceUnavailable() {
            five();
            assertEquals(List.of("1", "2"), assign(2, RR)); // 游标 = 2
            db.addTask(3, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null); // 3 忙
            assertEquals(List.of("4", "5"), assign(2, RR));
            db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null); // 1 忙（游标 5 之后回绕要跳过 1）
            assertEquals(List.of("2"), assign(1, RR));
        }

        @Test
        @DisplayName("count 大于候选数：返回全部候选；候选为空：返回空且不动游标状态")
        void countExceedsAndEmpty() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 0);
            assertEquals(set("1", "2"), new HashSet<>(assign(9, RR)));
            db.pool.clear();
            assertTrue(assign(3, RR).isEmpty());
        }

        @Test
        @DisplayName("不同事件的游标互不影响")
        void perEventCursor() {
            five();
            assertEquals(List.of("1", "2"), assign(2, RR));
            DispatchEvent other = db.event(EventTypeEnum.EVENT);
            other.setId(8L);
            assertEquals(List.of("1", "2"), service.assignDevices(other, project, 2, RR, null));
            assertEquals(List.of("3", "4"), assign(2, RR));
        }

        @Test
        @DisplayName("clearRoundRobinCursor：事件结束后游标清空，下次从头开始")
        void clearCursor() {
            five();
            assign(2, RR);
            service.clearRoundRobinCursor(FakeDispatchDb.EVENT_ID);
            assertEquals(List.of("1", "2"), assign(2, RR));
        }

        @Test
        @DisplayName("RANDOM 与 WEIGHTED 不受影响且不推进游标")
        void otherModesUnaffected() {
            five();
            assertEquals(List.of("5", "4"), assign(2, "RANDOM")); // operationNum 升序：5(op0) 4(op1)
            assertEquals(List.of("1", "2"), assign(2, RR));       // 游标仍为空
            assertEquals(3, assign(3, "WEIGHTED").size());
        }
    }

    // ================================================================ 决定 3：异常设备并入候选后不绕过过滤

    @Nested
    @DisplayName("决定3：excludeEnabled=false 时 EXCEPTION 设备作为普通候选参与全部过滤")
    class ExceptionAsOrdinaryCandidate {

        @BeforeEach
        void allowException() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", false)));
            db.addDevice(1, IDLE, 5);
            db.addDevice(3, EXCEPTION, 0);
        }

        @Test
        @DisplayName("无其他限制：异常设备与普通设备一起参选，并按 operationNum 参与抽取")
        void participates() {
            assertEquals(set("1", "3"), new HashSet<>(assign(10, RANDOM_DEVICE)));
            setUp();
            allowException();
            assertEquals(List.of("3"), assign(1, RANDOM_DEVICE)); // 异常设备 op0 排在 op5 前
        }

        @Test
        @DisplayName("冷却内的异常设备被过滤（旧：绕过）")
        void cooldownApplies() {
            db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(10));
            assertEquals(List.of("1"), service.assignDevices(event, project, 10, RANDOM_DEVICE, freq100s()));
        }

        @Test
        @DisplayName("冷却已过的异常设备正常入选")
        void cooldownPassed() {
            db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(400), LocalDateTime.now().minusSeconds(300));
            assertEquals(set("1", "3"), new HashSet<>(service.assignDevices(event, project, 10, RANDOM_DEVICE, freq100s())));
        }

        @Test
        @DisplayName("进程内冷却缓存同样挡住异常设备：同实例第二次分配拿不到它")
        void localCacheApplies() {
            OperationFrequencyConfig f = freq100s();
            assertEquals(set("1", "3"), new HashSet<>(service.assignDevices(event, project, 10, RANDOM_DEVICE, f)));
            assertTrue(service.assignDevices(event, project, 10, RANDOM_DEVICE, f).isEmpty());
        }

        @Test
        @DisplayName("本事件已分配过的异常设备被排除（旧：绕过）")
        void alreadyAssignedApplies() {
            db.addTask(3, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusHours(1), LocalDateTime.now().minusMinutes(50));
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }

        @Test
        @DisplayName("忙的异常设备（别的项目有 IN_EXECUTION）被排除")
        void busyApplies() {
            busyInOtherProject(3);
            assertEquals(List.of("1"), assign(10, RANDOM_DEVICE));
        }

        @Test
        @DisplayName("assignRandomDevices 的外部排除 ID 也适用于异常设备")
        void externalExcludeApplies() {
            assertEquals(List.of("1"), service.assignRandomDevices(event, project, 10, set("3"), RANDOM_DEVICE, null));
        }

        @Test
        @DisplayName("只有异常设备且被过滤光：返回空，不更新状态")
        void allFilteredOut() {
            db.pool.removeIf(d -> d.getDeviceId().equals("1"));
            busyInOtherProject(3);
            assertTrue(assign(10, RANDOM_DEVICE).isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }
    }

    // ================================================================ 决定 6：设备忙统一为全局口径

    @Nested
    @DisplayName("决定6：忙 = 任何项目/事件下有 IN_EXECUTION 任务")
    class BusyGlobal {

        @Test
        @DisplayName("设备池分支：别的项目里在执行的 ACTIVE 设备被排除（旧：只看本项目）")
        void poolActiveBusyElsewhere() {
            db.addDevice(1, ACTIVE, 0);
            db.addDevice(2, ACTIVE, 0);
            busyInOtherProject(1);
            assertEquals(List.of("2"), assign(10, "RANDOM"));
        }

        @Test
        @DisplayName("设备池分支：IDLE 设备若有 IN_EXECUTION 任务也被排除（旧：IDLE 不查忙）")
        void poolIdleBusy() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 0);
            db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
            assertEquals(List.of("2"), assign(10, "RANDOM"));
        }

        @Test
        @DisplayName("设备池分支：全部设备都忙 -> 返回空且不更新状态")
        void poolAllBusy() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, ACTIVE, 0);
            busyInOtherProject(1);
            busyInOtherProject(2);
            assertTrue(assign(5, "RANDOM").isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }

        @Test
        @DisplayName("复用已完成任务的 ACTIVE 设备（merge 路径）同样按全局忙过滤")
        void reusableActiveBusyElsewhere() {
            db.addDevice(1, ACTIVE, 0);
            db.addDevice(2, ACTIVE, 0);
            db.addTask(1, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusHours(1), LocalDateTime.now().minusMinutes(50)); // 已完成
            busyInOtherProject(2);
            assertEquals(List.of("1"), assign(10, "WEIGHTED"));
        }

        @Test
        @DisplayName("话题分支：忙只用于分组排序（不忙的 ACTIVE 在前，忙的在后，仍会被分配）")
        void topicGroupingUsesGlobalBusy() {
            db.addDevice(1, ACTIVE, 5);
            db.addDevice(3, ACTIVE, 2);
            db.addDevice(2, IDLE, 0);
            for (long id : new long[]{1, 2, 3}) db.topicBind(id);
            busyInOtherProject(3);
            // 旧：只看本项目，3 不忙 -> [3,1,2]；新：3 在别的项目忙 -> 不忙 ACTIVE [1] 在前，其余按次数 [2,3]
            assertEquals(List.of("1", "2", "3"), assign(1, "RANDOM"));
        }

        @Test
        @DisplayName("水位触发（RANDOM_DEVICE）：别的项目里在执行的 IDLE 设备被排除")
        void waterLevelBusyElsewhere() {
            event = db.event(EventTypeEnum.WATER_LEVEL);
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, IDLE, 0);
            db.addDevice(3, EXCEPTION, 0);
            busyInOtherProject(1);
            assertEquals(set("2", "3"), new HashSet<>(assign(10, RANDOM_DEVICE)));
        }

        @Test
        @DisplayName("事件绑定设备分支（P6a/B4 改）：DISABLED 与忙设备被排除，旧期望「不看状态也不看忙、全部返回」已废止")
        void boundBranchIgnoresBusy() {
            db.addDevice(1, ACTIVE, 0);
            db.addDevice(2, DISABLED, 0);
            db.bind(1);
            db.bind(2);
            db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
            busyInOtherProject(2);
            // 旧期望 {1,2}；新：1 在别处 IN_EXECUTION（忙）、2 为 DISABLED，均被排除
            assertTrue(assign(10, "RANDOM").isEmpty());
        }
    }

    // ================================================================ P6a/B4：指定（绑定）设备路径

    @Nested
    @DisplayName("P6a/B4：事件绑定设备路径排除 DISABLED / 忙 / EXCEPTION（按风控配置）")
    class BoundBranchGuards {

        @BeforeEach
        void bindAll() {
            db.addDevice(1, IDLE, 0);
            db.addDevice(2, DISABLED, 0);
            db.addDevice(3, EXCEPTION, 0);
            db.addDevice(4, IDLE, 0);
            for (long id : new long[]{1, 2, 3, 4}) db.bind(id);
        }

        @Test
        @DisplayName("默认：排除 DISABLED、EXCEPTION 与别处忙的设备")
        void defaultExcludesDisabledExceptionBusy() {
            busyInOtherProject(4);
            assertEquals(List.of("1"), assign(10, "RANDOM"));
        }

        @Test
        @DisplayName("风控允许异常设备（excludeEnabled=false）：EXCEPTION 绑定设备放行，DISABLED 仍排除")
        void exceptionAllowedByRisk() {
            db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", false)));
            assertEquals(set("1", "3", "4"), new HashSet<>(assign(10, "RANDOM")));
        }

        @Test
        @DisplayName("绑定设备全部为 DISABLED/忙：返回空，不更新状态")
        void allBlocked() {
            db.pool.removeIf(d -> "1".equals(d.getDeviceId()) || "3".equals(d.getDeviceId()));
            busyInOtherProject(4);
            assertTrue(assign(10, "RANDOM").isEmpty());
            assertTrue(db.statusUpdates.isEmpty());
        }
    }
}
