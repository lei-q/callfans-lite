package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.dto.dispatch.RemoteIssueParam;
import cn.callfans.social.api.config.api.dto.dispatch.RemoteIssueResult;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.impl.dispatch.RemoteControlService;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerCache;
import cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

/**
 * 场外遥控器 WebSocket Handler —— 无鉴权，建连即用。
 * <p>
 * 端点：/ws/remote-control/{projectId}
 * 协议：
 * <ul>
 *   <li>建连自动推 project_overview（项目名称/设备在线数/直播间状态/水位）</li>
 *   <li>30s 定时推 project_overview</li>
 *   <li>客户端发 refresh → 推 project_overview</li>
 *   <li>客户端发 {type:"remote_issue",...} → 同步回 remote_issue_ack + 异步推 remote_result</li>
 * </ul>
 *
 * @author callfans
 * @since 2026-09-04
 */
@Slf4j
@Component
public class RemoteControlWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private RemoteControlService remoteControlService;

    @Autowired
    private DispatchProjectRepository dispatchProjectRepository;

    @Autowired
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Autowired
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Autowired
    private WaterLevelConfigPersistenceService waterLevelConfigPersistenceService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();
    /** requestId → session 映射（remote_result 点对点推送） */
    private final Map<String, WebSocketSession> requestSessionMap = new ConcurrentHashMap<>();
    /** 已推送过 remote_result 的 jobTaskId（防重复推送） */
    private final Set<Long> pushedJobTaskIds = ConcurrentHashMap.newKeySet();

    private ScheduledExecutorService overviewScheduler;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    @PostConstruct
    public void init() {
        overviewScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "remote-control-overview-pusher");
            t.setDaemon(true);
            return t;
        });
        overviewScheduler.scheduleAtFixedRate(this::broadcastOverview, 30, 30, TimeUnit.SECONDS);
        log.info("RemoteControlWebSocketHandler initialized, 30s 定时推概览已启动");
    }

    @PreDestroy
    public void destroy() {
        if (overviewScheduler != null) {
            overviewScheduler.shutdownNow();
        }
    }

    // ==================== 生命周期 ====================

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        Map<String, String> pathParams = parsePathParams(session.getUri() != null ? session.getUri().getPath() : null);
        String projectId = pathParams.get("projectId");
        if (projectId == null) {
            sendError(session, messageSource.getMessage("ws.remote.control.projectId.parse.error", null, null, resolveLocale(session)));
            return;
        }
        session.getAttributes().put("projectId", projectId);
        String lang = pathParams.get("lang");
        if (lang != null) {
            session.getAttributes().put("lang", lang);
        }
        log.info("遥控器WS连接, sessionId={}, projectId={}, lang={}", session.getId(), projectId, lang);
        // 迁移旧 session 的 pending 映射到新 session（断开重连场景）
        int migrated = 0;
        for (Map.Entry<String, WebSocketSession> e : requestSessionMap.entrySet()) {
            if (e.getValue() == null || !e.getValue().isOpen()) {
                e.setValue(session);
                migrated++;
            }
        }
        if (migrated > 0) {
            log.info("迁移 {} 个 pending 映射到新 session, sessionId={}", migrated, session.getId());
        }
        sendProjectOverview(session, projectId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        // refresh 裸字符串
        if ("refresh".equalsIgnoreCase(payload.trim())) {
            String projectId = (String) session.getAttributes().get("projectId");
            sendProjectOverview(session, projectId);
            return;
        }
        // JSON 指令
        try {
            Map<String, Object> json = objectMapper.readValue(payload, Map.class);
            String type = (String) json.get("type");
            if ("remote_issue".equals(type)) {
                handleRemoteIssue(session, json);
            } else {
                sendError(session, messageSource.getMessage("ws.remote.control.unknown.message.type", new Object[]{type}, null, resolveLocale(session)));
            }
        } catch (Exception e) {
            sendError(session, messageSource.getMessage("ws.remote.control.message.parse.failed", new Object[]{e.getMessage()}, null, resolveLocale(session)));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        // 不立即清理 requestSessionMap：若同项目快速重连，在新连接建立时迁移映射
        // 超过 5 分钟未重连的，由定时清理兜底（见 checkPendingTaskResults 中的 session 判活）
        log.info("遥控器WS断开, sessionId={}, 保留 pending 映射等待重连迁移", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        requestSessionMap.entrySet().removeIf(e -> e.getValue() == session);
        if (exception instanceof IOException) {
            log.warn("遥控器WS连接断开, sessionId={}, message={}", session.getId(), exception.getMessage());
        } else {
            log.error("遥控器WS异常, sessionId={}", session.getId(), exception);
        }
    }

    // ==================== 项目概览 ====================

    private void sendProjectOverview(WebSocketSession session, String projectIdStr) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }
            Long projectId = Long.parseLong(projectIdStr);

            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null) {
                sendError(session, messageSource.getMessage("ws.remote.control.project.not.found", null, null, resolveLocale(session)));
                return;
            }

            // 设备分桶统计
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId));
            int totalCount = pools.size();
            int idleCount = 0, activeCount = 0;
            for (DispatchDevicePool p : pools) {
                if (p.getAccountStatus() == ProjectAccountStatusEnum.IDLE) idleCount++;
                else if (p.getAccountStatus() == ProjectAccountStatusEnum.ACTIVE) activeCount++;
            }
            int onlineCount = idleCount + activeCount;

            // 直播间状态
            String liveRoomStatus = "UNKNOWN";
            Boolean liveRoomIsOver = null;
            try {
                LiveRoomViewerCache.Cache cache = LiveRoomViewerCache.readLatest(redisTemplate, objectMapper, projectId);
                if (cache != null) {
                    liveRoomStatus = Boolean.TRUE.equals(cache.isOver) ? "OVER" : "LIVE";
                    liveRoomIsOver = cache.isOver;
                }
            } catch (Exception e) {
                log.debug("读取直播间状态失败: projectId={}", projectId, e);
            }

            // 水位（目标水位）
            Integer targetWaterLevel = null;
            try {
                targetWaterLevel = waterLevelConfigPersistenceService.getCurrentWaterLevel(projectId, LocalDateTime.now());
            } catch (Exception e) {
                log.debug("读取目标水位失败: projectId={}", projectId, e);
            }

            // projectInfo：项目基础信息
            Map<String, Object> projectInfo = new LinkedHashMap<>();
            projectInfo.put("projectId", projectId);
            projectInfo.put("projectName", project.getProjectName());
            if (project.getProjectStatus() != null) {
                String key = project.getProjectStatus().getContent();
                projectInfo.put("projectStatus", project.getProjectStatus().name());
                projectInfo.put("projectStatusName", messageSource.getMessage(key, null, key, resolveLocale(session)));
            } else {
                projectInfo.put("projectStatus", null);
                projectInfo.put("projectStatusName", null);
            }
            projectInfo.put("targetWaterLevel", targetWaterLevel);

            // devices：设备统计
            Map<String, Object> devices = new LinkedHashMap<>();
            devices.put("onlineCount", onlineCount);
            devices.put("totalCount", totalCount);
            devices.put("idleCount", idleCount);
            devices.put("activeCount", activeCount);

            // taskProgress：按 requestId 分组的任务进度（固定返回，空则为空对象）
            Map<String, Object> taskProgress = buildTaskProgress(projectIdStr, resolveLocale(session));

            // rt：实时状态（直播间 + 时间戳 + 任务进度）
            Map<String, Object> rt = new LinkedHashMap<>();
            rt.put("liveRoomStatus", liveRoomStatus);
            rt.put("liveRoomIsOver", liveRoomIsOver);
            rt.put("updateTime", LocalDateTime.now().format(FMT));
            rt.put("taskProgress", taskProgress);

            Map<String, Object> overview = new LinkedHashMap<>();
            overview.put("type", "project_overview");
            overview.put("projectInfo", projectInfo);
            overview.put("devices", devices);
            overview.put("rt", rt);

            sendJson(session, overview);
        } catch (Exception e) {
            log.error("推送项目概览失败, sessionId={}, projectId={}", session.getId(), projectIdStr, e);
            sendError(session, messageSource.getMessage("ws.remote.control.query.failed", new Object[]{e.getMessage()}, null, resolveLocale(session)));
        }
    }

    private void broadcastOverview() {
        for (WebSocketSession session : sessions) {
            if (session.isOpen()) {
                String projectId = (String) session.getAttributes().get("projectId");
                if (projectId != null) {
                    sendProjectOverview(session, projectId);
                }
            }
        }
    }

    // ==================== 遥控器指令 ====================

    private void handleRemoteIssue(WebSocketSession session, Map<String, Object> json) {
        String requestId = (String) json.get("requestId");
        if (StrUtil.isBlank(requestId)) {
            sendError(session, messageSource.getMessage("ws.remote.control.requestId.required", null, null, resolveLocale(session)));
            return;
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) json.get("payload");
        if (payload == null) {
            sendError(session, messageSource.getMessage("ws.remote.control.payload.required", null, null, resolveLocale(session)));
            return;
        }

        String projectIdStr = (String) session.getAttributes().get("projectId");
        if (projectIdStr == null) {
            sendError(session, messageSource.getMessage("ws.remote.control.session.projectId.missing", null, null, resolveLocale(session)));
            return;
        }

        // 注册 requestId → session（用于后续 remote_result 点对点推送）
        requestSessionMap.put(requestId, session);

        // 组装参数
        RemoteIssueParam param = new RemoteIssueParam();
        param.setRequestId(requestId);
        param.setProjectId(Long.parseLong(projectIdStr));
        param.setAction((String) payload.get("action"));
        param.setContent((String) payload.get("content"));
        param.setPickStrategy((String) payload.get("pickStrategy"));
        param.setContentVars((Map<String, Object>) payload.get("contentVars"));
        Object deviceCountObj = payload.get("deviceCount");
        if (deviceCountObj instanceof Number) {
            param.setDeviceCount(((Number) deviceCountObj).intValue());
        }
        Object likeCountObj = payload.get("likeCount");
        if (likeCountObj instanceof Number) {
            param.setLikeCount(((Number) likeCountObj).intValue());
        }
        Object commentCountObj = payload.get("commentCount");
        if (commentCountObj instanceof Number) {
            param.setCommentCount(((Number) commentCountObj).intValue());
        }
        Object deviceIdsObj = payload.get("deviceIds");
        if (deviceIdsObj instanceof List) {
            @SuppressWarnings("unchecked")
            List<String> ids = (List<String>) deviceIdsObj;
            param.setDeviceIds(ids);
        }

        try {
            RemoteIssueResult result = remoteControlService.issue(param);
            // 同步回 remote_issue_ack
            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("type", "remote_issue_ack");
            ack.put("requestId", requestId);
            ack.put("accepted", result.getSentCount() > 0);
            ack.put("message", messageSource.getMessage("ws.remote.control.ack.message",
                    new Object[]{result.getTotalDevices(), result.getSentCount(), result.getFailCount()}, null, resolveLocale(session)));
            ack.put("jobTaskIds", result.getJobTaskIds());
            ack.put("deviceResults", result.getDeviceResults());
            sendJson(session, ack);
            // ack 后立即推 project_overview，让前端即时看到 taskProgress 更新
            if (result.getSentCount() > 0) {
                sendProjectOverview(session, projectIdStr);
            }
        } catch (RemoteControlService.BusinessException e) {
            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("type", "remote_issue_ack");
            ack.put("requestId", requestId);
            ack.put("accepted", false);
            ack.put("message", e.getMessage());
            sendJson(session, ack);
        } catch (Exception e) {
            log.error("遥控器指令异常: requestId={}", requestId, e);
            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("type", "remote_issue_ack");
            ack.put("requestId", requestId);
            ack.put("accepted", false);
            ack.put("message", messageSource.getMessage("ws.remote.control.system.error", new Object[]{e.getMessage()}, null, resolveLocale(session)));
            sendJson(session, ack);
        }
    }

    // ==================== remote_result 点对点推送 ====================

    /**
     * 供 RemoteControlResultListener 回调，点对点推 remote_result 给发起者
     */
    public boolean pushRemoteResult(String requestId, Long jobTaskId,
                                  String status, String deviceId,
                                  String finishTime, String message) {
        WebSocketSession session = requestSessionMap.get(requestId);
        if (session != null && session.isOpen()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("type", "remote_result");
            result.put("requestId", requestId);
            result.put("jobTaskId", jobTaskId);
            result.put("status", status);
            result.put("deviceId", deviceId);
            result.put("finishTime", finishTime);
            result.put("message", message != null ? message : "");
            sendJson(session, result);
            return true;
        }
        return false;
    }

    // ==================== 事件监听 ====================

    @EventListener
    public void onEventChanged(DispatchEventChangedEvent event) {
        String pid = event.getProjectId();
        if (pid == null || "null".equals(pid)) {
            return;
        }
        // 1. 推概览给该项目的遥控器操作员
        for (WebSocketSession session : sessions) {
            if (session.isOpen() && pid.equals(session.getAttributes().get("projectId"))) {
                sendProjectOverview(session, pid);
            }
        }
        // 2. 检查 pending 的遥控器指令是否到达终态，推 remote_result
        checkPendingTaskResults();
    }

    /**
     * 扫描 requestSessionMap 中的 pending 指令，查 DB 看哪些到了终态，
     * 到了就点对点推 remote_result 并清理映射。
     * 多设备场景：一个 requestId 对应多个 jobTaskId（Redis Hash），逐个查终态推送，
     * 推送后删除单个 field；全部推送完（Hash 空）才清理 requestId → session 映射。
     */
    private void checkPendingTaskResults() {
        if (requestSessionMap.isEmpty()) return;
        Iterator<Map.Entry<String, WebSocketSession>> it = requestSessionMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, WebSocketSession> entry = it.next();
            String requestId = entry.getKey();
            WebSocketSession session = entry.getValue();
            if (session == null || !session.isOpen()) {
                // session 不 open：保留映射等重连迁移，但 reqKey 已空说明任务全推完了，清理
                String reqKey = "remote:req:" + requestId;
                if (redisTemplate.opsForHash().size(reqKey) == 0) {
                    it.remove();
                }
                continue;
            }
            String reqKey = "remote:req:" + requestId;
            // 多设备 Hash：jobTaskId → deviceId
            Map<Object, Object> pendingTasks = redisTemplate.opsForHash().entries(reqKey);
            if (pendingTasks.isEmpty()) continue;
            Locale locale = resolveLocale(session);
            for (Map.Entry<Object, Object> taskEntry : pendingTasks.entrySet()) {
                Long jobTaskId;
                try {
                    jobTaskId = Long.parseLong(taskEntry.getKey().toString());
                } catch (NumberFormatException e) {
                    continue;
                }
                // 防重复推送（仅对已成功推送的 jobTaskId 跳过）
                if (pushedJobTaskIds.contains(jobTaskId)) continue;
                // 查 DB 任务状态
                DispatchJobTask task = dispatchJobTaskRepository.getService().getById(jobTaskId);
                if (task == null) continue;
                TaskStatusEnum status = task.getTaskStatus();
                if (status == TaskStatusEnum.SUCCESS || status == TaskStatusEnum.FAIL
                        || status == TaskStatusEnum.CANCEL || status == TaskStatusEnum.TIMEOUT) {
                    // 终态 → 推 remote_result（仅当 session 可用时才标记为已推送 + increment completed）
                    boolean pushed = pushRemoteResult(requestId, jobTaskId, status.name(),
                            task.getDeviceId() != null ? String.valueOf(task.getDeviceId()) : null,
                            task.getFinishTime() != null ? task.getFinishTime().format(FMT) : null,
                            resolveResultMessage(status, locale));
                    if (pushed) {
                        pushedJobTaskIds.add(jobTaskId);
                        // 推送成功后删除单个 field，剩余的是待推送任务
                        redisTemplate.opsForHash().delete(reqKey, taskEntry.getKey());
                        // 更新任务进度 completed++（成功+失败都算完成，按 requestId 区分）
                        String pid = (String) session.getAttributes().get("projectId");
                        if (pid != null) {
                            String progressKey = "remote:progress:" + pid;
                            redisTemplate.opsForHash().increment(progressKey, requestId + ":completed", 1);
                        }
                    }
                    // session 不可用时保留 reqKey field，等重连后重新推送
                }
            }
            // 该 requestId 下全部 jobTask 已推送完毕，清理映射
            if (redisTemplate.opsForHash().size(reqKey) == 0) {
                it.remove();
                redisTemplate.delete(reqKey);
            }
        }
    }

    private String resolveResultMessage(TaskStatusEnum status, Locale locale) {
        String key = status.getContent();
        return messageSource.getMessage(key, null, key, locale);
    }

    // ==================== 工具方法 ====================

    /**
     * MobileTaskCategory → 前端 action 字符串映射
     * PL → COMMENT，其他原样返回（LIKE → LIKE）
     */
    private String mapCategoryToAction(MobileTaskCategory category) {
        if (category == null) return null;
        if (category == MobileTaskCategory.PL) return "COMMENT";
        return category.name();
    }

    /**
     * 从 Redis 读取任务进度，按 requestId 分组：
     * { req-001: {action, name, total, completed}, req-002: {action, name, total, completed} }
     * 只有 total > 0 的 requestId 才返回；无任务时返回空对象（固定返回，避免前端闪烁）
     */
    private Map<String, Object> buildTaskProgress(String projectId, Locale locale) {
        Map<String, Object> taskProgress = new LinkedHashMap<>();
        try {
            String progressKey = "remote:progress:" + projectId;
            Map<Object, Object> raw = redisTemplate.opsForHash().entries(progressKey);
            if (raw.isEmpty()) return taskProgress;
            // 按 requestId 分组：field 格式 = {requestId}:action / :nameParam / :total / :completed
            Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
            for (Map.Entry<Object, Object> e : raw.entrySet()) {
                String field = e.getKey().toString();
                int idx = field.indexOf(':');
                if (idx < 0) continue;
                String reqId = field.substring(0, idx);
                String attr = field.substring(idx + 1);
                grouped.computeIfAbsent(reqId, k -> new LinkedHashMap<>()).put(attr, e.getValue());
            }
            // 按 issue 执行顺序排列（Redis List 维护的 requestId 顺序）
            List<String> order = new ArrayList<>();
            try {
                List<Object> rawOrder = redisTemplate.opsForList().range("remote:progress:order:" + projectId, 0, -1);
                if (rawOrder != null) {
                    for (Object o : rawOrder) order.add(o.toString());
                }
            } catch (Exception ignored) {}
            // 先按 order 顺序，再补 order 中没有的（兼容旧数据）
            List<String> sortedReqIds = new ArrayList<>(order);
            for (String reqId : grouped.keySet()) {
                if (!sortedReqIds.contains(reqId)) sortedReqIds.add(reqId);
            }
            for (String reqId : sortedReqIds) {
                Map<String, Object> p = grouped.get(reqId);
                if (p == null) continue;
                int total = parseIntOr(p.get("total"), 0);
                if (total > 0) {
                    String action = p.get("action") != null ? p.get("action").toString() : "";
                    String nameParam = p.get("nameParam") != null ? p.get("nameParam").toString() : "";
                    int completed = Math.min(parseIntOr(p.get("completed"), 0), total); // 上限校验
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("action", action);
                    item.put("name", resolveActionName(action, nameParam, locale));
                    item.put("total", total);
                    item.put("completed", completed);
                    taskProgress.put(reqId, item);
                }
            }
        } catch (Exception e) {
            log.warn("读取任务进度失败, projectId={}", projectId, e);
        }
        return taskProgress;
    }

    /**
     * action + nameParam → i18n 完整展示名
     * 模板 key: ws.remote.control.action.{ACTION}.full（带 {0} 占位符）
     * 如 "点赞范围 +100" / "评论「1 2 3」"
     */
    private String resolveActionName(String action, String nameParam, Locale locale) {
        if (action == null || action.isEmpty()) return "";
        String key = "ws.remote.control.action." + action + ".full";
        String fallback = action + (nameParam.isEmpty() ? "" : " " + nameParam);
        return messageSource.getMessage(key, new Object[]{nameParam}, fallback, locale);
    }

    private int parseIntOr(Object val, int def) {
        if (val == null) return def;
        try {
            return Integer.parseInt(val.toString());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * 解析路径参数，支持两种格式：
     * /ws/remote-control/{projectId}         → parts[3]=projectId
     * /ws/remote-control/{lang}/{projectId}  → parts[3]=lang, parts[4]=projectId
     */
    private Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new LinkedHashMap<>();
        if (path == null) return params;
        String[] parts = path.split("/");
        if (parts.length >= 4) {
            // 最后一段总是 projectId
            String pidCandidate = parts[parts.length - 1];
            try {
                Long.parseLong(pidCandidate);
                params.put("projectId", pidCandidate);
            } catch (NumberFormatException ignored) {
            }
            // 如果倒数第二段不是数字 → 它是 lang
            if (parts.length >= 5) {
                String langCandidate = parts[parts.length - 2];
                try {
                    Long.parseLong(langCandidate);
                } catch (NumberFormatException e) {
                    params.put("lang", langCandidate);
                }
            }
        }
        return params;
    }

    /**
     * 解析 Locale（与 DispatchEventWebSocketHandler 三级回退一致）：
     * 1. 路径参数 lang（session attributes）
     * 2. URL 查询参数 ?lang=zh-CN
     * 3. Accept-Language 请求头
     * 4. 系统默认 Locale
     */
    private Locale resolveLocale(WebSocketSession session) {
        // 1. 路径参数
        String lang = (String) session.getAttributes().get("lang");
        if (StrUtil.isNotBlank(lang)) {
            try {
                return Locale.forLanguageTag(lang);
            } catch (Exception e) {
                log.debug("解析路径lang失败, lang={}", lang, e);
            }
        }
        // 2. URL 查询参数
        if (session.getUri() != null) {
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
        }
        // 3. Accept-Language 请求头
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
        // 4. 系统默认
        return Locale.getDefault();
    }

    private void sendJson(WebSocketSession session, Object data) {
        try {
            if (session.isOpen()) {
                String json = objectMapper.writeValueAsString(data);
                synchronized (session) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (Exception e) {
            log.error("遥控器WS发送失败: sessionId={}", session.getId(), e);
        }
    }

    private void sendError(WebSocketSession session, String msg) {
        try {
            if (session.isOpen()) {
                synchronized (session) {
                    session.sendMessage(new TextMessage("{\"error\":\"" + msg + "\"}"));
                }
            }
        } catch (IOException e) {
            log.error("发送错误消息失败: sessionId={}", session.getId(), e);
        }
    }
}
