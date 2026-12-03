package cn.callfans.social.api.config.server.service.network;

import cn.callfans.social.api.config.api.dto.workstation.ProxySpeedMessageVO;

/**
 * 代理速率广播器接口(由 admin 模块的 WebSocket Handler 实现)。
 * <p>social/server 持有接口引用,不直接依赖 spring-websocket API(避免反向依赖 admin)。
 * <p>调用方 {@link MatrixQueryServiceImpl} 在 {@link ProxySpeedMeasuredEvent} 触发时
 * 调用 {@link #broadcast(ProxySpeedMessageVO)} 把速率消息推给前端。
 *
 * @author lja
 * @since 2026-09-07
 */
public interface ProxySpeedBroadcaster {

    /**
     * 广播一条代理速率消息给所有当前订阅的 WebSocket 客户端。
     */
    void broadcast(ProxySpeedMessageVO msg);
}