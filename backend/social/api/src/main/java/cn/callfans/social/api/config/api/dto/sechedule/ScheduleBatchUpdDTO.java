package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 批量修改日程入参。
 * <p>
 * <b>只修改任务参数与延后时间，不修改执行时间</b>：{@code taskSchedule} 与单条修改
 * {@code POST /social/system-schedule/update} 的日程体结构一致，但服务端只取其中的任务参数
 * （应用功能表单字段 / {@code taskData} / {@code title} / {@code scheduleName}）与执行延后时间
 * {@code delayTimeRange}；执行时间、截止时间、重复类型、持续时间等调度设置即使传了也会被忽略。
 * <p>
 * 延后时间确实变更时，服务端会以原执行时间为锚点重算下一次触发时间，并把新 cron 同步到 job 平台。
 * <p>
 * 前置条件：所选日程的任务类型必须一致，否则抛业务异常、整批不执行。任务类型口径：
 * <ul>
 *   <li>以 {@code program_id} 为准（{@code program_id} 为空或 0 时退化为 {@code task_type}）；</li>
 *   <li>同时要求 {@code task_category} 一致（普通任务 / 设备重启任务不允许混选）。</li>
 * </ul>
 *
 * @author lijingao
 */
@Data
@Accessors(chain = true)
public class ScheduleBatchUpdDTO {

    /**
     * 单次批量修改的最大条数，防止一次提交触发过多调度器操作。
     */
    public static final int MAX_BATCH_SIZE = 200;

    /**
     * 日程 ID 列表（必填，重复 ID 会自动去重）
     */
    private List<String> scheduleIds;

    /**
     * 任务参数，结构同单条修改的 {@code taskSchedule}；时间/调度字段会被忽略
     */
    private PlanUpdDTO.UpTaskSchedule taskSchedule;
}
