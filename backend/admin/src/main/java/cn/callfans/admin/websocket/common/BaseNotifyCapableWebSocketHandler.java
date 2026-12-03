package cn.callfans.admin.websocket.common;

import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import cn.callfans.framework.websocket.WsAuthService;
import cn.hutool.core.collection.CollUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONReader;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/**
 * 面向实时通知体系的 WebSocket Handler 抽象基类。
 * <p>
 * <b>设计目标：对修改关闭，对扩展开放（开闭原则）</b>
 * <p>
 * 本基类把 5 个业务 Handler 中 100% 重复的横切能力收敛到一处，业务 Handler
 * 只需实现少数抽象/钩子方法，不得复制基类逻辑：
 * <ul>
 *   <li>【鉴权】首条消息 {type:"auth", token} 状态机 + 10s 超时关闭；过渡期兼容 bucket（可配置）；</li>
 *   <li>【ACK】{@code {type:"ack", msgId}} → DeliveryGuarantor.onAck；</li>
 *   <li>【PING/PONG】{@code {type:"ping"}} → {@code {type:"pong"}}；</li>
 *   <li>【REFRESH】{@code {type:"refresh"}} → 回调子类 {@link #onRefresh(WebSocketSession, Map, String)}；</li>
 *   <li>【首次鉴权后】自动 pullUndeliveredAndPush 补偿 + 调 {@link #onAuthenticated(WebSocketSession, Map, String)}；</li>
 *   <li>【清理】afterConnectionClosed 统一清 UserSessionManager / DeliveryGuarantor / 兼容 bucket / 超时定时器；</li>
 *   <li>【常用工具】{@link #parsePathParams(String)}、{@link #resolveLocale(WebSocketSession)}、
 *       {@link #sendJson(WebSocketSession, Object)}、{@link #broadcastByPredicate(java.util.function.Predicate, java.util.function.BiConsumer)}。</li>
 * </ul>
 * <p>
 * 子类最少只需实现以下 3 个方法即可跑通流程：
 * <pre>
 *   public abstract String handlerName();                           // 用于日志，例如 "dispatch-event"
 *   protected abstract boolean checkPathParams(Map<String,String> pathParams, WebSocketSession session); // 校验 path 变量，失败调 sendError
 *   protected abstract void onAuthenticated(WebSocketSession session, Map<String,String> pathParams, String userId); // 鉴权通过后首次推业务数据
 *   protected void onRefresh(WebSocketSession s, Map<String,String> p, String userId) { /* 默认重新调用 onAuthenticated * / }
 * </pre>
 * <p>
 * 阿里巴巴规范：单个方法控制在 60 行以内；异常必须有日志；禁止魔法值；线程池要有命名线程工厂。
 */
public abstract class BaseNotifyCapableWebSocketHandler extends TextWebSocketHandler {

    // ==================== 常量（阿里巴巴规范：禁止魔法值）================================

    /** 鉴权超时 10s：未收到 auth 消息就 POLICY_VIOLATION 关闭 */
    protected static final long AUTH_TIMEOUT_MS = 10_000L;

    /** 鉴权成功后补偿推送的单次最大条数（避免撑爆 WS 缓冲区） */
    protected static final int DEFAULT_UNDELIVERED_LIMIT = 200;

    /** ACK / PING / REFRESH / READ 等标准消息类型 */
    protected static final String MSG_TYPE_AUTH = "auth";
    protected static final String MSG_TYPE_ACK = "ack";
    protected static final String MSG_TYPE_PING = "ping";
    protected static final String MSG_TYPE_PONG = "pong";
    protected static final String MSG_TYPE_REFRESH = "refresh";
    /** 标记单条消息已读：{"type":"read","msgId":"<notifyId>"} */
    protected static final String MSG_TYPE_READ = "read";
    /** 标记全部未读消息已读：{"type":"read_all"} */
    protected static final String MSG_TYPE_READ_ALL = "read_all";
    /** 一键清除（删除该用户全部消息）：{"type":"clear"} */
    protected static final String MSG_TYPE_CLEAR = "clear";

