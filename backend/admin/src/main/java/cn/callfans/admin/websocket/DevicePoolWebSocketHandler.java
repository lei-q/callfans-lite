package cn.callfans.admin.websocket;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.ProjectDeviceByEventQueryDTO;
import cn.callfans.social.api.config.api.entities.AccountTagOrg;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.AccountTagOrgRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.callfans.social.api.config.api.vo.dispatch.DevicePoolVO;
import cn.callfans.social.api.config.api.vo.dispatch.DevicePoolWrapperVO;
import cn.callfans.commons.utils.I18nUtils;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

@Slf4j
@Component
public class DevicePoolWebSocketHandler extends TextWebSocketHandler {

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private DispatchCoreService dispatchCoreService;

    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DevicePoolQueryService devicePoolQueryService;

    @Resource
    private ObjectMapper objectMapper;

    private static final String ATTR_PROJECT_ID = "projectId";
    private static final String ATTR_EVENT_ID = "eventId";
    private static final String ATTR_LANG = "lang";

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    @PostConstruct
    public void init() {
        log.info("DevicePoolWebSocketHandler initialized");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("设备池WS连接, sessionId={}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        try {
            if ("refresh".equalsIgnoreCase(payload)) {
                String projectId = (String) session.getAttributes().get(ATTR_PROJECT_ID);
                String eventId = (String) session.getAttributes().get(ATTR_EVENT_ID);
                String lang = (String) session.getAttributes().get(ATTR_LANG);
                sendDevicePoolData(session, projectId, eventId, lang);
                return;
            }

            JSONObject json = JSONUtil.parseObj(payload);
            String projectId = json.getStr("projectId");
            String eventId = json.getStr("eventId");
            String lang = json.getStr("lang");

            if (StrUtil.isBlank(projectId) && StrUtil.isBlank(eventId)) {
                sendEmpty(session);
                return;
            }
            if (StrUtil.isNotBlank(projectId)) {
                session.getAttributes().put(ATTR_PROJECT_ID, projectId);
            } else {
                session.getAttributes().remove(ATTR_PROJECT_ID);
            }
            if (StrUtil.isNotBlank(eventId)) {
                session.getAttributes().put(ATTR_EVENT_ID, eventId);
            } else {
                session.getAttributes().remove(ATTR_EVENT_ID);
            }
            if (StrUtil.isNotBlank(lang)) {
                session.getAttributes().put(ATTR_LANG, lang);
            } else {
                session.getAttributes().remove(ATTR_LANG);
            }
            sendDevicePoolData(session, projectId, eventId, lang);
        } catch (Exception e) {
            log.error("处理WS消息失败, sessionId={}, payload={}", session.getId(), payload, e);
            sendError(session, "消息格式错误: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("设备池WS断开, sessionId={}", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        if (isClientDisconnect(exception)) {
            // TCP/WebSocket 层的客户端断开是常态(关页面/网络断),降级到 info 不刷堆栈
            log.info("设备池WS客户端断开, sessionId={}, cause={}", session.getId(), exception.getMessage());
        } else {
            log.error("设备池WS异常, sessionId={}", session.getId(), exception);
        }
    }

    /**
     * 判定是否为客户端正常断开导致的传输异常。
     * <p>
     * 典型场景:浏览器关页面、网络抖动、NAT 超时 —— 远端直接关闭 TCP 连接,
     * 没走 WebSocket 关闭握手。这类属于常态事件,不应作为 ERROR 记录。
     */
    private static boolean isClientDisconnect(Throwable t) {
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            if (cur instanceof java.io.EOFException) {
                return true;
            }
            if (cur instanceof org.apache.catalina.connector.ClientAbortException) {
                return true;
            }
            if (cur instanceof java.net.SocketException) {
                return true;
            }
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("Connection reset") || msg.contains("Broken pipe"))) {
                return true;
            }
        }
        return false;
    }

    private void sendDevicePoolData(WebSocketSession session, String projectId, String eventId, String lang) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }

            String key = buildKey(projectId, eventId);
            Map<String, DevicePoolWrapperVO> result = new LinkedHashMap<>();
            DevicePoolWrapperVO wrapper = new DevicePoolWrapperVO();
            if (StrUtil.isNotBlank(projectId)) {
                wrapper.setProjectDevicePool(queryByProject(projectId, lang, session));
            }
            if (StrUtil.isNotBlank(eventId)) {
                wrapper.setEventDevicePool(queryByEvent(eventId, lang));
            }
            result.put(key, wrapper);
            String json = objectMapper.writeValueAsString(result);
            synchronized (session) { session.sendMessage(new TextMessage(json)); }
        } catch (Exception e) {
            log.error("查询或推送设备池数据失败, sessionId={}, projectId={}, eventId={}", session.getId(), projectId, eventId, e);
            sendError(session, "查询失败: " + e.getMessage());
        }
    }

    private String buildKey(String projectId, String eventId) {
        if (StrUtil.isNotBlank(projectId) && StrUtil.isNotBlank(eventId)) {
            return projectId + "-" + eventId;
        }
        if (StrUtil.isNotBlank(projectId)) {
            return projectId;
        }
        return eventId;
    }

    private List<DevicePoolVO> queryByEvent(String eventIdStr, String lang) {
        ProjectDeviceByEventQueryDTO dto = new ProjectDeviceByEventQueryDTO();
        dto.setEventId(eventIdStr);
        dto.setCurrent(1);
        dto.setSize(Integer.MAX_VALUE);
        Page<DevicePoolVO> page = dispatchCoreService.queryDevicePoolByEvent(dto);
        List<DevicePoolVO> records = page.getRecords() != null ? page.getRecords() : Collections.emptyList();
        if (CollUtil.isEmpty(records)) {
            return records;
        }
        Locale locale = resolveLocale(lang);
        for (DevicePoolVO vo : records) {
            if (vo.getAccountStatus() != null) {
                vo.setAccountStatusName(I18nUtils.getMessage(vo.getAccountStatus().getContent(), locale));
            }
            if (vo.getOperationNum() != null) {
                vo.setOperationNum(vo.getOperationNum());
            }
        }
        return records;
    }

    private List<DevicePoolVO> queryByProject(String projectIdStr, String lang, WebSocketSession session) {
        Long projectId = Long.valueOf(projectIdStr);
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));
        if (CollUtil.isEmpty(pools)) return Collections.emptyList();

        List<String> deviceIds = pools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<String> accountIds = pools.stream()
                .map(DispatchDevicePool::getAccountId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();

        Set<String> disabledDeviceIds = new HashSet<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(deviceIds);
            for (MobileDevice md : mobileDevices) {
                if (md != null && Boolean.TRUE.equals(md.getIsLock())) {
                    disabledDeviceIds.add(String.valueOf(md.getId()));
                }
            }
        }

        Map<String, List<String>> accountTagsMap = new HashMap<>();
        if (CollUtil.isNotEmpty(accountIds)) {
            List<Long> accountIdLongs = accountIds.stream()
                    .map(id -> { try { return Long.parseLong(id); } catch (NumberFormatException e) { return null; } })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isNotEmpty(accountIdLongs)) {
                List<AccountTagOrg> tagOrgs = accountTagOrgRepository.getService().list(
                        new LambdaQueryWrapper<AccountTagOrg>().in(AccountTagOrg::getAccountId, accountIdLongs));
                accountTagsMap = tagOrgs.stream()
                        .collect(Collectors.groupingBy(t -> String.valueOf(t.getAccountId()),
                                Collectors.mapping(AccountTagOrg::getTagName, Collectors.toList())));
            }
        }

        Locale locale = resolveLocale(lang);
        Map<String, List<String>> finalAccountTagsMap = accountTagsMap;
        Set<String> finalDisabledDeviceIds = disabledDeviceIds;
        List<DevicePoolVO> result = pools.stream().map(pool -> {
            DevicePoolVO vo = new DevicePoolVO();
            vo.setDeviceId(pool.getDeviceId());
            vo.setDeviceIp(pool.getDeviceIp());
            vo.setAccountId(pool.getAccountId());
            vo.setAccountName(pool.getAccountName());

            ProjectAccountStatusEnum status = pool.getAccountStatus();
            if (status != null && finalDisabledDeviceIds.contains(pool.getDeviceId())) {
                vo.setAccountStatus(ProjectAccountStatusEnum.DISABLED);
            } else {
                vo.setAccountStatus(status != null ? status : ProjectAccountStatusEnum.IDLE);
            }
            vo.setAccountStatusName(I18nUtils.getMessage(vo.getAccountStatus().getContent(), locale));

            vo.setOperationNum(pool.getOperationNum() != null ? pool.getOperationNum() : 0);
            vo.setDeviceTagList(finalAccountTagsMap.get(pool.getAccountId()));
            return vo;
        }).toList();
        // 补充 todayOperationNum / platformName / deviceName（与 getDevicePool 同一实现，批量查询）
        devicePoolQueryService.enrichDevicePoolVos(projectId, result);
        return result;
    }

    private Locale resolveLocale(String lang) {
        if (StrUtil.isNotBlank(lang)) {
            try {
                return Locale.forLanguageTag(lang);
            } catch (Exception e) {
                log.debug("解析语言参数失败, lang={}", lang, e);
            }
        }
        return Locale.getDefault();
    }

    private void sendEmpty(WebSocketSession session) {
        try {
            if (session.isOpen()) {
                synchronized (session) { session.sendMessage(new TextMessage("{}")); }
            }
        } catch (IOException e) {
            log.error("发送空数据失败, sessionId={}", session.getId(), e);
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

    @EventListener
    public void onEventChanged(DispatchEventChangedEvent event) {
        if (event.getProjectId() != null) {
            broadcastByProjectId(event.getProjectId(), event.getEventId());
        }
    }

    public void broadcastByProjectId(String projectId, Long eventId) {
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) continue;
            String sessionPid = (String) session.getAttributes().get(ATTR_PROJECT_ID);
            String sessionEid = (String) session.getAttributes().get(ATTR_EVENT_ID);

            if (projectId.equals(sessionPid)) {
                if ((eventId == null && sessionEid == null)
                        || (eventId != null && eventId.equals(sessionEid))
                        || (eventId != null && sessionEid == null)) {
                    String lang = (String) session.getAttributes().get(ATTR_LANG);
                    sendDevicePoolData(session, sessionPid, sessionEid, lang);
                }
            }
        }
    }

    public void closeByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) continue;
            if (projectId.equals(session.getAttributes().get(ATTR_PROJECT_ID))) {
                try {
                    session.close(CloseStatus.GOING_AWAY);
                } catch (IOException e) {
                    log.error("关闭WS失败, sessionId={}", session.getId(), e);
                }
            }
        }
    }
}
