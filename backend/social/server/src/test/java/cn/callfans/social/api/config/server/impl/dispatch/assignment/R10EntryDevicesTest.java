package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R10 / R23：进入设备数唯一口径 WaterLevelPolicy.countEntryDevices。 */
class R10EntryDevicesTest {

    private FakeDispatchDb db;
    private WaterLevelPolicy policy;
    private final LocalDateTime t0 = LocalDateTime.of(2026, 1, 1, 10, 0);

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        policy = new WaterLevelPolicy();
        FakeDispatchDb.inject(policy, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(policy, "jobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(policy, "deviceBusyPolicy", db.busyPolicy());
    }

    private DispatchJobTask task(long dev, MobileTaskCategory cat, TaskStatusEnum st, int minute) {
        DispatchJobTask t = db.addTask(dev, null, st, t0.plusMinutes(minute), null);
        t.setProgramCategory(cat);
        return t;
    }

    private int count() {
        return policy.countEntryDevices(FakeDispatchDb.PROJECT_ID);
    }

    @Test
    @DisplayName("入场 SUCCESS/IN_EXECUTION/BE_EXECUTED/IN_QUEUE 计入；FAIL/TIMEOUT/CANCEL 不占槽位（R23 旧：FAIL/TIMEOUT 占槽）")
    void liveStatusesCounted() {
        task(1, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(2, MobileTaskCategory.SW, TaskStatusEnum.IN_EXECUTION, 0);
        task(3, MobileTaskCategory.SW, TaskStatusEnum.BE_EXECUTED, 0);
        task(4, MobileTaskCategory.SW, TaskStatusEnum.IN_QUEUE, 0);
        task(5, MobileTaskCategory.SW, TaskStatusEnum.FAIL, 0);
        task(6, MobileTaskCategory.SW, TaskStatusEnum.TIMEOUT, 0);
        task(7, MobileTaskCategory.SW, TaskStatusEnum.CANCEL, 0);
        assertEquals(4, count());
    }

    @Test
    @DisplayName("离场 SUCCESS 晚于入场：不计；正在跑离场(IN_EXECUTION)也不计")
    void exitAfterEntryExcluded() {
        task(1, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(1, MobileTaskCategory.LC, TaskStatusEnum.SUCCESS, 5);
        task(2, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(2, MobileTaskCategory.LC, TaskStatusEnum.IN_EXECUTION, 5);
        task(3, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(3, MobileTaskCategory.LC, TaskStatusEnum.FAIL, 5);   // 离场失败仍在房内
        assertEquals(1, count());
    }

    @Test
    @DisplayName("离场后再次入场的设备被重新计入（旧：任意离场成功即整体剔除）")
    void reEntryAfterExitCounted() {
        task(1, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(1, MobileTaskCategory.LC, TaskStatusEnum.SUCCESS, 5);
        task(1, MobileTaskCategory.SW, TaskStatusEnum.IN_EXECUTION, 10);
        assertEquals(1, count());
    }

    @Test
    @DisplayName("最近一条入场失败则不计；其他类别任务（评论等）不额外计入；空项目/无任务为 0")
    void latestFailAndOtherCategories() {
        task(1, MobileTaskCategory.SW, TaskStatusEnum.SUCCESS, 0);
        task(1, MobileTaskCategory.SW, TaskStatusEnum.FAIL, 5);
        task(2, MobileTaskCategory.RC, TaskStatusEnum.IN_EXECUTION, 0);
        assertEquals(0, count());
        assertTrue(policy.findEntryDeviceIds(null).isEmpty());
        assertEquals(0, policy.countWaterLevelEntryTasks(null));
    }
}
