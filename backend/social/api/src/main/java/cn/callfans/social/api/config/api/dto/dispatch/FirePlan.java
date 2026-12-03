package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 一台设备一次 dispatch_content 投递计划。
 * <p>
 * 由 {@code ContentScheduleService.plan} 生成，作为延迟队列中的载荷使用。
 * 到点时由派单器执行实际的 RPA 任务创建与发送。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FirePlan {

    /** 设备 ID */
    private String deviceId;

    /** 设备 IP */
    private String deviceIp;

    /** 话题 ID */
    private String topicId;

    /** 话题名称 */
    private String topicName;

    /** 选中的具体文本（dispatch_content） */
    private String dispatchContent;

    /** 互动亲密度（每分钟互动次数） */
    private Integer interactionIntimacy;

    /** 话题占比（百分比） */
    private Integer topicRatio;

    /** 投递时刻 — 距事件开始的延迟秒数 */
    private int delaySeconds;

    /** 注入到 RPA 的额外变量（除 dispatch_content 之外） */
    private Map<String, Object> extraVars;

    /** 选内容时占用的 Redis/降级虚拟行号（仅内部撤销用；null = 未占用）。未派出时据此撤销，不参与序列化契约。 */
    private Integer pickedVirtualLine;

    /** 非 null = 占用发生在进程内降级状态（key = "eventId:topicId"），撤销走降级回退。 */
    private String pickedFallbackKey;

    /** 已撤销标记（一次占用只撤销一次，避免重复撤销误删他人占用）。 */
    @lombok.Builder.Default
    private boolean pickedLineReleased = false;
}