    /** session attribute 中存储的 path 参数 key */
    protected static final String ATTR_PATH_PARAMS = "path_params";
    protected static final String ATTR_USER_ID = "user_id";
    protected static final String ATTR_LANG = "lang";

    /**
     * session attribute：当前连接所属端点名（取值 = {@link #handlerName()}）。
     * <p>用于多端点共用同一个 {@link UserSessionManager} 时的会话隔离：
     * 每个 Handler 的广播只发给自己的会话，Redis 路由也只推给目标端点的会话。</p>
     */
    public static final String ATTR_ENDPOINT = "ws_endpoint";

    private static final String PATH_LANG = "lang";
    private static final String PATH_PROJECT_ID = "projectId";
    private static final String QUERY_PARAM_LANG = PATH_LANG;

    // ==================== 注入 =====================================================================

    @Resource protected WsAuthService wsAuthService;
    @Resource protected UserSessionManager userSessionManager;
    @Resource protected DeliveryGuarantor deliveryGuarantor;
    @Resource protected ISystemNotifyService systemNotifyService;

    // ==================== 配置开关（过渡期兼容：未鉴权 session 是否仍可接收 projectId 广播）==================

    /**
     * 鉴权兼容模式：true = 未收到 auth 的 session 仍加入「兼容 bucket」，
     *                         可接收按 projectId 条件广播（避免老前端升级窗口内收不到消息）；
     *                false = 未鉴权 session 在 10s 后强制关闭，不能接收任何广播。
     * 建议部署后 3 天内改成 false，再关闭兼容。
     */
    @Value("${callfans.ws.auth.compat.enabled:true}")
    protected boolean authCompatEnabled;

    /**
     * 当前端点是否允许上面的兼容模式。默认 true（保持历史端点行为）。
     * 新端点应覆盖为 false：未鉴权 session 不进入兼容 bucket、不发业务消息、超时强制关闭。
     */
    protected boolean authCompatSupported() {
        return true;
    }

    /** 实际生效的兼容模式：全局开关 + 端点声明 */
    private boolean compatEnabled() {
        return authCompatEnabled && authCompatSupported();
    }

    // ==================== 内部状态 =================================================================

    /** 各子类共用的命名线程池（只跑 auth 超时定时，单个线程足够） */
    private static final ScheduledExecutorService AUTH_SCHEDULER;
    static {
        AUTH_SCHEDULER = Executors.newScheduledThreadPool(1, r -> {
            Thread t = new Thread(r, "ws-auth-timeout");
            t.setDaemon(true);
            return t;
        });
    }

    /** sessionId → 鉴权状态（已鉴权的 userId + 超时任务 future + pathParams） */
    private final Map<String, AuthState> authStates = new ConcurrentHashMap<>();

    /** 兼容 bucket：未鉴权 session（仅当 authCompatEnabled=true 时使用） */
    private final Set<WebSocketSession> compatBucket = ConcurrentHashMap.newKeySet();

    // ==================== 子类要实现的抽象方法（扩展点）==========================================

    /**
     * 用于日志区分 handler 类型，子类返回业务语义名，如 "dispatch-event" / "job-task" / "water-level" 等。
     */
    protected abstract String handlerName();

    /**
     * 校验 URL path 参数。子类可在这里判断 projectId 等字段是否存在，
     * 不合法时自行调用 {@link #sendError(WebSocketSession, String)} 并返回 false。
     * <p>
     * 调用时机：afterConnectionEstablished 早期（未鉴权前）。
     *
     * @return true = 通过；false = 非法，基类将中止后续流程（无需子类主动 close）
     */
    protected abstract boolean checkPathParams(Map<String, String> pathParams, WebSocketSession session);

