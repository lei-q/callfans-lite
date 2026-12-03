package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_dispatch_event", autoResultMap = true)
public class DispatchEvent extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 关联项目id
     */
    private Long projectId;
    /**
     * 事件名称
     */
    private String eventName;
    /**
     * 事件状态 未开始/已开始/已结束
     */
    private ProjectEventStatusEnum eventStatus;
    /**
     * 事件标题
     */
    private String eventTitle;
    /**
     * 事件开始时间
     */
    private LocalDateTime startTime;
    /**
     * 事件结束时间
     */
    private LocalDateTime endTime;
    /**
     * 任务类型id
     */
    private String programId;
    /**
     * 任务数据
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> taskData;
    /**
     * xxl-job任务ID
     */
    private Integer jobId;
    /**
     * 事件轨道
     */
    private String track;
    /**
     * 触发方式
     */
    private EventTypeEnum triggerType;

    /**
     * 设备总数
     */
    private Integer totalDevices;

    /**
     * 话题内容数量（按"密度 × 周期 × 话题百分比"向下取整算出）。
     * <p>
     * JSON 格式：{@code {"topicBizId1": 5, "topicBizId2": 7}}，key = topic 业务 ID，value = 内容数量。
     * <p>
     * 由 {@code DispatchCoreServiceImpl.applyContentQuantity} 在 addEvent 时按内容策略自动写入；
     * {@code ContentScheduleService} 派单时读取此字段决定每个话题的循环派发次数。
     * <p>
     * 节奏为脉冲(WAVE_INCREMENT) / 立即(IMMEDIATE) 时不写入（保留 null）。
     */
    private String topicContentQuantity;

    /**
     * 失败原因（i18n key，对应 {@link cn.callfans.social.api.config.api.enums.EventFailReasonEnum}）。
     * <p>
     * 仅风控熔断（GLOBAL_PAUSE / GLOBAL_EXIT）导致的 PAUSED / FAILED 状态时填写；
     * PAUSED → STARTED 恢复时保留历史不清空；非风控失败保持 NULL。
     * <p>
     * 前端通过 {@code DispatchEventVO.failReasonName} 与 WebSocket payload 多语言展示。
     */
    private String failReason;
}
