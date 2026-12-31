package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;

import java.util.List;

/**
 * 父任务状态聚合：只要还有子任务在排队/待执行/执行中，父任务必须保持对应的非终态，
 * 不能因为兄弟子任务先失败就把父任务提前置为 FAIL。
 * 仅当所有子任务都进入终态后，才按 FAIL > TIMEOUT > SUCCESS > CANCEL 收敛。
 */
public final class TaskParentStatusResolver {
    private TaskParentStatusResolver() {
    }

    public static TaskStatusEnum resolve(List<TaskStatusEnum> statuses) {
        if (statuses == null || statuses.isEmpty()) return null;
        // 1) 仍有子任务未结束：父任务保持活跃状态，优先展示执行中
        if (statuses.contains(TaskStatusEnum.IN_EXECUTION)) return TaskStatusEnum.IN_EXECUTION;
        if (statuses.contains(TaskStatusEnum.BE_EXECUTED)) return TaskStatusEnum.BE_EXECUTED;
        if (statuses.contains(TaskStatusEnum.IN_QUEUE)) return TaskStatusEnum.IN_QUEUE;
        // 2) 全部子任务已终态：按失败优先收敛
        if (statuses.contains(TaskStatusEnum.FAIL)) return TaskStatusEnum.FAIL;
        if (statuses.contains(TaskStatusEnum.TIMEOUT)) return TaskStatusEnum.TIMEOUT;
        if (statuses.contains(TaskStatusEnum.SUCCESS)) return TaskStatusEnum.SUCCESS;
        if (statuses.contains(TaskStatusEnum.CANCEL)) return TaskStatusEnum.CANCEL;
        return null;
    }
}