    /**
     * 【扩展点】鉴权通过后的回调：子类在这里推送首次业务数据（比如 sendEventData）。
     * <p>
     * 调用时机：
     *   ① 收到 auth 消息且 verifyAndGetUserId 返回非空（或 compat 模式永远不会触发，因为 compat session 不鉴权）
     *   ② pullUndeliveredAndPush 已执行（补偿消息已在业务首帧之前推给客户端，避免首帧顺序问题）
     *
     * @param userId 已鉴权的 userId（字符串，和 notifyUser/LoginUser.userId 对齐）
     */
    protected abstract void onAuthenticated(WebSocketSession session,
                                            Map<String, String> pathParams,
                                            String userId);

    /**
     * 【扩展点】前端发送 {type:"refresh"} 时的回调。
     * 默认重新调用 onAuthenticated（大部分场景够用）；
     * 子类如果刷新成本比首次低可以覆盖（比如 refresh 只查增量）。
     */
    protected void onRefresh(WebSocketSession session, Map<String, String> pathParams, String userId) {
        onAuthenticated(session, pathParams, userId);
    }

    /**
     * 【扩展点】鉴权成功后是否由基类补偿推送 {@code SystemNotify}（站内消息）。
     * <p>只有承载站内消息的端点（{@code /ws/notify}）需要，返回 true；
     * 角标等其它端点必须返回 false，否则会收到与自身协议无关的裸 {@code SystemNotify} 帧。</p>
     * <p>默认 false：新增端点默认不被污染，需要补偿的端点显式开启。</p>
     */
    protected boolean replaysSystemNotify() {
        return false;
    }

    /** 当前会话是否属于本 Handler 的端点（未打标的会话视为不属于，避免串台） */
    protected final boolean isOwnEndpoint(WebSocketSession session) {
        return session != null && handlerName().equals(session.getAttributes().get(ATTR_ENDPOINT));
    }

    // ==================== 生命周期：建立连接 =====================================================

    @Override
    public final void afterConnectionEstablished(WebSocketSession session) {
        String path = safePath(session);
        Map<String, String> pathParams = parsePathParams(path);
        session.getAttributes().put(ATTR_ENDPOINT, handlerName());
        session.getAttributes().put(ATTR_PATH_PARAMS, pathParams);
        Object langAttr = session.getAttributes().get(PATH_LANG);
        if (langAttr == null && pathParams.get(PATH_LANG) != null) {
            session.getAttributes().put(PATH_LANG, pathParams.get(PATH_LANG));
        }

        log().info("{} WS 连接, sessionId={}, path={}", handlerName(), session.getId(), path);

        if (!checkPathParams(pathParams, session)) {
            // checkPathParams 内部已经调用 sendError，这里清掉 authState/compat 直接返回
            return;
        }

        // 注册鉴权状态（未认证）+ 超时关闭任务
        AuthState state = new AuthState();
        state.pathParams = pathParams;
        state.session = session;
        state.authTimeoutFuture = AUTH_SCHEDULER.schedule(() -> closeIfUnauthenticated(session.getId()),
                AUTH_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        authStates.put(session.getId(), state);

        // 兼容 bucket：过渡期可选加入
        if (compatEnabled()) {
            compatBucket.add(session);
        }
    }

    // ==================== 生命周期：收到消息 =====================================================

    @Override
    protected final void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JSONObject json;
        String type;
        try {
            json = JSON.parseObject(message.getPayload(), JSONReader.Feature.SupportSmartMatch);
            type = json.getString("type");
        } catch (Exception e) {
            sendJson(session, Map.of("type", "error", "reason", "invalid_json"));
            log().warn("{} WS 收到非 JSON 消息, sessionId={}", handlerName(), session.getId(), e);
            return;
        }
        if (type == null || type.isEmpty()) {
            sendJson(session, Map.of("type", "error", "reason", "missing_type"));
            return;
        }

        AuthState state = authStates.get(session.getId());
        if (state == null) {
            // checkPathParams 已经拒绝或已关闭
            return;
        }

        // 1) 未鉴权状态：只允许 auth 消息
        if (!state.authenticated) {
            if (MSG_TYPE_AUTH.equals(type)) {
                handleAuth(session, state, json);
            } else {
                // 未鉴权发别的消息：兼容模式下忽略，严格模式下直接报错并关闭
                if (compatEnabled()) {
                    log().debug("{} WS 未鉴权非 auth 消息忽略, type={}, sessionId={}", handlerName(), type, session.getId());
                } else {
                    sendJson(session, Map.of("type", "error", "reason", "auth_required"));
                    closeWith(session, CloseStatus.POLICY_VIOLATION, "auth_required");
                }
            }
            return;
        }

        // 2) 已鉴权状态：标准消息 + 子类扩展
        switch (type) {
            case MSG_TYPE_ACK:
                deliveryGuarantor.onAck(state.userId, json.getString("msgId"));
                break;
            case MSG_TYPE_PING:
                onPing(session, state.pathParams, state.userId, json);
                break;
            case MSG_TYPE_REFRESH:
                onRefresh(session, state.pathParams, state.userId);
                break;
            case MSG_TYPE_READ:
                handleRead(session, state.userId, json.getString("msgId"));
                break;
            case MSG_TYPE_READ_ALL:
                handleReadAll(session, state.userId);
                break;
            case MSG_TYPE_CLEAR:
                handleClear(session, state.userId);
                break;
            case MSG_TYPE_AUTH:
                // 重复 auth：忽略（保持现状）
                break;
            default:
                // 交给子类扩展
                handleBusinessMessage(session, state.pathParams, state.userId, type, json);
        }
    }

