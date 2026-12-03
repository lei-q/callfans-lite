package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 决定 6：设备忙 = 任何项目/事件下存在 IN_EXECUTION 任务，唯一入口 {@link DeviceBusyPolicy}。 */
class DeviceBusyPolicyTest {

    private FakeDispatchDb db;
    private DeviceBusyPolicy policy;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        policy = db.busyPolicy();
    }

    @Test
    @DisplayName("全局口径：其它项目、其它事件下的 IN_EXECUTION 都算忙；非 IN_EXECUTION 不算")
    void globalScope() {
        db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        db.addTask(2, FakeDispatchDb.EVENT_ID, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        db.addTask(3, 999L, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
        db.addTask(4, 999L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        db.addTask(5, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null).setProjectId(12345L); // 别的项目
        assertEquals(Set.of("1", "2", "5"), policy.findBusyDeviceIds(List.of("1", "2", "3", "4", "5", "6")));
    }

    @Test
    @DisplayName("只返回入参里的设备；空/null/空白/非数字入参不报错且不判忙")
    void inputEdgeCases() {
        db.addTask(1, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        db.addTask(2, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        assertTrue(policy.findBusyDeviceIds(null).isEmpty());
        assertTrue(policy.findBusyDeviceIds(List.of()).isEmpty());
        assertEquals(Set.of("1"), policy.findBusyDeviceIds(Arrays.asList("1", null, " ", "abc", "1")));
        assertTrue(policy.findBusyDeviceIds(Arrays.asList(null, "x")).isEmpty());
        verify(db.taskSvc, times(1)).list(any(Wrapper.class)); // 只有第二次的有效 ID 触发了查询
    }

    @Test
    @DisplayName("大列表分块：1200 个 ID 分 3 次 IN 查询（每块 ≤500），结果合并")
    void chunking() {
        List<String> ids = new ArrayList<>();
        for (long i = 1; i <= 1200; i++) ids.add(String.valueOf(i));
        db.addTask(3, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);       // 第 1 块
        db.addTask(700, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);     // 第 2 块
        db.addTask(1200, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);    // 第 3 块
        assertEquals(Set.of("3", "700", "1200"), policy.findBusyDeviceIds(ids));
        verify(db.taskSvc, times(3)).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("恰好 500 个 ID 只查询一次；重复 ID 先去重")
    void exactChunkAndDedupe() {
        List<String> ids = new ArrayList<>();
        for (long i = 1; i <= 500; i++) ids.add(String.valueOf(i));
        for (long i = 1; i <= 300; i++) ids.add(String.valueOf(i)); // 重复
        policy.findBusyDeviceIds(ids);
        verify(db.taskSvc, times(1)).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("excludeBusy：保持顺序、只剔除忙设备；无忙设备时原样返回同一个列表；空入参不查询")
    void excludeBusy() {
        DispatchDevicePool a = db.addDevice(1, IDLE, 0);
        DispatchDevicePool b = db.addDevice(2, IDLE, 0);
        DispatchDevicePool c = db.addDevice(3, IDLE, 0);
        List<DispatchDevicePool> in = new ArrayList<>(List.of(a, b, c));
        assertTrue(policy.excludeBusy(in) == in);
        db.addTask(2, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        assertEquals(List.of(a, c), policy.excludeBusy(in));
        assertTrue(policy.excludeBusy(new ArrayList<>()).isEmpty());
        assertTrue(policy.excludeBusy(null).isEmpty());
    }

    @Test
    @DisplayName("空入参不触发任何 DB 查询")
    void noQueryOnEmpty() {
        policy.findBusyDeviceIds(List.of());
        verify(db.taskSvc, never()).list(any(Wrapper.class));
    }
}
