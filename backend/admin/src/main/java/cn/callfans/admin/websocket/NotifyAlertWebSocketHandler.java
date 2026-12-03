package cn.callfans.admin.websocket;

import cn.callfans.admin.ingest.event.NotifyAlertAckedEvent;
import cn.callfans.admin.ingest.resp.NotifyAlertAckResp;
import cn.callfans.admin.ingest.resp.NotifyAlertSummaryResp;
import cn.callfans.admin.ingest.service.NotifyAlertAckService;
import cn.callfans.admin.ingest.service.NotifyAlertDeviceBinder;
import cn.callfans.admin.ingest.service.NotifyAlertQueryService;
import cn.callfans.admin.ingest.service.ProjectDeviceResolver;
import cn.callfans.admin.websocket.common.BaseNotifyCapableWebSocketHandler;
import cn.callfans.ingest.server.event.AlertChangedEvent;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import com.alibaba.fastjson2.JSONObject;
import jakarta.annotation.Resource;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设备通知未读角标的实时推送端点。
 *
 * <p>端点：{@code /ws/notify-alert}、{@code /ws/notify-alert/{lang}}。
 * 不能叫 {@code /ws/notify/alert}：现有 {@code /ws/notify/{lang}} 会把 {@code alert} 当成 lang 抢走路由。</p>
 *
 * <p><b>与其它 WebSocket 端点保持一致（本类不自创协议）</b></p>
 * <ul>
 *   <li>鉴权：完全由基类驱动。建连后 10s 内发 {@code {"type":"auth","token":"<jwt 或 Bearer jwt>"}}，
 *       通过回 {@code auth_ok}，失败回 {@code auth_fail} 并关闭；</li>
 *   <li>心跳 / 刷新：基类 {@code ping → pong}、{@code refresh → 重发 snapshot}；</li>
 *   <li>wss：服务端不区分 ws/wss（TLS 由 nginx 终止），前端统一用
 *       {@code wss://<host>/ws/notify-alert/{lang}}，与 {@code /ws/notify} 完全一致；</li>
 *   <li>会话隔离：基类给 session 打上端点标记，广播与 Redis 路由都只命中本端点连接，
 *       不会收到 {@code /ws/notify} 的 {@code SystemNotify} 帧；</li>
 *   <li>不参与站内消息补偿：基类 {@code replaysSystemNotify()} 默认 false。</li>
 * </ul>
 *
 * <p><b>本端点不提供任何 HTTP 接口，全部能力都在这一条连接内完成</b>（前端无需轮询、无需自己决定刷新频率）：</p>
 * <table border="1">
 *   <caption>客户端 → 服务端</caption>
 *   <tr><th>type</th><th>载荷</th><th>服务端响应</th></tr>
 *   <tr><td>{@code auth}</td><td>{@code token}</td><td>{@code auth_ok} + 首帧 {@code snapshot}</td></tr>
 *   <tr><td>{@code sub}</td><td>{@code appId}（应用ID，<b>必填</b>）、{@code deviceIds[]}（平台设备ID字符串，空 = 全部设备）</td><td>{@code snapshot}；缺 {@code appId} 或应用不存在回 {@code error}</td></tr>
 *   <tr><td>{@code refresh}</td><td>—</td><td>{@code snapshot}（当前订阅范围）</td></tr>
 *   <tr><td>{@code alert_ack}</td><td>{@code scope=APP|DEVICE|ALL}、{@code deviceId}（平台设备ID字符串）、{@code ingestDeviceId}、{@code appPackage}、{@code projectId}</td><td>{@code ack_result}；同时向所有订阅者广播 {@code acked}</td></tr>
 *   <tr><td>{@code events}</td><td>{@code deviceId}（平台设备ID字符串）或 {@code ingestDeviceId}、{@code appPackage}、{@code limit}（默认 20，上限 100）</td><td>{@code events}</td></tr>
 *   <tr><td>{@code ping}</td><td>{@code appId}、{@code deviceIds[]}（均可选，提供即增量更新订阅）、{@code ts}</td><td>{@code pong}（回显生效后的订阅范围）</td></tr>
 * </table>
 * <p>注意：{@code ack} 是基类的「消息送达确认」，本端点的未读消除用 {@code alert_ack}，两者不可混用。</p>
 *
 * <p><b>设备 ID 约定</b>：帧里的 {@code deviceId} 一律是平台 {@code mobile_device.id}（bigint）的
 * <b>字符串</b>形式，前端直接原样使用，不要转 Number（19 位雪花会丢精度）。
 * {@code ingestDeviceId} 是采集端 App 自生成的 32 位 hex，只用于未绑定平台设备的兜底定位；
 * {@code bound=false} 表示该设备尚未上报平台设备 ID。</p>
 *
 * <p><b>服务端 → 客户端</b>：{@code auth_ok}/{@code auth_fail}、{@code snapshot}（全量覆盖）、
 * {@code alert}（增量 +delta）、{@code acked}（他人消除后归零）、{@code ack_result}、
 * {@code events}、{@code pong}、{@code error}。
 * 前端把所有帧当作「该行当前状态」直接覆盖即可，重复帧天然幂等。</p>
 *
 * <p>帧协议见 {@code docs/REQ-002-设备通知提醒与未读消除-设计与接口契约-v0.1.md} §7。</p>
 */
@Component
public class NotifyAlertWebSocketHandler extends BaseNotifyCapableWebSocketHandler {

    /** 客户端订阅范围变更：{"type":"sub","appId":123,"deviceIds":[...]}，appId 必填 */
    private static final String MSG_TYPE_SUB = "sub";

    /** 客户端消除未读：{"type":"alert_ack","scope":"APP","deviceId":"...","appPackage":"..."} */
    private static final String MSG_TYPE_ALERT_ACK = "alert_ack";

    /** 客户端查询角标明细：{"type":"events","deviceId":"...","appPackage":"...","limit":20} */
    private static final String MSG_TYPE_EVENTS = "events";

    /** 客户端拉取当前订阅范围内的未读消息列表：{"type":"messages","limit":100} */
    private static final String MSG_TYPE_MESSAGES = "messages";

    /**
     * 客户端标记已读：
     * <ul>
     *   <li>逐条：{"type":"message_ack","eventIds":["...", "..."]}</li>
     *   <li>全部：{"type":"message_ack","scope":"SUB"}</li>
     * </ul>
     */
    private static final String MSG_TYPE_MESSAGE_ACK = "message_ack";

    /** 服务端帧类型 */
    private static final String FRAME_SNAPSHOT = "snapshot";
    private static final String FRAME_ALERT = "alert";
    private static final String FRAME_ACKED = "acked";
    private static final String FRAME_ACK_RESULT = "ack_result";
    private static final String FRAME_EVENTS = "events";
    private static final String FRAME_MESSAGES = "messages";
    private static final String FRAME_MESSAGE_ACKED = "message_acked";
    private static final String FRAME_MESSAGE_ACK_RESULT = "message_ack_result";
    private static final String FRAME_ERROR = "error";

    private static final String FIELD_TYPE = "type";
    private static final String FIELD_REASON = "reason";
    /** 平台设备ID（{@code mobile_device.id}）的字符串形式，未绑定时为 null */
    private static final String FIELD_DEVICE_ID = "deviceId";
    /** 采集端设备ID（App 生成的 32 位 hex），仅作未绑定设备的兜底 */
    private static final String FIELD_INGEST_DEVICE_ID = "ingestDeviceId";
    private static final String FIELD_BOUND = "bound";
    private static final String FIELD_APP_PACKAGE = "appPackage";
    /** 应用ID：{@code social_application_management.id}，前端只认这个，包名由服务端反查 */
    private static final String FIELD_APP_ID = "appId";
    /** 关注的设备范围：平台设备ID字符串数组（可混入未绑定设备的采集端 hex） */
    private static final String FIELD_DEVICE_IDS = "deviceIds";
    private static final String FIELD_SCOPE = "scope";
    /** 待标记已读的消息 ID（rx_event.event_id） */
    private static final String FIELD_EVENT_IDS = "eventIds";

    private static final String HANDLER_NAME = "notify-alert";

    /** session attribute：本连接的订阅范围（Subscription） */
    private static final String ATTR_SUB = "notify_alert_sub";

    @Resource
    private NotifyAlertQueryService notifyAlertQueryService;

    @Resource
    private NotifyAlertAckService notifyAlertAckService;

    @Resource
    private ProjectDeviceResolver projectDeviceResolver;

    @Resource
    private NotifyAlertDeviceBinder notifyAlertDeviceBinder;

    @Resource
    private IApplicationManagementService applicationManagementService;

    @Override
    protected String handlerName() {
        return HANDLER_NAME;
    }

    /**
     * 本端点不走兼容模式：未鉴权连接不进入兼容 bucket、不发任何业务帧，
     * 收到非 auth 消息或超过 10s 未鉴权即回 error 帧并关闭。
     */
    @Override
    protected boolean authCompatSupported() {
        return false;
    }

    @Override
    protected boolean checkPathParams(Map<String, String> pathParams, WebSocketSession session) {
        return true;
    }

    /** 本端点没有 projectId，只有可选的 lang 段 */
    @Override
    protected Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new LinkedHashMap<>();
        if (path == null) {
            return params;
        }
        String[] parts = path.split("/");
        if (parts.length >= 4 && !parts[parts.length - 1].isEmpty()) {
            params.put(ATTR_LANG, parts[parts.length - 1]);
        }
        return params;
    }

    /** 鉴权通过（与 /ws/notify 同一套流程）：默认订阅全部，立即回一帧 snapshot */
    @Override
    protected void onAuthenticated(WebSocketSession session, Map<String, String> pathParams, String userId) {
        session.getAttributes().put(ATTR_SUB, new Subscription());
        log().info("{} WS 鉴权成功，已订阅全部, userId={}, sessionId={}", HANDLER_NAME, userId, session.getId());
        sendSnapshot(session);
    }

    /**
     * 前端发 {@code {"type":"refresh"}}：只重发当前订阅范围的快照，不能重置 sub，
     * 否则前端设置的过滤条件会被冲掉。
     */
    @Override
    protected void onRefresh(WebSocketSession session, Map<String, String> pathParams, String userId) {
        Subscription sub = subscription(session);
        if (sub != null) {
            notifyAlertDeviceBinder.bindByPlatformDeviceIds(sub.deviceIds);
        }
        sendSnapshot(session);
        sendMessages(session, null);
    }

    /** 分发本端点的业务消息：sub / alert_ack / events，其余交回基类 */
    @Override
    protected void handleBusinessMessage(WebSocketSession session, Map<String, String> pathParams,
                                         String userId, String type, JSONObject payload) {
        if (MSG_TYPE_SUB.equals(type)) {
            handleSub(session, payload);
        } else if (MSG_TYPE_ALERT_ACK.equals(type)) {
            handleAlertAck(session, userId, payload);
        } else if (MSG_TYPE_EVENTS.equals(type)) {
            handleEvents(session, payload);
        } else if (MSG_TYPE_MESSAGES.equals(type)) {
            sendMessages(session, payload.getInteger("limit"));
        } else if (MSG_TYPE_MESSAGE_ACK.equals(type)) {
            handleMessageAck(session, userId, payload);
        } else {
            super.handleBusinessMessage(session, pathParams, userId, type, payload);
        }
    }

    /**
     * 处理 {"type":"sub","appId":123,"deviceIds":[...]}，可重复发送以变更范围。
     * <p>{@code appId} 必填：前端只知道应用在平台里的 ID（{@code social_application_management.id}），
     * 包名由服务端反查后用于过滤。缺参或应用不存在时回 {@code error} 帧且不改变现有订阅。</p>
     */
    private void handleSub(WebSocketSession session, JSONObject payload) {
        Long appId;
        try {
            appId = payload.getLong(FIELD_APP_ID);
        } catch (RuntimeException e) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON, "appId 必须是数字（应用ID）"));
            return;
        }
        if (appId == null) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON, "sub 需要 appId（应用ID）"));
            return;
        }
        String appPackage = resolveAppPackage(appId);
        if (appPackage == null) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON,
                    "应用不存在或未配置包名，appId=" + appId));
            return;
        }
        Subscription sub = new Subscription();
        sub.appId = appId;
        sub.appPackage = appPackage;
        sub.deviceIds.addAll(stringList(payload, FIELD_DEVICE_IDS));
        session.getAttributes().put(ATTR_SUB, sub);
        // 老版本采集 App 不上报平台设备 ID，这里按设备 IP 兜底补绑；
        // 否则按平台 ID 过滤时一条都匹配不到，表现为 sub 之后收不到任何弹窗
        int bound = notifyAlertDeviceBinder.bindByPlatformDeviceIds(sub.deviceIds);
        log().info("{} sub 生效 appId={} appPackage={} deviceIds={} 自动补绑={}",
                HANDLER_NAME, appId, appPackage, sub.deviceIds, bound);
        sendSnapshot(session);
        sendMessages(session, null);
    }

    /** 应用ID → 包名；应用不存在或包名为空返回 null */
    private String resolveAppPackage(Long appId) {
        ApplicationManagement app = applicationManagementService.getById(appId);
        if (app == null || !StringUtils.hasText(app.getPackageName())) {
            return null;
        }
        return app.getPackageName().trim();
    }

    /**
     * 保活 ping 允许携带设备/应用信息：{@code {"type":"ping","appId":123,"deviceIds":[...],"ts":...}}。
     * <p>语义是「增量更新订阅」：提供了哪个字段就更新哪个，没提供的保持原值；不会顺带推送 {@code snapshot}。
     * pong 回显生效后的订阅范围，前端据此对齐。参数非法时回 {@code error} 帧，订阅保持不变。</p>
     */
    @Override
    protected void onPing(WebSocketSession session, Map<String, String> pathParams,
                          String userId, JSONObject payload) {
        Subscription sub = subscription(session);
        if (sub == null) {
            sub = new Subscription();
            session.getAttributes().put(ATTR_SUB, sub);
        }
        Long appId;
        try {
            appId = payload.getLong(FIELD_APP_ID);
        } catch (RuntimeException e) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON, "appId 必须是数字（应用ID）"));
            appId = null;
        }
        if (appId != null) {
            String appPackage = resolveAppPackage(appId);
            if (appPackage == null) {
                sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON,
                        "应用不存在或未配置包名，appId=" + appId));
            } else {
                sub.appId = appId;
                sub.appPackage = appPackage;
            }
        }
        List<String> deviceIds = stringList(payload, FIELD_DEVICE_IDS);
        if (!deviceIds.isEmpty()) {
            sub.deviceIds.clear();
            sub.deviceIds.addAll(deviceIds);
        }
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, MSG_TYPE_PONG);
        frame.put("ts", payload.getLong("ts"));
        frame.put(FIELD_APP_ID, sub.appId == null ? null : String.valueOf(sub.appId));
        frame.put(FIELD_APP_PACKAGE, sub.appPackage);
        frame.put(FIELD_DEVICE_IDS, new ArrayList<>(sub.deviceIds));
        sendJson(session, frame);
    }

    /**
     * 消除未读：APP / DEVICE / ALL 三档。
     * <p>操作人取当前连接的 userId；消除成功后各档都会发布 {@code NotifyAlertAckedEvent}，
     * 由 {@link #onAcked} 向所有订阅者（含自己）广播 {@code acked} 帧，这里再回一帧 {@code ack_result}
     * 携带本次消除数量。</p>
     */
    private void handleAlertAck(WebSocketSession session, String userId, JSONObject payload) {
        String scope = payload.getString("scope");
        NotifyAlertAckResp result;
        try {
            result = ack(scope,
                    parsePlatformDeviceId(payload.getString(FIELD_DEVICE_ID)),
                    payload.getString(FIELD_INGEST_DEVICE_ID),
                    payload.getString(FIELD_APP_PACKAGE),
                    payload.getLong("projectId"),
                    userId);
        } catch (IllegalArgumentException e) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON, e.getMessage()));
            return;
        }
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_ACK_RESULT);
        frame.put("scope", scope == null ? "" : scope.trim().toUpperCase());
        frame.put("cleared", result.getCleared());
        frame.put("affected", result.getAffected());
        sendJson(session, frame);
    }

    /**
     * 角标明细：某设备某应用最近的事件。
     * <p>设备定位优先用平台 {@code deviceId}；未绑定平台设备时用 {@code ingestDeviceId} 兜底。</p>
     */
    private void handleEvents(WebSocketSession session, JSONObject payload) {
        Long platformDeviceId = parsePlatformDeviceId(payload.getString(FIELD_DEVICE_ID));
        String ingestDeviceId = payload.getString(FIELD_INGEST_DEVICE_ID);
        String appPackage = payload.getString(FIELD_APP_PACKAGE);
        if (platformDeviceId == null && !StringUtils.hasText(ingestDeviceId)) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON,
                    "events 需要 deviceId（平台设备ID）或 ingestDeviceId"));
            return;
        }
        if (!StringUtils.hasText(appPackage)) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON, "events 需要 appPackage"));
            return;
        }
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_EVENTS);
        frame.put(FIELD_DEVICE_ID, platformDeviceId == null ? null : String.valueOf(platformDeviceId));
        frame.put(FIELD_INGEST_DEVICE_ID, ingestDeviceId);
        frame.put(FIELD_APP_PACKAGE, appPackage);
        frame.put("events", notifyAlertQueryService.recentEvents(
                platformDeviceId, ingestDeviceId, appPackage, payload.getInteger("limit")));
        sendJson(session, frame);
    }

    /**
     * 推送当前订阅范围内的全部未读消息（逐条带 {@code eventId}，前端可直接用 {@code message_ack} 标记已读）。
     * <p>订阅范围：设备取 {@code sub.deviceIds}（空 = 全部设备），应用取 {@code sub.appPackage}。
     * {@code total} 是完整未读数，{@code messages} 最多返回 {@code limit} 条（默认 100、上限 200）。</p>
     */
    private void sendMessages(WebSocketSession session, Integer limit) {
        Subscription sub = subscription(session);
        Map<String, Object> body = notifyAlertQueryService.unreadMessages(
                sub == null ? null : sub.deviceIds,
                sub == null ? null : sub.appPackage,
                limit);
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_MESSAGES);
        frame.put(FIELD_APP_ID, sub == null || sub.appId == null ? null : String.valueOf(sub.appId));
        frame.put(FIELD_APP_PACKAGE, sub == null ? null : sub.appPackage);
        frame.putAll(body);
        sendJson(session, frame);
    }

    /**
     * 标记已读：{@code eventIds[]} 逐条，或 {@code scope=SUB} 当前订阅范围全部。
     * <p>回 {@code message_ack_result}（本次消除条数），并向订阅同一应用的其它连接广播
     * {@code message_acked}（{@code all=true} 表示整批已读，前端直接清空列表）。</p>
     */
    private void handleMessageAck(WebSocketSession session, String userId, JSONObject payload) {
        Subscription sub = subscription(session);
        String scope = payload.getString(FIELD_SCOPE);
        if (StringUtils.hasText(scope) && NotifyAlertAckService.SCOPE_SUB.equalsIgnoreCase(scope.trim())) {
            String appPackage = StringUtils.hasText(payload.getString(FIELD_APP_PACKAGE))
                    ? payload.getString(FIELD_APP_PACKAGE).trim()
                    : (sub == null ? null : sub.appPackage);
            List<String> ingestDeviceIds = sub == null
                    ? List.of()
                    : notifyAlertQueryService.resolveIngestDeviceIds(sub.deviceIds);
            NotifyAlertAckResp result = notifyAlertAckService.ackAllMessages(ingestDeviceIds, appPackage, userId);
            sendMessageAckResult(session, NotifyAlertAckService.SCOPE_SUB, List.of(), result);
            broadcastMessageAcked(appPackage, true, List.of(), result, userId);
            return;
        }

        List<String> eventIds = stringList(payload, FIELD_EVENT_IDS);
        if (eventIds.isEmpty()) {
            sendJson(session, Map.of(FIELD_TYPE, FRAME_ERROR, FIELD_REASON,
                    "message_ack 需要 eventIds（消息ID数组）或 scope=SUB（当前订阅范围全部已读）"));
            return;
        }
        NotifyAlertAckResp result = notifyAlertAckService.ackMessages(eventIds, userId);
        sendMessageAckResult(session, NotifyAlertAckService.SCOPE_MESSAGE, eventIds, result);
        broadcastMessageAcked(sub == null ? null : sub.appPackage, false, eventIds, result, userId);
    }

    private void sendMessageAckResult(WebSocketSession session, String scope, List<String> eventIds,
                                      NotifyAlertAckResp result) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_MESSAGE_ACK_RESULT);
        frame.put(FIELD_SCOPE, scope);
        frame.put(FIELD_EVENT_IDS, eventIds);
        frame.put("cleared", result.getCleared());
        frame.put("affected", result.getAffected());
        sendJson(session, frame);
    }

    /** 同一应用的其它连接同步「这些消息已读」，避免多开标签页时列表残留 */
    private void broadcastMessageAcked(String appPackage, boolean all, List<String> eventIds,
                                       NotifyAlertAckResp result, String operator) {
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_MESSAGE_ACKED);
        frame.put(FIELD_APP_PACKAGE, appPackage);
        frame.put("all", all);
        frame.put(FIELD_EVENT_IDS, all ? List.of() : eventIds);
        frame.put("cleared", result.getCleared());
        frame.put("affected", result.getAffected());
        frame.put("operator", operator);
        broadcastByPredicate(
                s -> {
                    Subscription s2 = subscription(s);
                    return s2 != null && (s2.appPackage == null || s2.appPackage.equals(appPackage));
                },
                (s, f) -> sendJson(s, f),
                frame);
    }

    /** 按 scope 分发到对应的消除方法，参数不合法抛 {@link IllegalArgumentException} */
    private NotifyAlertAckResp ack(String scope, Long platformDeviceId, String ingestDeviceId,
                                   String appPackage, Long projectId, String operator) {
        String normalized = scope == null ? "" : scope.trim().toUpperCase();
        if (NotifyAlertAckService.SCOPE_APP.equals(normalized)) {
            if (platformDeviceId == null && !StringUtils.hasText(ingestDeviceId)) {
                throw new IllegalArgumentException("scope=APP 需要 deviceId（平台设备ID）或 ingestDeviceId");
            }
            if (!StringUtils.hasText(appPackage)) {
                throw new IllegalArgumentException("scope=APP 需要 appPackage");
            }
            return notifyAlertAckService.ackApp(platformDeviceId, ingestDeviceId, appPackage, operator);
        }
        if (NotifyAlertAckService.SCOPE_DEVICE.equals(normalized)) {
            if (platformDeviceId == null && !StringUtils.hasText(ingestDeviceId)) {
                throw new IllegalArgumentException("scope=DEVICE 需要 deviceId（平台设备ID）或 ingestDeviceId");
            }
            return notifyAlertAckService.ackDevice(platformDeviceId, ingestDeviceId, operator);
        }
        if (NotifyAlertAckService.SCOPE_ALL.equals(normalized)) {
            if (projectId == null) {
                throw new IllegalArgumentException("scope=ALL 需要 projectId");
            }
            return notifyAlertAckService.ackByPlatformDeviceIds(
                    projectDeviceResolver.resolveDeviceIds(projectId), operator);
        }
        throw new IllegalArgumentException("scope 非法，可选 APP / DEVICE / ALL");
    }

    /** 前端只认平台 bigint 设备 ID；这里按字符串解析，避免 JS Number 精度问题，非法值直接报错 */
    private static Long parsePlatformDeviceId(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("deviceId 必须是平台设备ID（bigint 字符串）");
        }
    }

    /** 新消息到达：推 alert 帧（仅本端点 + 订阅范围内的会话） */
    @EventListener
    public void onAlertChanged(AlertChangedEvent event) {
        Long platformDeviceId = event.getPlatformDeviceId();
        if (platformDeviceId == null) {
            // 未绑定：用事件来源 IP 兜底识别平台设备，成功则本帧直接按平台设备推送
            platformDeviceId = notifyAlertDeviceBinder.resolveByIp(event.getDeviceId(), event.getDeviceIp());
        }
        String deviceId = platformDeviceId == null ? null : String.valueOf(platformDeviceId);
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_ALERT);
        frame.put(FIELD_DEVICE_ID, deviceId);
        frame.put(FIELD_INGEST_DEVICE_ID, platformDeviceId == null ? event.getDeviceId() : null);
        frame.put(FIELD_BOUND, platformDeviceId != null);
        frame.put("deviceIp", event.getDeviceIp());
        frame.put(FIELD_APP_PACKAGE, event.getAppPackage());
        frame.put("appName", event.getAppName());
        frame.put("appCategory", event.getAppCategory());
        frame.put("delta", event.getDelta());
        frame.put("unreadCount", event.getUnreadCount());
        frame.put("totalCount", event.getTotalCount());
        frame.put("lastEventAt", event.getLastEventAt());
        frame.put("lastSummary", event.getLastSummary());
        frame.put("revision", event.getRevision());
        broadcastByPredicate(
                s -> subscribed(s, deviceId, event.getDeviceId(), event.getAppPackage()),
                (s, f) -> sendJson(s, f),
                frame);
    }

    /** 他人消除了未读：逐行推 acked 帧，让同项目的其它面板同步归零 */
    @EventListener
    public void onAcked(NotifyAlertAckedEvent event) {
        for (NotifyAlertAckResp.Affected affected : event.getAffected()) {
            Map<String, Object> frame = new LinkedHashMap<>();
            frame.put(FIELD_TYPE, FRAME_ACKED);
            frame.put("scope", event.getScope());
            frame.put(FIELD_DEVICE_ID, affected.getDeviceId());
            frame.put(FIELD_INGEST_DEVICE_ID, affected.getIngestDeviceId());
            frame.put(FIELD_BOUND, affected.getBound());
            frame.put(FIELD_APP_PACKAGE, affected.getAppPackage());
            frame.put("unreadCount", affected.getUnreadCount());
            frame.put("revision", affected.getRevision());
            frame.put("operator", event.getOperator());
            broadcastByPredicate(
                    s -> subscribed(s, affected.getDeviceId(), affected.getIngestDeviceId(), affected.getAppPackage()),
                    (s, f) -> sendJson(s, f),
                    frame);
        }
    }

    private void sendSnapshot(WebSocketSession session) {
        Subscription sub = subscription(session);
        NotifyAlertSummaryResp snapshot = notifyAlertQueryService.summary(
                sub == null ? null : platformDeviceIds(sub.deviceIds),
                sub == null || sub.appPackage == null ? null : List.of(sub.appPackage),
                0);
        Map<String, Object> frame = new LinkedHashMap<>();
        frame.put(FIELD_TYPE, FRAME_SNAPSHOT);
        frame.put(FIELD_APP_ID, sub == null || sub.appId == null ? null : String.valueOf(sub.appId));
        frame.put(FIELD_APP_PACKAGE, sub == null ? null : sub.appPackage);
        frame.put("generatedAt", snapshot.getGeneratedAt());
        frame.put("totalUnread", snapshot.getTotalUnread());
        frame.put("devices", snapshot.getDevices());
        sendJson(session, frame);
    }

    /**
     * 订阅范围过滤（端点隔离已由基类 {@code isOwnEndpoint} 保证，这里只管业务范围）。
     * 空 {@code deviceIds} = 全部设备；{@code appPackage} 为空 = 全部应用（仅在尚未 sub 时出现）。
     */
    private boolean subscribed(WebSocketSession session, String deviceId, String ingestDeviceId, String appPackage) {
        Subscription sub = subscription(session);
        if (sub == null) {
            return false;
        }
        if (!sub.deviceIds.isEmpty()
                && (deviceId == null || !sub.deviceIds.contains(deviceId))
                && (ingestDeviceId == null || !sub.deviceIds.contains(ingestDeviceId))) {
            return false;
        }
        return sub.appPackage == null || sub.appPackage.equals(appPackage);
    }

    /** 订阅里的设备 ID 都是字符串（避免 JS 精度丢失），查询前换算成平台 bigint，非法值忽略 */
    private static List<Long> platformDeviceIds(Set<String> ids) {
        List<Long> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            try {
                result.add(Long.valueOf(id.trim()));
            } catch (NumberFormatException ignored) {
                // 订阅里混入的采集端 32 位 hex 不参与平台 ID 过滤
            }
        }
        return result;
    }

    private Subscription subscription(WebSocketSession session) {
        Object attr = session.getAttributes().get(ATTR_SUB);
        return attr instanceof Subscription sub ? sub : null;
    }

    private static List<String> stringList(JSONObject payload, String field) {
        List<String> values = payload.getList(field, String.class);
        return values == null ? List.of() : values;
    }

    /** 订阅范围：空 deviceIds = 全部设备；appId/appPackage 由 sub 帧解析后固定，未 sub 时为空 = 全部应用 */
    private static final class Subscription {
        private final Set<String> deviceIds = new LinkedHashSet<>();
        /** 应用ID（social_application_management.id），来自前端 sub 帧 */
        private Long appId;
        /** 由 appId 反查得到的包名，用于过滤设备与应用 */
        private String appPackage;
    }
}
