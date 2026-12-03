package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 第 2 阶段特征测试：固化 {@code EventExecutionService.filterRiskyDevices}（风控替换设备）当前行为。
 */
class EventExecutionFilterRiskyDevicesTest {

    private FakeDispatchDb db;
    private EventExecutionService service;
    private DispatchEvent event;
    private DispatchProject project;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        service = new EventExecutionService();
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "jobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(service, "deviceBusyPolicy", db.busyPolicy());
        event = db.event(EventTypeEnum.EVENT);
        project = db.project();
    }

    @SuppressWarnings("unchecked")
    private List<String> filter(List<String> ids, OperationFrequencyConfig freq) throws Throwable {
        Method m = EventExecutionService.class.getDeclaredMethod("filterRiskyDevices",
                DispatchEvent.class, DispatchProject.class, List.class, EventTypeEnum.class, OperationFrequencyConfig.class);
        m.setAccessible(true);
        try {
            return (List<String>) m.invoke(service, event, project, ids, EventTypeEnum.EVENT, freq);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static OperationFrequencyConfig freq100s() {
        OperationFrequencyConfig f = new OperationFrequencyConfig();
        f.setMinIntervalSeconds(100);
        f.setJitterMin(1.0);
        f.setJitterMax(1.0);
        return f;
    }

    @Test
    @DisplayName("无风险设备：原样返回同一个列表，不查替换候选")
    void noRiskyReturnsSameList() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, ACTIVE, 0);
        List<String> in = List.of("1", "2");
        assertSame(in, filter(in, null));
    }

    @Test
    @DisplayName("DISABLED 设备被剔除并由 IDLE 设备补充；补充设备落绑定关系")
    void disabledReplacedByIdle() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        db.addDevice(4, IDLE, 0);
        List<String> r = filter(List.of("1", "2"), null);
        assertEquals(List.of("1", "3"), r);
        verify(db.bindingSvc).saveBatch(anyCollection());
    }

    @Test
    @DisplayName("补充不会选到已在安全列表里的设备")
    void replacementSkipsAlreadySafeDevices() throws Throwable {
        db.addDevice(1, IDLE, 0);      // 本批里本身就是 IDLE 的安全设备
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        assertEquals(List.of("1", "3"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("补充设备需通过操作频率冷却过滤")
    void replacementHonorsFrequency() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);  // 冷却内
        db.addDevice(4, IDLE, 0);
        db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(30), LocalDateTime.now().minusSeconds(10));
        assertEquals(List.of("1", "4"), filter(List.of("1", "2"), freq100s()));
    }

    @Test
    @DisplayName("一台都补不到、但原有安全设备还在：不抛异常，用安全设备继续派发（P2B 决定4；原先抛 dispatch.project.no.idle.device）")
    void noReplacementKeepsSafeDevices() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        assertEquals(List.of("1"), filter(List.of("1", "2"), null));
        verify(db.bindingSvc, never()).saveBatch(anyCollection());
    }

    @Test
    @DisplayName("一台都补不到且安全设备为 0：抛异常（dispatch.project.no.idle.device）")
    void noReplacementAndNoSafeThrows() {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(2, DISABLED, 0);
        Throwable t = assertThrows(Throwable.class, () -> filter(List.of("1", "2"), null));
        // I18nUtils 在无 Spring 上下文时可能抛别的运行时异常，这里只固化"确实失败"，并记录类型
        assertTrue(t instanceof RuntimeException, t.getClass().getName());
        verify(db.bindingSvc, never()).saveBatch(anyCollection());
    }

    @Test
    @DisplayName("补充不足（需要 2 台只找到 1 台）：不抛异常，返回数量少于请求数")
    void partialReplacementReturnsFewer() throws Throwable {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        List<String> r = filter(List.of("1", "2"), null);
        assertEquals(List.of("3"), r);
    }

    @Test
    @DisplayName("EXCEPTION：无风控策略时默认剔除并补充（P2B 决定1：默认排除异常设备；原先默认不剔除）")
    void exceptionReplacedWithoutStrategy() throws Throwable {
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        assertEquals(List.of("2"), filter(List.of("1"), null));
    }

    @Test
    @DisplayName("EXCEPTION：风控 deviceException.excludeEnabled=true 时剔除并补充")
    void exceptionReplacedWhenExcludeEnabled() throws Throwable {
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", true)));
        assertEquals(List.of("2"), filter(List.of("1"), null));
    }

    @Test
    @DisplayName("EXCEPTION：excludeEnabled=false 时保留")
    void exceptionKeptWhenExcludeDisabled() throws Throwable {
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", false)));
        List<String> in = List.of("1");
        assertSame(in, filter(in, null));
    }

    @Test
    @DisplayName("EXCEPTION：存在风控策略但未配置 deviceException 时，applyDefaults 使 excludeEnabled=true（剔除）")
    void exceptionReplacedWhenStrategyHasNoDeviceExceptionKey() throws Throwable {
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("actionFailureRate", 20.0));
        assertEquals(List.of("2"), filter(List.of("1"), null));
    }

    @Test
    @DisplayName("设备不在设备池里：状态按 IDLE 处理（视为安全，保留）")
    void unknownDeviceTreatedAsIdle() throws Throwable {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        assertEquals(List.of("99", "3"), filter(List.of("1", "99"), null));
    }

    // ------------------------------------------------------------ P2B 决定4 / 决定6 新增

    private void busyElsewhere(long deviceId) {
        db.addTask(deviceId, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null).setProjectId(12345L);
    }

    @Test
    @DisplayName("补位候选含可复用的 ACTIVE 设备（不忙）；IDLE 优先于 ACTIVE")
    void replacementIncludesReusableActive() throws Throwable {
        db.addDevice(1, ACTIVE, 0);     // 本批安全设备
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, ACTIVE, 0);     // 可复用 ACTIVE
        assertEquals(List.of("1", "3"), filter(List.of("1", "2"), null));
        setUp();
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, ACTIVE, 0);
        db.addDevice(4, IDLE, 0);
        assertEquals(List.of("1", "4"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("忙的设备（任何项目有 IN_EXECUTION）不作补位：ACTIVE 与 IDLE 都一样")
    void busyDevicesNotUsedAsReplacement() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, ACTIVE, 0);   // 忙
        db.addDevice(4, IDLE, 0);     // 忙（别的项目）
        db.addDevice(5, IDLE, 0);
        db.addTask(3, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        busyElsewhere(4);
        assertEquals(List.of("1", "5"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("本事件已分配过（按任务记录的设备 ID）的设备不作补位")
    void alreadyAssignedForEventNotUsed() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        db.addDevice(4, IDLE, 0);
        db.addTask(3, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusHours(1), LocalDateTime.now().minusMinutes(50));
        assertEquals(List.of("1", "4"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("本事件已分配过（按设备 IP）的设备不作补位")
    void alreadyAssignedForEventByIpNotUsed() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        db.addDevice(4, IDLE, 0);
        db.pool.get(2).setDeviceIp("10.9.9.9");
        db.addTask(77, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusHours(1), LocalDateTime.now().minusMinutes(50))
                .setDeviceIp("10.9.9.9");
        assertEquals(List.of("1", "4"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("补位不能选回本次被剔除的风险设备（同一设备重复行：一行 DISABLED 一行 IDLE）")
    void riskyDeviceNeverComesBack() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(2, IDLE, 0);   // 重复行
        assertEquals(List.of("1"), filter(List.of("1", "2"), null));
    }

    @Test
    @DisplayName("设备池里同一设备有重复行 / 状态为 null：不再抛 toMap 异常；null 状态按 IDLE 处理")
    void duplicateAndNullStatusDoNotThrow() throws Throwable {
        db.addDevice(1, null, 0);
        db.addDevice(2, ACTIVE, 0);
        db.addDevice(2, ACTIVE, 0);
        List<String> in = List.of("1", "2");
        assertSame(in, filter(in, null));
    }

    @Test
    @DisplayName("重复行取风险更高的状态（DISABLED 胜过 IDLE），该设备被剔除并补位")
    void duplicateRowsPickMoreRiskyStatus() throws Throwable {
        db.addDevice(1, IDLE, 0);
        db.addDevice(1, DISABLED, 0);
        db.addDevice(3, IDLE, 0);
        assertEquals(List.of("3"), filter(List.of("1"), null));
    }

    @Test
    @DisplayName("补位候选冷却内的 ACTIVE 设备也被剔除（保持冷却检查）")
    void activeReplacementHonorsFrequency() throws Throwable {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, ACTIVE, 0);  // 冷却内
        db.addDevice(4, ACTIVE, 0);
        db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now().minusSeconds(30), LocalDateTime.now().minusSeconds(10));
        assertEquals(List.of("1", "4"), filter(List.of("1", "2"), freq100s()));
    }

    @Test
    @DisplayName("需要 3 台只补到 1 台：不抛异常，返回安全设备 + 实际补到的")
    void partialShortfallProceeds() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, DISABLED, 0);
        db.addDevice(3, DISABLED, 0);
        db.addDevice(4, DISABLED, 0);
        db.addDevice(5, IDLE, 0);
        assertEquals(List.of("1", "5"), filter(List.of("1", "2", "3", "4"), null));
        verify(db.bindingSvc).saveBatch(anyCollection());
    }

    @Test
    @DisplayName("全部剔除、补位候选为空、安全设备为 0：抛异常；候选全忙同样抛")
    void allRiskyAndAllCandidatesBusyThrows() {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(2, IDLE, 0);
        busyElsewhere(2);
        assertThrows(RuntimeException.class, () -> filter(List.of("1"), null));
    }

    @Test
    @DisplayName("无风控策略时 EXCEPTION 默认被剔除；旧键 deviceExclusion=false 回退为保留；新键优先于旧键")
    void exceptionFlagUnifiedReader() throws Throwable {
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", false));
        List<String> in = List.of("1");
        assertSame(in, filter(in, null));
        setUp();
        db.addDevice(1, EXCEPTION, 0);
        db.addDevice(2, IDLE, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY,
                Map.of("deviceException", Map.of("excludeEnabled", true), "deviceExclusion", false));
        assertEquals(List.of("2"), filter(List.of("1"), null));
    }
}
