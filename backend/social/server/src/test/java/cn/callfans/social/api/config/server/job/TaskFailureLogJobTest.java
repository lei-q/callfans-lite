package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.service.task.TaskFailure;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static cn.callfans.social.api.config.server.service.task.TaskFailure.Category.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskFailureLogJobTest {
    @InjectMocks TaskFailureLogJob job;
    @Mock ISystemTaskLogService logs;
    @Mock RpaClient rpa;
    private final SystemTaskLog row = new SystemTaskLog();
    private final RpaClient.TaskLogResponse result = new RpaClient.TaskLogResponse();

    @BeforeEach
    void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), SystemTaskLog.class);
        row.setId("123");
        row.setRpaTaskId("456");
        row.setEndTime(LocalDateTime.now().minusHours(1));
        row.setTaskStatus(TaskStatusEnum.FAIL);
        result.setLog("Adb Connect Error! 192.0.2.11:5555");
    }

    @Test
    void recognizesErrorsWithoutCopyingLogContents() {
        assertEquals("AdbConnectError", TaskFailure.extract(result.getLog()));
        assertEquals("AdbConnectError", TaskFailure.extract("RuntimeError: Adb Connect Error! 192.0.2.11"));
        assertEquals("ElementNotFoundError", TaskFailure.extract("Adb Connect Error!\napp.ElementNotFoundError: private text\nend"));
        assertNull(TaskFailure.extract("ordinary progress 50%\nno errors reported"));
        assertEquals(DEVICE, TaskFailure.classify("AdbConnectError", TaskStatusEnum.FAIL));
        assertEquals(AUTOMATION, TaskFailure.classify("SessionUnavailableError", TaskStatusEnum.FAIL));
        assertEquals(AUTOMATION, TaskFailure.classify("WebDriverException", TaskStatusEnum.FAIL));
        assertEquals(ELEMENT, TaskFailure.classify("ElementNotFoundError", TaskStatusEnum.FAIL));
        assertEquals(NETWORK, TaskFailure.classify("ProxyError", TaskStatusEnum.FAIL));
        assertEquals(SCRIPT, TaskFailure.classify("ImportError", TaskStatusEnum.FAIL));
        assertEquals(UNKNOWN, TaskFailure.classify(" ", TaskStatusEnum.FAIL));
        assertEquals(OTHER, TaskFailure.classify("UnknownError", TaskStatusEnum.FAIL));
        assertEquals(TIMEOUT, TaskFailure.classify(null, TaskStatusEnum.TIMEOUT));
    }

    @Test
    void previewNeverWritesAndDoesNotPollSameLogTwice() {
        ReflectionTestUtils.setField(job, "historyMode", "preview");
        when(logs.list(any(Wrapper.class))).thenReturn(List.of(row));
        when(rpa.getTaskLog("456")).thenReturn(result);
        job.collect();
        job.collect();
        verify(rpa).getTaskLog("456");
        verify(logs, never()).update(any(Wrapper.class));
    }

    @Test
    void applyGuardsAgainstRerunsAndConcurrentCallbacks() {
        ReflectionTestUtils.setField(job, "historyMode", "apply");
        when(logs.list(any(Wrapper.class))).thenReturn(List.of(row));
        when(rpa.getTaskLog("456")).thenReturn(result);
        job.collect();
        verify(logs).update(argThat((Wrapper<SystemTaskLog> q) -> {
            String sql = q.getSqlSegment().toLowerCase();
            return sql.contains("rpa_task_id") && sql.contains("task_status") && sql.contains("end_time")
                    && sql.contains("fail_reason is null") && q.getSqlSet().contains("fail_reason");
        }));
    }

    @Test
    void newFailuresAreFilledEvenWhenHistoryIsPreviewOnly() {
        ReflectionTestUtils.setField(job, "historyMode", "preview");
        row.setEndTime(null);
        row.setUpdateTime(LocalDateTime.now().plusSeconds(1));
        when(logs.list(any(Wrapper.class))).thenReturn(List.of(row));
        when(rpa.getTaskLog("456")).thenReturn(result);
        job.collect();
        verify(logs).update(argThat((Wrapper<SystemTaskLog> q) -> {
            String sql = q.getSqlSegment().toLowerCase();
            return sql.contains("end_time is null") && sql.contains("update_time");
        }));
    }

    @Test
    void unavailableLogsStayUnknownAndAreThrottled() {
        when(logs.list(any(Wrapper.class))).thenReturn(List.of(row));
        when(rpa.getTaskLog("456")).thenThrow(new IllegalStateException());
        job.collect();
        job.collect();
        verify(rpa).getTaskLog("456");
        verify(logs, never()).update(any(Wrapper.class));
    }

    @Test
    void newestFailuresBypassBacklogCursorAndShareTheTenLookupBudget() {
        LocalDateTime now = LocalDateTime.now();
        ReflectionTestUtils.setField(job, "started", now.minusMinutes(5));
        ReflectionTestUtils.setField(job, "historyMode", "preview");
        List<SystemTaskLog> history = new java.util.ArrayList<>();
        for (int id = 200; id > 180; id--) {
            SystemTaskLog old = new SystemTaskLog();
            old.setId(String.valueOf(id));
            old.setRpaTaskId("history-" + id);
            old.setTaskStatus(TaskStatusEnum.FAIL);
            old.setEndTime(now.minusHours(1));
            history.add(old);
        }
        // 先跑满一轮。下一轮分别模拟新增日志和复用旧 ID 的重跑日志。
        row.setId("300");
        row.setEndTime(now.minusMinutes(1));
        SystemTaskLog reused = new SystemTaskLog();
        reused.setId("42");
        reused.setRpaTaskId("rerun");
        reused.setTaskStatus(TaskStatusEnum.FAIL);
        reused.setUpdateTime(now.minusSeconds(20));
        List<SystemTaskLog> nextPage = new java.util.ArrayList<>();
        nextPage.add(reused);
        nextPage.addAll(history.subList(10, 20));
        when(rpa.getTaskLog(anyString())).thenReturn(result);
        when(logs.list(any(Wrapper.class))).thenReturn(
                List.of(), history, List.of(reused, row), nextPage);
        job.collect();
        verify(logs, never()).update(any(Wrapper.class));
        verify(rpa, times(10)).getTaskLog(anyString());
        clearInvocations(logs, rpa);

        job.collect();
        var order = inOrder(logs, rpa);
        order.verify(logs).list(argThat((Wrapper<SystemTaskLog> q) -> {
            String sql = q.getSqlSegment().toLowerCase();
            return !sql.contains("id <") && sql.contains("coalesce(end_time, update_time) desc");
        }));
        order.verify(rpa).getTaskLog("rerun");
        order.verify(rpa).getTaskLog("456");
        order.verify(logs).list(argThat((Wrapper<SystemTaskLog> q) -> q.getSqlSegment().contains("id <")));
        order.verify(rpa).getTaskLog("history-190");
        verify(rpa).getTaskLog("rerun");
        verify(rpa, times(10)).getTaskLog(anyString());
        verify(rpa, never()).getTaskLog("history-182");
        verify(logs, times(2)).update(any(Wrapper.class));
    }

    @Test
    void timeoutAndMissingRpaIdDoNotRequireNetwork() {
        row.setTaskStatus(TaskStatusEnum.TIMEOUT);
        assertEquals("TimeoutError", job.resolve(row));
        row.setTaskStatus(TaskStatusEnum.FAIL);
        row.setRpaTaskId(null);
        row.setAiLog("Script stopped: ImportError: internal path");
        assertEquals("ImportError", job.resolve(row));
        verifyNoInteractions(rpa);
    }
}
