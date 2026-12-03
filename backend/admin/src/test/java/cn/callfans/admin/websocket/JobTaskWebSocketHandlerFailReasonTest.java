package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.entities.DispatchJobTaskLog;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class JobTaskWebSocketHandlerFailReasonTest {

    static {
        if (TableInfoHelper.getTableInfo(SystemTaskLog.class) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "failreason-test"),
                    SystemTaskLog.class);
        }
    }

    private DispatchJobTaskLog log(TaskStatusEnum st, String rpa) {
        DispatchJobTaskLog l = new DispatchJobTaskLog();
        l.setTaskStatus(st);
        l.setRpaJobId(rpa);
        return l;
    }

    private SystemTaskLog row(String rpa, String failReason, String aiLog) {
        SystemTaskLog r = new SystemTaskLog();
        r.setRpaJobId(rpa);
        r.setFailReason(failReason);
        r.setAiLog(aiLog);
        return r;
    }

    private Map<String, String> load(JobTaskWebSocketHandler h, List<DispatchJobTaskLog> logs) throws Exception {
        Method m = JobTaskWebSocketHandler.class.getDeclaredMethod("loadFailReasons", List.class, Long.class);
        m.setAccessible(true);
        return (Map<String, String>) m.invoke(h, logs, 100L);
    }

    @Test
    @DisplayName("failReason：失败/超时/取消的任务按 rpaJobId 批量取 SystemTaskLog.fail_reason，空则回退 ai_log；成功任务不查；一次 IN 查询")
    void failReasons() throws Exception {
        JobTaskWebSocketHandler h = new JobTaskWebSocketHandler();
        SystemTaskLogRepository repo = mock(SystemTaskLogRepository.class);
        IService<SystemTaskLog> svc = mock(IService.class);
        when(repo.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(List.of(
                row("r1", "设备离线", "ai-1"),
                row("r2", "  ", "仅 ai_log"),
                row("r3", null, null)));
        Field f = JobTaskWebSocketHandler.class.getDeclaredField("systemTaskLogRepository");
        f.setAccessible(true);
        f.set(h, repo);

        Map<String, String> out = load(h, List.of(
                log(TaskStatusEnum.FAIL, "r1"), log(TaskStatusEnum.TIMEOUT, "r2"),
                log(TaskStatusEnum.CANCEL, "r3"), log(TaskStatusEnum.SUCCESS, "r4"),
                log(TaskStatusEnum.FAIL, null)));
        assertEquals("设备离线", out.get("r1"));
        assertEquals("仅 ai_log", out.get("r2"));
        assertNull(out.get("r3"));
        assertNull(out.get("r4"));
        verify(svc, times(1)).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("failReason：没有失败类任务时不查库；仓库缺失 / 查询异常降级为空（failReason=null）")
    void failReasonsDegrade() throws Exception {
        JobTaskWebSocketHandler h = new JobTaskWebSocketHandler();
        assertTrue(load(h, List.of(log(TaskStatusEnum.FAIL, "r1"))).isEmpty(), "仓库未注入");

        SystemTaskLogRepository repo = mock(SystemTaskLogRepository.class);
        IService<SystemTaskLog> svc = mock(IService.class);
        when(repo.getService()).thenReturn(svc);
        Field f = JobTaskWebSocketHandler.class.getDeclaredField("systemTaskLogRepository");
        f.setAccessible(true);
        f.set(h, repo);
        assertTrue(load(h, List.of(log(TaskStatusEnum.SUCCESS, "r1"))).isEmpty());
        verify(svc, never()).list(any(Wrapper.class));

        when(svc.list(any(Wrapper.class))).thenThrow(new IllegalStateException("db down"));
        assertTrue(load(h, List.of(log(TaskStatusEnum.FAIL, "r1"))).isEmpty());
    }
}
