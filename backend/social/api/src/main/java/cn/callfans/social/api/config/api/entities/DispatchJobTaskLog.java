package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.JobTaskLogOperationEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 任务调度日志（追加写）
 * <p>
 * {@link DispatchJobTask} 是**可变状态表**（一条任务一行、原地 UPDATE），任务
 * {@code IN_EXECUTION → SUCCESS} 之后旧状态就永久丢失。本表为其**流水账**：
 * 每次调度任务新增（{@code CREATE}）或 {@code taskStatus} 发生变更（{@code UPDATE}）
 * 都追加一行，供「指令控制台」按项目倒序实时展示完整指令流。
 * <p>
 * 写入统一经由 {@code DispatchJobTaskWriter} 门面，不要在业务代码里直接写本表。
 * <p>
 * <b>字段契约</b>：{@code taskName} 起至 {@code programId} 共 13 个字段与
 * {@link DispatchJobTask} **同名同义**——指令控制台 WebSocket 走
 * {@code objectMapper.convertValue(entity, Map.class)} 直接序列化，字段同名才能
 * 保证前端（不在本仓库）JSON 契约不被破坏。新增字段均为增量，安全。
 *
 * @author lay
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_job_task_log")
public class DispatchJobTaskLog extends BaseProfile {
    /**
     * 日志ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 关联的调度任务ID（social_dispatch_job_task.id）
     */
    private Long jobTaskId;

    // ===== 以下 13 个字段镜像 DispatchJobTask，保持前端 JSON 契约 =====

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
     * 任务状态（本次操作**之后**的状态）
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
     * 任务类型id（{@code social_dynamic_form.id}），与 {@link DispatchJobTask#getProgramId()} 对齐。
     */
    private String programId;

    // ===== 以下为日志表专有的审计字段 =====

    /**
     * 操作类型：CREATE（新增调度任务）/ UPDATE（状态变更）
     */
    private JobTaskLogOperationEnum operationType;
    /**
     * 变更前任务状态；{@code CREATE} 时为 {@code null}
     */
    private TaskStatusEnum beforeStatus;
    /**
     * 日志落库时间（指令控制台按此列倒序）
     */
    private LocalDateTime recordTime;
}
