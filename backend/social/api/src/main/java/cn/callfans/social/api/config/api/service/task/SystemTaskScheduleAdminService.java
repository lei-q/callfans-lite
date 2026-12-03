package cn.callfans.social.api.config.api.service.task;

import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchOperateDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchUpdateTimeDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBoardLoadDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleDetachCancelDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleDetachDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleIntervalRangeDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleSaveBatchDTO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBatchUpdateTimeVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardLoadVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleIntervalRangeVO;

import java.util.List;

public interface SystemTaskScheduleAdminService {
    void saveBatchSchedule(ScheduleSaveBatchDTO schedules);

    /**
     * 批量操作日程
     * @param dto 日程信息
     */
    void batchOperateSchedules(ScheduleBatchOperateDTO dto);

    /**
     * 批量修改日程执行时间（REQ-2609-113）。
     * <p>
     * 支持 SHIFT 平移（拖拽）和 SET 设定两种模式，采用部分成功策略，
     * 单条失败记录在 failures 明细中，不阻断其他日程。
     *
     * @param dto 批量改时间请求
     * @return 成功/失败明细
     */
    ScheduleBatchUpdateTimeVO batchUpdateExecutionTime(ScheduleBatchUpdateTimeDTO dto);

    /**
     * 将循环日程的某一期脱离为独立单次日程。
     * <p>
     * 脱离成功后，源循环日程跳过该期次，由返回的单次日程执行；其余期次不变。
     *
     * @param dto 脱离请求
     * @return 脱离生成的单次日程 ID
     */
    Long detachSchedule(ScheduleDetachDTO dto);

    /**
     * 取消脱离：删除脱离项单次日程并停止调度，该期次回到源循环日程执行。
     *
     * @param dto 取消脱离请求
     */
    void cancelDetachSchedule(ScheduleDetachCancelDTO dto);

    /**
     * 批量修改日程的任务参数（同一任务类型）。
     * <p>
     * <b>只改任务参数与延后时间，不改执行时间</b>：只更新 {@code taskData}（按应用功能表单重建）、
     * {@code title}/{@code schedule_name} 与执行延后时间 {@code delayTimeRange}；执行时间、重复设置
     * 即使传了也会被忽略。延后时间确实变更时，会重算下一次触发时间并同步 job 平台的 cron（只重排，不改执行时间）。
     * 前置条件：所选日程任务类型一致（按 programId 判断，programId 为空/0 时退化为
     * taskType，并要求 taskCategory 一致），不一致直接抛业务异常，整批不执行。
     *
     * @param dto 日程 ID 列表 + 任务参数
     */
    void batchUpdateSchedules(ScheduleBatchUpdDTO dto);

    /**
     * 计算日程的间隔上下限（最小/最大间隔，单位分钟）。
     * <p>
     * 口径与批量保存日程时的参数校验一致：最小间隔固定 5 分钟，
     * 最大间隔 = 窗口总分钟数 / 执行次数（向下取整）。
     *
     * @param dto 窗口起止时间 + 执行次数
     * @return 间隔上下限
     */
    ScheduleIntervalRangeVO calcIntervalRange(ScheduleIntervalRangeDTO dto);

    /**
     * 统计日程看板涉及的芯片板卡在给定时间段内的日程任务数。
     * <p>
     * 统计维度为整块板卡（优先 {@code armId}，缺失时用 {@code nodeIp}）：由入参账号定位到板卡后，
     * 把<b>该板卡上全部设备与账号</b>的日程（账号日程 + 设备级日程）在 {@code [startTime, endTime)}
     * 内实际发生的每一次执行都计入 —— 循环日程（DAY/WEEK/MONTH/MINUTE）按窗口展开，
     * 持续时长（{@code durationTime}）覆盖到的每个时间格各计一次。
     * <p>
     * 返回三组数：{@code taskCount}（窗口内任务条数，去重）、{@code peakTaskCount}（单格峰值）与
     * {@code slots[]}（逐格占用量）。单板卡单格上限固定 5，{@code level}/{@code exceeded} 以峰值为准。
     *
     * @param dto 账号集合 + 统计起止时间 + 时间格粒度
     * @return 每块板卡的负载明细，按任务条数倒序
     */
    List<ScheduleBoardLoadVO> getBoardTaskLoad(ScheduleBoardLoadDTO dto);
}
