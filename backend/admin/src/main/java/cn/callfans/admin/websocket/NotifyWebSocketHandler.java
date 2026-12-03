package cn.callfans.admin.websocket;

import cn.callfans.admin.websocket.common.BaseNotifyCapableWebSocketHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;

/**
 * 统一通知 WebSocket Handler（端点 {@code /ws/notify}）。
 * <p>
 * <b>定位：前端一站式通知接入点</b>
 * <p>
 * 设计动机：
 * <ul>
 *   <li>现有 5 个 Handler（jobTask/waterLevel/dispatchEvent/devicePool/deviceStatusNum）各自
 *       按 projectId 广播业务数据，是「业务面板实时刷新」的语义；</li>
 *   <li>本端点专注「用户级通知推送」，按 userId 路由，承载任务/设备/报表/AIGC 等多业务域
 *       消息，前端一条连接即可接收所有通知，无需在多端点间切换；</li>
 *   <li>鉴权、ACK、PING/PONG、未送达补偿、Redis Pub/Sub 路由全部由基类
 *       {@link BaseNotifyCapableWebSocketHandler} + {@code NotifyRouter} 提供，本类只做最小扩展。</li>
 * </ul>
 * <p>
 * <b>消息分流契约</b>
 * <p>
 * 推送帧携带两个分流字段，前端按需消费：
 * <ul>
 *   <li>{@code businessDomain}：业务域（task / device / report）—— 决定路由到哪个 UI 区域；</li>
 *   <li>{@code sceneCode}：具体场景（如 task_completed / device_offline）—— 决定该 UI 区域内具体渲染逻辑。</li>
 * </ul>
 * <p>
 * <b>鉴权流程</b>
 * <p>
 * 由于 WebSocket 握手不支持自定义 Header，鉴权走「首帧 auth」协议：
 * <pre>
 *   连接成功后 10s 内，前端必须发：{"type":"auth","token":"&lt;jwt&gt;"}
 *   通过 → 后端回 {"type":"auth_ok"}，并立即拉取未送达消息补偿推送
 *   失败 → 后端回 {"type":"auth_fail","reason":"invalid_token"} 并关闭连接
 * </pre>
 * <p>
 * <b>path 参数</b>
 * <p>
 * 端点支持 {@code /ws/notify} 或 {@code /ws/notify/{lang}} 两种形式：
 * <ul>
 *   <li>{@code /ws/notify}：默认 locale；</li>
 *   <li>{@code /ws/notify/zh-CN}：指定 locale（用于消息文案 i18n）。</li>
 * </ul>
 * 与基类 {@link BaseNotifyCapableWebSocketHandler#parsePathParams(String)} 默认行为对齐：
 * 末段视为 projectId 占位（本端点不用 projectId），倒数第二段视为 lang。
 * <p>
 * <b>onAuthenticated 行为</b>
 * <p>
 * 本端点不像 jobTask Handler 那样首帧推送业务列表——
 * 通知是事件驱动的，鉴权通过后立即由基类 {@code pullUndeliveredAndPush} 补偿推送未送达消息，
 * 之后所有实时通知通过 Redis Pub/Sub → NotifyRouter 异步推来。
 * 因此 {@link #onAuthenticated} 是 no-op，仅打日志便于观测。
 * <p>
 * 阿里巴巴规范：单个方法 ≤ 80 行；异常必须有日志；禁止魔法值；类名 UpperCamelCase + WebSocketHandler 后缀。
 *
 * @author lay
 * @since 2026-09-16
 */
@Component
public class NotifyWebSocketHandler extends BaseNotifyCapableWebSocketHandler {

    /** handler 名（用于日志前缀 + 会话端点标记），与端点语义对齐 */
    public static final String HANDLER_NAME = "notify";

    @Override
    protected String handlerName() {
        return HANDLER_NAME;
    }

    /**
     * 本端点是站内消息 {@code SystemNotify} 的承载端点，鉴权后需要基类补偿推送最近消息。
     */
    @Override
    protected boolean replaysSystemNotify() {
        return true;
    }

    /**
     * path 参数校验：本端点无业务必填参数，统一返回 true。
     * <p>
     * 如未来要强校验 lang 取值范围，可在此扩展；目前保持宽松，lang 解析失败基类会降级到默认 locale。
     *
     * @param pathParams 基类解析出的 path 参数（可能含 lang，projectId 占位忽略）
     * @param session    当前 session（如需 sendError）
     * @return 恒为 true
     */
    @Override
    protected boolean checkPathParams(Map<String, String> pathParams, WebSocketSession session) {
        return true;
    }

    /**
     * 覆盖基类 path 参数解析：本端点 path 形如 {@code /ws/notify} 或 {@code /ws/notify/{lang}}，
     * 末段不是 projectId 而是 lang，基类默认按 projectId 末段解析会误把 lang 当 projectId。
     * <p>
     * 解析规则：
     * <ul>
     *   <li>{@code /ws/notify} → 空 Map（lang 降级到 query/Accept-Language/默认 locale）；</li>
     *   <li>{@code /ws/notify/zh-CN} → {@code {lang=zh-CN}}。</li>
     * </ul>
     */
    @Override
    protected Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new java.util.LinkedHashMap<>();
        if (path == null) return params;
        String[] parts = path.split("/");
        // parts 至少 ["", "ws", "notify"]，length=3；带 lang 时 length=4，parts[3]=lang
        if (parts.length >= 4 && !parts[parts.length - 1].isEmpty()) {
            params.put("lang", parts[parts.length - 1]);
        }
        return params;
    }

    /**
     * 鉴权通过后回调（基类已完成：注册 UserSessionManager + pullUndeliveredAndPush 补偿）。
     * <p>
     * 本端点无首帧业务数据可推（通知是事件驱动，鉴权后由 NotifyRouter 异步推来），
     * 此处只打一条 info 日志便于诊断「用户上线但收不到消息」类问题。
     */
    @Override
    protected void onAuthenticated(WebSocketSession session, Map<String, String> pathParams, String userId) {
        log().info("{} WS 鉴权成功，等待 Redis Pub/Sub 推送, userId={}, sessionId={}",
                HANDLER_NAME, userId, session.getId());
    }
}
