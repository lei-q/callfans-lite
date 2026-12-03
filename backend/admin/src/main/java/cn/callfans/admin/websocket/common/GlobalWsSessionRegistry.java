package cn.callfans.admin.websocket.common;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

/**
 * 全局 WebSocket Session 注册表（独立于 BaseNotifyCapableWebSocketHandler，不依赖鉴权）。
 *
 * 由 {@link SessionRegistryWebSocketHandlerDecorator} 在连接建立/关闭时维护，
 * 供广播通知（{@link WsBroadcastController}）等"触达全部在线用户"的场景使用。
 */
@Component
public class GlobalWsSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(GlobalWsSessionRegistry.class);

    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();

    public void register(WebSocketSession session) {
        if (session != null && sessions.add(session)) {
            log.info("[WS-REG] + sessionId={} uri={} (online={})",
                    session.getId(), session.getUri(), sessions.size());
        }
    }

    public void unregister(WebSocketSession session) {
        if (session != null && sessions.remove(session)) {
            log.info("[WS-REG] - sessionId={} (online={})", session.getId(), sessions.size());
        }
    }

    public Collection<WebSocketSession> all() {
        return Collections.unmodifiableCollection(sessions);
    }

    public int count() {
        return sessions.size();
    }
}
