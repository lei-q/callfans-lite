package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.event.WaterLevelPushEvent;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelLogPersistenceService;
import cn.callfans.social.api.config.api.service.IDispatchJobTaskInteractionService;
import cn.callfans.social.api.config.api.dto.dispatch.InteractionAggregate;
import cn.callfans.social.api.config.api.vo.dispatch.MetricItemVO;
import cn.callfans.social.api.config.server.service.clue.CluePersistenceService;
import cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.LIVE_ROOM_OVER_CONTINUE;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.LIVE_ROOM_OVER_COUNTDOWN;

/**
 * 水位 + 监控 合并 WebSocket Handler。
 * <p>
 * 两个路径返回的响应完全一致（一份扁平数组）：
 * <ul>
 *     <li>/ws/dispatch/waterLevel/{projectId}</li>
 *     <li>/ws/dispatch/monitor/{projectId}</li>
 * </ul>
 * <p>
 * 响应 JSON 结构（数组每个元素 = 1 分钟的 chart 点 + 当前 metrics 快照）：
 * <pre>
 * [
 *   { "time": "yyyy-MM-dd HH:mm", "currentLevel": 8, "entryCount": 0, "naturalFlow": 8,
 *     "active_device": "0", "action_throughput": "0", "complete_interact": "0",
 *     "target_water_level": "8", "clue_convert": "0.21", "action_fail_rate": "84.21" },
 *   ...
 * ]
 * </pre>
 * 保留分钟级推送：调度 1 分钟一次，遍历所有 session 推组合数据。
 */
@Slf4j
@Component
public class WaterLevelWebSocketHandler extends TextWebSocketHandler {

    @Autowired
    private DispatchJobTaskRepository jobTaskRepository;

    @Autowired
    private DispatchProjectRepository dispatchProjectRepository;

    /**
     * 水位配置明细子表仓库（social_dispatch_water_level_config_det）：
     * 用于查询每分钟的阶梯配置点（timePoint + waterLevel），构造图表的"配置水位"时间序列。
     * <p>
     * 重构后语义：det 表不再是历史快照表（{@code social_dispatch_water_level_log} 表已废弃），
     * 本表只承载阶梯配置点；图表每分钟的 currentLevel 由本表按 timePoint 取最大历史生效水位。
     */
    @Autowired
    private DispatchWaterLevelConfigDetRepository dispatchWaterLevelConfigDetRepository;

    /**
     * 水位配置读门面 —— 提供"当前生效水位阈值"动态查询（{@code timePoint <= NOW()}）。
     * <p>
     * 图表 metric {@code target_water_level} 与 chart 末尾点的 currentLevel 共用此同一数据源，
     * 避免不同步。
     */
    @Autowired
    private WaterLevelConfigPersistenceService waterLevelConfigPersistenceService;

    /**
     * 设备池仓库（合并自 DispatchMonitorWebSocketHandler）：用于查询 active 设备数
     */
    @Autowired
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 水位日志仓库（social_dispatch_water_level_log）：用于查询每分钟记录的历史水位 currentLevel / entryDeviceNum
     */
    @Autowired
    private DispatchWaterLevelLogRepository waterLevelLogRepository;


    /**
     * 线索转化持久化服务 —— 提供读穿透（Redis miss 时自动回查 DB 并回填 Redis）
     */
    @Autowired
    private CluePersistenceService cluePersistenceService;

    /**
     * JobTask 互动指标 Service —— 用于 {@code complete_interact} 指标读穿透
     * （{@code social_dispatch_job_task_interaction} 表项目级聚合）
     */
    @Autowired
    private IDispatchJobTaskInteractionService interactionService;

    /**
     * Redis 模板 —— 用于直播间结束 15 分钟倒计时 key 的写入/清理。
     * <p>
     * key：{@link cn.callfans.social.api.config.api.utils.RedisKeyUtils#LIVE_ROOM_OVER_COUNTDOWN} + projectId
     * <br>
     * value：首次检测到 {@code isOver=true} 的时间戳（毫秒）。
     * <br>
     * "继续"接口会 DEL 该 key；{@code LiveRoomOverCountdownJob} 每分钟扫描，15 分钟到点则终止项目。
     * <p>
     * 注入说明：admin 模块对泛型 {@code RedisTemplate} 一律用 {@link Resource}（{@link Autowired}
     * 在泛型场景下解析不稳定，本类其它字段无泛型沿用 {@link Autowired} 不受影响）。
     */
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 倒计时默认分钟数：null/非正数时按 15 fallback（与历史硬编码行为一致 + DB DEFAULT 15 兜底）。
     * <p>
     * 用于"点继续后 N 分钟内的 isOver=false 显示窗口"，N 取自 {@code project.liveRoomOverCountdownMinutes}。
     */
    private static final int DEFAULT_COUNTDOWN_MINUTES = 15;

