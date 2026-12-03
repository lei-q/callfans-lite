package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 决定 6：水位 / 直播间入场的「ACTIVE 且不忙」兜底池按全局忙口径。 */
class WaterLevelPolicyBusyTest {

    private FakeDispatchDb db;
    private WaterLevelPolicy policy;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        policy = new WaterLevelPolicy();
        FakeDispatchDb.inject(policy, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(policy, "jobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(policy, "deviceBusyPolicy", db.busyPolicy());
    }

    private List<String> reusable() {
        return policy.findActiveReusableDevices(FakeDispatchDb.PROJECT_ID).stream()
                .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
    }

    @Test
    @DisplayName("只返回 ACTIVE 且不忙的设备；本项目、别的项目里在执行的 ACTIVE 设备都被排除（旧：只看本项目）")
    void activeNotBusyGlobally() {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, ACTIVE, 0);   // 本项目执行中
        db.addDevice(3, ACTIVE, 0);   // 别的项目执行中
        db.addDevice(4, IDLE, 0);     // 非 ACTIVE 不在兜底池
        db.addTask(2, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        db.addTask(3, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null).setProjectId(12345L);
        assertEquals(List.of("1"), reusable());
    }

    @Test
    @DisplayName("没有 ACTIVE 设备 / 全部忙：返回空；项目 ID 为空：返回空")
    void emptyCases() {
        assertTrue(reusable().isEmpty());
        db.addDevice(1, ACTIVE, 0);
        db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        assertTrue(reusable().isEmpty());
        assertTrue(policy.findActiveReusableDevices(null).isEmpty());
    }
}
