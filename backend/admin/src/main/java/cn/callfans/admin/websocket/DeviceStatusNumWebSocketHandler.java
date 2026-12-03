package cn.callfans.admin.websocket;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceStatusNumVO;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceStatusNumWrapperVO;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class DeviceStatusNumWebSocketHandler extends TextWebSocketHandler {

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private ObjectMapper objectMapper;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    @PostConstruct
    public void init() {
        log.info("DeviceStatusNumWebSocketHandler initialized");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("设备状态数WS连接, sessionId={}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        try {
            if ("refresh".equalsIgnoreCase(payload)) {
                String projectId = (String) session.getAttributes().get("projectId");
                String eventId = (String) session.getAttributes().get("eventId");
                if (projectId == null && eventId == null) {
                    sendError(session, "请先发送projectId或eventId");
                    return;
                }
                sendDeviceStatusNum(session, projectId, eventId);
                return;
            }

            JSONObject json = JSONUtil.parseObj(payload);
            String projectId = json.getStr("projectId");
            String eventId = json.getStr("eventId");

            if (projectId == null && eventId == null) {
                sendError(session, "消息中缺少projectId或eventId");
                return;
            }
            if (projectId != null) {
                session.getAttributes().put("projectId", projectId);
            }
            if (eventId != null) {
                session.getAttributes().put("eventId", eventId);
            }
            sendDeviceStatusNum(session, projectId, eventId);
        } catch (Exception e) {
            log.error("处理WS消息失败, sessionId={}, payload={}", session.getId(), payload, e);
            sendError(session, "消息格式错误: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("设备状态数WS断开, sessionId={}", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        log.error("设备状态数WS异常, sessionId={}", session.getId(), exception);
    }

    private void sendDeviceStatusNum(WebSocketSession session, String projectIdStr, String eventIdStr) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }
            String key = buildKey(projectIdStr, eventIdStr);

            Map<String, DeviceStatusNumWrapperVO> result = new HashMap<>();
            DeviceStatusNumWrapperVO wrapper = new DeviceStatusNumWrapperVO();
            if (StrUtil.isNotBlank(projectIdStr)) {
                wrapper.setProjectDeviceStatusNum(computeProjectDeviceStatusNum(projectIdStr));
            }
            if (StrUtil.isNotBlank(eventIdStr)) {
                wrapper.setEventDeviceStatusNum(computeEventDeviceStatusNum(projectIdStr, eventIdStr));
            }
            result.put(key, wrapper);

            String json = objectMapper.writeValueAsString(result);
            synchronized (session) { session.sendMessage(new TextMessage(json)); }
        } catch (Exception e) {
            log.error("查询或推送设备状态数失败, sessionId={}, projectId={}, eventId={}", session.getId(), projectIdStr, eventIdStr, e);
            sendError(session, "查询失败: " + e.getMessage());
        }
    }

    private String buildKey(String projectIdStr, String eventIdStr) {
        if (StrUtil.isNotBlank(projectIdStr) && StrUtil.isNotBlank(eventIdStr)) {
            return projectIdStr + "-" + eventIdStr;
        }
        if (StrUtil.isNotBlank(projectIdStr)) {
            return projectIdStr;
        }
        return eventIdStr;
    }

    private DeviceStatusNumVO computeProjectDeviceStatusNum(String projectIdStr) {
        DeviceStatusNumVO vo = new DeviceStatusNumVO();
        if (StrUtil.isBlank(projectIdStr)) return vo;
        Long pid = Long.parseLong(projectIdStr);

        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, pid));

        if (CollUtil.isEmpty(allPools)) return vo;

        allPools = filterDeletedDevices(allPools);
        if (CollUtil.isEmpty(allPools)) return vo;

        Set<String> lockedDeviceIds = queryLockedDeviceIds(allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        int idle = 0, active = 0, wait = 0, disable = 0, exception = 0;
        for (DispatchDevicePool pool : allPools) {
            if (lockedDeviceIds.contains(pool.getDeviceId())) {
                disable++;
            } else {
                switch (pool.getAccountStatus()) {
                    case IDLE -> idle++;
                    case ACTIVE -> active++;
                    case QUEUE -> wait++;
                    case DISABLED -> disable++;
                    case EXCEPTION -> exception++;
                }
            }
        }
        vo.setIdleNum(idle);
        vo.setActiveNum(active);
        vo.setDisabledNum(disable);
        vo.setQueueNum(wait);
        vo.setExceptionNum(exception);
        return vo;
    }

    private DeviceStatusNumVO computeEventDeviceStatusNum(String projectIdStr, String eventIdStr) {
        DeviceStatusNumVO vo = new DeviceStatusNumVO();
        if (StrUtil.isBlank(eventIdStr)) return vo;
        Long eid = Long.parseLong(eventIdStr);

        // 先查 DispatchEventDevice 绑定的设备（指定设备模式）
        List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, eid));
        Set<String> boundDeviceIds = bindings.stream()
                .map(d -> String.valueOf(d.getDeviceId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 如果没有绑定设备，从 DispatchJobTask 中查询（随机设备模式/水位）
        if (CollUtil.isEmpty(boundDeviceIds)) {
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eid));
            boundDeviceIds = tasks.stream()
                    .map(t -> String.valueOf(t.getDeviceId()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (CollUtil.isEmpty(boundDeviceIds)) return vo;
        }

        List<DispatchDevicePool> allPools;
        if (StrUtil.isNotBlank(projectIdStr)) {
            Long pid = Long.parseLong(projectIdStr);
            allPools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, pid));
        } else {
            allPools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .in(DispatchDevicePool::getDeviceId, boundDeviceIds));
        }
        if (CollUtil.isEmpty(allPools)) return vo;

        allPools = filterDeletedDevices(allPools);
        if (CollUtil.isEmpty(allPools)) return vo;

        Set<String> lockedDeviceIds = queryLockedDeviceIds(allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));

        Set<String> finalBoundDeviceIds = boundDeviceIds;
        List<DispatchDevicePool> pools = allPools.stream()
                .filter(p -> finalBoundDeviceIds.contains(p.getDeviceId()))
                .collect(Collectors.toMap(
                        DispatchDevicePool::getDeviceId,
                        Function.identity(),
                        (a, b) -> a))
                .values().stream().toList();

        int idle = 0, active = 0, wait = 0, disable = 0, exception = 0;
        for (DispatchDevicePool pool : pools) {
            if (lockedDeviceIds.contains(pool.getDeviceId())) {
                disable++;
                continue;
            }
            switch (pool.getAccountStatus()) {
                case IDLE -> idle++;
                case ACTIVE -> active++;
                case QUEUE -> wait++;
                case DISABLED -> disable++;
                case EXCEPTION -> exception++;
            }
        }
        vo.setIdleNum(idle);
        vo.setActiveNum(active);
        vo.setDisabledNum(disable);
        vo.setQueueNum(wait);
        vo.setExceptionNum(exception);
        return vo;
    }

    private List<DispatchDevicePool> filterDeletedDevices(List<DispatchDevicePool> pools) {
        Set<String> poolDeviceIds = pools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isEmpty(poolDeviceIds)) return pools;
        List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(poolDeviceIds));
        Set<String> existingDeviceIds = mobileDevices.stream()
                .map(md -> String.valueOf(md.getId()))
                .collect(Collectors.toSet());
        return pools.stream()
                .filter(p -> p.getDeviceId() != null && existingDeviceIds.contains(p.getDeviceId()))
                .toList();
    }

    private Set<String> queryLockedDeviceIds(Set<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) return Collections.emptySet();
        List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(deviceIds));
        return mobileDevices.stream()
                .filter(md -> md != null && Boolean.TRUE.equals(md.getIsLock()))
                .map(md -> String.valueOf(md.getId()))
                .collect(Collectors.toSet());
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
            String sessionPid = (String) session.getAttributes().get("projectId");
            if (projectId.equals(sessionPid)) {
                String sessionEid = (String) session.getAttributes().get("eventId");
                sendDeviceStatusNum(session, sessionPid, sessionEid);
            }
        }
    }

    public void closeByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) continue;
            if (projectId.equals(session.getAttributes().get("projectId"))) {
                try {
                    session.close(CloseStatus.GOING_AWAY);
                } catch (IOException e) {
                    log.error("关闭WS失败, sessionId={}", session.getId(), e);
                }
            }
        }
    }
}