    /**
     * 水位日志入库服务 —— 读最近一次 continue_time 由 {@link WaterLevelLogPersistenceService#loadLatestContinueTime}
     * 统一访问 DB，handler 不直接操作 repository。
     */
    @Autowired
    private WaterLevelLogPersistenceService waterLevelLogPersistenceService;

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "water-level-ws-pusher");
        t.setDaemon(true);
        return t;
    });
    /**
     * 记录每个会话最近一次推送的分钟序号（System.currentTimeMillis() / 60000），
     * 用于在 broadcastCombinedData 中按 session 粒度去重。
     * <p>
     * 之前用 lastSchedulerPushMinute[projectId] 会出现"同项目多个 session 只有一个收到分钟推送"的问题：
     * 第一个 session 推完后会写入 lastSchedulerPushMinute[pid]，后续同项目的 session
     * 直接被跳过，导致前端多个客户端同项目时只看到部分连接有数据。
     * 改为按 session 独立去重后，每个 session 每分钟都能收到一次数据。
     */
    private final Map<String, Long> lastSessionPushMinute = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        log.info("WaterLevelWebSocketHandler initialized (waterLevel + monitor merged)");
        // 初次延迟对齐到下一个整分（秒=0），之后严格每分钟一次，保证 :00 秒推送
        long initialDelay = computeMillisToNextMinute();
        scheduler.scheduleAtFixedRate(this::broadcastCombinedData,
                initialDelay, 60_000L, TimeUnit.MILLISECONDS);
        log.info("WaterLevelWebSocketHandler 定时推送已对齐到分钟边界, initialDelay={}ms", initialDelay);
    }

    /**
     * 计算距下一个整分（秒=0）的毫秒数，用于 scheduleAtFixedRate 的 initialDelay。
     */
    private long computeMillisToNextMinute() {
        LocalDateTime now = LocalDateTime.now();
        long msToNext = 60_000L
                - now.getSecond() * 1000L
                - now.getNano() / 1_000_000L;
        return msToNext <= 0 ? 60_000L : msToNext;
    }

    @PreDestroy
    public void destroy() {
        scheduler.shutdown();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("水位/监控WS连接, sessionId={}, path={}", session.getId(), session.getUri().getPath());
        String projectId = getProjectId(session.getUri().getPath());
        if (projectId == null) {
            sendError(session, "无法解析projectId");
            return;
        }
        sendCombinedData(session, projectId);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        if ("refresh".equalsIgnoreCase(payload)) {
            String projectId = getProjectId(session.getUri().getPath());
            sendCombinedData(session, projectId);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        lastSessionPushMinute.remove(session.getId());
        log.info("水位WS断开, sessionId={}", session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        lastSessionPushMinute.remove(session.getId());
        log.error("水位WS异常, sessionId={}", session.getId(), exception);
    }

    /**
     * 每分钟调度（对齐到分钟边界 :00 秒触发）：遍历活跃会话推组合数据。
     * <p>
     * 通过 lastSessionPushMinute 做"每 session 每分钟一次"的去重：每个 session 独立记录最近一次
     * 被推送的分钟序号，同一分钟重复调度 / 事件触发造成的多次推送会被合并到本 session。
     */
    private void broadcastCombinedData() {
        long currentMinute = System.currentTimeMillis() / 60_000L;
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                continue;
            }
            String projectId = getProjectId(session.getUri().getPath());
            if (projectId == null) {
                continue;
            }
            Long pid;
            try {
                pid = Long.valueOf(projectId);
            } catch (NumberFormatException nfe) {
                continue;
            }
            // 按 session 粒度去重：本 session 在本分钟已推过则跳过
            String sid = session.getId();
            Long lastMinute = lastSessionPushMinute.get(sid);
            if (lastMinute != null && lastMinute == currentMinute) {
                continue;
            }
            DispatchProject project = dispatchProjectRepository.getById(pid);
            // 仅对执行中的项目做分钟级推送；项目结束后由客户端发"refresh"或新建连接触发历史数据查询
            if (project != null && project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                continue;
            }
            sendCombinedData(session, projectId);
            lastSessionPushMinute.put(sid, currentMinute);
        }
    }

    private void sendCombinedData(WebSocketSession session, String projectId) {
        sendCombinedData(session, projectId, null);
    }

    /**
     * 组合推送：水位图表 + 监控指标一起返回（扁平结构，每个 chart 点上挂 metrics 字段）。
     * <p>
     * 两个 WS 路径（waterLevel / monitor）都走这里，前端一次性拿到扁平数组。
     * <p>
     * 响应结构：
     * <pre>
     * [
     *   { "time": "yyyy-MM-dd HH:mm", "currentLevel": 8, "entryCount": 0, "naturalFlow": 8,
     *     "active_device": "0", "action_throughput": "0", "complete_interact": "0",
     *     "target_water_level": "8", "clue_convert": "0.21", "action_fail_rate": "84.21" },
     *   ...
     * ]
     * </pre>
     *
     * @param session      WS 会话
     * @param projectId    项目 ID
     * @param continueTime 非空时附加到 chart 最后一帧（{@code yyyy-MM-dd HH:mm:ss} 字符串），用于直播间
     *                     结束"继续"接口触发即时推送时把当前时间透传给前端；为 null 则不附加。
     */
    private void sendCombinedData(WebSocketSession session, String projectId, String continueTime) {
        try {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }
            // 1) 拉一次当前生效水位（来自阶梯配置 det 子表，按 timePoint <= NOW() 取最大），
            //    chart 与 metrics 共用同一份 currentTargetWaterLevel，避免 chart 末尾点
            //    和 target_water_level metric 各读一份不同源（旧实现读水位日志，新实现读 det 阶梯）。
            Integer currentWaterLevel = loadLatestCurrentLevel(projectId);

            Integer currentTargetWaterLevel = loadCurrentEffectiveWaterLevel(projectId);

            List<Map<String, Object>> chart = buildChartData(session, projectId, currentWaterLevel);
            List<MetricItemVO> metrics = computeMetrics(projectId, currentTargetWaterLevel);

            // 把 metrics 列表按 fieldCode 转成扁平 map（值统一转 String 便于前端直接展示）
            Map<String, String> metricsAsMap = new LinkedHashMap<>();
            if (metrics != null) {
                for (MetricItemVO m : metrics) {
                    if (m.getFieldCode() != null) {
                        Object v = m.getValue();
                        metricsAsMap.put(m.getFieldCode(), v == null ? "" : String.valueOf(v));
                    }
                }
            }

            // 把 metrics 合并到每个 chart 点上
            List<Map<String, Object>> merged = new ArrayList<>();
            List<Map<String, Object>> chartPoints = chart != null ? chart : Collections.emptyList();
            // R12：新增可选字段 nextWaterLevelTarget(Integer)/nextWaterLevelTime(yyyy-MM-dd HH:mm:ss)，无未来阶梯为 null
            WaterLevelConfigPersistenceService.NextStep nextStep = loadNextWaterLevelStep(projectId);
            Integer nextTarget = nextStep != null ? nextStep.waterLevel() : null;
            String nextTime = nextStep != null
                    ? nextStep.time().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : null;
            for (Map<String, Object> point : chartPoints) {
                Map<String, Object> entry = new LinkedHashMap<>(point);
                entry.putAll(metricsAsMap);
                entry.put("nextWaterLevelTarget", nextTarget);
                entry.put("nextWaterLevelTime", nextTime);
                merged.add(entry);
            }

            // 2) 追加未来水位阶梯点 —— 直接拼接 det 子表中 timePoint > chart 最后分钟 的阶梯点，
            //    基于 merged(chart 点 + flat metrics 已合并)追加,使未来点复刻前一条
            //    isDataFrame=true 时能继承完整字段(包括 flat metrics)
            Map<String, String> zeroMetricsAsMap = new LinkedHashMap<>();
            for (String key : metricsAsMap.keySet()) {
                zeroMetricsAsMap.put(key, "0");
            }
            // 前端处理了，后端不需要再额外处理水位
            // merged.addAll(buildFutureStaircasePoints(projectId, merged, zeroMetricsAsMap));

            // 3) ★ 直播间结束字段：读取 LiveRoomViewerCache 最新一条，若 isOver=true 同步管理
            //    15 分钟倒计时 Redis key（首次写入、之后保持），并把 isOver 拼到响应顶层
            //    让前端直接拿到（避免再遍历 chart 点）。
            attachLiveRoomOverFlag(merged, projectId, continueTime);

            String json = objectMapper.writeValueAsString(merged);
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (Exception e) {
            log.error("查询或推送组合数据失败, sessionId={}, projectId={}", session.getId(), projectId, e);
            sendError(session, "查询失败: " + e.getMessage());
        }
    }

    /**
     * 把直播间结束（isOver）字段最后一帧当前态覆盖、（可选）继续时间（continueTime）拼到响应中，
     * 并维护 15 分钟倒计时 Redis key。
     * <p>
     * 行为：
     * <ul>
     *     <li>历史帧的 isOver 已经在 {@link #aggregateByMinute} 里按 {@code social_dispatch_water_level_log.is_over}
     *         carry-forward 写入（缺失的分钟不写字段，前端按 false 兜底）；本方法<b>不再</b>对历史帧做处理。</li>
     *     <li>最后一帧用 {@link LiveRoomViewerCache#readLatest} 取最新一条缓存的 isOver <b>覆盖</b>一次，
     *         确保"当前分钟"立刻反映实时态（避免 DB 写入比用户操作慢一拍的可见延迟）。</li>
     *     <li>continueTime 字段：<b>挂在对应分钟的那一帧上</b>，不是最后一帧。chart 点 {@code time}
     *         格式 {@code yyyy-MM-dd HH:mm}，continueTime 格式 {@code yyyy-MM-dd HH:mm:ss}，
     *         取前 16 位对齐到分钟匹配。匹配的那一帧同时把 {@code isOver} 改成 {@code false}
     *         （用户点击继续那一刻的实际状态是"非结束"），覆盖上面 DB carry-forward 写到同一帧的值。
     *         <p>
     *         数据源优先级：调用方传入（继续接口触发时通过 {@code WaterLevelPushEvent} 带过来）→
     *         回查 {@code WaterLevelLogPersistenceService.loadLatestContinueTime} →
     *         都为空时不附加字段。前端刷新/重连 WS 后仍能拿到本次继续时间（持久化到
     *         {@code social_dispatch_water_level_log.continue_time}）。</li>
     *     <li>读到 isOver=true 且 <b>无"用户已确认"标记</b> 且 倒计时 key 不存在 → SET key = 首次触发时间戳（启动 15 分钟倒计时）；</li>
     *     <li>读到 isOver=true 且 <b>无"用户已确认"标记</b> 且 倒计时 key 已存在 → 不重置时间戳；</li>
     *     <li>读到 isOver=true 且 <b>有"用户已确认"标记</b> → 输出 isOver=false，<b>不</b>重启倒计时（DEL 兜底）；
     *         这是修复"用户点继续后下一分钟又被复活"的关键路径。</li>
     *     <li>缓存里有 isOver 字段且为 false → DEL 倒计时 key + DEL 确认标记（外部清除结束态时同步清状态）；</li>
     *     <li>缓存里缺 isOver 字段 → 不动两个 key（无明确结束信号）。</li>
     * </ul>
     *
     * @param merged       已合并 chart + metrics 的响应数组（原地修改）
     * @param projectId    项目 ID
     * @param continueTime 非 null 时挂到对应分钟帧（{@code yyyy-MM-dd HH:mm:ss} 字符串）；
     *                     由"继续"接口调用方传入当前时间，其他场景传 null
     */
    private void attachLiveRoomOverFlag(List<Map<String, Object>> merged, String projectId, String continueTime) {
        if (projectId == null) {
            return;
        }
        Long pid;
        try {
            pid = Long.valueOf(projectId);
        } catch (NumberFormatException nfe) {
            return;
        }
        // ★ 最后一帧 isOver 数据源：直接读 social_dispatch_water_level_log 最新一条（recordTime 最大），
        //   不再读 Redis LiveRoomViewerCache —— DB 已经是分钟级快照的权威来源，与历史帧同源，
        //   避免"缓存 isOver=true 但分钟日志还没写"造成的最后一帧与历史帧不一致。
        Boolean dbIsOver = null;
        try {
            DispatchWaterLevelLog latestLog = waterLevelLogRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelLog>()
                            .eq(DispatchWaterLevelLog::getProjectId, pid)
                            .orderByDesc(DispatchWaterLevelLog::getRecordTime)
                            .last("LIMIT 1"));
            if (latestLog != null) {
                dbIsOver = latestLog.getIsOver();
            }
        } catch (Exception e) {
            log.warn("读取最新水位日志 isOver 异常, projectId={}", projectId, e);
        }
        boolean isOver = Boolean.TRUE.equals(dbIsOver);
        // DB 这一行有 isOver 字段（无论 true/false）→ 视为 DB 已明确上报过；null → 视为未上报。
        boolean dbHasIsOverField = dbIsOver != null;

        String countdownKey = LIVE_ROOM_OVER_COUNTDOWN + projectId;
        String continueKey = LIVE_ROOM_OVER_CONTINUE + projectId;
        // ★ 新增：检查 continueKey（用户是否已点击"继续"）。
        //   liveOverContinue 会先 SET continueKey=1 再 SET countdownKey=now，
        //   借此告诉 WS 推送"用户已确认，这 15 分钟不要被冲掉"。
        boolean userContinued = false;
        try {
            userContinued = Boolean.TRUE.equals(redisTemplate.hasKey(continueKey));
        } catch (Exception ex) {
            log.warn("读取 continueKey 异常, projectId={}", projectId, ex);
        }
        try {
            if (isOver && !userContinued) {
                // 仅当倒计时 key 不存在时才首次写入；后续推送不重置时间戳。
                // 注意：用户点击"继续"后倒计时 key 由 liveOverContinue 接口重新 SET，
                // 本分支不做 DEL，避免把刚刚 SET 的新倒计时又删掉。
                // 同时新增 continueKey 短路：用户已点击继续时不再覆盖倒计时起点，
                // 否则缓存 isOver=true 期间每分钟推送都可能在窗口内把倒计时重置成自己
                // 的时间点，导致 15 分钟窗口被反复推后、LiveRoomOverCountdownJob 永远
                // 不到 15 分钟阈值 → 项目不被终止。
                Boolean exists = redisTemplate.hasKey(countdownKey);
                if (Boolean.FALSE.equals(exists)) {
                    redisTemplate.opsForValue().set(countdownKey, System.currentTimeMillis());
                    log.info("直播间已结束, 启动15分钟倒计时, projectId={}", projectId);
                }
            } else if (dbHasIsOverField && !isOver && !userContinued) {
                // isOver=false（外部解除结束态）→ 同步清两个 key，避免陈旧"继续"标记抑制下一轮结束态
                // ★ 修复：加 !userContinued 短路。
                //   用户已点击"继续"时 continueKey 存在（liveOverContinue SET 的），
                //   此时 DB 最新一行仍可能是 isOver=false（persistOneMinute 写库时缓存里大量 false
                //   会聚合出 false），如果不短路会把刚 SET 的 countdownKey/continueKey 一并 DEL，
                //   LiveRoomOverCountdownJob 永远扫不到 key → 1 分钟后项目不会被终止。
                //   isOver=true + userContinued=true 的"继续窗口"分支已在上面 423 行处理；
                //   这里是它的对偶分支：isOver=false 时也不应清 userContinued 期间的两个 key。
                Boolean deletedCountdown = redisTemplate.delete(countdownKey);
                Boolean deletedContinue = redisTemplate.delete(continueKey);
                if (Boolean.TRUE.equals(deletedCountdown) || Boolean.TRUE.equals(deletedContinue)) {
                    log.info("直播间结束状态解除, 已清除倒计时/确认 key, projectId={}", projectId);
                }
            }
            // 其它组合（dbHasIsOverField=false / isOver=true 但 userContinued=true /
            //   dbHasIsOverField && !isOver 但 userContinued=true）：
            //   都不动两个 key，让 liveOverContinue 设的 15 分钟窗口完整保留。
        } catch (Exception e) {
            log.warn("维护直播间结束倒计时 key 异常, projectId={}", projectId, e);
        }

        if (merged.isEmpty()) {
            return;
        }
        Map<String, Object> lastPoint = merged.get(merged.size() - 1);
        if (lastPoint == null) {
            return;
        }

        // 最后一帧：用 social_dispatch_water_level_log 最新一条的 isOver 显式覆盖一次。
        // 历史帧的 isOver 已经在 aggregateByMinute 里从 DB carry-forward 过了；
        // 这一步只是为了"当前分钟"立刻反映 DB 最新一行的实时态，避免用户操作（结束/继续）
        // 和 DB 写入之间的可见延迟。数据源与历史帧完全同源（都是水位日志表的 is_over），
        // 不再读 Redis LiveRoomViewerCache。
        // ★ 新增 userContinued 屏蔽 —— 用户已点击继续时，DB 里的 isOver=true 是"外部系统尚未感知"
        //   的滞后态，前端 UI 不应再展示为结束。
        lastPoint.put("isOver", isOver && !userContinued);

        // continueTime：从 social_dispatch_water_level_log 表读取最近一次 continue_time 非空的记录。
        // 优先使用调用方传入的 continueTime（继续接口触发时通过 WaterLevelPushEvent 带过来），
        // 否则回查数据库——保证前端刷新/重连 WS 后仍能拿到本次继续时间。
        if (continueTime == null || continueTime.isEmpty()) {
            try {
                pid = Long.valueOf(projectId);
            } catch (NumberFormatException nfe) {
                pid = null;
            }
            if (pid != null) {
                continueTime = waterLevelLogPersistenceService.loadLatestContinueTime(pid);
            }
        }
        // continueTime 不是挂在最后一帧，而是挂在对应分钟的那一帧：
        // chart 点的 time 格式是 "yyyy-MM-dd HH:mm"，continueTime 是 "yyyy-MM-dd HH:mm:ss"，
        // 取前 16 位对齐到分钟，遍历 merged 找到匹配的那一点。
        // 匹配的那一点同时把 isOver 改成 false —— 用户点击继续后那分钟的实际状态是"非结束"，
        // 覆盖 aggregateByMinute 里 DB carry-forward 写到同一帧的值。
        // 其它点的 isOver 不动（包括最后一帧保留上面 lastPoint.put("isOver", isOver && !userContinued) 写入的当前态）。
        if (continueTime != null && continueTime.length() >= 16) {
            String continueMinute = continueTime.substring(0, 16);
            for (Map<String, Object> point : merged) {
                Object t = point.get("time");
                if (continueMinute.equals(t)) {
                    point.put("continueTime", continueTime);
                    point.put("isOver", false);
                    break;
                }
            }

            // ★ 业务规则：以 continue_time 本身的时间为起点，向后 N 分钟（含）内所有帧的 isOver
            //   都强制为 false，覆盖 aggregateByMinute 里 DB carry-forward 的值。
            //   只读最新一条 continue_time（由 loadLatestContinueTime 保证）；N 分钟窗口
            //   仅作用于响应层 isOver 字段，不影响 Redis countdownKey/continueKey。
            //   ★ N = project.liveRoomOverCountdownMinutes（默认 15），null/非正数按 15 fallback
            try {
                LocalDateTime continueDt = LocalDateTime.parse(continueTime,
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                int minutes = DEFAULT_COUNTDOWN_MINUTES;
                try {
                    DispatchProject project = dispatchProjectRepository.getById(pid);
                    if (project != null && project.getLiveRoomOverCountdownMinutes() != null
                            && project.getLiveRoomOverCountdownMinutes() > 0) {
                        minutes = project.getLiveRoomOverCountdownMinutes();
                    }
                } catch (Exception projectEx) {
                    log.warn("读取项目倒计时分钟数异常, 使用默认值 15, projectId={}", projectId, projectEx);
                }
                LocalDateTime continueEndDt = continueDt.plusMinutes(minutes);
                DateTimeFormatter minuteFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
                for (Map<String, Object> point : merged) {
                    Object t = point.get("time");
                    if (t == null) continue;
                    try {
                        LocalDateTime pointDt = LocalDateTime.parse(t.toString(), minuteFmt);
                        if (!pointDt.isBefore(continueDt) && !pointDt.isAfter(continueEndDt)) {
                            point.put("isOver", false);
                        }
                    } catch (Exception ignore) {
                        // 非 minuteFmt 格式的帧（理论上不会有）跳过
                    }
                }
            } catch (Exception e) {
                log.warn("解析 continueTime 计算倒计时窗口异常, continueTime={}, projectId={}",
                        continueTime, projectId, e);
            }
        }
    }
    /**
     * 构造水位图表数据
     *
     * @param session   用于失败时 sendError；可传 null 只取值不报错
     * @param projectId 项目 ID
     * @return 图表数据；出错时返回 null，且已 sendError
     */
    /**
     * 读取项目最新一条水位日志的 currentLevel（每分钟一条）。
     * <p>
     * 这是 chart 末尾点 currentLevel 与 metric target_water_level 的统一数据源，
     * 避免两个字段分别读 Redis 实时值和水位日志造成的不同步。
     */
    private Integer loadLatestCurrentLevel(String projectId) {
        Integer pid;
        try {
            pid = Integer.valueOf(projectId);
        } catch (NumberFormatException nfe) {
            return null;
        }
        DispatchWaterLevelLog latest = waterLevelLogRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelLog>()
                        .eq(DispatchWaterLevelLog::getProjectId, pid)
                        .isNotNull(DispatchWaterLevelLog::getCurrentLevel)
                        .orderByDesc(DispatchWaterLevelLog::getRecordTime)
                        .last("LIMIT 1"));
        return latest != null && latest.getCurrentLevel() != null ? latest.getCurrentLevel().intValue() : null;
    }

    // ========================================================================================
    // 水位图表数据构造（合并自原 WaterLevelWebSocketHandler 逻辑）
    // ========================================================================================

    /**
     * 构造水位图表数据
     *
     * @param session   用于失败时 sendError；可传 null 只取值不报错
     * @param projectId 项目 ID
     * @return 图表数据；出错时返回 null，且已 sendError
     */
    /**
     * 读取项目当前生效水位阈值（按 timePoint &lt;= NOW() 取阶梯最大那条 det）。
     * <p>
     * 这是 chart 末尾点 currentLevel 与 metric target_water_level 的统一数据源，
     * 两者都来自 {@code social_dispatch_water_level_config_det} 子表的阶梯配置点，
     * <b>不再读 {@code social_dispatch_water_level_log}（已废弃）</b>。
     */
    private Integer loadCurrentEffectiveWaterLevel(String projectId) {
        Long pid;
        try {
            pid = Long.valueOf(projectId);
        } catch (NumberFormatException nfe) {
            return null;
        }
        // R12：无已生效阶梯时回落到最近的未来阶梯（待生效目标），避免目标水位显示 0
        return waterLevelConfigPersistenceService.getDisplayTargetWaterLevel(pid, LocalDateTime.now());
    }

    /** R12：最近未来阶梯（待生效目标）；projectId 非法或无未来阶梯返回 null。 */
    private WaterLevelConfigPersistenceService.NextStep loadNextWaterLevelStep(String projectId) {
        try {
            return waterLevelConfigPersistenceService.getNextWaterLevelStep(Long.valueOf(projectId), LocalDateTime.now());
        } catch (Exception e) {
            return null;
        }
    }

    private List<Map<String, Object>> buildChartData(WebSocketSession session,
                                                     String projectId,
                                                     Integer currentWaterLevel) {
        if (jobTaskRepository == null) {
            if (session != null) sendError(session, "任务仓库未注入");
            return null;
        }

        Long pid = Long.valueOf(projectId);
        DispatchProject project = dispatchProjectRepository.getService().getById(pid);
        if (project == null) {
            if (session != null) sendError(session, "项目不存在");
            return null;
        }

        LocalDateTime startTime;
        if (project.getCreateTime() != null) {
            startTime = project.getCreateTime();
        } else {
            if (session != null) sendError(session, "未找到项目可用开始时间");
            return null;
        }

        // 已完成的项目：数据截止到结束时间，不再往后延伸；提前终止的项目以实际终止时间封顶（R22）
        LocalDateTime endTime = resolveChartEndTime(project, LocalDateTime.now());
        boolean terminalProject = isTerminalProject(project);

        log.info("水位WS查询: projectId={}, executionStartTime={}, createTime={}, 实际开始时间={}, 结束时间={}",
                pid, project.getExecutionStartTime(), project.getCreateTime(), startTime, endTime);

        // entryCount / currentLevel 数据源：直接读 social_dispatch_water_level_log（每分钟一条），
        // 不再统计 DispatchJobTask 触发数；同一分钟由 WaterLevelLogPersistenceService 独立写入。
        // currentLevel 是该分钟当时的实际直播间人数（来自 LiveRoomViewerCache 缓存），
        // 必须按分钟读历史快照，不能用最新一条覆盖所有历史分钟。
        Map<String, Integer> entryDeviceNumByMinute = new LinkedHashMap<>();
        Map<String, Integer> currentLevelByMinute = new LinkedHashMap<>();
        // ★ 每分钟 isOver 快照（来自水位日志表的 is_over 字段，由 persistOneMinute / persistContinue 同步写入）。
        //   缺失时由 aggregateByMinute carry-forward 上一帧已知值，让历史帧也能反映当时直播间是否已结束。
        Map<String, Boolean> isOverByMinute = new LinkedHashMap<>();
        Set<String> activeMinutes = new TreeSet<>();
        DateTimeFormatter minuteFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        List<DispatchWaterLevelLog> waterLevelLogs = waterLevelLogRepository.list(
                new LambdaQueryWrapper<DispatchWaterLevelLog>()
                        .eq(DispatchWaterLevelLog::getProjectId, pid)
                        .ge(DispatchWaterLevelLog::getRecordTime, startTime)
                        .le(DispatchWaterLevelLog::getRecordTime, endTime)
                        .orderByAsc(DispatchWaterLevelLog::getRecordTime));
        if (waterLevelLogs != null) {
            for (DispatchWaterLevelLog waterLevelLog : waterLevelLogs) {
                if (waterLevelLog.getRecordTime() == null) {
                    continue;
                }
                String minuteKey = waterLevelLog.getRecordTime().withSecond(0).withNano(0).format(minuteFmt);
                if (waterLevelLog.getEntryDeviceNum() != null) {
                    entryDeviceNumByMinute.put(minuteKey, waterLevelLog.getEntryDeviceNum());
                }
                // ★ 修复：从水位日志历史快照读每分钟的 currentLevel，
                //   而不是用最新一条水位日志的 currentLevel 覆盖所有历史分钟。
                if (waterLevelLog.getCurrentLevel() != null) {
                    currentLevelByMinute.put(minuteKey, waterLevelLog.getCurrentLevel());
                }
                if (waterLevelLog.getIsOver() != null) {
                    isOverByMinute.put(minuteKey, waterLevelLog.getIsOver());
                }
                activeMinutes.add(minuteKey);
            }
        }
        log.info("水位WS查询: projectId={}, 水位日志数={}, 有entry的分钟数={}, 有isOver的分钟数={}, 当前生效水位={}",
                pid,
                waterLevelLogs == null ? 0 : waterLevelLogs.size(),
                entryDeviceNumByMinute.size(),
                isOverByMinute.size(),
                currentWaterLevel);

        // 拉取时间窗内的水位阶梯配置点（timePoint + waterLevel），构"分钟 → 目标水位"映射
        // 注意：本表是<b>阶梯配置表</b>（不是历史快照表），仅承载调度配置的"目标水位"时间序列；
        //   每分钟 currentLevel 取 floor(timePoint) 的最近一条生效阶梯点。
        TreeMap<LocalDateTime, Integer> targetWaterLevelByMinute = new TreeMap<>();
        List<DispatchWaterLevelConfigDet> configDets = dispatchWaterLevelConfigDetRepository.list(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, pid)
                        .ge(DispatchWaterLevelConfigDet::getTimePoint, startTime)
                        .le(DispatchWaterLevelConfigDet::getTimePoint, endTime)
                        .orderByAsc(DispatchWaterLevelConfigDet::getTimePoint));
        if (configDets != null && !configDets.isEmpty()) {
            for (DispatchWaterLevelConfigDet det : configDets) {
                if (det.getTimePoint() != null && det.getWaterLevel() != null) {
                    LocalDateTime minute = det.getTimePoint().withSecond(0).withNano(0);
                    targetWaterLevelByMinute.put(minute, det.getWaterLevel());
                }
            }
        }
        log.info("水位WS查询: projectId={}, 阶梯配置点数={}, 有配置的分钟数={}, 当前生效水位={}",
                pid,
                configDets == null ? 0 : configDets.size(),
                targetWaterLevelByMinute.size(),
                currentWaterLevel);

        return aggregateByMinute(startTime, endTime, currentWaterLevel, targetWaterLevelByMinute,
                entryDeviceNumByMinute, currentLevelByMinute, isOverByMinute, activeMinutes, terminalProject);
    }

    /**
     * 追加未来水位阶梯点 —— 从 {@code social_dispatch_water_level_config_det} 阶梯配置表
     * 查 {@code timePoint > chart 最后分钟} 的所有阶梯点，每个点仅 {@code time + currentLevel}
     * 取自 det，其他字段（含 metrics）填 0。
     * <p>
     * 用途：chart 仅展示历史分钟（按 job 任务触发范围）的水位 floorEntry，<b>无法</b>展示未来
     * 调度但尚未触发的阶梯点。本方法把这些"未来阶梯"以零指标的形式拼接在响应末尾，
     * 让前端能完整可视化"过去已发生 + 未来预设"的水位阶梯全貌。
     * <p>
     * 不重复追加：det 中 {@code timePoint ≤ chart 最后分钟} 的阶梯点已被 chart 的 floorEntry
     * 覆盖（每分钟 currentLevel 取最大历史生效水位），不再追加以免重复。
     *
     * @param projectId        项目 ID
     * @param chartPoints      chart 已生成的点列表（用于确定"最后分钟"锚点）
     * @param zeroMetricsAsMap 零值 metrics map（用于填充未来点的指标字段）
     * @return 未来阶梯点列表（已按 timePoint 升序）
     */
    private List<Map<String, Object>> buildFutureStaircasePoints(String projectId,
                                                                 List<Map<String, Object>> chartPoints,
                                                                 Map<String, String> zeroMetricsAsMap) {
        Long pid;
        try {
            pid = Long.valueOf(projectId);
        } catch (NumberFormatException nfe) {
            return Collections.emptyList();
        }
        DateTimeFormatter parseFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        // 计算 chart 最后分钟（timePoint 锚）—— 未来阶梯点以该锚为起点
        Optional<Map<String, Object>> lastChartMinuteOp = chartPoints.stream()
                .max(Comparator.comparing(chart -> LocalDateTime.parse((String) chart.get("time"), parseFmt)));
        if (lastChartMinuteOp.isEmpty()) {
            // 没有 chart 点:无锚可循,直接返回(不补 drift)
            return Collections.emptyList();
        }
        LocalDateTime last = LocalDateTime.parse((String) lastChartMinuteOp.get().get("time"), parseFmt);

        List<DispatchWaterLevelConfigDet> futureDets = dispatchWaterLevelConfigDetRepository.list(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, pid)
                        .gt(DispatchWaterLevelConfigDet::getTimePoint, last)
                        .orderByAsc(DispatchWaterLevelConfigDet::getTimePoint));

        List<Map<String, Object>> result = new ArrayList<>();
        // 无 future dets:最后一帧仍是 chart 的 isDataFrame=true,按规则不补 drift
        if (futureDets == null || futureDets.isEmpty()) {
            return result;
        }

        for (DispatchWaterLevelConfigDet det : futureDets) {
            if (det.getTimePoint() == null || det.getWaterLevel() == null) {
                continue;
            }
            // 复刻前一条 isDataFrame=true 的数据(result 倒序优先,再到 chartPoints);无源时默认 0
            Map<String, Object> sourcePoint = findLastDataFrameTrue(result, chartPoints);
            Map<String, Object> point;
            if (sourcePoint != null) {
                point = new LinkedHashMap<>(sourcePoint);
            } else {
                point = new LinkedHashMap<>(zeroMetricsAsMap);
            }
            point.put("isDataFrame", false);
            point.put("time", det.getTimePoint().withSecond(0).withNano(0).format(parseFmt));
            // ★ 阶梯预设值:直接取 det.waterLevel(不依赖 floorEntry)
            point.put("target_water_level", det.getWaterLevel());
            result.add(point);
        }

        // 补最后一帧 drift:仅当最后一帧 isDataFrame=false 才补(否则不补);
        // time = 已追加未来点的最后一条 time + 1h;数据 = result+chartPoints 里最后一条 isDataFrame=true
        if (!result.isEmpty() && Boolean.FALSE.equals(result.get(result.size() - 1).get("isDataFrame"))) {
            Map<String, Object> sourcePoint = findLastDataFrameTrue(result, chartPoints);
            Map<String, Object> lastAppended = result.get(result.size() - 1);
            if (sourcePoint != null) {
                LocalDateTime lastAppendedTime = LocalDateTime.parse((String) lastAppended.get("time"), parseFmt);
                Map<String, Object> drift = new LinkedHashMap<>(sourcePoint);
                drift.put("isDataFrame", false);
                drift.put("time", lastAppendedTime.plusHours(1).withSecond(0).withNano(0).format(parseFmt));
                result.add(drift);
            }
        }

        log.info("水位WS追加未来阶梯点: projectId={}, chart锚点={}, 追加数={}",
                pid, lastChartMinuteOp.get(), result.size());
        return result;
    }

    /**
     * 在 result 倒序找 isDataFrame=true,找不到再到 chartPoints 倒序找;都没有返回 null。
     */
    private static Map<String, Object> findLastDataFrameTrue(List<Map<String, Object>> result,
                                                              List<Map<String, Object>> chartPoints) {
        for (int i = result.size() - 1; i >= 0; i--) {
            Map<String, Object> p = result.get(i);
            if (Boolean.TRUE.equals(p.get("isDataFrame"))) {
                return p;
            }
        }
        if (chartPoints != null) {
            for (int i = chartPoints.size() - 1; i >= 0; i--) {
                Map<String, Object> p = chartPoints.get(i);
                if (Boolean.TRUE.equals(p.get("isDataFrame"))) {
                    return p;
                }
            }
        }
        return null;
    }

    /** R22：项目是否已终态（FINISHED）。终态项目的水位图不再做 ±5 分钟窗口扩展、不延伸到当前分钟。 */
    static boolean isTerminalProject(DispatchProject project) {
        return project != null && project.getProjectStatus() == cn.callfans.social.api.config.api.enums.ProjectStatusEnum.FINISHED;
    }

    /**
     * R22：水位图数据截止时间。
     * <ul>
     *   <li>有实际终止时间（提前终止）→ 取 actualEndTime（不晚于计划 endTime）；</li>
     *   <li>计划 endTime 已过 → endTime；</li>
     *   <li>否则 → now（执行中，实时）。</li>
     * </ul>
     */
    static LocalDateTime resolveChartEndTime(DispatchProject project, LocalDateTime now) {
        LocalDateTime planned = project.getEndTime();
        LocalDateTime actual = project.getActualEndTime();
        if (actual != null) {
            return planned != null && planned.isBefore(actual) ? planned : actual;
        }
        if (planned != null && !planned.isAfter(now)) {
            return planned;
        }
        return now;
    }

    private List<Map<String, Object>> aggregateByMinute(LocalDateTime startTime,
                                                        LocalDateTime endTime,
                                                        Integer currentWaterLevel,
                                                        TreeMap<LocalDateTime, Integer> targetWaterLevelByMinute,
                                                        Map<String, Integer> entryDeviceNumByMinute,
                                                        Map<String, Integer> currentLevelByMinute,
                                                        Map<String, Boolean> isOverByMinute,
                                                        Set<String> activeMinutes,
                                                        boolean terminalProject) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        // 防止跨天/跨月项目生成海量空数据点：仅输出有水位日志的分钟及其前后 5 分钟的扩展窗口
        LocalDateTime cursor = startTime.withSecond(0).withNano(0);
        LocalDateTime end = endTime.withSecond(0).withNano(0);
        // 强制上限：单次推送最多 1440 个点（24 小时 * 60 分钟），超过则按"最近 24 小时窗口"截取
        final int MAX_POINTS = 1440;
        int startTargetLevel = currentWaterLevel != null ? currentWaterLevel : 0;
        if (activeMinutes.isEmpty()) {
            // 没有水位日志：返回 1 个起点快照，避免前端"暂无数据"误判
            // currentLevel = 该分钟生效的阶梯目标水位（floorEntry），无任何阶梯点时取 currentTargetWaterLevel
            List<Map<String, Object>> empty = new ArrayList<>();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("isDataFrame", true);
            point.put("time", cursor.format(fmt));
            point.put("currentLevel", startTargetLevel);
            point.put("entryCount", 0);
            point.put("naturalFlow", startTargetLevel);
            empty.add(point);
            return empty;
        }

        // 计算有效窗口：以"第一条水位日志"和"最后一条水位日志"为锚点，前后各扩展 5 分钟
        String firstActive = activeMinutes.iterator().next();
        String lastActive = null;
        for (String s : activeMinutes) lastActive = s;

        LocalDateTime firstActiveDt = LocalDateTime.parse(firstActive, fmt);
        LocalDateTime lastActiveDt = LocalDateTime.parse(lastActive, fmt);

        // R22：终态项目不做 ±5 分钟扩展（旧：首尾各扩展 5 分钟，提前终止后多出数据）
        int extendMinutes = terminalProject ? 0 : 5;
        cursor = firstActiveDt.minusMinutes(extendMinutes);
        LocalDateTime effectiveEnd = lastActiveDt.plusMinutes(extendMinutes);
        // ★ 已结束项目：用"最后一条日志 + 5min"作为固定边界（不延展到当前时间）。
        //   旧实现不管项目是否结束都把 effectiveEnd 拉到 nowMinute，导致已结束项目
        //   多次查询返回的数据范围都一样（都延展到当前时间）。
        //   现在区分：endTime < now → 已结束 → 严格按 lastActive+5min 截取；否则用 nowMinute 实时。
        if (terminalProject || end.isBefore(LocalDateTime.now())) {
            // 已结束：边界固定为 lastActive+5min（不超过 endTime）
            if (effectiveEnd.isAfter(end)) effectiveEnd = end;
        } else {
            // 执行中：延展到当前分钟（实时）
            LocalDateTime nowMinute = LocalDateTime.now().withSecond(0).withNano(0);
            if (effectiveEnd.isBefore(nowMinute)) {
                effectiveEnd = nowMinute;
            }
            if (effectiveEnd.isAfter(end)) effectiveEnd = end;
        }

        long totalMinutes = java.time.Duration.between(cursor, effectiveEnd).toMinutes();
        if (totalMinutes > MAX_POINTS) {
            cursor = effectiveEnd.minusMinutes(MAX_POINTS);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        // ★ isOver carry-forward：当前分钟有 DB 记录 → 刷新最新已知值；缺失 → 保留上一帧已知值；
        //   直至本帧之前没有任何上报时（null），不写 point 的 isOver 字段，前端按 false 兜底。
        Boolean carriedIsOver = null;
        while (!cursor.isAfter(effectiveEnd)) {
            String minuteKey = cursor.format(fmt);
            // ★ 修复：每分钟的 currentLevel 只用实际水位日志里的历史快照，
            //   没有快照时（窗口扩展部分）直接置 0，不再回退到阶梯配置 floorEntry。
            //   阶梯配置（targetWaterLevelByMinute）是 target_water_level 的数据源，
            //   不是 currentLevel —— 混用会让没有水位日志的分钟（如扩展窗口前后 5min）
            //   也显示 currentLevel 数据，与实际不符（例如 11:16 错拿阶梯点 79 当水位）。
            Integer minuteCurrentLevel = currentLevelByMinute.get(minuteKey);
            int targetLevel = minuteCurrentLevel != null ? minuteCurrentLevel : 0;
            // ★ entryCount 直接取 social_dispatch_water_level_log.entry_device_num，
            //   不再统计 DispatchJobTask 触发数。
            int entryCount = entryDeviceNumByMinute.getOrDefault(minuteKey, 0);
            // ★ 业务规则：设备进入数量 > 直播间人数(currentLevel) 时，封顶为 currentLevel。
            //   派单设备数不应超过直播间实际人数的物理上限；封顶后 naturalFlow 不会再为负。
            if (entryCount > targetLevel) {
                entryCount = targetLevel;
            }
            int naturalFlow = targetLevel - entryCount;
            // ★ isOver：DB 这一分钟有记录则刷新 carry-forward，没有则保持上一帧值
            if (isOverByMinute != null) {
                Boolean minuteIsOver = isOverByMinute.get(minuteKey);
                if (minuteIsOver != null) {
                    carriedIsOver = minuteIsOver;
                }
            }
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("isDataFrame", true);
            point.put("time", minuteKey);
            point.put("currentLevel", targetLevel);
            point.put("entryCount", entryCount);
            point.put("naturalFlow", naturalFlow);
            if (carriedIsOver != null) {
                point.put("isOver", Boolean.TRUE.equals(carriedIsOver));
            }
            result.add(point);
            cursor = cursor.plusMinutes(1);
        }

        return result;
    }

    // ========================================================================================
    // 监控指标数据构造（合并自 DispatchMonitorWebSocketHandler.computeMetrics）
    // ========================================================================================

    private List<MetricItemVO> computeMetrics(String projectIdStr, Integer currentTargetWaterLevel) {
        Long projectId = Long.valueOf(projectIdStr);
        List<MetricItemVO> list = new ArrayList<>();
        DecimalFormat df = new DecimalFormat("#.##");

        // 1. 当前活跃设备（台）
        long activeDeviceCount = dispatchDevicePoolRepository.getService().count(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE));
        list.add(createMetric("active_device", "当前活跃设备", (int) activeDeviceCount, "台"));

        // 2. 动作吞吐量（已完成互动 / 项目执行分钟数）
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        long totalCompleted = 0;
        long executedSecs = project != null && project.getExecutedSeconds() != null ? project.getExecutedSeconds() : 0;
        if (executedSecs > 0) {
            totalCompleted = jobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS)
                            .isNotNull(DispatchJobTask::getFinishTime));
        }
        double throughput = executedSecs > 0 ? (double) totalCompleted / (executedSecs / 60.0) : 0;
        list.add(createMetric("action_throughput", "动作吞吐量", (int) Math.round(throughput), "动作/分钟"));

        // 3. 已完成互动 —— 改读 social_dispatch_job_task_interaction 表(Σ like_total + Σ comment_count)
        //    action_throughput 仍用 count(SUCCESS) 计算分母,不要复用 totalCompleted
        InteractionAggregate interaction = interactionService.getProjectInteraction(projectId);
        list.add(createMetric("complete_interact", "已完成互动", interaction.total(), ""));

        // 4. 目标水位 = 当前生效的阶梯水位（timePoint <= NOW() 取 det 最大）
        //    与 chart 末尾点同源：来自 social_dispatch_water_level_config_det 阶梯配置点，
        //    不再读 social_dispatch_water_level_log（已废弃），确保两个数据源严格同步
        long targetWaterLevelValue = currentTargetWaterLevel != null ? currentTargetWaterLevel : 0L;
        list.add(createMetric("target_water_level", "目标水位", targetWaterLevelValue, "人"));

        // 5. 线索转化（两个 Redis key 合并统计：online_user List + live_comment Set，
        //    基数 = 跨两个 key 按 unique_id 去重后的独立用户数）
        long clueConvert = countUniqueClueUsers(projectId);
        list.add(createMetric("clue_convert", "线索转化", clueConvert, ""));

        // 6. 峰值
        long peak = countPeak(projectId);
        list.add(createMetric("peak", "线索转化", peak, ""));


        // 6. 动作失败率（失败数/已执行总数 * 100%）
        long totalExecuted = jobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .ne(DispatchJobTask::getTaskStatus, TaskStatusEnum.BE_EXECUTED));
        long failedTasks = jobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL));
        String failRate;
        if (totalExecuted > 0) {
            double rate = (double) failedTasks / totalExecuted * 100;
            failRate = df.format(rate);
        } else {
            failRate = "0";
        }
        list.add(createMetric("action_fail_rate", "动作失败率", failRate, "%"));

        return list;
    }

    private long countPeak(Long projectId) {
        Integer peak = waterLevelConfigPersistenceService.getPeak(projectId);
        return peak != null ? Long.valueOf(peak) : 0L;
    }

    private MetricItemVO createMetric(String fieldCode, String fieldName, Object value, String unit) {
        MetricItemVO vo = new MetricItemVO();
        vo.setFieldCode(fieldCode);
        vo.setFieldName(fieldName);
        vo.setValue(value);
        vo.setUnit(unit);
        return vo;
    }

    /**
     * 统计项目下线索转化总量。
     * <p>
     * 走 {@link CluePersistenceService} 读穿透 —— Redis miss 时自动回查
     * {@code social_clue_record} 并回填 Redis。两个 channel 是不同维度的线索，
     * 独立计数，不按 uniqueId 做并集：
     * <ul>
     *     <li>{@code online_user} 在 Redis 里是 List → {@code loadOnlineUserClues} 已按
     *         uniqueId 去重入 {@code UserCounterMap}（keyed），其 size 即去重后的线索用户数</li>
     *     <li>{@code live_comment} 在 Redis 里是 Set，本身已去重，
     *         {@code loadLiveCommentClues} 返回 List 的 size 即线索数</li>
     * </ul>
     * 返回两者之和作为项目级线索转化总量。
     */
    private long countUniqueClueUsers(Long projectId) {
        if (projectId == null) {
            return 0;
        }
        try {
            CluePersistenceService.UserCounterMap onlineUsers =
                    cluePersistenceService.loadOnlineUserClues(projectId);
            List<CluePersistenceService.LiveCommentEntry> liveComments =
                    cluePersistenceService.loadLiveCommentClues(projectId);
            return (long) onlineUsers.size() + liveComments.size();
        } catch (Exception e) {
            log.warn("读线索（读穿透）异常, projectId={}", projectId, e);
            return 0;
        }
    }

    // ========================================================================================
    // 广播 / 关闭 / 事件监听
    // ========================================================================================

    /**
     * 主动广播（被 ProjectLifecycleListener 在项目结束时调用、继续接口触发即时推送）：仅对当前项目会话推组合数据
     * <p>
     * 关键诊断：会显式打出 {@code 总会话数 / 匹配会话数 / 命中 sessionId}，避免"零匹配"时静默无日志
     * （之前没有这段日志，HTTP 端调用方只能看到控制器 INFO，看不到 WS 这一侧为什么没推）。
     */
    public void broadcastByProjectId(String projectId) {
        broadcastByProjectId(projectId, null);
    }

    /**
     * 同上，但额外把 {@code continueTime}（{@code yyyy-MM-dd HH:mm:ss} 字符串）附加到推送的最后一帧。
     * 用于直播间结束"继续"接口触发即时推送时把当前时间透传给前端。
     * <p>
     * 注意：本方法<b>只对本实例的 sessions 生效</b>。多实例部署时 HTTP 与 WS 落在不同实例上
     * 会导致推送不到——这是当前设计的取舍（不引入跨实例广播带来的复杂度）。
     */
    public void broadcastByProjectId(String projectId, String continueTime) {
        int total = sessions.size();
        int matched = 0;
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                continue;
            }
            String sessionProjectId = getProjectId(session.getUri().getPath());
            if (projectId.equals(sessionProjectId)) {
                matched++;
                sendCombinedData(session, projectId, continueTime);
            }
        }
        log.info("水位WS广播: projectId={}, 总会话={}, 匹配推送={}", projectId, total, matched);
    }

    /**
     * 事件变更事件：合并自 DispatchMonitorWebSocketHandler.onEventChanged
     * 触发后给该项目所有会话推组合数据
     * <p>
     * ★ 修复：项目结束后跳过事件驱动WS推送。<br>
     * 紧急终止 / 正常结束后，{@code terminateProjectAsync} 步骤 4.5 仍会异步触发 LC 离场脚本，
     * 离场脚本在 RPA 端执行完会回传 CANCEL/SUCCESS/FAIL，被 {@code SyncTaskStatusListen} 消费后
     * 反复 {@code publishEvent(new DispatchEventChangedEvent(...))} —— 不加过滤就会持续推送 WS。
     * 项目结束后仅由 {@link ProjectLifecycleListener} 在 FINISHED 时主动调一次
     * {@link #broadcastByProjectId} 推历史快照，事件路径全部跳过，与
     * {@link #broadcastCombinedData} 里的 EXECUTING 检查保持一致。
     */
    @EventListener
    public void onEventChanged(DispatchEventChangedEvent event) {
        if (event.getProjectId() == null) {
            return;
        }
        Long pid;
        try {
            pid = Long.valueOf(event.getProjectId());
        } catch (NumberFormatException nfe) {
            return;
        }
        DispatchProject project = dispatchProjectRepository.getById(pid);
        if (project != null && project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.debug("项目已结束, 跳过事件驱动WS推送, projectId={}, status={}", pid, project.getProjectStatus());
            return;
        }
        broadcastByProjectId(event.getProjectId());
    }

    /**
     * 水位 WS 推送事件 —— 由直播间结束"继续"接口发布
     * （{@code DispatchController.liveOverContinue} → {@code ApplicationEventPublisher.publishEvent}）。
     * <p>
     * 收到事件后调用 {@link #broadcastByProjectId(String, String)} 把数据推到本实例 sessions，
     * 与 {@link #onEventChanged} 模式一致（{@code JobTaskWebSocketHandler.onJobTaskInteractionChanged}）。
     * <p>
     * 事件为 Spring 应用内事件，JVM 局部生效；多实例部署下 HTTP 与 WS 落在不同实例时不会跨 JVM 传播——
     * 与项目里其它 {@code @EventListener} 处理范围一致，跨实例由部署层兜底。
     */
    @EventListener
    public void onWaterLevelPush(WaterLevelPushEvent event) {
        if (event == null || event.getProjectId() == null) {
            return;
        }
        broadcastByProjectId(event.getProjectId(), event.getContinueTime());
    }

    public void closeByProjectId(String projectId) {
        for (WebSocketSession session : sessions) {
            if (session.isOpen() && projectId.equals(getProjectId(session.getUri().getPath()))) {
                try {
                    session.close(CloseStatus.GOING_AWAY);
                } catch (IOException e) {
                    log.error("关闭WS失败, sessionId={}", session.getId(), e);
                }
            }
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
            log.error("发送错误消息失败, sessionId={}", session.getId(), e);
        }
    }

    private String getProjectId(String path) {
        if (path == null) return null;
        String[] parts = path.split("/");
        if (parts.length > 0) {
            return parts[parts.length - 1];
        }
        return null;
    }
}
