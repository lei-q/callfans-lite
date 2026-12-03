package cn.callfans.social.api.config.server.service.network;

import org.springframework.context.ApplicationEvent;

/**
 * 代理速率测速完成事件(由 {@link ProxySpeedService} 同步测速后发布)。
 * <p>事件携带 deviceId + proxyKey(ip:port)+ speed,供 {@code ProxySpeedWebSocketHandler}
 * 的 {@code @EventListener} 直接推给前端,无需反查表。
 *
 * @author lja
 * @since 2026-09-07
 */
public class ProxySpeedMeasuredEvent extends ApplicationEvent {

    private final String deviceId;
    private final String proxyKey;
    private final String speed;
    private final String region;

    public ProxySpeedMeasuredEvent(Object source, String deviceId, String proxyKey, String speed, String region) {
        super(source);
        this.deviceId = deviceId;
        this.proxyKey = proxyKey;
        this.speed = speed;
        this.region = region;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getProxyKey() {
        return proxyKey;
    }

    public String getSpeed() {
        return speed;
    }

    public String getRegion() {
        return region;
    }
}