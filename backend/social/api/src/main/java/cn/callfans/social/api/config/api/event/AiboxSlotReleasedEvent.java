package cn.callfans.social.api.config.api.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * AIBOX 板卡槽位释放事件。
 * <p>
 * 当板卡上某个占槽设备释放槽位（任务终态 / 取消 / 超时 / 手动关机 / 占位清理）时发布，
 * {@code SlotDispatchListener} 监听此事件，按板卡 FIFO 队列唤醒下一个排队任务。
 * <p>
 * 单体单实例部署，使用本地 Spring Event 即可，无需 Redis pub/sub。
 *
 * @author everyBody
 */
@Getter
public class AiboxSlotReleasedEvent extends ApplicationEvent {

    /** 板卡节点 IP（即 nodeIp） */
    private final String nodeIp;

    /** 释放槽位的设备 IP */
    private final String deviceIp;

    /** 释放来源，用于日志区分：RPA_CALLBACK / TIMEOUT_GUARD / CANCEL / MANUAL_SHUTDOWN / OCCUPY_CLEANUP */
    private final String source;

    public AiboxSlotReleasedEvent(Object publisher, String nodeIp, String deviceIp, String source) {
        super(publisher);
        this.nodeIp = nodeIp;
        this.deviceIp = deviceIp;
        this.source = source;
    }
}
