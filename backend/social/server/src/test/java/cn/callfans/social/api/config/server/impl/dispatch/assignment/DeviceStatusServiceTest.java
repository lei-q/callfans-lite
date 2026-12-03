package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService.Scope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.AfterEach;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.QUEUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** P2C：设备状态统一入口 {@link DeviceStatusService} 的转换表 / 批量 / 乐观条件 / 推送测试。 */
class DeviceStatusServiceTest {

    private static final long P = FakeDispatchDb.PROJECT_ID;
    private static final ProjectAccountStatusEnum[] ALL = ProjectAccountStatusEnum.values();

    private FakeDispatchDb db;
    private ApplicationEventPublisher publisher;
    private DeviceStatusService service;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        publisher = mock(ApplicationEventPublisher.class);
        service = db.statusService(publisher);
        attachLogAppender();
    }

    /** 每种状态各一台设备：IDLE=1 ACTIVE=2 QUEUE=3 DISABLED=4 EXCEPTION=5（按枚举顺序）。 */
    private void oneOfEach() {
        long id = 1;
        for (ProjectAccountStatusEnum st : ALL) {
            db.addDevice(id++, st, 0);
        }
    }

    private static String id(ProjectAccountStatusEnum st) {
        return String.valueOf(st.ordinal() + 1);
    }

    private ProjectAccountStatusEnum status(ProjectAccountStatusEnum original) {
        return db.statusOf(original.ordinal() + 1);
    }

    private interface Op {
        void run(DeviceStatusService s, String deviceId);
    }

    /** 逐个起始状态验证：允许的来源被改成目标状态，其余保持不变。 */
    private void assertMatrix(String name, Op op, ProjectAccountStatusEnum target, Set<ProjectAccountStatusEnum> allowedFrom) {
        for (ProjectAccountStatusEnum from : ALL) {
            setUp();
            oneOfEach();
            op.run(service, id(from));
            ProjectAccountStatusEnum expected = allowedFrom.contains(from) ? target : from;
            assertEquals(expected, status(from), name + ": " + from + " -> " + target);
            // 其它设备不受影响
            for (ProjectAccountStatusEnum other : ALL) {
                if (other != from) assertEquals(other, status(other), name + " 误改了 " + other);
            }
        }
    }

    // ================================================================ 转换表

    @Test
    @DisplayName("markQueued：IDLE/ACTIVE/QUEUE → QUEUE；EXCEPTION、DISABLED 保持")
    void markQueuedMatrix() {
        assertMatrix("markQueued", (s, d) -> s.markQueued(P, List.of(d)), QUEUE, EnumSet.of(IDLE, ACTIVE, QUEUE));
    }

    @Test
    @DisplayName("markActive：IDLE/QUEUE/ACTIVE → ACTIVE；EXCEPTION、DISABLED 保持")
    void markActiveMatrix() {
        assertMatrix("markActive", (s, d) -> s.markActive(P, List.of(d)), ACTIVE, EnumSet.of(IDLE, QUEUE, ACTIVE));
    }

    @Test
    @DisplayName("markActiveIncludingException：另外允许 EXCEPTION → ACTIVE；DISABLED 保持")
    void markActiveIncludingExceptionMatrix() {
        assertMatrix("markActiveIncludingException", (s, d) -> s.markActiveIncludingException(P, List.of(d)),
                ACTIVE, EnumSet.of(IDLE, QUEUE, ACTIVE, EXCEPTION));
    }

    @Test
    @DisplayName("releaseToIdle：除 DISABLED 外 → IDLE")
    void releaseToIdleMatrix() {
        assertMatrix("releaseToIdle", (s, d) -> s.releaseToIdle(P, List.of(d)), IDLE, EnumSet.of(IDLE, ACTIVE, QUEUE, EXCEPTION));
    }

    @Test
    @DisplayName("releaseToIdleFromActiveOrQueue：仅 ACTIVE/QUEUE → IDLE，EXCEPTION、DISABLED 保持")
    void releaseFromActiveOrQueueMatrix() {
        assertMatrix("releaseToIdleFromActiveOrQueue", (s, d) -> s.releaseToIdleFromActiveOrQueue(P, List.of(d), null),
                IDLE, EnumSet.of(ACTIVE, QUEUE));
    }

    @Test
    @DisplayName("markException：除 DISABLED 外 → EXCEPTION")
    void markExceptionMatrix() {
        assertMatrix("markException", (s, d) -> s.markException(P, List.of(d)), EXCEPTION, EnumSet.of(IDLE, ACTIVE, QUEUE, EXCEPTION));
    }

    @Test
    @DisplayName("disable：任意状态 → DISABLED")
    void disableMatrix() {
        assertMatrix("disable", (s, d) -> s.disable(Scope.devices(P, List.of(d)), "t"), DISABLED, EnumSet.allOf(ProjectAccountStatusEnum.class));
    }

    @Test
    @DisplayName("enable(IDLE / EXCEPTION)：仅 DISABLED 行被恢复，其它状态保持")
    void enableMatrix() {
        assertMatrix("enable→IDLE", (s, d) -> s.enable(Scope.devices(P, List.of(d)), IDLE, "t"), IDLE, EnumSet.of(DISABLED));
        assertMatrix("enable→EXCEPTION", (s, d) -> s.enable(Scope.devices(P, List.of(d)), EXCEPTION, "t"), EXCEPTION, EnumSet.of(DISABLED));
    }

    @Test
    @DisplayName("enable 只能恢复为 IDLE 或 EXCEPTION")
    void enableTargetRestricted() {
        assertThrows(IllegalArgumentException.class, () -> service.enable(Scope.devices(P, List.of("1")), ACTIVE, "t"));
        assertThrows(IllegalArgumentException.class, () -> service.enable(Scope.devices(P, List.of("1")), DISABLED, "t"));
    }

    @Test
    @DisplayName("DISABLED 保护：除 disable/enable 外的所有入口都不能改动 DISABLED 设备（含 settle / restore / resetProject）")
    void disabledIsNeverTouchedByOtherEntries() {
        db.addDevice(1, DISABLED, 0);
        service.markQueued(P, List.of("1"));
        service.markActive(P, List.of("1"));
        service.markActiveIncludingException(P, List.of("1"));
        service.releaseToIdle(P, List.of("1"));
        service.releaseToIdleFromActiveOrQueue(P, List.of("1"), null);
        service.markException(P, List.of("1"));
        service.settleAfterTask(P, "1", 0, false, null);
        service.settleAfterTask(P, "1", 9, false, null);
        service.settleBatch(P, Map.of("1", 0L), false, null);
        service.settleBatch(P, Map.of("1", 9L), false, null);
        service.restore(P, "1", ACTIVE);
        service.restore(P, "1", IDLE);
        service.resetProjectToIdle(P);
        assertEquals(DISABLED, db.statusOf(1));
    }

    @Test
    @DisplayName("isAllowed / allowedSources 与实际 SQL 白名单一致")
    void tableMatchesBehavior() {
        assertTrue(DeviceStatusService.isAllowed(IDLE, QUEUE));
        assertFalse(DeviceStatusService.isAllowed(EXCEPTION, QUEUE));
        assertFalse(DeviceStatusService.isAllowed(DISABLED, ACTIVE));
        assertFalse(DeviceStatusService.isAllowed(DISABLED, IDLE));
        assertTrue(DeviceStatusService.isAllowed(DISABLED, DISABLED));
        assertTrue(DeviceStatusService.isAllowed(ACTIVE, DISABLED));
        assertFalse(DeviceStatusService.isAllowed(null, IDLE));
        for (ProjectAccountStatusEnum to : ALL) {
            for (ProjectAccountStatusEnum from : ALL) {
                if (to == DISABLED) assertTrue(DeviceStatusService.isAllowed(from, to));
                else if (from == DISABLED) assertFalse(DeviceStatusService.isAllowed(from, to), "DISABLED -> " + to);
            }
        }
    }

    // ================================================================ 失败次数落状态

    @Test
    @DisplayName("settleAfterTask：失败 <5 → IDLE，≥5 → EXCEPTION；返回目标状态")
    void settleByFailCount() {
        db.addDevice(1, ACTIVE, 0);
        assertEquals(IDLE, service.settleAfterTask(P, "1", 4, false, null));
        assertEquals(IDLE, db.statusOf(1));
        db.pool.get(0).setAccountStatus(ACTIVE);
        assertEquals(EXCEPTION, service.settleAfterTask(P, "1", 5, false, null));
        assertEquals(EXCEPTION, db.statusOf(1));
    }

    @Test
    @DisplayName("settleAfterTask(activeOrQueueOnly)：IDLE / EXCEPTION 行不被改；ACTIVE/QUEUE 才改")
    void settleStrict() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, EXCEPTION, 0);
        db.addDevice(3, ACTIVE, 0);
        db.addDevice(4, QUEUE, 0);
        service.settleAfterTask(P, "1", 9, true, null);
        service.settleAfterTask(P, "2", 0, true, null);
        service.settleAfterTask(P, "3", 9, true, null);
        service.settleAfterTask(P, "4", 0, true, null);
        assertEquals(List.of(IDLE, EXCEPTION, EXCEPTION, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
    }

    @Test
    @DisplayName("settleBatch：按失败次数分成 EXCEPTION / IDLE 两条 SQL；空 map / 空设备不发 SQL；null 失败数按 0")
    void settleBatchTwoStatements() {
        for (int i = 1; i <= 4; i++) db.addDevice(i, ACTIVE, 0);
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("1", 0L);
        m.put("2", 5L);
        m.put("3", 99L);
        m.put("4", null);
        service.settleBatch(P, m, true, 7L);
        assertEquals(List.of(IDLE, EXCEPTION, EXCEPTION, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
        assertEquals(2, db.updateCalls);
        int before = db.updateCalls;
        service.settleBatch(P, Map.of(), true, null);
        service.settleBatch(P, null, true, null);
        assertEquals(before, db.updateCalls);
    }

    @Test
    @DisplayName("resetProjectToIdle（紧急终止）：本项目 ACTIVE/QUEUE → IDLE；EXCEPTION、DISABLED 保留；其它项目不动")
    void resetProject() {
        oneOfEach(); // IDLE=1 ACTIVE=2 QUEUE=3 DISABLED=4 EXCEPTION=5
        db.addDevice(9, ACTIVE, 0).setProjectId(999L);
        assertTrue(service.resetProjectToIdle(P));
        assertEquals(List.of(IDLE, IDLE, IDLE, DISABLED, EXCEPTION, ACTIVE),
                db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
    }

    @Test
    @DisplayName("resetProjectToIdle：逐状态矩阵 —— 仅 ACTIVE/QUEUE 被改；整项目作用域不做被拒绝检查（不额外查询）")
    void resetProjectMatrix() {
        for (ProjectAccountStatusEnum from : ALL) {
            setUp();
            db.addDevice(1, from, 0);
            service.resetProjectToIdle(P);
            ProjectAccountStatusEnum expected = (from == ACTIVE || from == QUEUE) ? IDLE : from;
            assertEquals(expected, db.statusOf(1), "resetProjectToIdle: " + from);
            verify(db.poolSvc, never()).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        }
    }

    @Test
    @DisplayName("restore：恢复为 ACTIVE（允许从 EXCEPTION）/ IDLE；null 原状态按 ACTIVE；DISABLED 不动")
    void restoreOriginal() {
        db.addDevice(1, QUEUE, 0);
        db.addDevice(2, EXCEPTION, 0);
        db.addDevice(3, ACTIVE, 0);
        service.restore(P, "1", IDLE);
        service.restore(P, "2", null);
        service.restore(P, "3", IDLE);
        assertEquals(List.of(IDLE, ACTIVE, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
        assertFalse(service.restore(P, null, ACTIVE));
    }

    // ================================================================ 作用范围 / 批量

    @Test
    @DisplayName("项目隔离：Scope.devices 只改本项目的行")
    void projectIsolation() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(1, IDLE, 0).setProjectId(999L);
        service.markActive(P, List.of("1"));
        assertEquals(List.of(ACTIVE, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
    }

    @Test
    @DisplayName("devicesInAllProjects / devicesInProjects / accounts / poolRows 作用域")
    void scopes() {
        DispatchDevicePool a = db.addDevice(1, ACTIVE, 0);
        a.setId(11L);
        a.setAccountId("acc1");
        DispatchDevicePool b = db.addDevice(1, IDLE, 0);
        b.setProjectId(999L);
        b.setId(12L);
        DispatchDevicePool c = db.addDevice(2, IDLE, 0);
        c.setId(13L);
        c.setAccountId("acc2");
        service.disable(Scope.devicesInAllProjects(List.of("1")), "t");
        assertEquals(List.of(DISABLED, DISABLED, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
        service.enable(Scope.poolRows(List.of(12L)), IDLE, "t");
        assertEquals(List.of(DISABLED, IDLE, IDLE), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
        service.disable(Scope.accounts(List.of("acc2"), null), "t");
        assertEquals(List.of(DISABLED, IDLE, DISABLED), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
        service.enable(Scope.devicesInProjects(List.of("1"), List.of(P)), IDLE, "t");
        assertEquals(List.of(IDLE, IDLE, DISABLED), db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList());
    }

    @Test
    @DisplayName("空作用域 / 缺少限定条件：不发任何 SQL（防止误刷全表）")
    void emptyOrUnrestrictedScopeNoSql() {
        db.addDevice(1, ACTIVE, 0);
        assertFalse(service.markActive(P, List.of()));
        assertFalse(service.markActive(P, null));
        assertFalse(service.disable(Scope.devices(P, null), "t"));
        assertFalse(service.disable(Scope.poolRows(List.of()), "t"));
        assertFalse(service.disable(Scope.accounts(List.of(), null), "t"));
        assertFalse(service.disable(null, "t"));
        assertEquals(0, db.updateCalls);
        assertEquals(ACTIVE, db.statusOf(1));
    }

    @Test
    @DisplayName("批量：1200 台按 500 一块分 3 条 SQL；重复 ID 先去重")
    void chunkedBatch() {
        List<String> ids = new ArrayList<>();
        for (long i = 1; i <= 1200; i++) {
            db.addDevice(i, IDLE, 0);
            ids.add(String.valueOf(i));
        }
        ids.add("1"); // 重复
        assertTrue(service.markActive(P, ids));
        assertEquals(3, db.updateCalls);
        assertTrue(db.pool.stream().allMatch(d -> d.getAccountStatus() == ACTIVE));
    }

    @Test
    @DisplayName("一次 SQL 批量更新：同批多台只发一条 update")
    void singleStatementForSmallBatch() {
        for (int i = 1; i <= 10; i++) db.addDevice(i, IDLE, 0);
        service.markQueued(P, List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10"));
        assertEquals(1, db.updateCalls);
    }

    // ================================================================ 乐观条件（并发）

    @Test
    @DisplayName("乐观条件：调用方读到 ACTIVE，随后被别的流程禁用，释放不会把 DISABLED 覆盖回 IDLE")
    void staleReadDoesNotOverrideConcurrentDisable() {
        DispatchDevicePool d = db.addDevice(1, ACTIVE, 0);
        ProjectAccountStatusEnum staleView = d.getAccountStatus(); // 调用方的旧视图
        assertEquals(ACTIVE, staleView);
        service.disable(Scope.devices(P, List.of("1")), "concurrent");   // 另一个流程先写
        assertFalse(service.releaseToIdle(P, List.of("1")));            // 本流程按旧视图释放
        assertFalse(service.settleAfterTask(P, "1", 0, true, null) == null);
        assertEquals(DISABLED, db.statusOf(1));
    }

    @Test
    @DisplayName("乐观条件：被并发改成 EXCEPTION 的设备不会被 QUEUE/ACTIVE 入队覆盖")
    void concurrentExceptionNotOverriddenByQueue() {
        db.addDevice(1, IDLE, 0);
        service.markException(P, List.of("1"));       // 并发流程先标异常
        service.markQueued(P, List.of("1"));          // 入队按旧视图（IDLE）写 QUEUE
        service.markActive(P, List.of("1"));
        assertEquals(EXCEPTION, db.statusOf(1));
    }

    // ================================================================ 推送

    @Test
    @DisplayName("有行被改时推送一次项目级设备池变更（带 eventId）；没有行被改不推送；账号 / 全局作用域不推送")
    void publishBehavior() {
        db.addDevice(1, IDLE, 0);
        assertTrue(service.markActive(P, List.of("1"), 77L));
        ArgumentCaptor<Object> cap = ArgumentCaptor.forClass(Object.class);
        verify(publisher).publishEvent(cap.capture());
        DispatchEventChangedEvent ev = (DispatchEventChangedEvent) cap.getValue();
        assertEquals(String.valueOf(P), ev.getProjectId());
        assertEquals(77L, ev.getEventId());

        org.mockito.Mockito.clearInvocations(publisher);
        assertFalse(service.markException(P, List.of("99")));    // 设备不存在
        service.disable(Scope.devicesInAllProjects(List.of("1")), "t");
        service.disable(Scope.accounts(List.of("x"), null), "t");
        verify(publisher, never()).publishEvent(any(Object.class));
    }

    // ================================================================ 被拒绝日志：按需查询 + 1 分钟去重

    /** 可手动拨动的时钟。 */
    private static final class MutableClock extends Clock {
        long millis = 1_000_000L;

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }
    }

    private ListAppender<ILoggingEvent> appender;
    private ch.qos.logback.classic.Logger statusLogger;
    private MutableClock clock;

    /** 在 setUp() 末尾调用（assertMatrix 会反复 setUp，需幂等）。 */
    private void attachLogAppender() {
        if (statusLogger != null && appender != null) statusLogger.detachAppender(appender);
        statusLogger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(DeviceStatusService.class);
        appender = new ListAppender<>();
        appender.start();
        statusLogger.addAppender(appender);
        clock = new MutableClock();
        FakeDispatchDb.inject(service, "clock", clock);
    }

    @AfterEach
    void detachLogAppender() {
        statusLogger.detachAppender(appender);
    }

    private List<String> rejectWarns() {
        return appender.list.stream()
                .filter(e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("设备状态转换被拒绝"))
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private void listCalls(int expected) {
        verify(db.poolSvc, org.mockito.Mockito.times(expected)).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("被拒绝日志：全部成功时零额外查询、无 WARN")
    void rejectLogNoQueryWhenAllUpdated() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, QUEUE, 0);
        assertTrue(service.markActive(P, List.of("1", "2")));
        listCalls(0);
        assertTrue(rejectWarns().isEmpty());
    }

    @Test
    @DisplayName("被拒绝日志：部分被拒绝时才查询，并记录被拒设备与当前状态（成功的不记）")
    void rejectLogQueriesOnlyWhenPartiallyRejected() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, EXCEPTION, 0);
        assertTrue(service.markActive(P, List.of("1", "2", "3")));
        listCalls(1);
        List<String> warns = rejectWarns();
        assertEquals(1, warns.size());
        assertTrue(warns.get(0).contains("2(DISABLED)") && warns.get(0).contains("3(EXCEPTION)"), warns.get(0));
        assertFalse(warns.get(0).contains("1(") , warns.get(0));
    }

    @Test
    @DisplayName("被拒绝日志：全部被拒绝（影响 0 行）同样会查询并记录")
    void rejectLogWhenNothingUpdated() {
        db.addDevice(1, DISABLED, 0);
        assertFalse(service.markActive(P, List.of("1")));
        listCalls(1);
        assertEquals(1, rejectWarns().size());
    }

    @Test
    @DisplayName("被拒绝日志：同一设备+目标状态+场景 1 分钟内重复不再记录；换目标状态/场景仍记录；过期后再记录")
    void rejectLogDedupWithinOneMinute() {
        db.addDevice(1, DISABLED, 0);
        service.markActive(P, List.of("1"));
        assertEquals(1, rejectWarns().size());

        clock.millis += 59_000;
        service.markActive(P, List.of("1"));          // 1 分钟内重复：不再记录
        assertEquals(1, rejectWarns().size());

        service.markQueued(P, List.of("1"));          // 目标状态 / 场景不同：独立记录
        assertEquals(2, rejectWarns().size());

        clock.millis += 2_000;                        // 距第一次 61 秒：过期，再记录
        service.markActive(P, List.of("1"));
        assertEquals(3, rejectWarns().size());
    }

    @Test
    @DisplayName("被拒绝日志：去重按设备区分；过期项会被清理（缓存不无界增长）")
    void rejectLogDedupPerDeviceAndPurge() {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(2, DISABLED, 0);
        service.markActive(P, List.of("1"));
        service.markActive(P, List.of("2"));          // 另一台设备：独立记录
        assertEquals(2, rejectWarns().size());
        @SuppressWarnings("unchecked")
        Map<String, Long> cache = (Map<String, Long>) readField(service, "rejectLogLastAt");
        assertEquals(2, cache.size());
        clock.millis += 120_000;
        service.markActive(P, List.of("1"));          // 触发清理：过期的 1、2 被清掉，仅剩刚记录的 1
        assertEquals(3, rejectWarns().size());
        assertEquals(1, cache.size());
    }

    private static Object readField(Object target, String name) {
        try {
            java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
