package cn.callfans.admin.websocket.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 按 userId 路由的在线会话管理器。
 * <p>
 * 为什么要替代旧的 CopyOnWriteArrayList<WebSocketSession>：
 * <ul>
 *   <li>旧实现是扁平列表，只支持「全体广播」/「按 projectId 过滤遍历」，做不到
 *       「向某个 userId 的所有连接定向推送」，这是实时通知体系的必要能力；</li>
 *   <li>旧实现多个 Handler 各自维护 sessions 列表，代码重复、清理逻辑分散、
 *       难以统一监控在线人数；</li>
 *   <li>本实现统一维护 userId ↔ Set<Session> 的双向映射（sessionId ↔ userId），
 *       Handler 的 afterConnectionClosed 只需调用 remove(sessionId) 即可一键清理。</li>
 * </ul>
 * <p>
 * 多实例演进留口子：
 *   当前是单机内存 Map；未来要部署多实例时，本类的 byUser/sessionToUser 替换成
 *   「Redis Hash + 一致性 Hash」即可，所有外层代码不变（接口方法签名不换）。
 */
@Component
public class UserSessionManager {

    private static final Logger log = LoggerFactory.getLogger(UserSessionManager.class);

    /** userId 字符串 → 该用户的所有 session 集合（支持多标签页 / 多端） */
    private final ConcurrentHashMap<String, Set<WebSocketSession>> byUser = new ConcurrentHashMap<>();

    /** sessionId → userId：用于断开时快速定位用户 */
    private final ConcurrentHashMap<String, String> sessionToUser = new ConcurrentHashMap<>();

    // ============================================================================
    // 核心增删查
    // ============================================================================

    /**
     * 注册新会话（鉴权通过后调）。
     *
     * @param userId  用户 id（String，和 SystemNotify.notifyUser 对齐）
     * @param session WebSocket session
     */
    public void add(String userId, WebSocketSession session) {
        if (userId == null || session == null) return;
        byUser.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
        sessionToUser.put(session.getId(), userId);
        log.debug("Session 添加: userId={}, sessionId={}, 当前在线用户数={}",
                userId, session.getId(), byUser.size());
    }

    /**
     * 清理会话（afterConnectionClosed 中调用）。
     *
     * @param session 要移除的 session
     */
    public void remove(WebSocketSession session) {
        if (session == null) return;
        String userId = sessionToUser.remove(session.getId());
        if (userId == null) return;
        Set<WebSocketSession> set = byUser.get(userId);
        if (set != null) {
            set.remove(session);
            if (set.isEmpty()) byUser.remove(userId);
        }
        log.debug("Session 移除: userId={}, sessionId={}, 当前在线用户数={}",
                userId, session.getId(), byUser.size());
    }

    /**
     * 取某用户的所有在线 session；没有返回空集。
     */
    public Set<WebSocketSession> byUser(String userId) {
        if (userId == null) return Collections.emptySet();
        Set<WebSocketSession> set = byUser.get(userId);
        return set == null ? Collections.emptySet() : Collections.unmodifiableSet(set);
    }

    /**
     * 通过 session 反查所属 userId（断开清理、DeliveryGuarantor 场景用）。
     */
    public String resolveUser(WebSocketSession session) {
        if (session == null) return null;
        return sessionToUser.get(session.getId());
    }

    /**
     * 判断某用户当前是否在线（至少有 1 个 open session）。
     */
    public boolean isOnline(String userId) {
        if (userId == null) return false;
        Set<WebSocketSession> set = byUser.get(userId);
        if (set == null || set.isEmpty()) return false;
        for (WebSocketSession s : set) {
            if (s.isOpen()) return true;
        }
        return false;
    }

    // ============================================================================
    // 兼容旧「全局广播」行为（用于 jobTask / event 等 5 个 Handler 的 projectId 广播）
    // ============================================================================

    /**
     * 返回当前所有在线 session（去重）。
     * 注意：返回的是快照集合，遍历时若有 add/remove 不会抛 CME，但可能看不到最新。
     * 用于旧 Handler 的「projectId 匹配后再 send」这种遍历广播。
     */
    public Collection<WebSocketSession> allSessions() {
        List<WebSocketSession> all = new ArrayList<>(byUser.size() * 2);
        byUser.values().forEach(all::addAll);
        return all;
    }

    /**
     * 按 predicate 过滤所有 session，返回匹配集合。
     * 用法示例（按 projectId 广播）：
     * <pre>
     *   Set<WebSocketSession> target = userSessionManager.filter(s ->
     *       projectId.equals(parsePathParams(s.getUri().getPath()).get("projectId"))
     *   );
     *   target.forEach(session -> sendEventData(session, projectId));
     * </pre>
     */
    public Set<WebSocketSession> filter(Predicate<WebSocketSession> predicate) {
        return allSessions().stream()
                .filter(s -> s != null && s.isOpen() && predicate.test(s))
                .collect(Collectors.toSet());
    }

    // ============================================================================
    // 监控/诊断方法
    // ============================================================================

    /** 当前在线用户数（去重后的独立 userId 数） */
    public int onlineUserCount() { return byUser.size(); }

    /** 当前所有连接 session 总数（一个用户多个标签页 = 多个） */
    public int onlineSessionCount() { return sessionToUser.size(); }

    /** 日志快照（用于告警/健康检查） */
    public String summary() {
        return "online_users=" + onlineUserCount() + ", sessions=" + onlineSessionCount();
    }
}
