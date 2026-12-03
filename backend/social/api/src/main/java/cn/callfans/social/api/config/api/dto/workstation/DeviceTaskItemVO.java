package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 设备任务条目(挂在 {@link DeviceVO#getTasks})。
 * <p>数据源 {@code social_system_task_schedule}(今日 00:00 至 24:00);
 * 实际执行结果通过 schedule_id 反查 {@code social_system_task} 得出,
 * 同一条日程多次执行时取最新一次。
 * <p>原型展示只需"时间 + 任务名 + 状态图标"三要素;{@link #status} 直接复用
 * {@link TaskStatusEnum},前端按 enum 渲染图标与文案:
 * <ul> - BE_EXECUTED 计划时间未到 </li> - IN_EXECUTION 计划时间已到,SystemTask 执行中 </li> - SUCCESS 已成功 </li> - FAIL 已失败 或 该到点没跑(被丢弃) </li> </ul>
 *
 * @author lja
 * @since 2026-09-01
 */
@Data
@Accessors(chain = true)
public class DeviceTaskItemVO {
    /** 计划执行时间(social_system_task_schedule.execution_time),前端按 "MM.dd HH:mm" 渲染 */
    private LocalDateTime scheduledAt;

    /** 日程标题(social_system_task_schedule.title) */
    private String title;

    /**
     * 任务类型(social_system_task_schedule.task_type,DB 注释:"任务类型")。
     * <p>与 {@link #title} 的差异:title 是用户给日程起的名字(如"呃呃呃"),
     * taskType 是业务类型(如"养号" / "评论引流"),用于设备卡底部徽标
     * "15:00 养号"这种短文案展示 —— 不展示用户起的名字。
     */
    private String taskType;

    /** 执行状态(见 {@link TaskStatusEnum}) */
    private TaskStatusEnum status;
}