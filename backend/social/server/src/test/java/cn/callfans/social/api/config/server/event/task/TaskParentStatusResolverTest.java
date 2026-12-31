package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaskParentStatusResolverTest {

    @Test
    void keepsParentActiveWhileAnyChildIsStillRunning() {
        // 一个子任务失败，但另一个仍在执行：父任务不能被提前置为 FAIL
        assertEquals(TaskStatusEnum.IN_EXECUTION,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.FAIL, TaskStatusEnum.IN_EXECUTION)));
        assertEquals(TaskStatusEnum.BE_EXECUTED,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.FAIL, TaskStatusEnum.BE_EXECUTED)));
        assertEquals(TaskStatusEnum.IN_QUEUE,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.FAIL, TaskStatusEnum.IN_QUEUE)));
        assertEquals(TaskStatusEnum.IN_EXECUTION,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.SUCCESS, TaskStatusEnum.IN_EXECUTION, TaskStatusEnum.FAIL)));
    }

    @Test
    void convergesOnlyAfterAllChildrenTerminal() {
        assertEquals(TaskStatusEnum.FAIL,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL)));
        assertEquals(TaskStatusEnum.TIMEOUT,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.SUCCESS, TaskStatusEnum.TIMEOUT)));
        assertEquals(TaskStatusEnum.SUCCESS,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.SUCCESS, TaskStatusEnum.CANCEL)));
        assertEquals(TaskStatusEnum.CANCEL,
                TaskParentStatusResolver.resolve(List.of(TaskStatusEnum.CANCEL, TaskStatusEnum.CANCEL)));
        assertNull(TaskParentStatusResolver.resolve(List.of()));
    }
}
