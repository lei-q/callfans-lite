package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.callfans.social.api.config.api.vo.dispatch.DispatchEventVO;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.hutool.core.collection.CollUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;


@Slf4j
@Component
public class DispatchEventWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private DispatchCoreService dispatchCoreService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    @PostConstruct
    public void init() {
        log.info("DispatchEventWebSocketHandler initialized");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        String path = session.getUri().getPath();
        log.info("事件WS连接, sessionId={}, path={}", session.getId(), path);
        Map<String, String> pathParams = parsePathParams(path);
        String projectId = pathParams.get("projectId");
        if (projectId == null) {
            sendError(session, "无法解析projectId");
            return;
        }
        session.getAttributes().put("lang", pathParams.get("lang"));
        sendEventData(session, projectId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        if ("refresh".equalsIgnoreCase(payload)) {
            String path = session.getUri().getPath();
            String projectId = parsePathParams(path).get("projectId");
            sendEventData(session, projectId);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("事件WS断开, sessionId={}", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        if (exception instanceof IOException) {
            log.warn("事件WS连接断开, sessionId={}, message={}", session.getId(), exception.getMessage());
        } else {
            log.error("事件WS异常, sessionId={}", session.getId(), exception);
        }
    }

    private void sendEventData(WebSocketSession session, String projectId) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }

            DispatchEventQueryDTO queryDTO = new DispatchEventQueryDTO();
            queryDTO.setProjectId(projectId);
            List<DispatchEventVO> events = dispatchCoreService.queryEventList(queryDTO);
            List<Map<String, Object>> simplified = events.stream().map(e -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("eventId", e.getEventId());
                item.put("eventStatus", e.getEventStatus());
                String key = e.getEventStatus().getI18nKey();
                Locale locale = resolveLocale(session);
                item.put("eventStatusName", messageSource.getMessage(key, null, key, locale));
                String failKey = e.getFailReasonKey();
                item.put("failReasonKey", failKey);
                item.put("failReason", failKey != null ? messageSource.getMessage(cn.callfans.social.api.config.api.enums.EventFailReasonEnum.baseKey(failKey), cn.callfans.social.api.config.api.enums.EventFailReasonEnum.args(failKey), failKey, locale) : null);
                item.put("executedDeviceCount", e.getExecutedDeviceCount() != null ? e.getExecutedDeviceCount() : 0);
                item.put("totalDevices", e.getTotalDevices() != null ? e.getTotalDevices() : 0);
                item.put("successCount", e.getSuccessCount() != null ? e.getSuccessCount() : 0);
                item.put("failureCount", e.getFailureCount() != null ? e.getFailureCount() : 0);
                return item;
            }).toList();
            String json = objectMapper.writeValueAsString(simplified);
            synchronized (session) { session.sendMessage(new TextMessage(json)); }
        } catch (Exception e) {
            log.error("查询或推送事件数据失败, sessionId={}, projectId={}", session.getId(), projectId, e);
            sendError(session, "查询失败: " + e.getMessage());
        }
    }

    private void sendError(WebSocketSession session, String msg) {
        try {
            if (session.isOpen()) {
                synchronized (session) { session.sendMessage(new TextMessage("{\"error\":\"" + msg + "\"}")); }
            }
        } catch (IOException e) {
            log.error("发送错误消息失败, sessionId={}", session.getId(), e);
        }
    }

    public void closeByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (session.isOpen() && projectId.equals(parsePathParams(session.getUri().getPath()).get("projectId"))) {
                try {
                    session.close(CloseStatus.GOING_AWAY);
                } catch (IOException e) {
                    log.error("关闭WS失败, sessionId={}", session.getId(), e);
                }
            }
        }
    }

    /**
     * 向指定项目下所有WS会话广播事件数据
     */
    public void broadcastByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (session.isOpen() && projectId.equals(parsePathParams(session.getUri().getPath()).get("projectId"))) {
                sendEventData(session, projectId);
            }
        }
    }

    @EventListener
    public void onEventChanged(DispatchEventChangedEvent event) {
        String pid = event.getProjectId();
        if (pid == null || "null".equals(pid)) {
            log.warn("DispatchEventChangedEvent projectId 为空或为null字符串, eventId={}", event.getEventId());
            return;
        }
        log.info("DispatchEventChangedEvent 触发推送, projectId={}, eventId={}, sessions={}", pid, event.getEventId(), sessions.size());
        broadcastByProjectId(pid);
    }

    private Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new LinkedHashMap<>();
        if (path == null) return params;
        String[] parts = path.split("/");
        if (parts.length >= 5) {
            params.put("projectId", parts[parts.length - 1]);
            if (parts.length >= 6) {
                params.put("lang", parts[parts.length - 2]);
            }
        }
        return params;
    }

    private Locale resolveLocale(WebSocketSession session) {
        String lang = (String) session.getAttributes().get("lang");
        if (lang != null && !lang.isEmpty()) {
            try {
                return Locale.forLanguageTag(lang);
            } catch (Exception e) {
                log.debug("解析路径lang失败, lang={}", lang, e);
            }
        }
        String query = session.getUri().getQuery();
        if (query != null && !query.isEmpty()) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && "lang".equalsIgnoreCase(kv[0])) {
                    try {
                        return Locale.forLanguageTag(kv[1]);
                    } catch (Exception e) {
                        log.debug("解析查询参数lang失败, lang={}", kv[1], e);
                    }
                }
            }
        }
        try {
            List<String> acceptLang = session.getHandshakeHeaders().get("Accept-Language");
            if (CollUtil.isNotEmpty(acceptLang)) {
                List<Locale> locales = Locale.LanguageRange.parse(acceptLang.get(0)).stream()
                        .map(range -> Locale.forLanguageTag(range.getRange()))
                        .toList();
                if (!locales.isEmpty()) {
                    return locales.get(0);
                }
            }
        } catch (Exception e) {
            log.debug("解析Accept-Language失败, 使用默认locale", e);
        }
        return Locale.getDefault();
    }
}
