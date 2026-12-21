package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_job_task")
// social_dispatch_log_task
public class DispatchJobTask extends BaseProfile {
    /**
     * 任务ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 任务名称
     */
    private String taskName;
    /**
     * 项目ID
     */
    private Long projectId;
    /**
     * 事件ID
     */
    private Long eventId;
    /**
     * 策略ID
     */
    private Long strategyId;
    /**
     * 任务ID
     */
    private Integer jobId;
    /**
     * 设备ID
     */
    private Long deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 触发方式
     */
    private EventTypeEnum triggerType;
    /**
     * 任务类目冗余（MobileTaskCategory，如 CLUE / PL / RC / LIKE / FOLLOW 等）。
     * <p>
     * 派单时由 {@code RpaExecutionService#executeOne} 从 {@code dynamicForm.programCategory} 写入；
     * 监听器（{@code SyncTaskStatusListen}）据此识别 CLUE 类任务并释放设备回 IDLE。
     * <p>
     * 历史任务为 NULL —— 监听器对 NULL 走原路径，不影响存量。
     */
    private MobileTaskCategory programCategory;
    /**
     * 任务类型 id（{@code social_dynamic_form.id}）。
     * <p>
     * 派单时由 {@code RpaExecutionService#executeOne} 从 {@code dynamicForm.id} 写入；
     * 与 {@link #programCategory}（任务类目枚举）正交：同一 programCategory 下可有多个
     * program_id（即多个 CLUE 脚本各自独立）。历史任务为 NULL —— 不影响存量。
     */
    private String programId;
    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;
    /**
     * 任务触发时间
     */
    private LocalDateTime triggerTime;
    /**
     * 任务完成时间
     */
    private LocalDateTime finishTime;
    /**
     * RPA任务ID
     */
    private String rpaJobId;
    /**
     * 执行优先级（1 最高 ~ 7 最低，默认 4），派单时从脚本优先级快照
     */
    private Integer priority;
}
