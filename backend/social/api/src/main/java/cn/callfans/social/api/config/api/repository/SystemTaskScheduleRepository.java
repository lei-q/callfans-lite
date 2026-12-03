package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.account.ScheduleAccountListDTO;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleCDelCacheDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleCacheQueryDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleUpdDTO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccountVo;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * @描述：任务日程相关服务
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月02日 10:12
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface SystemTaskScheduleRepository extends BaseRepository<SystemTaskSchedule>  {

    /**
     * 新增或编辑日程
     * @param planId 计划编号
     * @param schedules 日程信息
     */
    Integer addOrEditTaskSchedule(SystemPlan planId, List<PlanUpdDTO.UpTaskSchedule> schedules);

    /**
     * 根据日程编号集合批量删除日程信息
     * @param scheduleIds 日程编号集合
     */
    void deleteBatchTaskSchedule(List<String> scheduleIds);

    /**
     * 停止计划下所有任务
     * @param planId 计划编号
     */
    void stopPlanJob(Long planId);

    /**
     * 根据账号信息获取账号下日程信息
     * @param dto
     * @return
     */
    List<ScheduleAccountVo> getScheduleAccounts(ScheduleAccountListDTO dto);

    /**
     * 处理账号下日程
     * @param dto
     */
    void updateScheduleAccounts(ScheduleUpdDTO dto, List<Account> accounts);

    /**
     * 更新模板下的日程
     * @param plan
     * @param schedules
     */
    void updateTaskSchedule(SystemPlan plan, List<PlanUpdDTO.UpTaskSchedule> schedules);


    /**
     * 根据账号ID获取账号下冲突日程信息
     * @param accIds 账号编号集合
     * @return
     */
    List<ScheduleAccountVo> getConflictSchedulesByAccId(List<String> accIds);

    /**
     * 根据账号ID删除账号下冲突日程信息
     * @param dto 账号编号
     * @return
     */
    void delConflictSchedulesByAccId(ScheduleAccountVo dto);

    /**
     * 批量进入暂存区
     * @param scheduleIds 日程编号集合
     */
    void cacheSchedule(List<String> scheduleIds);

    /**
     * 获取暂存区日程信息
     * @param scheduleCacheDTO 账号编号
     * @return 日程信息
     */
    List<ScheduleAccountVo> getCacheSchedule(ScheduleCacheQueryDTO scheduleCacheDTO);

    /**
     * 批量删除暂存区日程
     * @param scheduleCacheDTO 日程
     */
    void delCacheSchedule(ScheduleCDelCacheDTO scheduleCacheDTO);

    /**
     * 查询存在执行中/排队中任务的日程 ID 集合（REQ-2609-113 批量改时间前置校验）。
     *
     * @param scheduleIds 日程 ID 集合
     * @return 不可修改的日程 ID 集合（SystemTask.scheduleId 维度）
     */
    Set<Long> findExecutingScheduleIds(List<String> scheduleIds);

    /**
     * 单条日程执行时间更新原子操作（REQ-2609-113 批量改时间循环调用）。
     * <p>
     * 仅更新时间相关字段，不改动任务内容（taskData）：
     * 冲突检测 → 撤销旧延迟任务 → 重新随机延迟 → 重算 cron → XXL-Job 重建 → 落库。
     * 冲突/执行中等业务失败抛 {@code BusinessException}，由调用方逐条捕获实现部分成功。
     *
     * @param schedule       原日程实体（调用方已从 DB 查出）
     * @param newExecutionTime 新执行时间
     * @param newEndTime       新截止时间（SINGLE 类型传 null）
     */
    void updateSingleScheduleTime(SystemTaskSchedule schedule, LocalDateTime newExecutionTime, LocalDateTime newEndTime);

    /**
     * 同账号时间窗冲突检测（循环日程脱离时复用）。
     * <p>
     * 命中冲突时抛 {@code BusinessException}；{@code dto.taskSchedule.scheduleId} 对应的日程会被排除在检测范围外。
     *
     * @param accountId 账号ID
     * @param dto       冲突检测入参
     */
    void checkConflict(String accountId, ScheduleUpdDTO dto);

    /**
     * 仅更新日程的任务参数（task_data / title / schedule_name）与执行延后时间（delayTimeRange），
     * 不修改执行时间（execution_time）与重复设置。
     * <p>
     * 任务参数按日程自身的应用功能表单重建（口径与单条编辑一致）；title 未传则保留原值；
     * delayTimeRange 未传则保留原值。
     * <p>
     * 延后时间确实变更时，会以 execution_time 为锚点重算下一次触发时间，
     * 同步改写 cron_expr / next_time 并把新 cron 更新到 job 平台（已结束的日程只改不启）。
     *
     * @param schedule 原日程实体（调用方已从 DB 查出）
     * @param payload  前端提交的任务参数（执行时间等调度字段会被忽略）
     */
    void updateScheduleParams(SystemTaskSchedule schedule, PlanUpdDTO.UpTaskSchedule payload);
}
