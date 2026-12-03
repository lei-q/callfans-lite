package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskLog;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.event.DispatchJobTaskInteractionChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.callfans.social.api.config.api.repository.IDispatchJobTaskInteractionRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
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
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

@Slf4j
@Component
public class JobTaskWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private DispatchJobTaskLogRepository dispatchJobTaskLogRepository;

    @Autowired
    private IDispatchJobTaskInteractionRepository dispatchJobTaskInteractionRepository;

    @Autowired
    private DynamicFormRepository dynamicFormRepository;

    @Autowired(required = false)
    private cn.callfans.social.api.config.api.repository.SystemTaskLogRepository systemTaskLogRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();

    @PostConstruct
    public void init() {
        log.info("JobTaskWebSocketHandler initialized, repository={}, objectMapper={}",
                dispatchJobTaskLogRepository != null, objectMapper != null);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        String path = session.getUri().getPath();
        log.info("任务监控WS连接, sessionId={}, path={}", session.getId(), path);
        Map<String, String> pathParams = parsePathParams(path);
        String projectId = pathParams.get("projectId");
        if (projectId == null) {
            sendError(session, "无法解析projectId");
            return;
        }
        session.getAttributes().put("lang", pathParams.get("lang"));
        sendTaskData(session, projectId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        if ("refresh".equalsIgnoreCase(payload)) {
            String path = session.getUri().getPath();
            String projectId = parsePathParams(path).get("projectId");
            sendTaskData(session, projectId);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("任务监控WS断开, sessionId={}", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        if (exception instanceof IOException) {
            log.warn("任务监控WS连接断开, sessionId={}, message={}", session.getId(), exception.getMessage());
        } else {
            log.error("任务监控WS异常, sessionId={}", session.getId(), exception);
        }
    }

    private void sendTaskData(WebSocketSession session, String projectId) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }
            if (dispatchJobTaskLogRepository == null) {
                sendError(session, "任务日志仓库未注入");
                return;
            }

            Long pid = Long.valueOf(projectId);

            // 指令控制台改为查询 social_dispatch_job_task_log —— 流水账表，按 record_time 倒序取最新 500 条，
            // 保证 IN_EXECUTION → SUCCESS 等中间状态也能在控制台呈现完整指令流（主表是原地 UPDATE，旧状态会丢）。
            List<DispatchJobTaskLog> logs = dispatchJobTaskLogRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTaskLog>()
                            .eq(DispatchJobTaskLog::getProjectId, pid)
                            .orderByDesc(DispatchJobTaskLog::getRecordTime)
                            .last("LIMIT 500"));
            // ★ 批量解析 programId → programName：log.programId 是 String 形式的 DynamicForm.id；
            //   收集本页 500 条非空 programId，转 Long 后 IN 查询 social_dynamic_form 一次拿全部名称，
            //   避免 500 条逐条 N+1 查询。programId 解析失败或 DynamicForm 被删除时跳过（name=null）。
            Set<Long> dynamicFormIds = new HashSet<>();
            for (DispatchJobTaskLog logRow : logs) {
                String pidStr = logRow.getProgramId();
                if (StrUtil.isBlank(pidStr)) continue;
                try {
                    dynamicFormIds.add(Long.valueOf(pidStr));
                } catch (NumberFormatException ignore) {
                    // 历史脏数据：programId 非数字 → 跳过
                }
            }
            Map<Long, String> programNameById = Collections.emptyMap();
            if (!dynamicFormIds.isEmpty() && dynamicFormRepository != null) {
                List<DynamicForm> forms = dynamicFormRepository.getService().listByIds(dynamicFormIds);
                if (CollUtil.isNotEmpty(forms)) {
                    programNameById = forms.stream()
                            .filter(f -> f.getId() != null && f.getProgramName() != null)
                            .collect(Collectors.toMap(DynamicForm::getId, DynamicForm::getProgramName, (a, b) -> a));
                }
            }
            // ★ 批量解析 jobTaskId → likeTotal：social_dispatch_job_task_interaction 1:1 关联 DispatchJobTask，
            //   UPSERT 累加点赞数；收集本页 500 条非空 jobTaskId 一次 in(jobTaskId) 拿全部 likeTotal，
            //   避免 500 条逐条 N+1 查询。jobTaskId 为空 / 查不到记录时 likeNum=0（任务尚未 SUCCESS 或非内容任务）。
            //
            // ★ 修复：必须按外键 job_task_id 查，不能 listByIds(jobTaskIds)——
            //   listByIds 是按主键 id 查，而 entity 的 id 是自增主键，跟 DispatchJobTask.id 完全不是一回事，
            //   用 jobTaskId 列表当 id 列表查永远返回空行，导致 likeNum 恒为 0。
            Set<Long> jobTaskIds = new HashSet<>();
            for (DispatchJobTaskLog logRow : logs) {
                if (logRow.getJobTaskId() != null) {
                    jobTaskIds.add(logRow.getJobTaskId());
                }
            }
            Map<Long, Long> likeTotalByJobTaskId = Collections.emptyMap();
            if (!jobTaskIds.isEmpty() && dispatchJobTaskInteractionRepository != null) {
                try {
                    List<DispatchJobTaskInteraction> interactions =
                            dispatchJobTaskInteractionRepository.getService().list(
                                    new LambdaQueryWrapper<DispatchJobTaskInteraction>()
                                            .select(DispatchJobTaskInteraction::getJobTaskId,
                                                    DispatchJobTaskInteraction::getLikeTotal)
                                            .in(DispatchJobTaskInteraction::getJobTaskId, jobTaskIds));
                    if (CollUtil.isNotEmpty(interactions)) {
                        likeTotalByJobTaskId = interactions.stream()
                                .filter(i -> i.getJobTaskId() != null)
                                .collect(Collectors.toMap(
                                        DispatchJobTaskInteraction::getJobTaskId,
                                        i -> i.getLikeTotal() != null ? i.getLikeTotal() : 0L,
                                        (a, b) -> a));
                    }
                } catch (Exception ex) {
                    log.warn("批量查 job_task_interaction 异常, 降级 likeNum=0, projectId={}, jobTaskCount={}",
                            pid, jobTaskIds.size(), ex);
                }
            }
            // ★ 失败原因 failReason：失败 / 超时 / 取消的任务，按 rpaJobId 批量取 SystemTaskLog.fail_reason，
            //   为空再回退 ai_log（DispatchJobTaskLog 本身没有错误信息字段）；都没有为 null。批量 IN 查询，无 N+1。
            Map<String, String> failReasonByRpaJobId = loadFailReasons(logs, pid);
            List<Map<String, Object>> result = new ArrayList<>();
            Locale locale = resolveLocale(session);
            for (DispatchJobTaskLog logRow : logs) {
                Map<String, Object> map = objectMapper.convertValue(logRow, Map.class);
                if (logRow.getTaskStatus() != null) {
                    String key = logRow.getTaskStatus().getI18nKey();
                    map.put("taskStatusName", messageSource.getMessage(key, null, key, locale));
                }
                if (logRow.getOperationType() != null) {
                    String key = logRow.getOperationType().getI18nKey();
                    map.put("operationTypeName", messageSource.getMessage(key, null, key, locale));
                }
                // ★ 把 programName 注入 map：programId 为空 / 查不到名称时写 null，前端可降级
                if (StrUtil.isNotBlank(logRow.getProgramId())) {
                    try {
                        Long pidLong = Long.valueOf(logRow.getProgramId());
                        map.put("programName", programNameById.get(pidLong));
                    } catch (NumberFormatException ignore) {
                        map.put("programName", null);
                    }
                } else {
                    map.put("programName", null);
                }
                // ★ 注入点赞数 likeNum：来源 social_dispatch_job_task_interaction.like_total，按 jobTaskId 关联；
                //   任务尚未 SUCCESS / 入场离场任务 / interaction 记录缺失 → 0
                Long jobTaskIdForLike = logRow.getJobTaskId();
                map.put("likeNum", jobTaskIdForLike != null
                        ? likeTotalByJobTaskId.getOrDefault(jobTaskIdForLike, 0L)
                        : 0L);
                map.put("failReason", isFailLike(logRow) && StrUtil.isNotBlank(logRow.getRpaJobId())
                        ? failReasonByRpaJobId.get(logRow.getRpaJobId()) : null);
                result.add(map);
            }
            String json = objectMapper.writeValueAsString(result);
            synchronized (session) { session.sendMessage(new TextMessage(json)); }
        } catch (Exception e) {
            log.error("查询或推送任务数据失败, sessionId={}, projectId={}", session.getId(), projectId, e);
            sendError(session, "查询失败: " + e.getMessage());
        }
    }

    private static boolean isFailLike(DispatchJobTaskLog logRow) {
        return logRow.getTaskStatus() == cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL
                || logRow.getTaskStatus() == cn.callfans.social.api.config.api.enums.TaskStatusEnum.TIMEOUT
                || logRow.getTaskStatus() == cn.callfans.social.api.config.api.enums.TaskStatusEnum.CANCEL;
    }

    private Map<String, String> loadFailReasons(List<DispatchJobTaskLog> logs, Long pid) {
        if (systemTaskLogRepository == null || CollUtil.isEmpty(logs)) {
            return Collections.emptyMap();
        }
        Set<String> rpaJobIds = logs.stream()
                .filter(JobTaskWebSocketHandler::isFailLike)
                .map(DispatchJobTaskLog::getRpaJobId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        if (rpaJobIds.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            List<cn.callfans.social.api.config.api.entities.SystemTaskLog> rows =
                    systemTaskLogRepository.getService().list(
                            new LambdaQueryWrapper<cn.callfans.social.api.config.api.entities.SystemTaskLog>()
                                    .select(cn.callfans.social.api.config.api.entities.SystemTaskLog::getRpaJobId,
                                            cn.callfans.social.api.config.api.entities.SystemTaskLog::getFailReason,
                                            cn.callfans.social.api.config.api.entities.SystemTaskLog::getAiLog)
                                    .in(cn.callfans.social.api.config.api.entities.SystemTaskLog::getRpaJobId, rpaJobIds));
            Map<String, String> out = new HashMap<>();
            if (rows != null) {
                for (cn.callfans.social.api.config.api.entities.SystemTaskLog r : rows) {
                    String reason = StrUtil.isNotBlank(r.getFailReason()) ? r.getFailReason()
                            : StrUtil.isNotBlank(r.getAiLog()) ? r.getAiLog() : null;
                    if (reason != null && r.getRpaJobId() != null) {
                        out.putIfAbsent(r.getRpaJobId(), reason);
                    }
                }
            }
            return out;
        } catch (Exception e) {
            log.warn("批量查 SystemTaskLog 失败原因异常, 降级 failReason=null, projectId={}", pid, e);
            return Collections.emptyMap();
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
            broadcastByProjectId(event.getProjectId());
        }
    }

    /**
     * JobTask 互动指标（点赞数 / 评论数）落库后通知 —— 由
     * {@code DispatchJobTaskInteractionServiceImpl.accumulateOnSuccess} 在
     * {@code social_dispatch_job_task_interaction} INSERT/UPDATE 成功后发布。
     * 广播后任务面板的 likeNum 实时刷新；与 {@link #onEventChanged} 解耦，避免
     * 事件级广播与互动级广播耦合到同一入口。
     */
    @EventListener
    public void onJobTaskInteractionChanged(DispatchJobTaskInteractionChangedEvent event) {
        if (event.getProjectId() != null) {
            broadcastByProjectId(event.getProjectId());
        }
    }

    public void broadcastByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (session.isOpen() && projectId.equals(parsePathParams(session.getUri().getPath()).get("projectId"))) {
                sendTaskData(session, projectId);
            }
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

    private Map<String, String> parsePathParams(String path) {
        Map<String, String> params = new HashMap<>();
        if (path == null) return params;
        String[] parts = path.split("/");
        // /ws/dispatch/jobTask/{projectId}  → parts[4]=projectId
        // /ws/dispatch/jobTask/{lang}/{projectId} → parts[4]=lang, parts[5]=projectId
        if (parts.length >= 5) {
            params.put("projectId", parts[parts.length - 1]);
            if (parts.length >= 6) {
                params.put("lang", parts[parts.length - 2]);
            }
        }
        return params;
    }

    private Locale resolveLocale(WebSocketSession session) {
        // 优先从路径参数获取语言 /ws/dispatch/jobTask/{lang}/{projectId}
        String lang = (String) session.getAttributes().get("lang");
        if (StrUtil.isNotBlank(lang)) {
            try {
                return Locale.forLanguageTag(lang);
            } catch (Exception e) {
                log.debug("解析路径lang失败, lang={}", lang, e);
            }
        }
        // 兜底: 从 URL 查询参数 ?lang=zh-CN 获取语言
        String query = session.getUri().getQuery();
        if (StrUtil.isNotBlank(query)) {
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
        // 兜底: 从 Sec-WebSocket-Protocol 头获取
        try {
            List<String> acceptLang = session.getHandshakeHeaders().get("Sec-WebSocket-Protocol");
            if (CollUtil.isNotEmpty(acceptLang)) {
                List<Locale> locales = Locale.LanguageRange.parse(acceptLang.get(0)).stream()
                        .map(range -> Locale.forLanguageTag(range.getRange()))
                        .toList();
                if (!locales.isEmpty()) {
                    return locales.get(0);
                }
            }
        } catch (Exception e) {
            log.debug("解析Sec-WebSocket-Protocol失败, 使用默认locale", e);
        }
        return Locale.getDefault();
    }
}
