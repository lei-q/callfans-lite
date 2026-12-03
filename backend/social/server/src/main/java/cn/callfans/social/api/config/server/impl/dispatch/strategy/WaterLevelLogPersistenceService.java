package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelLog;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.WaterLevelPushEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelLogRepository;

import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 水位日志独立入库服务 —— 分钟级别落库。
 * <p>
 * 解决原来 {@code WaterLevelTaskManager} 和 {@code LiveRoomViewerMonitorJobHandler} 各自直接
 * 写 {@code social_dispatch_water_level_log} 的耦合问题：
 * <ul>
 *     <li>两个调用方都改成调用本服务的 {@link #persistOneMinute}（{@code LiveRoomViewerMonitorJobHandler}
 *         按需调用，{@code WaterLevelTaskManager} 在每分钟末调用一次）；</li>
 *     <li>本服务独立维护 entryDeviceNum 字段的查询逻辑：统计 {@code dispatch_job_task} 中
 *         执行中的"入场/线索/在线用户/水位"任务，加上已成功的"水位"任务，
 *         按最近入场/离场先后判定（详见 {@link #countEntryDeviceNum}）；</li>
 *     <li>每分钟以 {@code @Scheduled} 主动巡检所有 LIVE_ROOM_OPERATION 项目，补齐遗漏的入库。</li>
 * </ul>
 * <p>
 * 调用方选择：调用 {@link #persistOneMinute} 时需要传入 currentViewers + peakLevel；
 * 若不传（仅触发定时任务），本服务会从 Redis 缓存读 currentViewers，从最新日志读 peakLevel。
 */
@Slf4j
@Service
public class WaterLevelLogPersistenceService {

    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy waterLevelPolicy;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchWaterLevelLogRepository waterLevelLogRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * Spring 事件发布器 —— 水位日志写入后推送 {@link DispatchEventChangedEvent}，
     * 让 {@code WaterLevelWebSocketHandler} 立即刷新当前分钟的 entryCount。
     * <p>
     * 解决"当前分钟先看到 0、十几秒~一分多钟后才更新为正确值"的问题：
     * 之前 {@code persistOneMinute} 写完日志不发布事件，前端只能在下次 :00 整分定时器
     * 或下一次业务事件触发时才能读到最新写入的快照。
     */
    @Resource
    private ApplicationEventPublisher eventPublisher;

    /** 防止 Bean 初始化时与 @PostConstruct 注入循环（保留扩展位） */
    private final AtomicBoolean initialized = new AtomicBoolean(false);

    @PostConstruct
    public void init() {
        initialized.set(true);
        log.info("WaterLevelLogPersistenceService 初始化完成");
    }

    /**
     * 分钟级巡检入口：每分钟第 0 秒触发一次，遍历所有 LIVE_ROOM_OPERATION 且 EXECUTING 的项目。
     * <p>
     * 调用方不需要主动调度，本方法独立工作。
     */
    @Scheduled(cron = "0 * * * * ?")
    public void scheduledPersist() {
        if (!initialized.get()) return;
        try {
            List<DispatchProject> projects = dispatchProjectRepository.getService().list(
                    new LambdaQueryWrapper<DispatchProject>()
                            .eq(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING)
                            .in(DispatchProject::getBusiness,
                                    ProjectBusinessEnum.LIVE_ROOM_OPERATION));
            if (CollUtil.isEmpty(projects)) {
                return;
            }
            for (DispatchProject project : projects) {
                try {
                    persistOneMinute(project.getId(), null, null, null);
                } catch (Exception ex) {
                    log.error("分钟巡检入库异常, projectId={}", project.getId(), ex);
                }
            }
        } catch (Exception e) {
            log.error("分钟巡检调度异常", e);
        }
    }

    /**
     * 主动调用入口：由 {@code WaterLevelTaskManager} / {@code LiveRoomViewerMonitorJobHandler} 在业务回调中调用。
     * <p>
     * 调用方可以传入已知的 currentViewers / peakLevel / waterLevel；传 null 时本服务从 Redis 缓存和最新日志自动读取。
     *
     * @param projectId      项目 ID
     * @param currentViewers 已知当前人数（null → 从 Redis 缓存读）
     * @param peakLevel      已知峰值（null → 从最新日志读）
     * @param waterLevel     已知水位阈值（null → 从最新日志读）
     */
    public void persistOneMinute(Long projectId,
                                 Integer currentViewers,
                                 Integer peakLevel,
                                 Integer waterLevel) {
        if (projectId == null) return;
        try {
            // 数据补全：currentViewers / peakLevel / waterLevel 任一为 null 时从存储读
            if (currentViewers == null || peakLevel == null || waterLevel == null) {
                DispatchWaterLevelLog latest = waterLevelLogRepository.getService().getOne(
                        new LambdaQueryWrapper<DispatchWaterLevelLog>()
                                .eq(DispatchWaterLevelLog::getProjectId, projectId)
                                .orderByDesc(DispatchWaterLevelLog::getRecordTime)
                                .last("LIMIT 1"));
                if (waterLevel == null && latest != null) {
                    waterLevel = latest.getWaterLevel();
                }
                if (peakLevel == null && latest != null) {
                    peakLevel = latest.getPeakLevel();
                }
            }
            if (currentViewers == null) {
                LiveRoomViewerCache.Cache cache = LiveRoomViewerCache.readLatest(redisTemplate, objectMapper, projectId);
                currentViewers = cache != null ? cache.viewerCount : null;
            }
            if (currentViewers == null) {
                log.debug("persistOneMinute: currentViewers 为空, 跳过, projectId={}", projectId);
                return;
            }

            // 统计本分钟在场设备数：执行中的 入场/线索/在线用户/水位 + 已成功水位 − 已成功离场
            int entryDeviceNum = countEntryDeviceNum(projectId);

            // ★ 本分钟直播间结束快照：
            //   1) 缓存总条数不足 10 条 → 默认 isOver=false（开播初期数据稀少，避免被单条抖动误判结束）；
            //   2) 总条数 >= 10 条 → 取最新 5 条，过滤掉没 isOver 字段的（视为未上报，不参与判定），
            //      若任一条 isOver=false 则本分钟写 false，全部 true 才写 true；
            //   3) 过滤后空（最新 5 条都没 isOver 字段）→ 写 null，与现有"未上报"语义一致。
            Boolean isOver = null;
            try {
                List<LiveRoomViewerCache.Cache> caches =
                        LiveRoomViewerCache.readList(redisTemplate, objectMapper, projectId);
                if (CollUtil.isNotEmpty(caches)) {
                    if (caches.size() < 10) {
                        // 数据不足以构成稳定判定 → 默认非结束
                        isOver = Boolean.FALSE;
                    } else {
                        // readList 已按 timestamp 升序排，最新在末尾；不足 5 条则全取
                        int fromIndex = Math.max(0, caches.size() - 50);
                        List<LiveRoomViewerCache.Cache> withIsOver = caches.subList(fromIndex, caches.size()).stream()
                                .filter(c -> c != null && c.isOver != null)
                                .toList();
                        if (CollUtil.isNotEmpty(withIsOver)) {
                            boolean anyFalse = withIsOver.stream().anyMatch(c -> !c.isOver);
                            isOver = !anyFalse;
                        }
                        // 全部 5 条都没 isOver 字段 → isOver 保持 null
                    }
                }
            } catch (Exception cacheEx) {
                log.warn("persistOneMinute: 读 isOver 异常, 写入 null 兜底, projectId={}", projectId, cacheEx);
            }

            DispatchWaterLevelLog waterLog = new DispatchWaterLevelLog();
            waterLog.setProjectId(projectId);
            waterLog.setWaterLevel(waterLevel);
            waterLog.setCurrentLevel(currentViewers);
            waterLog.setPeakLevel(peakLevel);
            waterLog.setDropRate(computeDropRate(currentViewers, peakLevel));
            waterLog.setRecordTime(LocalDateTime.now());
            waterLog.setEntryDeviceNum(entryDeviceNum);
            waterLog.setIsOver(isOver);
            waterLevelLogRepository.getService().save(waterLog);
            log.info("水位日志入库, projectId={}, currentLevel={}, peakLevel={}, entryDeviceNum={}, isOver={}",
                    projectId, currentViewers, peakLevel, entryDeviceNum, isOver);

            // ★ 修复：写库后立即推送 WS，让前端的"当前分钟"及时拿到真实 entryDeviceNum。
            //   之前不推事件，前端要等下一次 :00 整分定时器或业务事件触发才能看到新值，
            //   最坏延迟 ~60s（取决于 WaterLevelTaskManager 偏移与 :00 的距离）。
            if (eventPublisher != null) {
                eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), null));
            }
        } catch (Exception e) {
            log.error("水位日志入库异常, projectId={}", projectId, e);
        }
    }

    /**
     * 进入设备数量统计（R10：统一委托 {@link WaterLevelPolicy#countEntryDevices}，与水位峰值判定同一口径）。
     * <p>
     * 口径：最近一条入场(SW)任务为 SUCCESS/IN_EXECUTION/BE_EXECUTED/IN_QUEUE，且其后没有离场(LC)任务
     * 处于 SUCCESS/IN_EXECUTION/BE_EXECUTED/IN_QUEUE 的设备数。
     *
     * @param projectId 项目id
     * @return 进入设备数量
     */
    private int countEntryDeviceNum(Long projectId) {
        try {
            int n = waterLevelPolicy.countEntryDevices(projectId);
            log.info("entryDeviceNum 明细, projectId={}, 进入数量={}", projectId, n);
            return n;
        } catch (Exception e) {
            log.error("统计 entryDeviceNum 异常, projectId={}", projectId, e);
            return 0;
        }
    }

    /**
     * 计算掉落率 = (peak - current) / peak * 100%；peak <= 0 时返回 0。
     */
    private static java.math.BigDecimal computeDropRate(Integer current, Integer peak) {
        if (current == null || peak == null || peak <= 0) {
            return java.math.BigDecimal.ZERO;
        }
        return java.math.BigDecimal.valueOf(peak - current)
                .multiply(java.math.BigDecimal.valueOf(100))
                .divide(java.math.BigDecimal.valueOf(peak), 2, java.math.RoundingMode.HALF_UP);
    }

    /**
     * 直播间结束"继续"事件入库 —— 由 {@code DispatchController.liveOverContinue} 调用。
     * <p>
     * INSERT 一条仅含 {@code continue_time} 的日志行（{@code currentLevel / waterLevel / peakLevel
     * / entryDeviceNum / dropRate} 全部为 NULL），与普通分钟水位日志区分开：
     * <ul>
     *     <li>同一行 {@code recordTime} 即"用户点击继续那一刻的时间戳"；</li>
     *     <li>{@code continue_time} 是 {@code yyyy-MM-dd HH:mm:ss} 字符串，{@code WaterLevelWebSocketHandler}
     *         每次推送查该项目 {@code continue_time} 最大的那条作为 {@code continueTime} 字段返回前端；</li>
     *     <li>持久化到 DB 解决"前端刷新/重连 WS 后 continueTime 丢失"的问题。</li>
     * </ul>
     * 入库成功后立即发布 {@link WaterLevelPushEvent}（{@code continueTime} 作为参数），
     * {@code WaterLevelWebSocketHandler.@EventListener onWaterLevelPush} 收到后调
     * {@code broadcastByProjectId} 把数据推到本实例 sessions —— 与 {@link #persistOneMinute}
     * 写库后发 {@link DispatchEventChangedEvent} 的模式一致。
     * <p>
     * 失败仅记日志，不抛出 —— 调用方已在外层包了 try-catch。
     */
    public void persistContinue(Long projectId, String continueTime) {
        if (projectId == null) {
            log.warn("persistContinue: projectId 为空, 跳过");
            return;
        }
        if (continueTime == null || continueTime.isEmpty()) {
            log.warn("persistContinue: continueTime 为空, 跳过, projectId={}", projectId);
            return;
        }
        try {
            DispatchWaterLevelLog waterLog = new DispatchWaterLevelLog();
            waterLog.setProjectId(projectId);
            waterLog.setRecordTime(LocalDateTime.now());
            waterLog.setContinueTime(continueTime);
            // ★ 修复：DB 中 isOver 保持 true（直播间确实已结束 —— 用户就是看到结束 UI 才点继续）。
            //   旧实现写 false 会让下一次 WS 推送读到的 dbIsOver=false，
            //   进入 WaterLevelWebSocketHandler 的 (dbHasIsOverField && !isOver) 清 key 分支，
            //   把刚刚由 liveOverContinue SET 的 LIVE_ROOM_OVER_COUNTDOWN 删掉 →
            //   LiveRoomOverCountdownJob 永远扫不到这个 key → 1 分钟后不会自动终止项目。
            //   前端 UI 由 WS Handler 的"继续窗口强制 isOver=false"逻辑（按 continueTime 覆盖
            //   对应分钟帧及其后 N 分钟）保证显示正确，与 DB 中的 isOver 字段解耦。
            waterLog.setIsOver(Boolean.TRUE);
            waterLevelLogRepository.getService().save(waterLog);
            log.info("直播间继续时间入库, projectId={}, continueTime={}", projectId, continueTime);
            // 入库后立即推 WS（与 persistOneMinute 推 DispatchEventChangedEvent 模式一致）：
            // 让前端继续接口触发那一刻立刻拿到 continueTime，不等下一分钟定时推送。
            if (eventPublisher != null) {
                eventPublisher.publishEvent(new WaterLevelPushEvent(String.valueOf(projectId), continueTime));
            }
        } catch (Exception e) {
            log.error("直播间继续时间入库异常, projectId={}, continueTime={}", projectId, continueTime, e);
        }
    }

    /**
     * 读取该项目最近一次 continue_time 非空的记录时间字符串。
     * <p>
     * 由 {@code WaterLevelWebSocketHandler.loadLatestContinueTime} 调用 —— 每次 WS 推送查一次，
     * 保证前端刷新/重连 WS 后仍能拿到本次继续时间。
     * <p>
     * 失败/查不到时返回 null（前端不显示 continueTime 字段）。
     *
     * @param projectId 项目 ID
     * @return {@code yyyy-MM-dd HH:mm:ss} 字符串；查不到时返回 null
     */
    public String loadLatestContinueTime(Long projectId) {
        if (projectId == null) {
            return null;
        }
        try {
            DispatchWaterLevelLog latest = waterLevelLogRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelLog>()
                            .eq(DispatchWaterLevelLog::getProjectId, projectId)
                            .isNotNull(DispatchWaterLevelLog::getContinueTime)
                            .orderByDesc(DispatchWaterLevelLog::getRecordTime)
                            .last("LIMIT 1"));
            return latest != null ? latest.getContinueTime() : null;
        } catch (Exception e) {
            log.error("查询最近 continueTime 异常, projectId={}", projectId, e);
            return null;
        }
    }
}
