package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.task.TaskCancelDTO;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.impl.dispatch.LambdaCacheSandbox;
import cn.callfans.social.api.config.server.forest.RpaClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.data.redis.core.RedisTemplate;

import java.lang.reflect.Field;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** R28：IN_EXECUTION 任务 rpaJobId 为空/非法时，取消走本地强制取消（旧：抛「当前任务未运行或已中断」）。 */
class R28CancelDirtyTaskTest {

    private final LambdaCacheSandbox sandbox = new LambdaCacheSandbox();

    @BeforeEach
    void setUp() {
        sandbox.install(SystemTaskLog.class);
    }

    @AfterEach
    void tearDown() {
        sandbox.restore();
    }

    private static void set(Object o, String name, Object v) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(o, v);
                return;
            } catch (NoSuchFieldException ignore) {
                // 继续向上找
            }
        }
        throw new NoSuchFieldException(name);
    }

    @Test
    @DisplayName("IN_EXECUTION + rpaJobId 为空/\"null\"：不抛异常、不调用 RPA cancelJob，走 cancelTaskInTx 本地置 CANCEL")
    void dirtyInExecutionCancelsLocally() throws Exception {
        SystemTaskLogServiceImpl real = new SystemTaskLogServiceImpl();
        SystemTaskLogServiceImpl svc = spy(real);
        ISystemTaskService taskService = mock(ISystemTaskService.class);
        RpaClient rpa = mock(RpaClient.class);
        SystemTaskLogServiceImpl self = mock(SystemTaskLogServiceImpl.class);
        set(svc, "taskService", taskService);
        set(svc, "rpaClient", rpa);
        set(svc, "self", self);
        set(svc, "messageSource", mock(MessageSource.class));
        set(svc, "redisTemplate", mock(RedisTemplate.class));
        SystemTask st = new SystemTask();
        st.setId("1");
        st.setRpaJobId(null);
        st.setDeviceIp("10.0.0.1");
        when(taskService.getById(any(java.io.Serializable.class))).thenReturn(st);
        SystemTaskLog l1 = new SystemTaskLog();
        l1.setId("11");
        l1.setSystemTaskId("1");
        l1.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        l1.setRpaJobId(null);
        SystemTaskLog l2 = new SystemTaskLog();
        l2.setId("12");
        l2.setSystemTaskId("1");
        l2.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        l2.setRpaJobId("null");
        doReturn(List.of(l1, l2)).when(svc).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));

        TaskCancelDTO dto = new TaskCancelDTO();
        dto.setId("1");
        svc.cancelTask(dto, false);

        verify(self).cancelTaskInTx(any(), any(), anyBoolean());
        verify(rpa, never()).cancelJob(any());
    }
}
