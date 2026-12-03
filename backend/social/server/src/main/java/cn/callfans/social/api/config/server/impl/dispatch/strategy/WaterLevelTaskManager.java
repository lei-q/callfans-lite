package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.commons.exception.ServiceException;
import cn.callfans.commons.utils.MessageUtils;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigRepository;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Slf4j
@Component
public class WaterLevelTaskManager {

    private static final int WATER_LEVEL_THREADS = Math.max(4, Runtime.getRuntime().availableProcessors());
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(WATER_LEVEL_THREADS);
    private final Map<Long, ScheduledFuture<?>> tasks = new ConcurrentHashMap<>();

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    /**
     * 水位配置主表仓库 —— 替代旧 water_level_log 读"当前生效水位阈值/坡度/entryMode"。
     * <p>
     * 旧表 social_dispatch_water_level_log 同时混着"配置型行"和"快照型行",
     * 这里改用 UNIQUE (project_id) 主表,语义干净。
     */
    @Resource
    private DispatchWaterLevelConfigRepository waterLevelConfigRepository;

    @Resource
    private DispatchJobTaskRepository jobTaskRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private EventExecutionService eventExecutionService;

    @Resource
    private WaterLevelPolicy waterLevelPolicy;

    @Resource
    private DynamicFormMapper dynamicFormMapper;

    /**
     * 水位日志独立入库服务 —— 委托给它处理 social_dispatch_water_level_log 落库
     * （分钟级持久化 + entryDeviceNum 自动计算）
     */
    @Resource
    private WaterLevelLogPersistenceService waterLevelLogPersistenceService;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 水位配置读/写门面 —— 提供"当前生效水位阈值"动态查询（支持阶梯增长语义）。
     * <p>
     * 不再依赖主表 {@code waterLevel} 字段（已移除），改为从子表 det 的阶梯点里
     * 找 {@code time_point <= NOW()} 的最大那条。
     */
    @Resource
    private WaterLevelConfigPersistenceService waterLevelConfigPersistenceService;