    /**
     * 【扩展点】收到 {@code ping}。
     * <p>默认原样回 {@code {"type":"pong"}}。子类可覆盖此方法，在保活帧里携带业务信息
     * （例如当前关注的设备范围），并把处理结果回显到 pong 帧中。</p>
     */
    protected void onPing(WebSocketSession session,
                          Map<String, String> pathParams,
                          String userId,
                          JSONObject payload) {
        sendJson(session, Map.of("type", MSG_TYPE_PONG));
    }

    /**
     * 【扩展点】子类额外的业务消息（非 auth / ack / ping / refresh）。
     * 默认不处理；子类如有自定义消息类型可覆盖此方法。
     */
    protected void handleBusinessMessage(WebSocketSession session,
                                         Map<String, String> pathParams,
                                         String userId,
                                         String type,
                                         JSONObject payload) {
        // no-op，默认忽略未知消息（避免 warn 刷屏，子类覆盖可加日志）
    }

    // ==================== 已读处理 ==================================================================

    /**
     * 标记单条消息已读。
     * <p>
     * 前端发送：{@code {"type":"read","msgId":"<notifyId>"}}
     * <p>
     * 服务端校验 notify_user = userId（防止越权），把 message_state 置为 READ，
     * 回 {@code {"type":"read_ok","msgId":"...","success":true/false}}。
     *
     * @param session 当前 session
     * @param userId  鉴权后的用户ID
     * @param msgId   消息幂等ID
     */
    protected void handleRead(WebSocketSession session, String userId, String msgId) {
        if (msgId == null || msgId.isEmpty()) {
            sendJson(session, Map.of("type", "read_ok", "success", false, "reason", "missing_msgId"));
            return;
        }
        boolean ok = systemNotifyService.markAsRead(userId, msgId);
        sendJson(session, Map.of("type", "read_ok", "msgId", msgId, "success", ok));
    }

    /**
     * 标记当前用户全部未读消息为已读。
     * <p>
     * 前端发送：{@code {"type":"read_all"}}
     * <p>
     * 回 {@code {"type":"read_all_ok","count":<条数>}}。
     *
     * @param session 当前 session
     * @param userId  鉴权后的用户ID
     */
    protected void handleReadAll(WebSocketSession session, String userId) {
        int count = systemNotifyService.markAllAsRead(userId);
        sendJson(session, Map.of("type", "read_all_ok", "count", count));
    }

