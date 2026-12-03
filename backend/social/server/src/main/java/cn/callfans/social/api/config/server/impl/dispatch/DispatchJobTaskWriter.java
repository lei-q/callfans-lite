package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskLog;
import cn.callfans.social.api.config.api.enums.JobTaskLogOperationEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link DispatchJobTask} 统一写入门面 —— 写主表的同时写 {@link DispatchJobTaskLog} 调度日志。
 * <p>
 * <b>为什么需要它</b>：{@code social_dispatch_job_task} 是可变状态表（一条任务一行、原地 UPDATE），
 * 任务 {@code IN_EXECUTION → SUCCESS} 之后旧状态就永久丢失，指令控制台看到的只是「当前快照」
 * 而非「指令流水」。本门面在每次新增 / 状态变更时追加一条日志，控制台改查日志表即可还原完整指令流。
 * <p>
 * <b>使用约定</b>：调度任务的 INSERT / UPDATE / 补偿 DELETE <b>一律</b>走本门面，
 * 不要再直接调用 {@code dispatchJobTaskRepository} 的写方法，否则该次变更不会留下日志。
 * <p>
 * <b>记录粒度</b>：新增记 {@link JobTaskLogOperationEnum#CREATE}；
 * 仅当 {@code taskStatus} 真正发生变化才记 {@link JobTaskLogOperationEnum#UPDATE}。
 * 像 {@code TaskExecutorService} 回填 {@code rpaJobId} 这类不改状态的写入不会产生日志噪声。
 * <p>
 * <b>失败语义</b>：日志写入失败<b>绝不</b>影响调度主流程 —— 全部 {@code try/catch} 吞掉并 WARN。
 * {@code EventExecutionService#allocateOnlyBatch} 带 {@code @Transactional}，若日志表抖动/死锁
 * 冒泡出去会回滚整批设备分配、造成几百台设备悬空，代价远大于少几条日志。
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class DispatchJobTaskWriter {

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DispatchJobTaskLogRepository dispatchJobTaskLogRepository;

    // ==================== 新增 ====================

    /**
     * 新增单条调度任务，并追加一条 {@code CREATE} 日志。
     *
     * @return 受影响行数（与 {@code DispatchJobTaskRepository#save} 语义一致）
     */
    public int save(DispatchJobTask task) {
        int rows = dispatchJobTaskRepository.save(task);
        if (rows > 0) {
            appendLogSafely(toLog(task, JobTaskLogOperationEnum.CREATE, null));
        }
        return rows;
    }

    /**
     * 批量新增调度任务，并为每条追加一条 {@code CREATE} 日志。
     * <p>
     * 日志在 {@code saveBatch} 之后生成，此时 {@code IdType.AUTO} 已回填主键，
     * 故 {@code jobTaskId} 不会为空。
     */
    public boolean saveBatch(List<DispatchJobTask> tasks) {
        if (CollUtil.isEmpty(tasks)) {
            return true;
        }
        boolean ok = dispatchJobTaskRepository.saveBatch(tasks);
        if (ok) {
            List<DispatchJobTaskLog> logs = new ArrayList<>(tasks.size());
            for (DispatchJobTask task : tasks) {
                logs.add(toLog(task, JobTaskLogOperationEnum.CREATE, null));
            }
            appendLogBatchSafely(logs);
        }
        return ok;
    }

    // ==================== 更新 ====================

    /**
     * 按主键更新调度任务；仅当 {@code taskStatus} 相对库中现值发生变化时才追加 {@code UPDATE} 日志。
     * <p>
     * 调用方普遍是「先查出实体 → {@code setTaskStatus(新值)} → 更新」，内存对象已是新值、
     * 旧值只在库里，因此这里回读一次主键拿 {@code beforeStatus}。调用方无需任何改动。
     * <p>
     * 热路径（如 RPA 终态回调）请改用 {@link #updateById(DispatchJobTask, TaskStatusEnum)} 省掉这次回读。
     */
    public int updateById(DispatchJobTask task) {
        TaskStatusEnum before = null;
        if (task != null && task.getId() != null && task.getTaskStatus() != null) {
            DispatchJobTask current = dispatchJobTaskRepository.getById(task.getId());
            if (current != null) {
                before = current.getTaskStatus();
            }
        }
        return updateById(task, before);
    }

    /**
     * 按主键更新调度任务，由调用方显式给出变更前状态（省去一次回读）。
     *
     * @param before 变更前的 {@code taskStatus}；与新值相同或为 {@code null} 时不记日志
     */
    public int updateById(DispatchJobTask task, TaskStatusEnum before) {
        if (task == null) {
            return 0;
        }
        int rows = dispatchJobTaskRepository.updateById(task);
        if (rows > 0 && isStatusChanged(before, task.getTaskStatus())) {
            appendLogSafely(toLog(task, JobTaskLogOperationEnum.UPDATE, before));
        }
        return rows;
    }

    /**
     * 批量按主键更新；一次 {@code listByIds} 取快照，只为状态真正变化的行记日志。
     */
    public boolean updateBatchById(Collection<DispatchJobTask> items) {
        if (CollUtil.isEmpty(items)) {
            return true;
        }
        List<DispatchJobTask> entities = new ArrayList<>(items);
        Map<Long, TaskStatusEnum> beforeStatusMap = loadStatusSnapshot(entities);

        boolean ok = dispatchJobTaskRepository.updateBatch(entities);
        if (!ok) {
            return false;
        }
        List<DispatchJobTaskLog> logs = new ArrayList<>();
        for (DispatchJobTask task : entities) {
            if (task.getId() == null) {
                continue;
            }
            TaskStatusEnum before = beforeStatusMap.get(task.getId());
            if (isStatusChanged(before, task.getTaskStatus())) {
                logs.add(toLog(task, JobTaskLogOperationEnum.UPDATE, before));
            }
        }
        appendLogBatchSafely(logs);
        return true;
    }

    /**
     * 按 ID 批量取消（{@code BE_EXECUTED/IN_EXECUTION/IN_QUEUE/TIMEOUT → CANCEL}），并为每条记 {@code UPDATE} 日志。
     * <p>
     * 供项目级紧急终止 / 暂停使用：这些路径用 {@code UpdateWrapper} 一条 SQL 改一批行、
     * 拿不到实体，故先按 ID 取快照再更新，保证日志能记录准确的 {@code beforeStatus}。
     *
     * @param ids        待取消的任务ID（调用方已分页收集好）
     * @param finishTime 统一的完成时间
     */
    public void batchCancelByIds(List<Long> ids, LocalDateTime finishTime) {
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        // 1) 先快照，拿到更新前的状态（更新之后就查不到了）
        List<DispatchJobTask> snapshot = dispatchJobTaskRepository.list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .in(DispatchJobTask::getId, ids)
                        .in(DispatchJobTask::getTaskStatus,
                                TaskStatusEnum.BE_EXECUTED,
                                TaskStatusEnum.IN_EXECUTION,
                                TaskStatusEnum.IN_QUEUE,
                                TaskStatusEnum.TIMEOUT));

        // 2) 执行原有的批量 UPDATE（条件与快照一致，避免误更新已到终态的行）
        dispatchJobTaskRepository.getService().update(new LambdaUpdateWrapper<DispatchJobTask>()
                .in(DispatchJobTask::getId, ids)
                .in(DispatchJobTask::getTaskStatus,
                        TaskStatusEnum.BE_EXECUTED,
                        TaskStatusEnum.IN_EXECUTION,
                        TaskStatusEnum.IN_QUEUE,
                        TaskStatusEnum.TIMEOUT)
                .set(DispatchJobTask::getTaskStatus, TaskStatusEnum.CANCEL)
                .set(DispatchJobTask::getFinishTime, finishTime));

        // 3) 按快照补日志
        if (CollUtil.isEmpty(snapshot)) {
            return;
        }
        List<DispatchJobTaskLog> logs = new ArrayList<>(snapshot.size());
        for (DispatchJobTask task : snapshot) {
            TaskStatusEnum before = task.getTaskStatus();
            task.setTaskStatus(TaskStatusEnum.CANCEL);
            task.setFinishTime(finishTime);
            logs.add(toLog(task, JobTaskLogOperationEnum.UPDATE, before));
        }
        appendLogBatchSafely(logs);
    }

    // ==================== 补偿删除 ====================

    /**
     * 补偿删除调度任务，并连带删除它的日志行。
     * <p>
     * 调用场景是「派发限流 permit 没抢到 / MQ 投递失败」——指令<b>从未真正下发</b>，
     * 主表删行是为了避免 {@code IN_EXECUTION} 孤儿。此时若把先前那条 {@code CREATE} 日志留着，
     * 指令控制台会显示一条永远不会推进的幽灵指令。
     * <p>
     * 因 {@code BaseProfile} 带 {@code @TableLogic}，这里是<b>软删</b>（{@code deleted=1}）：
     * 库里留痕可审计，控制台查询自动过滤，两全。
     */
    public int removeById(Long jobTaskId) {
        if (jobTaskId == null) {
            return 0;
        }
        int rows = dispatchJobTaskRepository.delById(jobTaskId);
        try {
            dispatchJobTaskLogRepository.delBatch(new LambdaQueryWrapper<DispatchJobTaskLog>()
                    .eq(DispatchJobTaskLog::getJobTaskId, jobTaskId));
        } catch (Exception e) {
            log.warn("清理调度任务日志失败(已忽略), jobTaskId={}, err={}", jobTaskId, e.getMessage());
        }
        return rows;
    }

    /**
     * 按条件批量删除调度任务，并连带删除对应日志行。
     * <p>
     * 调用场景是「项目级设备移除 / deleteEvent」等大批量清理 —— 任务被批量删除时，
     * 控制台不应再看到这些任务的指令流（即便状态未推进到底）。先按条件取出所有待删 ID，
     * 再走主表删除、最后软删日志。{@code BaseProfile} 带 {@code @TableLogic}，
     * 全部都是软删，库里仍留痕供审计。
     *
     * @param wrapper 删除条件（不要带 {@code .last("LIMIT ...")}，本方法内部会自己取全量ID）
     * @return 主表受影响行数
     */
    public boolean removeByWrapper(LambdaQueryWrapper<DispatchJobTask> wrapper) {
        if (wrapper == null) {
            return false;
        }
        // 1) 先按条件取全量 ID —— 用于后续日志清理。复刻原 wrapper 但只 select id
        List<DispatchJobTask> idRows = dispatchJobTaskRepository.list(
                wrapper.clone().select(DispatchJobTask::getId));
        // 2) 执行原 wrapper 的删除
        boolean removed = dispatchJobTaskRepository.getService().remove(wrapper);
        // 3) 软删这些 ID 的日志（按 1000 一批避免 IN 子句过长）
        if (CollUtil.isNotEmpty(idRows)) {
            List<Long> ids = new ArrayList<>(idRows.size());
            for (DispatchJobTask t : idRows) {
                if (t.getId() != null) {
                    ids.add(t.getId());
                }
            }
            if (!ids.isEmpty()) {
                try {
                    for (int i = 0; i < ids.size(); i += 1000) {
                        List<Long> chunk = ids.subList(i, Math.min(i + 1000, ids.size()));
                        dispatchJobTaskLogRepository.delBatch(new LambdaQueryWrapper<DispatchJobTaskLog>()
                                .in(DispatchJobTaskLog::getJobTaskId, chunk));
                    }
                } catch (Exception e) {
                    log.warn("批量清理调度任务日志失败(已忽略), ids={}, err={}", ids.size(), e.getMessage());
                }
            }
        }
        return removed;
    }

    /**
     * 暴露底层仓库，供只读查询等无需记日志的场景使用。
     */
    public DispatchJobTaskRepository repository() {
        return dispatchJobTaskRepository;
    }

    // ==================== 内部方法 ====================

    /**
     * 状态是否真的变了。{@code before} 为 {@code null}（查不到旧行 / 调用方未提供）时视为未变化，
     * 宁可少记一条也不要记一条 {@code beforeStatus} 不可信的日志。
     */
    private boolean isStatusChanged(TaskStatusEnum before, TaskStatusEnum after) {
        return before != null && after != null && before != after;
    }

    /**
     * 一次性取回这批任务在库中的当前状态，避免逐条回读。
     */
    private Map<Long, TaskStatusEnum> loadStatusSnapshot(List<DispatchJobTask> entities) {
        List<Long> ids = new ArrayList<>(entities.size());
        for (DispatchJobTask task : entities) {
            if (task.getId() != null) {
                ids.add(task.getId());
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<DispatchJobTask> currents = dispatchJobTaskRepository.list(
                    new LambdaQueryWrapper<DispatchJobTask>().in(DispatchJobTask::getId, ids));
            Map<Long, TaskStatusEnum> map = new HashMap<>(currents.size());
            for (DispatchJobTask current : currents) {
                map.put(current.getId(), current.getTaskStatus());
            }
            return map;
        } catch (Exception e) {
            log.warn("读取调度任务状态快照失败(本批次不记日志), size={}, err={}", ids.size(), e.getMessage());
            return Collections.emptyMap();
        }
    }

    private DispatchJobTaskLog toLog(DispatchJobTask task, JobTaskLogOperationEnum operation, TaskStatusEnum before) {
        DispatchJobTaskLog logRow = new DispatchJobTaskLog();
        logRow.setJobTaskId(task.getId());
        logRow.setTaskName(task.getTaskName());
        logRow.setProjectId(task.getProjectId());
        logRow.setEventId(task.getEventId());
        logRow.setStrategyId(task.getStrategyId());
        logRow.setJobId(task.getJobId());
        logRow.setDeviceId(task.getDeviceId());
        logRow.setDeviceIp(task.getDeviceIp());
        logRow.setTriggerType(task.getTriggerType());
        logRow.setTaskStatus(task.getTaskStatus());
        logRow.setTriggerTime(task.getTriggerTime());
        logRow.setFinishTime(task.getFinishTime());
        logRow.setRpaJobId(task.getRpaJobId());
        logRow.setProgramId(task.getProgramId());
        logRow.setOperationType(operation);
        logRow.setBeforeStatus(before);
        logRow.setRecordTime(LocalDateTime.now());
        return logRow;
    }

    private void appendLogSafely(DispatchJobTaskLog logRow) {
        try {
            dispatchJobTaskLogRepository.save(logRow);
        } catch (Exception e) {
            log.warn("写入调度任务日志失败(已忽略,不影响调度), jobTaskId={}, op={}, err={}",
                    logRow.getJobTaskId(), logRow.getOperationType(), e.getMessage());
        }
    }

    private void appendLogBatchSafely(List<DispatchJobTaskLog> logs) {
        if (CollUtil.isEmpty(logs)) {
            return;
        }
        try {
            dispatchJobTaskLogRepository.saveBatch(logs);
        } catch (Exception e) {
            log.warn("批量写入调度任务日志失败(已忽略,不影响调度), size={}, err={}", logs.size(), e.getMessage());
        }
    }
}
