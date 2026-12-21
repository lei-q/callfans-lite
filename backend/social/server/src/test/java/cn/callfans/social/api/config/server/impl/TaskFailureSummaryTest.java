package cn.callfans.social.api.config.server.impl;

import cn.callfans.social.api.config.api.dto.task.TaskPageDTO;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskFailureSummaryTest {
    private SystemTask task(String id, TaskStatusEnum status) {
        SystemTask row = new SystemTask();
        row.setId(id);
        row.setTaskStatus(status);
        return row;
    }

    private SystemTaskLog failure(int minutes, String reason) {
        SystemTaskLog log = new SystemTaskLog();
        log.setSystemTaskId("3");
        log.setDeviceId("d" + minutes);
        log.setStartTime(LocalDateTime.now().minusMinutes(minutes));
        log.setTaskStatus(TaskStatusEnum.FAIL);
        log.setFailReason(reason);
        return log;
    }

    @Test
    void countsTasksOnceAcrossDevicesAndRespectsFilters() {
        var builder = new MapperBuilderAssistant(new MybatisConfiguration(), "test");
        TableInfoHelper.initTableInfo(builder, SystemTask.class);
        TableInfoHelper.initTableInfo(builder, SystemTaskLog.class);
        var logs = mock(ISystemTaskLogService.class);
        var service = spy(new SystemTaskServiceImpl());
        ReflectionTestUtils.setField(service, "systemTaskLogService", logs);
        var criteria = new TaskPageDTO();
        criteria.setProjectAffiliation(0L);
        criteria.setTitle("filtered");
        criteria.setSize(1);
        doAnswer(inv -> {
            Wrapper<SystemTask> query = inv.getArgument(0);
            String sql = query.getSqlSegment().toLowerCase();
            assertTrue(sql.contains("title") && sql.contains("project_id is null")
                    && sql.contains("task_status") && sql.contains("limit 500"), sql);
            assertTrue(query.getSqlSelect().contains("task_status"));
            return List.of(task("3", TaskStatusEnum.FAIL), task("2", TaskStatusEnum.FAIL),
                    task("1", TaskStatusEnum.TIMEOUT));
        }).when(service).list(any(Wrapper.class));
        when(logs.list(any(Wrapper.class))).thenReturn(List.of(
                failure(3, "ImportError"), failure(2, "AdbConnectError"), failure(1, null)));
        assertEquals(Map.of("DEVICE", 1L, "UNKNOWN", 1L, "TIMEOUT", 1L), service.failureSummary(criteria));
        criteria.setFailureCategory("DEVICE");
        assertEquals(Map.of("DEVICE", 1L), service.failureSummary(criteria));
        criteria.setFailureCategory("NETWORK");
        assertEquals(0, service.findPage(criteria).getTotal());
        criteria.setTaskIds(List.of(" "));
        assertTrue(service.failureSummary(criteria).isEmpty());
    }
}
