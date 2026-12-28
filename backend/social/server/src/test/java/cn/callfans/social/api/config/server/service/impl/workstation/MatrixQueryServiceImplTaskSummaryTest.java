package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.social.api.config.api.dto.workstation.DeviceTaskItemVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceTaskSummaryVO;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.CurrentTaskStatusEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

/**
 * 矩阵设备卡底部失败任务数口径回归：
 * 卡片只统计当天实际 FAIL 的任务记录；日程到点但没有执行记录产生的占位 FAIL（任务列表里为了展示
 * “该到点没跑”而判定的 FAIL）不算失败任务，不能在没有失败任务的日子显示失败次数。
 * 详情页「近期任务」仍是近 7 天，与卡片口径分开。
 */
class MatrixQueryServiceImplTaskSummaryTest {
    private MatrixQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
    }

    @Test
    @DisplayName("当天日程到点但没有执行记录：任务项是占位 FAIL，但实际失败任务数为 0")
    void missedSchedulePlaceholderIsNotCountedAsFailedTask() {
        SystemTaskSchedule schedule = schedule(10L, LocalDateTime.now().minusHours(1));

        DeviceTaskItemVO item = ReflectionTestUtils.invokeMethod(
                service, "toScheduleItem", schedule, Map.of());
        assertNotNull(item);
        assertEquals(TaskStatusEnum.FAIL, item.getStatus(), "任务项仍按原逻辑展示到点未跑");

        long failed = countFailed(List.of(schedule), Map.of(), Map.of(1L, List.of()), 1L);
        assertEquals(0L, failed, "没有实际 FAIL 的 SystemTask/日志时，失败任务数应为 0");
    }

    @Test
    @DisplayName("只统计当天实际 FAIL 记录：日程任务 + 设备任务合并去重，忽略 SUCCESS/CANCEL")
    void countsActualFailedTasksOnceAndIgnoresNonFail() {
        SystemTaskSchedule schedule = schedule(10L, LocalDateTime.now().minusHours(1));
        SystemTask fail100 = task("100", TaskStatusEnum.FAIL);
        SystemTask fail200 = task("200", TaskStatusEnum.FAIL);
        SystemTask success300 = task("300", TaskStatusEnum.SUCCESS);
        SystemTask cancel400 = task("400", TaskStatusEnum.CANCEL);

        Map<Long, List<SystemTask>> resultsByScheduleId = new HashMap<>();
        resultsByScheduleId.put(10L, List.of(fail100)); // 同一条任务也在设备结果里出现，需去重
        Map<Long, List<SystemTask>> resultsByDeviceId = new HashMap<>();
        resultsByDeviceId.put(1L, List.of(fail100, fail200, success300, cancel400));

        long failed = countFailed(List.of(schedule), resultsByScheduleId, resultsByDeviceId, 1L);
        assertEquals(2L, failed, "实际失败任务 100、200 两条；100 不重复计数，SUCCESS/CANCEL 不计");
    }

    @Test
    @DisplayName("卡片失败数用实际当天失败数，不把占位 FAIL 任务项计成失败")
    void summaryDoesNotTreatPlaceholderFailAsFatal() {
        DeviceTaskItemVO placeholder = new DeviceTaskItemVO()
                .setTitle("到点未跑日程")
                .setTaskType("养号")
                .setScheduledAt(LocalDateTime.now().minusHours(1))
                .setStatus(TaskStatusEnum.FAIL);

        try (MockedStatic<I18nUtils> i18n = mockStatic(I18nUtils.class)) {
            i18n.when(() -> I18nUtils.getMessage(anyString())).thenAnswer(inv -> {
                String key = inv.getArgument(0);
                if ("current.task.status.badge.failed".equals(key)) return "有 {0} 条失败任务";
                if ("current.task.status.badge.idle".equals(key)) return "今日无任务";
                return key;
            });

            DeviceTaskSummaryVO noActualFailure = ReflectionTestUtils.invokeMethod(service,
                    "buildDeviceTaskSummary", List.of(placeholder), Map.of(), Map.of(), 1L, 0L);
            assertNotNull(noActualFailure);
            assertEquals(CurrentTaskStatusEnum.IDLE, noActualFailure.getBadge(),
                    "当天没有实际失败任务时不能展示 FATAL/失败次数");

            DeviceTaskSummaryVO withFailure = ReflectionTestUtils.invokeMethod(service,
                    "buildDeviceTaskSummary", List.of(placeholder), Map.of(), Map.of(), 1L, 2L);
            assertNotNull(withFailure);
            assertEquals(CurrentTaskStatusEnum.FATAL, withFailure.getBadge());
            assertEquals("有 2 条失败任务", withFailure.getText());
        }
    }

    private long countFailed(List<SystemTaskSchedule> schedules,
                             Map<Long, List<SystemTask>> bySchedule,
                             Map<Long, List<SystemTask>> byDevice,
                             Long deviceId) {
        Number n = ReflectionTestUtils.invokeMethod(service, "countTodayFailedTasks",
                schedules, bySchedule, byDevice, deviceId);
        assertNotNull(n);
        return n.longValue();
    }

    private static SystemTaskSchedule schedule(Long id, LocalDateTime executionTime) {
        SystemTaskSchedule s = new SystemTaskSchedule();
        s.setId(id);
        s.setExecutionTime(executionTime);
        s.setTitle("测试日程");
        s.setTaskType("养号");
        return s;
    }

    private static SystemTask task(String id, TaskStatusEnum status) {
        SystemTask t = new SystemTask();
        t.setId(id);
        t.setTaskStatus(status);
        return t;
    }
}