    /**
     * 容器完全启动后恢复执行中项目的水位监控。
     * <p>
     * 使用 {@link ApplicationReadyEvent} 而非 {@code @PostConstruct}：
     * 后者在 Spring 容器 refresh 过程中触发，此时 BeanFactory 尚未激活，
     * 定时任务 initialDelay=0 立即执行会因 {@code SpringUtil.getBean()} 抛
     * {@code IllegalStateException: has not been refreshed yet}。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        List<DispatchProject> executingProjects = dispatchProjectRepository.getService().list(
                new LambdaQueryWrapper<DispatchProject>()
                        .eq(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING)
                        .in(DispatchProject::getBusiness,
                                ProjectBusinessEnum.LIVE_ROOM_OPERATION));
        if (CollUtil.isNotEmpty(executingProjects)) {
            for (DispatchProject project : executingProjects) {
                startMonitoring(project.getId());
            }
            log.info("水位监控启动恢复完成, 恢复项目数={}", executingProjects.size());
        }
    }

    public void startMonitoring(Long projectId) {
        if (tasks.containsKey(projectId)) {
            return;
        }
        // 水位监控为直播间专属能力：口碑维护等其他业务不启动定时任务
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        if (project == null || project.getBusiness() == null || !project.getBusiness().isLiveRoomLike()) {
            log.info("水位监控启动跳过, 项目业务类型非直播间运营, projectId={}", projectId);
            return;
        }
        ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(
                () -> executeWaterLevelCheck(projectId),
                0, 1, TimeUnit.MINUTES);
        tasks.put(projectId, future);
        log.info("水位监控已启动, projectId={}", projectId);
    }

    public void stopMonitoring(Long projectId) {
        ScheduledFuture<?> future = tasks.remove(projectId);
        if (future != null) {
            future.cancel(false);
            log.info("水位监控已停止, projectId={}", projectId);
        }
    }

    public boolean isMonitoring(Long projectId) {
        return tasks.containsKey(projectId);
    }

    private void executeWaterLevelCheck(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null || project.getExecutionStartTime() == null) {
                log.info("项目不存在或未开始执行, projectId={}", projectId);
                return;
            }
            if (project.getBusiness() == null || !project.getBusiness().isLiveRoomLike()) {
                log.warn("项目业务类型不是直播间运营, projectId={}", projectId);
                return;
            }
            if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                log.info("项目未处于执行中,跳过本轮水位监控, projectId={}, status={}", projectId, project.getProjectStatus());
                return;
            }

            Integer currentWaterLevel = waterLevelConfigPersistenceService.getCurrentWaterLevel(
                    projectId, LocalDateTime.now());
            if (currentWaterLevel == null || currentWaterLevel <= 0) {
                log.info("未配置目标水位,跳过本轮监控, projectId={}", projectId);
                return;
            }
            int waterLevelThreshold = currentWaterLevel;

            Integer currentViewers = getCurrentViewerCount(projectId);
            // ★ 修复：首次执行水位任务时缓存还没有直播间人数数据 —— 不再直接 return，
            //   保证"已配置水位数量 → 立即触发入场"。原逻辑把 return 写在 currentViewers == null 处，
            //   导致刚配好水位阈值但人数还没上报时整个监控空转。
            //   离场判断需要人数比较，currentViewers 为 null 时仍跳过（由下面分支控制）。
            if (currentViewers == null) {
                log.info("直播间观看人数缓存不存在, 跳过离场检查, 仅执行水位进入逻辑, projectId={}", projectId);
            }

            // 获取直播间人数（currentViewers 为 null 时不计算峰值，避免 NPE）
            int peakLevel = 0;
            BigDecimal dropRate = BigDecimal.ZERO;
            if (currentViewers != null) {
                peakLevel = computePeakLevel(projectId, currentViewers);
                if (peakLevel > 0) {
                    dropRate = BigDecimal.valueOf(peakLevel - currentViewers)
                            .multiply(BigDecimal.valueOf(100))
                            .divide(BigDecimal.valueOf(peakLevel), 2, RoundingMode.HALF_UP);
                }
            }

            // ★ 落库交给 WaterLevelLogPersistenceService 独立处理（分钟级持久化 + entryDeviceNum 自动计算）
            //   currentViewers 为 null 时由 persistOneMinute 内部兜底从缓存再读一次，仍为空则跳过入库
            waterLevelLogPersistenceService.persistOneMinute(
                    projectId, currentViewers, peakLevel, waterLevelThreshold);


            // 查询水位配置 —— 主表只存 slope/programId/entryMode 等固定项；
            // 当前生效水位阈值需从子表 det 阶梯点动态查（按 time_point <= NOW() 取最大）。
            DispatchWaterLevelConfig latestConfig = waterLevelConfigRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                            .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                            .last("LIMIT 1")
            );
            // currentViewers == null 视为"人数未知且默认 < 水位线"，走入场分支；
            // 离场分支保留原比较 currentViewers > waterLevelThreshold —— currentViewers 为 null 时该比较
            // 自动短路为 false，不会误触发离场。
            if (currentViewers == null || currentViewers < waterLevelThreshold) {
                int slope = latestConfig != null && latestConfig.getSlope() != null ? latestConfig.getSlope() : 1;

                // ★ 修复：水位入场硬上限 = min(peak, waterLevelThreshold)
                //   peak 是 DispatchWaterLevelConfig.peak（水位峰值上限），之前只在 RC 入场侧被检查，
                //   水位入场侧只用 waterLevelThreshold 当上限；当 peak < waterLevelThreshold 时会派超 peak。
                //   取较小值确保设备进入数不超过 peak。
                Integer peak = latestConfig != null ? latestConfig.getPeak() : null;
                int upperBound = WaterLevelPolicy.upperBound(waterLevelThreshold, peak);

                // 统计执行中+执行成功的水位进入任务数量，达到上限后停止触发进入
                long waterLevelTaskCount = waterLevelPolicy.countWaterLevelEntryTasks(projectId);
                if (waterLevelTaskCount >= upperBound) {
                    // ★ 区分两种"达到上限"的语义：
                    //   1) peak 是真正的硬上限（peak < waterLevelThreshold）—— 此时命中的就是 peak，
                    //      抛国际化异常提醒调高水位峰值配置；
                    //   2) 已达到目标水位线（peak >= waterLevelThreshold）—— 任务已达标，
                    //      只打日志静默跳过，下一分钟水位人数自然回落时再恢复入场。
                    boolean peakIsRealCap = WaterLevelPolicy.isPeakRealCap(peak, waterLevelThreshold);
                    if (peakIsRealCap) {
                        log.warn("水位入场占用已达峰值上限, 停止触发进入水位, projectId={}, 占用中={}, peak={}",
                                projectId, waterLevelTaskCount, peak);
                        // 把 peak（而非 upperBound）传给 i18n 消息，文案是「超过水位峰值」。
                        //   异常会被外层 try/catch 捕获并以 ERROR 级别记录，不影响调度循环。
                        throw new ServiceException(MessageUtils.message(
                                "dispatch.water.level.peak.exceeded", peak));
                    }
                    log.info("水位入场占用已达目标水位线, 停止触发进入, projectId={}, 占用中={}, target={}, peak={}",
                            projectId, waterLevelTaskCount, waterLevelThreshold, peak);
                    return;
                }

                int enterCount = (int) Math.min(slope, upperBound - waterLevelTaskCount);

                log.info("直播间人数未达水位线, projectId={}, current={}, peakViewers={}, dropRate={}%, target={}, upperBound={}, peakConfig={}, slope={}, 占用中={}, 本次进入={}",
                        projectId, currentViewers, peakLevel, dropRate, waterLevelThreshold, upperBound, peak, slope, waterLevelTaskCount, enterCount);

                // 按SW类型脚本执行水位进入
                String programId = waterLevelPolicy.findWaterLevelProgramId(project);
                if (StrUtil.isBlank(programId)) {
                    log.warn("SW水位脚本未配置, 跳过设备进入, projectId={}", projectId);
                    return;
                }
                // 从水位日志读 entryMode（不入参时由 executeWaterLevelEntry 兜底为 SMART_MIXED）
                EntryModeEnum entryMode = latestConfig != null &&latestConfig.getEntryMode() != null ? latestConfig.getEntryMode() : EntryModeEnum.SMART_MIXED;
                // ★ 水位是项目级任务,不依赖任何事件 —— 直接传 projectId,不传虚拟 eventId。
                //   旧实现传 {@code -projectId} 虚拟 id 走"取不到事件 → 构造 stub"路径,
                //   后续链路对 null eventId 静默失败,导致条件达到却无动作。
                eventExecutionService.executeWaterLevelEntry(projectId, enterCount, programId, entryMode);
            } else if (currentViewers > waterLevelThreshold) {
                log.info("直播间人数超过水位线,开始离场, projectId={}, current={}, target={}, excess={}",
                        projectId, currentViewers, waterLevelThreshold, currentViewers - waterLevelThreshold);
                performWaterLevelExit(project, currentViewers, waterLevelThreshold);
                log.info("已完成设备离场, projectId={}", projectId);
            } else {
                log.debug("直播间人数等于水位线,不处理, projectId={}, current={}, target={}",
                        projectId, currentViewers, waterLevelThreshold);
            }
        } catch (Exception e) {
            log.error("水位监控检查异常, projectId={}", projectId, e);
        }
    }

    private int computePeakLevel(Long projectId, Integer currentViewers) {
        String peakKey = RedisKeyUtils.WATER_LEVEL_PEAK + projectId;
        Object cached = redisTemplate.opsForValue().get(peakKey);
        Integer peak = null;

        if (cached instanceof Integer) {
            peak = (Integer) cached;
        } else if (cached instanceof String rawStr) {
            // 1. 关键修复1：移除所有NUL空字符 \0
            String cleanStr = rawStr.replaceAll("\0", "");
            // 2. 关键修复2：校验清理后非空 + 纯数字
            if (StrUtil.isNotBlank(cleanStr) && StrUtil.isNumeric(cleanStr)) {
                peak = Integer.parseInt(cleanStr);
            }
        }

        // 当前在线大于历史峰值则更新峰值
        if (peak == null || currentViewers > peak) {
            peak = currentViewers;
        }
        // 写入Redis，只存纯数字，不会再写入NUL脏数据
        redisTemplate.opsForValue().set(peakKey, peak, DispatchConstants.WATER_LEVEL_PEAK_TTL_SECONDS, TimeUnit.SECONDS);
        return peak;
    }

    private Integer getCurrentViewerCount(Long projectId) {
        LiveRoomViewerCache.Cache cache =
                LiveRoomViewerCache.readLatest(redisTemplate, objectMapper, projectId);
        return cache == null ? null : cache.viewerCount;
    }

    private static final int EXIT_DELAY_MIN_SEC = 30;
    private static final int EXIT_DELAY_MAX_SEC = 300;
    private final Random random = new Random();
    private final Set<String> pendingExitDevices = ConcurrentHashMap.newKeySet();

    /** R19：RC 入场保留设备（水位离场候选排除）。 */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.RcReservedDeviceRegistry rcReservedDeviceRegistry;