    /**
     * 一键清除：物理删除当前用户全部通知消息（已读+未读）。
     * <p>
     * 前端发送：{@code {"type":"clear"}}
     * <p>
     * 回 {@code {"type":"clear_ok","count":<删除条数>}}。
     * 前端收到后清空本地消息列表。
     *
     * @param session 当前 session
     * @param userId  鉴权后的用户ID
     */
    protected void handleClear(WebSocketSession session, String userId) {
        int count = systemNotifyService.clearAll(userId);
        sendJson(session, Map.of("type", "clear_ok", "count", count));
    }

    // ==================== 生命周期：关闭连接 =====================================================

    @Override
    public final void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        AuthState state = authStates.remove(session.getId());
        String userId = state == null ? null : state.userId;
        if (state != null && state.authTimeoutFuture != null) {
            state.authTimeoutFuture.cancel(false);
        }
        if (authCompatEnabled) {
            compatBucket.remove(session);
        }
        if (userId != null) {
            userSessionManager.remove(session);
            deliveryGuarantor.onDisconnect(userId);
        }
        log().info("{} WS 断开, sessionId={}, userId={}, status={}",
                handlerName(), session.getId(), userId, status);
    }

    // ==================== 鉴权处理 ===================================================================

    private void handleAuth(WebSocketSession session, AuthState state, JSONObject json) {
        String token = json.getString("token");
        String userId = wsAuthService.verifyAndGetUserId(token);
        if (userId == null) {
            sendJson(session, Map.of("type", "auth_fail", "reason", "invalid_token"));
            closeWith(session, CloseStatus.POLICY_VIOLATION, "invalid_token");
            // 兼容 bucket 里也移除
            compatBucket.remove(session);
            return;
        }
        // 签权通过
        state.authenticated = true;
        state.userId = userId;
        session.getAttributes().put(ATTR_USER_ID, userId);
        if (state.authTimeoutFuture != null) state.authTimeoutFuture.cancel(false);

        // 兼容 bucket 里也移除（不再依赖 compat 广播，按 userId 定向更精准）
        compatBucket.remove(session);
        userSessionManager.add(userId, session);

        sendJson(session, Map.of("type", "auth_ok"));

        // 补偿推送最近站内消息：仅对承载 SystemNotify 的端点开启（/ws/notify）
        if (replaysSystemNotify()) {
            try {
                pullUndeliveredAndPush(userId, session);
            } catch (Exception e) {
                log().warn("{} WS 补偿推送异常，userId={}", handlerName(), userId, e);
                // 补偿失败不影响首帧推送
            }
        }

        // 子类回调：首次推送业务帧
        try {
            onAuthenticated(session, state.pathParams, userId);
        } catch (Exception e) {
            log().error("{} WS onAuthenticated 异常, userId={}, sessionId={}", handlerName(), userId, session.getId(), e);
        }
    }

    /**
     * 鉴权成功后补偿推送最近消息：拉 MySQL 最近 N 条（已读+未读，push_time DESC），
     * 反转后按时间升序逐条 sendJson 推给前端。
     * <p>复用基类 {@link #sendJson}（已封装 synchronized + 序列化 + IO 异常吞没），
     * 单条失败不中断；客户端靠 msgId 幂等去重。
     */
    private void pullUndeliveredAndPush(String userId, WebSocketSession session) {
        if (session == null || !session.isOpen()) return;
        List<SystemNotify> rows;
        try {
            rows = systemNotifyService.pullUndelivered(userId, DEFAULT_UNDELIVERED_LIMIT);
        } catch (Exception e) {
            log().warn("{} WS pullUndelivered 查询异常, userId={}", handlerName(), userId, e);
            return;
        }
        if (rows == null || rows.isEmpty()) return;
        // Service 按 DESC 返回（最新在前），反转后按时间升序推送，符合阅读顺序
        Collections.reverse(rows);
        for (SystemNotify notify : rows) {
            sendJson(session, notify);
        }
        log().info("{} WS 补偿推送最近消息: userId={}, count={}", handlerName(), userId, rows.size());
    }

    private void closeIfUnauthenticated(String sessionId) {
        AuthState state = authStates.get(sessionId);
        if (state == null || state.authenticated) {
            return;
        }
        // 未鉴权超时：先回一帧明确原因，再强制关闭，避免连接「静默挂着但收不到任何消息」
        log().warn("{} WS 鉴权超时关闭, sessionId={}", handlerName(), sessionId);
        authStates.remove(sessionId);
        compatBucket.removeIf(s -> s.getId().equals(sessionId));  // 按 sessionId 清兼容 bucket（兜底由 afterConnectionClosed）
        WebSocketSession session = state.session;
        if (session != null && session.isOpen()) {
            try {
                sendJson(session, Map.of("type", "error", "reason", "auth_timeout"));
            } finally {
                closeWith(session, CloseStatus.POLICY_VIOLATION, "auth_timeout");
            }
        }
    }

    // ==================== 提供给子类的工具方法（open/protected，不动 close）===================================

    /** 解析 path：子类可直接调 super.parsePathParams 或复用 */
    protected Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new LinkedHashMap<>();
        if (path == null) return params;
        String[] parts = path.split("/");
        if (parts.length >= 5) {
            params.put(PATH_PROJECT_ID, parts[parts.length - 1]);
            if (parts.length >= 6) {
                params.put(PATH_LANG, parts[parts.length - 2]);
            }
        }
        return params;
    }

    /** 解析 locale：路径 → query → Accept-Language 依次降级 */
    protected Locale resolveLocale(WebSocketSession session) {
        String lang = (String) session.getAttributes().get(PATH_LANG);
        if (lang != null && !lang.isEmpty()) {
            try { return Locale.forLanguageTag(lang); }
            catch (Exception e) { log().debug("解析路径lang失败, lang={}", lang, e); }
        }
        String query = session.getUri() != null ? session.getUri().getQuery() : null;
        if (query != null && !query.isEmpty()) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && QUERY_PARAM_LANG.equalsIgnoreCase(kv[0])) {
                    try { return Locale.forLanguageTag(kv[1]); }
                    catch (Exception e) { log().debug("解析查询参数lang失败, lang={}", kv[1], e); }
                }
            }
        }
        try {
            List<String> acceptLang = session.getHandshakeHeaders().get("Accept-Language");
            if (CollUtil.isNotEmpty(acceptLang)) {
                List<Locale> locales = Locale.LanguageRange.parse(acceptLang.get(0)).stream()
                        .map(range -> Locale.forLanguageTag(range.getRange()))
                        .toList();
                if (!locales.isEmpty()) return locales.get(0);
            }
        } catch (Exception e) {
            log().debug("解析Accept-Language失败, 使用默认locale", e);
        }
        return Locale.getDefault();
    }

    /** 线程安全发送 JSON 对象（synchronized 保证 session.write 串行化） */
    protected void sendJson(WebSocketSession session, Object payload) {
        if (session == null || !session.isOpen()) return;
        String json;
        try {
            json = JSONObject.toJSONString(payload);
        } catch (Exception e) {
            log().warn("{} WS sendJson 序列化失败", handlerName(), e);
            return;
        }
        synchronized (session) {
            if (!session.isOpen()) return;
            try {
                session.sendMessage(new TextMessage(json));
            } catch (IOException io) {
                log().warn("{} WS sendJson IO 异常, sessionId={}", handlerName(), session.getId(), io);
            }
        }
    }

    /** 发送错误消息 + 关闭连接（checkPathParams 失败时调用） */
    protected final void sendError(WebSocketSession session, String reason) {
        sendJson(session, Map.of("type", "error", "reason", reason));
        closeWith(session, CloseStatus.POLICY_VIOLATION, reason);
    }

    /**
     * 条件广播（替代 5 个 Handler 各自的「for sessions」遍历）。
     * <p>
     * 按优先级查找会话：<br>
     * 1) 已鉴权用户（UserSessionManager）→ 通过 matchSession 过滤；<br>
     * 2) 当 authCompatEnabled 时 → 兼容 bucket 再过滤；<br>
     * 两者都走 sender 回调（通常是 sendEventData / sendTaskData 之类的方法引用）。
     *
     * @param matchSession 会话是否匹配（比如 projectId 相等）
     * @param sender       怎么发（(session, extra)->{ sendEventData(session, projectId); }）
     * @param <T>          附加参数的类型（很多情况不需要，用 Void）
     */
    protected <T> void broadcastByPredicate(java.util.function.Predicate<WebSocketSession> matchSession,
                                            java.util.function.BiConsumer<WebSocketSession, T> sender,
                                            T extra) {
        // 已鉴权 + 属于本端点 + 命中
        for (WebSocketSession s : userSessionManager.allSessions()) {
            if (s.isOpen() && isOwnEndpoint(s) && matchSession.test(s)) {
                try { sender.accept(s, extra); }
                catch (Exception e) { onBroadcastSendError(s, e); }
            }
        }
        // 兼容 bucket（过渡期可能有老版本未鉴权 session 也要收广播）
        if (compatEnabled()) {
            for (WebSocketSession s : compatBucket) {
                if (s.isOpen() && isOwnEndpoint(s) && matchSession.test(s)) {
                    try { sender.accept(s, extra); }
                    catch (Exception e) { onBroadcastSendError(s, e); }
                }
            }
        }
    }

    /** 广播单条失败的默认日志，子类可覆盖（默认 warn 不抛，保证不影响剩余） */
    protected void onBroadcastSendError(WebSocketSession session, Exception e) {
        log().warn("{} WS 广播单条失败, sessionId={}", handlerName(), session == null ? null : session.getId(), e);
    }

    // ==================== 内部工具 =====================================================================

    /** 子类拿统一 logger：避免每个 Handler 各造一个（Handler 类名本身没意义，handlerName 更直观） */
    protected Logger log() {
        return Holder.LOG;
    }

    private void closeWith(WebSocketSession session, CloseStatus status, String reason) {
        try {
            if (session.isOpen()) session.close(status.withReason(reason.length() > 100 ? reason.substring(0, 100) : reason));
        } catch (IOException io) {
            log().warn("{} WS 关闭失败, sessionId={}", handlerName(), session.getId(), io);
        }
    }

    private static String safePath(WebSocketSession s) {
        try { return s.getUri() == null ? "" : s.getUri().getPath(); }
        catch (Exception e) { return ""; }
    }

    /** 静态日志实例（避免每个 Handler 类重复 LoggerFactory.getLogger），同时用 dispatch-event / job-task 前缀区分 */
    private static final class Holder {
        private static final Logger LOG = LoggerFactory.getLogger(BaseNotifyCapableWebSocketHandler.class);
    }

    /** 销毁时一次性关掉定时器（整个进程关闭时） */
    @PreDestroy
    static void shutdownGlobal() {
        AUTH_SCHEDULER.shutdownNow();
    }

    @PostConstruct
    protected void onBaseInit() {
        log().info("{} 基类初始化完成, authCompatEnabled={}", handlerName(), authCompatEnabled);
    }

    // ==================== 内部结构 =================================================================

    /**
     * 会话鉴权状态。
     * <p>阿里巴巴规范：多个字段紧密相关的局部数据应抽静态内部类，避免 Map 套 Object 强转。
     */
    static final class AuthState {
        boolean authenticated;
        String userId;
        Map<String, String> pathParams;
        ScheduledFuture<?> authTimeoutFuture;
        /** 超时关闭时需要拿到原始 session */
        WebSocketSession session;
    }
}
