package cn.callfans.social.api.config.api.event;

import lombok.Getter;

/**
 * 水位 WS 推送事件 —— 由直播间结束"继续"接口发布，
 * {@code WaterLevelWebSocketHandler} 用 {@code @EventListener} 监听并推送给本实例 sessions。
 * <p>
 * 与 {@link DispatchEventChangedEvent} 同属 Spring 应用内事件，JVM 局部生效。
 * 多实例部署下 HTTP 与 WS 落在不同实例时，本事件不会跨 JVM 传播——
 * 跟 {@code JobTaskWebSocketHandler.onEventChanged} 的处理范围一致，由部署层（负载均衡粘会话）兜底。
 */
@Getter
public class WaterLevelPushEvent {

    private final String projectId;
    /**
     * 直播间继续时间，{@code yyyy-MM-dd HH:mm:ss} 字符串。
     * <p>
     * 非 null 时会附加到 WS 推送的 chart 最后一点（{@code continueTime} 字段）。
     */
    private final String continueTime;

    public WaterLevelPushEvent(String projectId, String continueTime) {
        this.projectId = projectId;
        this.continueTime = continueTime;
    }
}