    private void performWaterLevelExit(DispatchProject project,
                                       int currentViewers, int waterLevelThreshold) {
        List<DynamicForm> dynamicForms = dynamicFormMapper.selectList(new LambdaQueryWrapper<DynamicForm>()
                .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        DynamicForm lcForm = null;
        if (CollUtil.isNotEmpty(dynamicForms)) {
            lcForm = dynamicForms.stream()
                    .filter(f -> MobileTaskCategory.LC.equals(f.getProgramCategory()))
                    .findFirst().orElse(null);
        }
        if (lcForm == null) {
            log.error("LC离场脚本未配置, projectId={}", project.getId());
            return;
        }

        if (currentViewers <= waterLevelThreshold) {
            log.warn("水位离场跳过: currentViewers({}) <= waterLevelThreshold({}), projectId={}",
                    currentViewers, waterLevelThreshold, project.getId());
            return;
        }
        int excess = currentViewers - waterLevelThreshold;

        // 查询设备池中状态为活动中的设备
        List<DispatchDevicePool> activePools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE));
        if (CollUtil.isEmpty(activePools)) return;

        Set<String> activeDeviceIdStrs = activePools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 离场过滤语义（简化为两道过滤）：
        //   ① 设备是活动中                  —— accountStatus = ACTIVE （activePools 已限定）
        //   ② 当前没有任何 IN_EXECUTION 任务 —— 不限 triggerType,正在跑(点赞/评论/水位等)都不能拉,
        //       防止打断 EVENT 派单链：被事件等拉成 ACTIVE 派了点赞任务,此刻触发水位离场时
        //       不能把还在跑点赞的设备拽走。
        // 设备离场成功后由 SyncTaskStatusListen:431 releaseDeviceToPool 释放回 IDLE,
        //   下一分钟 activePools 自然不会再选中,无需额外的"最近已离场"兜底。
        List<Long> activeDeviceIdLongs = activeDeviceIdStrs.stream()
                .map(Long::valueOf).collect(Collectors.toList());

