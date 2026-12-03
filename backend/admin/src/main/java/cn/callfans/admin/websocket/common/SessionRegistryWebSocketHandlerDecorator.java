package cn.callfans.admin.websocket.common;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

/**
 * WebSocketHandler 装饰器：在连接生命周期切入 {@link GlobalWsSessionRegistry} 维护，
 * <b>不改变被装饰 Handler 的任何业务逻辑</b>（5 个 Handler 无需改动即可生效）。
 *
 * 用法：在 WebSocketConfig 的 addHandler 时，
 * {@code registry.addHandler(new SessionRegistryWebSocketHandlerDecorator(rawHandler, wsSessionRegistry), path...)}
 */
public class SessionRegistryWebSocketHandlerDecorator extends WebSocketHandlerDecorator {

    private final GlobalWsSessionRegistry registry;

    public SessionRegistryWebSocketHandlerDecorator(WebSocketHandler delegate, GlobalWsSessionRegistry registry) {
        super(delegate);
        this.registry = registry;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        registry.register(session);
        // 委托给原 Handler 执行其原有 afterConnectionEstablished 逻辑
        super.afterConnectionEstablished(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        try {
            // 先让原 Handler 处理关闭逻辑，再注销，保证原 Handler 在关闭时仍能查到 session
            super.afterConnectionClosed(session, status);
        } finally {
            registry.unregister(session);
        }
    }
}