        // 排除 —— 找出当前有任何 IN_EXECUTION 任务的设备（不限 triggerType）：
        Set<String> inExecAnyTypeDeviceIds = CollUtil.isEmpty(activeDeviceIdLongs)
                ? new HashSet<>()
                : jobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, project.getId())
                                .in(DispatchJobTask::getDeviceId, activeDeviceIdLongs)
                                .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION))
                .stream()
                .map(t -> String.valueOf(t.getDeviceId()))
                .collect(Collectors.toSet());

        // R19：RC 入场（直播间人数脚本）保留设备不参与水位离场候选
        Set<String> rcReservedIds = rcReservedDeviceRegistry != null
                ? rcReservedDeviceRegistry.reservedIds(project.getId()) : Set.of();

        // 离场候选 = 活动设备 ∩ 没有 IN_EXECUTION 任何任务 ∖ RC 保留设备
        List<String> exitCandidates = activeDeviceIdStrs.stream()
                .filter(d -> !inExecAnyTypeDeviceIds.contains(d))
                .filter(d -> !rcReservedIds.contains(d))
                .collect(Collectors.toList());

        int exitCount = Math.min(excess, exitCandidates.size());
        List<String> toExit = exitCandidates.subList(0, exitCount);
        log.info("水位离场: projectId={}, excess={}, exitCount={}, 候选数={}, 活动设备={}, 任意任务执行中={}",
                project.getId(), excess, exitCount, exitCandidates.size(),
                activeDeviceIdStrs.size(), inExecAnyTypeDeviceIds.size());

        if (CollUtil.isNotEmpty(toExit)) {
            // 批量：一次 executeScriptsBatch 代替 300+ 次 per-device 串行往返
            eventExecutionService.executeScriptsBatch(project, lcForm, toExit, EventTypeEnum.WATER_LEVEL);
        }
    }

    private void scheduleDelayedExit(DispatchProject project, String deviceId, DynamicForm lcForm, String deviceKey) {
        double mean = (EXIT_DELAY_MIN_SEC + EXIT_DELAY_MAX_SEC) / 2.0;
        double stddev = (EXIT_DELAY_MAX_SEC - EXIT_DELAY_MIN_SEC) / 4.0;
        long delayMs = (long) (Math.max(EXIT_DELAY_MIN_SEC,
                Math.min(EXIT_DELAY_MAX_SEC, mean + random.nextGaussian() * stddev)) * 1000);

        scheduler.schedule(() -> {
            try {
                eventExecutionService.executeScript(project, lcForm, deviceId, EventTypeEnum.WATER_LEVEL);
            } catch (Exception e) {
                log.error("水位离场(高斯延迟)失败: deviceKey={}", deviceKey, e);
            } finally {
                pendingExitDevices.remove(deviceKey);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }
}
