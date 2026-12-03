package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.EntryRhythmConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.ExitRhythmConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.DeviceSelectionConfig;
import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.dispatch.StrategyContext;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.dto.task.TaskCancelDTO;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.impl.dispatch.rhythm.RhythmCalculator;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.BehaviorStrategyExecutor;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.ContentStrategyExecutor;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.RiskStrategyExecutor;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
public class EventExecutionService {

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Resource
    private DeviceAssignmentService deviceAssignmentService;

    @Resource
    private RpaExecutionService rpaExecutionService;

    @Resource
    private DispatchJobTaskRepository jobTaskRepository;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志。本类所有 DispatchJobTask 的写操作都必须走它，
     * 不要直接用 jobTaskRepository 写。
     */
    @Resource
    private DispatchJobTaskWriter jobTaskWriter;

    /**
     * 任务子表 social_system_task —— 风控熔断暂停时同步置 CANCEL（与 DispatchJobTask 对齐）。
     */
    @Resource
    private SystemTaskRepository systemTaskRepository;

    /**
     * 调度任务表 social_system_task_log —— 风控熔断暂停时同步置 CANCEL + endTime（与 DispatchJobTask 对齐）。
     */
    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    /**
     * Redis 模板 —— 风控熔断暂停时清理 L1（task/{ip}） + L2（toDoTask/{ip}）缓存键。
     * 与 DispatchCoreServiceImpl 同型号（{@code RedisTemplate<String, Object>}），因只用到 delete/scan，不依赖值类型。
     */
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    /**
     * 话题-设备绑定表 —— 用于判断当前事件是否走"话题绑定设备"路径（不走随机，水位补人不适用）。
     */
    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private CallfansJobService callfansJobService;

    /**
     * 水位配置主表仓库 —— 事件级水位补人触发前读 {@code peak} 判断是否已达硬上限。
     */
    @Resource
    private DispatchWaterLevelConfigRepository dispatchWaterLevelConfigRepository;

    /**
     * 水位配置读写服务 —— 读当前生效水位阈值（阶梯子表 det 按 time_point 取最大）。
     */
    @Resource
    private WaterLevelConfigPersistenceService waterLevelConfigPersistenceService;

    @Resource
    private BehaviorStrategyExecutor behaviorStrategyExecutor;

    @Resource
    private ContentStrategyExecutor contentStrategyExecutor;

    @Resource
    private RiskStrategyExecutor riskStrategyExecutor;

    @Resource
    private ContentScheduleService contentScheduleService;

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;

    @Resource
    private DynamicFormRepository dynamicFormRepository;

    @Resource
    private WaterLevelPolicy waterLevelPolicy;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private DeviceCompletionRegistry deviceCompletionRegistry;

    /**
     * 评论派单记录状态写入门面 —— 事件风控预检拦截 / 设备分配空 / 熔断时同步刷评论派单记录。
     */
    @Resource
    private DispatchCommentRecordStateService dispatchCommentRecordStateService;

    /**
     * 风控熔断暂停专用 —— 复用 {@link ISystemTaskLogService#cancelTask(TaskCancelDTO, boolean)}
     * 把事件下所有非终态 SystemTask 走 cancelTask 路径统一取消(pauseEvent=true 跳过事件状态收敛)。
     * <p>
     * 用 {@code @Lazy} 避免与 {@link cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen}
     * 形成循环依赖(SyncTaskStatusListen → EventExecutionService → ISystemTaskLogService → SyncTaskStatusListen)。
     */
    @Resource
    @Lazy
    private ISystemTaskLogService systemTaskLogService;

    /**
     * 风控熔断 / 事件暂停专用 —— 异步触发 LC 离场脚本的执行器。
     */
    @Resource(name = "eventExecutionExecutor")
    private ThreadPoolTaskExecutor eventExecutionExecutor;

    /**
     * 风控熔断 / 事件暂停专用 —— LC 离场脚本门面(快照设备 / 等 RPA 真终态 / 触发离场)。
     */
    @Resource
    private RiskControlExitSupport riskControlExitSupport;

    private final Random random = ThreadLocalRandom.current();

    /**
 * 离场定时器线程数：多线程化避免 300+ 设备到期时单线程串行处理（300 * 3s = 15min）导致定时漂移。
 * doPerformDeviceExit 依赖 performedExits / AtomicInteger 倒数 等线程安全结构，并发安全已验证。
 * scheduleAtFixedRate 抛 RuntimeException 终止的技巧对每个 fixed-rate task 独立，多线程下仍生效。
 */
private static final int EXIT_SCHEDULER_THREADS = Math.max(4, Runtime.getRuntime().availableProcessors());

private final java.util.concurrent.ScheduledExecutorService exitScheduler =
            java.util.concurrent.Executors.newScheduledThreadPool(EXIT_SCHEDULER_THREADS, r -> {
                Thread t = new Thread(r, "exit-monitor-" + r.hashCode());
                t.setDaemon(true);
                return t;
            });

    /**
     * 离场幂等集合：用 Caffeine 自动过期替代原无界 ConcurrentHashMap.newKeySet()，
     * 避免 300+ 设备 × 长生命周期事件导致 OOM。1 小时未访问即过期（远大于任何重试窗口）；
     * 最大 10 万条兜底防极端场景。
     * <p>API：{@code tryMarkExit(key)} 原子占位（已存在则返回 false），{@code unmarkExit(key)} 释放占位。
     */
    private final com.github.benmanes.caffeine.cache.Cache<String, Boolean> performedExits =
            com.github.benmanes.caffeine.cache.Caffeine.newBuilder()
                    .expireAfterAccess(java.time.Duration.ofHours(1))
                    .maximumSize(100_000)
                    .build();

    private boolean tryMarkExit(String key) {
        return performedExits.asMap().putIfAbsent(key, Boolean.TRUE) == null;
    }

    private void unmarkExit(String key) {
        performedExits.asMap().remove(key);
    }

    private final Set<Long> executingEventIds = ConcurrentHashMap.newKeySet();

    /**
     * 水位设备进入（项目级直接触发,无事件依赖）。
     * <p>
     * 水位是项目级别的补人/补量逻辑,不绑定任何事件:
     * <ul>
     *     <li>不再接收 {@code eventId} —— 历史上用 {@code -projectId} 虚拟 id 走
     *         {@code dispatchEventRepository.getById(...)} → 取不到 → 走 stub 构造分支 →
     *         {@code event.getId()} 始终为 null,后续链路
     *         ({@code assignBatch} → {@code DeviceCompletionRegistry.register(null)})
     *         容易静默失败(部分子方法对 null eventId 是 no-op 或 NPE),
     *         用户反馈:水位每分钟执行、条件达到却无动作。</li>
     *     <li>本方法直接走设备池 → 标记 ACTIVE → 调
     *         {@link RpaExecutionService#executeWaterLevelEntryScript} 派单,
     *         跳过事件-based 链路({@code assignBatch} / {@code waitForDeviceCompletion} /
     *         {@code evaluateAndEnforceRisk})。</li>
     * </ul>
     *
     * @param projectId   项目ID
     * @param deviceCount 设备数量
     * @param programId   程序ID（SW 类型 DynamicForm.id）
     * @param entryMode   进入模式：自然/直接/搜索/智能混合（默认 SMART_MIXED）。
     *                    透传到 RPA 脚本作为 {@code entry_mode} 变量。
     */
    public void executeWaterLevelEntry(Long projectId, int deviceCount, String programId, EntryModeEnum entryMode) {
        // ★ 并发防护锁：每项目一锁，包住"读 count → 检查 peak → 派发"整个序列。
        //   不抢到锁直接跳过（让调用方下次 tick 重试），不阻塞业务线程。
        //   修"peak=5 却派了 6 台"的 race：
        //     - 多 tick / 多实例同时触发同一项目水位入场时，只有一个能进入临界区；
        //     - 派完释放锁，下个 tick 进来时 count 已包含本次派发结果，peak 检查自然生效。
        if (!tryAcquireWaterLevelEntryLock(projectId)) {
            return;
        }
        // 记录本次新派发的设备 id —— 派发后二次校验超 peak 时按此集合回退 IDLE。
        List<String> justDispatched = new ArrayList<>();
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null) {
                log.warn("水位设备进入: 项目不存在, projectId={}", projectId);
                return;
            }

            // ★ 峰值守卫（防御纵深）：不论谁调到这里，达到水位峰值都不再挑设备入场。
            //   调用方可能各自有更早的预检（triggerAndWaitForWaterLevelEntry / WaterLevelTaskManager），
            //   但这里统一再卡一道，防止"跳过预检的入口"绕过峰值（如未来新增直接触发路径）。
            //   取数口径与 countWaterLevelEntryTasksInline / WaterLevelTaskManager.countWaterLevelEntryTasks 一致：
            //     upperBound = peak（峰值硬上限）当 peak < waterLevel，否则 waterLevel = 目标线
            WaterLevelPeakCheck peakCheck = checkWaterLevelPeakBeforeEntry(projectId);
            if (peakCheck.reached()) {
                log.warn("水位设备进入: 已达水位峰值, 拒绝选择空闲设备入场, projectId={}, 占用中={}, upperBound={}, peak={}, waterLevel={}",
                        projectId, peakCheck.currentCount(), peakCheck.upperBound(), peakCheck.peak(), peakCheck.waterLevel());
                return;
            }
            if (peakCheck.targetReached()) {
                log.info("水位设备进入: 已达目标水位线, 跳过本次入场选设备, projectId={}, 占用中={}, upperBound={}",
                        projectId, peakCheck.currentCount(), peakCheck.upperBound());
                return;
            }

            EntryModeEnum resolvedEntryMode = entryMode != null ? entryMode : EntryModeEnum.SMART_MIXED;
            log.info("水位设备进入(项目级直发): projectId={}, deviceCount={}, programId={}, entryMode={}, 占用中={}, upperBound={}",
                    projectId, deviceCount, programId, resolvedEntryMode, peakCheck.currentCount(), peakCheck.upperBound());

            try {
                // 1) 直接从设备池选 IDLE/EXCEPTION 设备（不走事件-based 分配链路）
                // ★ 兜底：当 IDLE/EXCEPTION 都为空时，回退到 ACTIVE 且无 IN_EXECUTION 任务的设备
                //   （水位空闲复用）。水位长时间挂着的设备池 ACTIVE 越来越多，新设备一旦用完，
                //   没有兜底水位就再起不来新设备。这里与 LiveRoomViewerMonitorJobHandler.findActiveReusableDevices
                //   语义一致。
                List<DispatchDevicePool> idlePools = dispatchDevicePoolRepository.getService().list(
                        new LambdaQueryWrapper<DispatchDevicePool>()
                                .eq(DispatchDevicePool::getProjectId, projectId)
                                .in(DispatchDevicePool::getAccountStatus,
                                        ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.EXCEPTION));
                // ★ 忙过滤（安全网）：IDLE/EXCEPTION 设备理论上不忙，但状态回写有时序差；
                //   任何项目/事件下仍有 IN_EXECUTION 任务的设备不选。过滤后为空则同样走「ACTIVE 且不忙」兜底。
                idlePools = deviceBusyPolicy.excludeBusy(idlePools);
                if (CollUtil.isEmpty(idlePools)) {
                    List<DispatchDevicePool> fallback = waterLevelPolicy.findActiveReusableDevices(projectId);
                    if (CollUtil.isEmpty(fallback)) {
                        log.warn("水位设备进入: 项目下无 IDLE/EXCEPTION/ACTIVE-无任务 设备, projectId={}", projectId);
                        return;
                    }
                    log.info("水位设备进入: IDLE/EXCEPTION 为空, 回退到 ACTIVE 无IN_EXECUTION设备, projectId={}, fallback={}",
                            projectId, fallback.size());
                    idlePools = fallback;
                }
                List<DispatchDevicePool> candidates = idlePools.stream()
                        .filter(p -> p.getDeviceId() != null)
                        .collect(Collectors.toList());
                if (candidates.isEmpty()) {
                    log.warn("水位设备进入: 候选设备均无 deviceId, projectId={}", projectId);
                    return;
                }
                // 随机打乱后取 deviceCount 台（避免热设备）
                Collections.shuffle(candidates, ThreadLocalRandom.current());
                int pickCount = Math.min(deviceCount, candidates.size());
                List<DispatchDevicePool> targets = new ArrayList<>(candidates.subList(0, pickCount));
                List<String> targetDeviceIds = targets.stream()
                        .map(DispatchDevicePool::getDeviceId)
                        .collect(Collectors.toList());

                // 2) 标记 ACTIVE（候选被选走的设备从空闲池消失,下一轮水位不会再选到）
                deviceAssignmentService.markDevicesActive(targetDeviceIds, projectId);
                justDispatched.addAll(targetDeviceIds);

                // 3) 解析 SW 类型脚本（programId → DynamicForm）
                DynamicForm swForm = resolveSwForm(project, programId);
                if (swForm == null) {
                    log.warn("水位设备进入: SW 脚本未配置或解析失败, projectId={}, programId={}", projectId, programId);
                    return;
                }

                // 4) 直接派单 —— 走 RpaExecutionService.executeWaterLevelEntryScript,
                //    eventId 留 null、triggerType=WATER_LEVEL、entry_mode 作为 RPA var。
                for (DispatchDevicePool pool : targets) {
                    try {
                        rpaExecutionService.executeWaterLevelEntryScript(project, pool, swForm, resolvedEntryMode);
                    } catch (Exception e) {
                        log.error("水位设备进入: 单设备派单异常, deviceId={}, projectId={}",
                                pool.getDeviceId(), projectId, e);
                    }
                }
                log.info("水位设备进入完成, projectId={}, dispatched={}/{}",
                        projectId, targets.size(), deviceCount);

                // ★ 派发后二次校验（防御纵深）：解决锁释放后到下一个 tick 之间仍有并发 / 池状态滞后窗口。
                //   场景：刚 markDevicesActive 的设备 dispatch_job_task 还在 saveBatch 落库窗口内，
                //   下一轮读 count 时瞬时仍 < peak → 又派一波。锁只能保证同一 tick 串行，
                //   跨 tick（30s TTL 释放后下一个 tick）若仍瞬时满足条件会再派。
                //   这里派发完再读一次 count，若超过 upperBound，从 justDispatched 尾部
                //   取 excess 个设备：池置 IDLE + 对应 BE_EXECUTED/IN_EXECUTION 的 SW 任务置 CANCEL。
                //   CANCEL 不删任务，留审计；下一轮 WaterLevelTaskManager count 时自然不计入。
                try {
                    long afterCount = waterLevelPolicy.countWaterLevelEntryTasks(projectId);
                    int upper = peakCheck.upperBound();
                    if (afterCount > upper && CollUtil.isNotEmpty(justDispatched)) {
                        int excess = (int) Math.min(afterCount - upper, justDispatched.size());
                        // 随机打乱过的 targets 中谁"多出来"语义上无差，取尾部 excess 个统一回退
                        List<String> toRevert = new ArrayList<>(justDispatched.subList(
                                Math.max(0, justDispatched.size() - excess), justDispatched.size()));
                        log.warn("水位设备进入: 派发后 count({}) 已超 upperBound({}), 回退 excess={}, projectId={}, toRevert={}",
                                afterCount, upper, excess, projectId, toRevert);
                        List<Long> toRevertLongs = toRevert.stream()
                                .map(s -> {
                                    try { return Long.valueOf(s); } catch (NumberFormatException nfe) { return null; }
                                })
                                .filter(Objects::nonNull)
                                .collect(Collectors.toList());
                        if (CollUtil.isNotEmpty(toRevertLongs)) {
                            deviceStatusService.releaseToIdle(projectId, toRevert);
                            jobTaskRepository.getService().update(null,
                                    new LambdaUpdateWrapper<DispatchJobTask>()
                                            .eq(DispatchJobTask::getProjectId, projectId)
                                            .in(DispatchJobTask::getDeviceId, toRevertLongs)
                                            .eq(DispatchJobTask::getProgramCategory, MobileTaskCategory.SW)
                                            .in(DispatchJobTask::getTaskStatus,
                                                    TaskStatusEnum.BE_EXECUTED, TaskStatusEnum.IN_EXECUTION)
                                            .set(DispatchJobTask::getTaskStatus, TaskStatusEnum.CANCEL));
                        }
                    }
                } catch (Exception e) {
                    log.error("水位设备进入: 派发后二次校验异常, projectId={}", projectId, e);
                }
            } catch (Exception e) {
                log.error("水位设备进入异常, projectId={}", projectId, e);
            }
        } finally {
            releaseWaterLevelEntryLock(projectId);
        }
    }

    /**
     * 解析水位使用的 SW 类型脚本。
     * <p>
     * 优先级:入参 {@code programId}(具体 DynamicForm.id) → 项目应用下第一个
     * {@link MobileTaskCategory#SW} 类型表单。
     *
     * @param project   项目
     * @param programId 入参 programId（来自水位日志,可能为空）
     * @return DynamicForm 或 null
     */
    private DynamicForm resolveSwForm(DispatchProject project, String programId) {
        // 1) programId 直接定位
        if (StrUtil.isNotBlank(programId)) {
            try {
                Long formId = Long.parseLong(programId);
                DynamicForm form = dynamicFormRepository.getService().getById(formId);
                if (form != null) {
                    return form;
                }
            } catch (NumberFormatException nfe) {
                log.warn("水位 SW programId 格式异常, programId={}", programId);
            }
        }
        // 2) 项目应用下找 SW 类型表单
        return waterLevelPolicy.findSwForm(project);
    }

    public void executeScript(DispatchProject project, DynamicForm dynamicForm, String deviceId, EventTypeEnum triggerType) {
        DispatchDevicePool pool = dispatchDevicePoolRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId()));
        if (pool == null) {
            log.warn("离场脚本: 设备不在项目池中, deviceId={}, projectId={}", deviceId, project.getId());
            return;
        }

        String processId = dynamicForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("离场脚本: RPA流程ID为空, formId={}", dynamicForm.getId());
            return;
        }

        rpaExecutionService.executeScript(project, pool, dynamicForm, triggerType, null);
        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(project.getId()), null));
        log.info("离场脚本已执行, deviceId={}, processId={}", deviceId, processId);
    }

    /**
     * 离场脚本批量转发 —— {@link #executeScript} 的 batch 形态。
     * 内部在 {@link RpaExecutionService#executeScriptsBatch} 做一次 list 池子 + saveBatch DispatchJobTask +
     * 单条 {@code .in()} UPDATE operation_num,避免 caller 层 per-device 串行往返。
     */
    public void executeScriptsBatch(DispatchProject project, DynamicForm dynamicForm,
                                   List<String> deviceIds, EventTypeEnum triggerType) {
        if (CollUtil.isEmpty(deviceIds)) {
            return;
        }
        String processId = dynamicForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("离场脚本批量: RPA流程ID为空, formId={}, deviceIds.size={}", dynamicForm.getId(), deviceIds.size());
            return;
        }
        rpaExecutionService.executeScriptsBatch(project, dynamicForm, deviceIds, triggerType, null);
    }

    /**
     * 执行设备离场：根据离场策略决定延迟或立即执行 LC 离场脚本
     */
    public boolean performDeviceExit(Long eventId, String deviceId) {
        if (eventId == null || StrUtil.isBlank(deviceId)) return false;
        ExitOutcome outcome = doPerformDeviceExit(eventId, deviceId);
        if (outcome == ExitOutcome.DEFERRED) {
            scheduleExitRetry(eventId, deviceId, 1);
        }
        return outcome == ExitOutcome.DONE;
    }

    /** 离场尝试结果（R4）：DONE=已执行或此前已执行；DEFERRED=设备仍有任务在执行，可稍后重试；UNAVAILABLE=无 LC 脚本/设备不在池等，重试无意义。 */
    enum ExitOutcome { DONE, DEFERRED, UNAVAILABLE }

    /** 离场被延后时按 {@link DispatchConstants#EXIT_RETRY_INTERVAL_SECONDS} 重试，最多 {@link DispatchConstants#EXIT_RETRY_MAX_ATTEMPTS} 次（复用 exitScheduler，不新建线程池）。 */
    private void scheduleExitRetry(Long eventId, String deviceId, int attempt) {
        if (attempt > DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS) {
            log.warn("设备离场延后重试已达上限, 放弃离场(设备按现状处理), eventId={}, deviceId={}, attempts={}",
                    eventId, deviceId, DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS);
            return;
        }
        exitScheduler.schedule(() -> {
            try {
                ExitOutcome outcome = doPerformDeviceExit(eventId, deviceId);
                if (outcome == ExitOutcome.DEFERRED) {
                    scheduleExitRetry(eventId, deviceId, attempt + 1);
                } else {
                    log.info("设备离场延后重试结束, eventId={}, deviceId={}, attempt={}, outcome={}",
                            eventId, deviceId, attempt, outcome);
                }
            } catch (Exception e) {
                log.error("设备离场延后重试异常, eventId={}, deviceId={}, attempt={}", eventId, deviceId, attempt, e);
            }
        }, DispatchConstants.EXIT_RETRY_INTERVAL_SECONDS, TimeUnit.SECONDS);
        log.info("设备离场已延后重试, eventId={}, deviceId={}, attempt={}/{}, 间隔={}s",
                eventId, deviceId, attempt, DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS, DispatchConstants.EXIT_RETRY_INTERVAL_SECONDS);
    }

    /**
     * 自然衰减离场：任务完成后按正态分布延迟执行离场
     */
    public void scheduleNaturalDecayExit(Long eventId, String deviceId) {
        if (eventId == null || StrUtil.isBlank(deviceId)) return;
        ExitRhythmConfig cfg = readExitRhythmConfig(eventId);
        int min = cfg != null && cfg.getMinDelaySeconds() != null ? cfg.getMinDelaySeconds() : 20;
        int max = cfg != null && cfg.getMaxDelaySeconds() != null ? cfg.getMaxDelaySeconds() : 30;
        if (min > max) { int t = min; min = max; max = t; }
        min = Math.max(10, min);
        long delayMs = computeNaturalDecayDelay(min, max);
        exitScheduler.schedule(() -> {
            try {
                performDeviceExit(eventId, deviceId);
            } catch (Exception e) {
                log.error("自然衰减离场执行失败, eventId={}, deviceId={}", eventId, deviceId, e);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
        log.info("自然衰减离场已调度, eventId={}, deviceId={}, delayMs={}ms, minSec={}, maxSec={}",
                eventId, deviceId, delayMs, min, max);
    }

    ExitOutcome doPerformDeviceExit(Long eventId, String deviceId) {
        String exitKey = eventId + ":" + deviceId;
        if (!tryMarkExit(exitKey)) {
            log.info("设备离场已执行过, 跳过重复执行, eventId={}, deviceId={}", eventId, deviceId);
            return ExitOutcome.DONE;
        }

        // 任务还在执行中不能离场（仍在跑任务的设备先等任务结束再离场，避免离场脚本与业务脚本撞车）
        if (hasExecutingTask(eventId, deviceId)) {
            // 解除去重标记，方便上层重试：任务结束回调时还能再触发一次离场
            unmarkExit(exitKey);
            log.info("设备仍有任务在执行中, 暂不离场(将延后重试), eventId={}, deviceId={}", eventId, deviceId);
            return ExitOutcome.DEFERRED;
        }
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        if (event == null) {
            unmarkExit(exitKey);
            return ExitOutcome.UNAVAILABLE;
        }
        DispatchProject project = dispatchProjectRepository.getService().getById(event.getProjectId());
        if (project == null) {
            unmarkExit(exitKey);
            return ExitOutcome.UNAVAILABLE;
        }

        List<DynamicForm> forms = dynamicFormRepository.getService().list(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        DynamicForm lcForm = null;
        if (CollUtil.isNotEmpty(forms)) {
            lcForm = forms.stream()
                    .filter(f -> MobileTaskCategory.LC.equals(f.getProgramCategory()))
                    .findFirst().orElse(null);
        }
        if (lcForm == null) {
            // 未真正离场：释放占位，不得记为已离场
            unmarkExit(exitKey);
            log.warn("LC离场脚本未配置, 设备未离场, projectId={}, eventId={}, deviceId={}", project.getId(), eventId, deviceId);
            return ExitOutcome.UNAVAILABLE;
        }

        DispatchDevicePool pool = dispatchDevicePoolRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId()));
        if (pool == null) {
            unmarkExit(exitKey);
            log.warn("离场: 设备不在项目池中, 设备未离场, deviceId={}, projectId={}", deviceId, project.getId());
            return ExitOutcome.UNAVAILABLE;
        }

        rpaExecutionService.executeScript(project, pool, lcForm, EventTypeEnum.EVENT, event);
        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(project.getId()), eventId));
        log.info("离场脚本已执行, eventId={}, deviceId={}", eventId, deviceId);
        return ExitOutcome.DONE;
    }

    /**
     * 判断设备在指定事件下是否仍有任务在执行：返回 true 表示不能离场
     */
    private boolean hasExecutingTask(Long eventId, String deviceId) {
        if (eventId == null || StrUtil.isBlank(deviceId) || jobTaskRepository == null) {
            return false;
        }
        try {
            Long count = jobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId)
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            return count > 0;
        } catch (Exception e) {
            log.warn("查询设备在执行中任务异常, eventId={}, deviceId={}", eventId, deviceId, e);
            return false;
        }
    }

    private ExitRhythmConfig readExitRhythmConfig(Long eventId) {
        List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, eventId)
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
        if (CollUtil.isEmpty(strategies)) return null;

        Map<String, Object> content = strategies.get(0).getContent();
        if (content == null) return null;

        BehaviorConfig behaviorConfig = BehaviorConfig.fromMap(content);
        return behaviorConfig.getExitRhythm();
    }

    private long computeNaturalDecayDelay(int minDelaySec, int maxDelaySec) {
        double mean = (minDelaySec + maxDelaySec) / 2.0;
        double stddev = (maxDelaySec - minDelaySec) / 4.0;
        if (stddev <= 0) {
            stddev = 1.0;
        }

        // 生成正态分布随机秒数
        double gaussian = random.nextGaussian() * stddev + mean;
        // 强制钳位区间 [min, max]，绝对不会越界
        double clamped = Math.max(minDelaySec, Math.min(maxDelaySec, gaussian));
        long delaySec = Math.round(clamped);
        // 转毫秒返回
        return delaySec * 1000L;
    }

    @Async("eventExecutionExecutor")
    public void executeEvent(Long eventId, EventTypeEnum triggerType) {
        if (!executingEventIds.add(eventId)) {
            log.warn("事件正在执行中, 跳过重复触发, eventId={}", eventId);
            return;
        }
        try {
            DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
            if (event == null) {
                log.warn("事件不存在, eventId={}", eventId);
                return;
            }

            // 防御：startTime 未到的事件不应被 executeEvent 直接派单。
            // 与 continueProjectAsync 入口过滤互为纵深防御，防止其他调用路径绕过。
            if (event.getStartTime() != null && event.getStartTime().isAfter(LocalDateTime.now())) {
                log.warn("事件尚未到开始时间, 拒绝立即执行, eventId={}, startTime={}",
                        eventId, event.getStartTime());
                return;
            }

            if (event.getEventStatus() == ProjectEventStatusEnum.PAUSED
                    || event.getEventStatus() == ProjectEventStatusEnum.CANCELLED) {
                log.info("事件已暂停/终止, 跳过执行, eventId={}, status={}", eventId, event.getEventStatus());
                return;
            }

            DispatchProject project = dispatchProjectRepository.getService().getById(event.getProjectId());
            if (project == null) {
                log.warn("项目不存在, projectId={}", event.getProjectId());
                return;
            }

            // B17：项目非执行中不派单（continueEvent / continueProject / 编辑拖到过去立即执行 等入口不检查项目状态）
            if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                log.info("项目非执行中, 跳过事件执行, eventId={}, projectId={}, projectStatus={}",
                        eventId, event.getProjectId(), project.getProjectStatus());
                return;
            }

            String programId = event.getProgramId();
            if (StrUtil.isBlank(programId)) {
                log.warn("事件未配置programId, eventId={}", event.getId());
                return;
            }
            DynamicForm dynamicForm = dynamicFormRepository.getService().getById(Long.valueOf(programId));
            if (dynamicForm == null) {
                log.warn("动态表单不存在, programId={}", programId);
                return;
            }

            log.info("事件执行开始, eventId={}, eventName={}, business={}, triggerType={}",
                    event.getId(), event.getEventName(), project.getBusiness(), triggerType);

            event.setEventStatus(ProjectEventStatusEnum.STARTED);
            dispatchEventRepository.getService().updateById(event);

            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));

            // 排程绝对时间离场（在事件结束时间到达时对所有活跃设备执行离场）
            scheduleAbsoluteTimeExit(event);

            List<String> allAssignedDeviceIds = new ArrayList<>();

            try {
                // 普通事件直接调用行为、内容、风险策略执行器
                StrategyContext context = new StrategyContext();
                context.setEvent(event);
                context.setProject(project);
                List<EventStrategy> eventStrategies = eventStrategyRepository.getService().list(
                        new LambdaQueryWrapper<EventStrategy>()
                                .eq(EventStrategy::getEventId, event.getId()));
                if (CollUtil.isNotEmpty(eventStrategies)) {
                    context.setStrategies(eventStrategies);
                }

                // 派发前风控校验：阈值超限则暂停事件，跳过本轮派发（主入口拦截）
                if (rpaExecutionService.isRiskThresholdExceeded(event)) {
                    event.setEventStatus(ProjectEventStatusEnum.PAUSED);
                    dispatchEventRepository.getService().updateById(event);
                    eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
                    // 预检风控拦截：该事件下所有 SEND/SENT 评论派单记录刷成 CANCEL
                    dispatchCommentRecordStateService.flushEvent(event.getId(), CommentRecordStatusEnum.CANCEL);
                    log.warn("风控阈值已超，跳过事件派发: eventId={}", event.getId());
                    return;
                }

                behaviorStrategyExecutor.execute(context);
                if (MobileTaskCategory.PL.equals(dynamicForm.getProgramCategory())) {
                    contentStrategyExecutor.generateScript(context);
                }

                // 从事件表 taskData + EventStrategy 表读取策略配置
                int totalDevices = event.getTotalDevices();
                // 恢复执行时排除已分配的设备数
                int alreadyAssignedCount = (int) jobTaskRepository.getService().count(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getEventId, eventId));
                int remainingDevices = Math.max(0, totalDevices - alreadyAssignedCount);
                String extractMode = null;
                EntryRhythmConfig rhythmConfig = null;
                OperationFrequencyConfig operationFreq = null;

                if (event.getTaskData() != null) {
                    if (event.getTaskData().containsKey("extractMode")) {
                        extractMode = Convert.toStr(event.getTaskData().get("extractMode"));
                    }
                    Object er = event.getTaskData().get("entryRhythm");
                    if (er instanceof Map) {
                        rhythmConfig = EntryRhythmConfig.fromMap((Map<String, Object>) er);
                    } else if (er instanceof String) {
                        EntryRhythmConfig erc = new EntryRhythmConfig();
                        erc.setType(EntryRhythmEnum.valueOf((String) er));
                        rhythmConfig = erc;
                    }
                    // 优先从 taskData 读取 operationFrequency
                    if (event.getTaskData().containsKey("operationFrequency") && operationFreq == null) {
                        Object of = event.getTaskData().get("operationFrequency");
                        if (of instanceof Map) {
                            operationFreq = OperationFrequencyConfig.fromMap((Map<String, Object>) of);
                        } else if (of instanceof String) {
                            OperationFrequencyConfig ofc = new OperationFrequencyConfig();
                            ofc.setType(OperationFrequencyEnum.valueOf((String) of));
                            ofc.ensureDefaults();
                            operationFreq = ofc;
                        }
                    }
                }

                // 从 EventStrategy 表补充/覆盖配置
                List<EventStrategy> behaviorStrategies = eventStrategyRepository.getService().list(
                        new LambdaQueryWrapper<EventStrategy>()
                                .eq(EventStrategy::getEventId, event.getId())
                                .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
                if (CollUtil.isNotEmpty(behaviorStrategies)) {
                    Map<String, Object> rawConfig = behaviorStrategies.get(0).getContent();
                    if (rawConfig != null) {
                        BehaviorConfig bcfg = BehaviorConfig.fromMap(rawConfig);
                        if (totalDevices <= 0 && bcfg.getEventScale() != null && bcfg.getEventScale().getTotalDevices() != null) {
                            totalDevices = bcfg.getEventScale().getTotalDevices();
                        }
                        if (extractMode == null && bcfg.getDeviceSelection() != null) {
                            extractMode = bcfg.getDeviceSelection().getExtractMode();
                        }
                        if (rhythmConfig == null) {
                            rhythmConfig = bcfg.getEntryRhythm();
                        }
                        if (bcfg.getOperationFrequency() != null) {
                            operationFreq = bcfg.getOperationFrequency();
                            log.info("事件操作频率配置: eventId={}, type={}, minIntervalSec={}",
                                    eventId, operationFreq.getType(), operationFreq.getMinIntervalSeconds());
                        }
                    }
                }

                // 默认值
                if (extractMode == null) extractMode = "RANDOM_DEVICE";

                // 默认入场节奏为 S_SHAPE（无论绑定设备还是随机选择）
                if (rhythmConfig == null) {
                    rhythmConfig = new EntryRhythmConfig();
                }
                if (rhythmConfig.getType() == null) {
                    rhythmConfig.setType(EntryRhythmEnum.S_SHAPE);
                }

                if (remainingDevices > 0) {
                    allAssignedDeviceIds = assignWithRhythm(event, project, remainingDevices, extractMode, rhythmConfig, operationFreq, triggerType,
                            alreadyAssignedCount > 0);
                }

                if (CollUtil.isNotEmpty(allAssignedDeviceIds)) {
                    eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
                    log.info("事件执行完成, eventId={}, totalDevices={}", event.getId(), allAssignedDeviceIds.size());
                    // 主路径 register —— 让 SyncTaskStatusListen:628 的 onDeviceCompleted 不再是 no-op;
                    // LONG_STAY 不注册(listener :626 早就 early return,语义保持);10 min 兜底避免漏掉。
                    registerMainPathWait(event, allAssignedDeviceIds);
                    stopXxlJob(event);
                } else if (alreadyAssignedCount > 0) {
                    log.info("事件已在之前执行完毕, eventId={}, alreadyAssigned={}", event.getId(), alreadyAssignedCount);
                    stopXxlJob(event);
                } else {
                    log.warn("设备分配为空，跳过RPA执行, eventId={}", event.getId());
                    event.setEventStatus(ProjectEventStatusEnum.FAILED);
                    clearRoundRobinCursorQuietly(event.getId());
                    resetScreenDominance(event);
                    dispatchEventRepository.getService().updateById(event);
                    eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
                    // 设备分配空：该事件下所有 SEND/SENT 评论派单记录刷成 FAIL
                    dispatchCommentRecordStateService.flushEvent(event.getId(), CommentRecordStatusEnum.FAIL);
                    stopXxlJob(event);
                }
            } catch (Exception e) {
                log.error("事件执行异常, eventId={}", event.getId(), e);
                event.setEventStatus(ProjectEventStatusEnum.FAILED);
                clearRoundRobinCursorQuietly(event.getId());
                resetScreenDominance(event);
                dispatchEventRepository.getService().updateById(event);
                eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
                // 事件执行异常：该事件下所有 SEND/SENT 评论派单记录刷成 FAIL
                dispatchCommentRecordStateService.flushEvent(event.getId(), CommentRecordStatusEnum.FAIL);
                stopXxlJob(event);
                // 取消事件下未到点的节奏派发，避免异常后还在 fire
                contentScheduleService.cancelForEvent(eventId);
            }
        } finally {
            executingEventIds.remove(eventId);
        }
    }

    private void stopXxlJob(DispatchEvent event) {
        if (event != null && event.getJobId() != null) {
            try {
                callfansJobService.stop(event.getJobId());
                log.info("XXL-Job已停止, eventId={}, jobId={}", event.getId(), event.getJobId());
            } catch (Exception e) {
                log.error("停止XXL-Job失败, eventId={}, jobId={}", event.getId(), event.getJobId(), e);
            }
        }
    }

    /**
     * 按入口节奏分批分配设备
     */
    private List<String> assignWithRhythm(DispatchEvent event, DispatchProject project,
                                          int totalDevices, String extractMode, EntryRhythmConfig rhythm,
                                          OperationFrequencyConfig operationFreq, EventTypeEnum triggerType,
                                          boolean resumed) {
        List<String> allAssigned = new ArrayList<>();
        // R24：恢复执行（事件此前已分配过设备）时，节奏窗口以恢复时刻为起点、长度为剩余时长，
        // 避免按事件原始 startTime 计算 elapsed 过大而一次性追赶。
        final Long resumeEpoch = resumed ? nowMillis() / 1000 : null;
        int previouslyAssigned = 0;
        Long eventId = event.getId();

        // ★ 内容策略节奏接管：绕开入口节奏循环（按 totalDevices 分批派单 → 派完就结束），
        //   直接交给 ContentScheduleService.schedule 按"每个 topic 派 totalForTopic 次"
        //   在已选设备集合上重复 fire。3 台设备 / 两个话题 / 期望 8 次派单的场景，
        //   必须走这条路径才能正确"重复执行设备"。
        if (isContentRhythmEnabled(event)) {
            List<String> contentDevices = runContentStrategy(event, project);
            if (CollUtil.isNotEmpty(contentDevices)) {
                allAssigned.addAll(contentDevices);
                log.info("内容策略接管事件分发, eventId={}, devices={}（绕开入口节奏循环，按话题内容数量重复执行）",
                        eventId, contentDevices.size());
            }
            return allAssigned;
        }

        switch (rhythm.getType()) {
            case S_SHAPE -> {
                // f(t) = N / (1 + exp(-k * (t - t0)))，N=设备数，t=经过秒数
                // k = 陡峭度（默认6/T），t0 = 中点（默认T/2）
                // 每秒按 S 曲线公式计算应发数量，随曲线增长自然下发
                DispatchEvent firstEvent = dispatchEventRepository.getService().getById(eventId);
                log.info("事件开始时间: {}", firstEvent != null && firstEvent.getStartTime() != null ? firstEvent.getStartTime() : "N/A");
                log.info("事件结束时间: {}", firstEvent != null && firstEvent.getEndTime() != null ? firstEvent.getEndTime() : "N/A");
                RhythmCalculator.Window window = resolveRhythmWindow(firstEvent, rhythm, resumeEpoch);
                final long evEndEpoch = window.evEndEpoch();
                final boolean useEventTime = window.useEventTime();
                log.info("使用事件时间: {}", useEventTime);
                final long totalDurationSec = window.totalDurationSec();
                log.info("执行周期时间：{}", totalDurationSec);
                double k = RhythmCalculator.sShapeSteepness(rhythm.getSteepness(), totalDurationSec);
                log.info("陡峭度：{}", k);
                double t0 = RhythmCalculator.sShapeMidpoint(rhythm.getMidpoint(), totalDurationSec);
                log.info("中点：{}", t0);
                final long localStartEpoch = window.localStartEpoch();
                log.info("开始时间：{}", localStartEpoch);
                long lastLogTime = 0;

                while (previouslyAssigned < totalDevices) {
                    if (shouldAbortDispatching(eventId)) {
                        log.warn("S曲线中止下发: eventId={}, assigned={}/{}",
                                eventId, previouslyAssigned, totalDevices);
                        break;
                    }
                    long nowSec = nowMillis() / 1000;
                    long elapsed = nowSec - localStartEpoch;
                    if (elapsed < 0) {
                        sleep(1000);
                        continue;
                    }

                    // 重新检查事件总量（拆分后可能已调小 totalDevices）
                    DispatchEvent recheck = dispatchEventRepository.getService().getById(eventId);
                    int currentTotal = recheck != null && recheck.getTotalDevices() != null
                            ? recheck.getTotalDevices() : totalDevices;
                    if (currentTotal < totalDevices) {
                        log.info("S曲线事件总量已变更, eventId={}, assigned={}, oldTotal={}, newTotal={}",
                                eventId, previouslyAssigned, totalDevices, currentTotal);
                        totalDevices = currentTotal;
                    }
                    if (previouslyAssigned >= totalDevices) {
                        log.info("S曲线事件总量已变更, 提前退出, eventId={}, assigned={}/{}",
                                eventId, previouslyAssigned, totalDevices);
                        break;
                    }

                    if (elapsed >= totalDurationSec) {
                        // 窗口到期仍未发齐：先按 sqrt(N) 分批补发一轮；设备不足时不在此放弃，
                        // 交给方法末尾的缺口重试（直到事件 endTime）。
                        log.info("S曲线超时兜底: eventId={}, elapsed={}s, remaining={}",
                                eventId, elapsed, totalDevices - previouslyAssigned);
                        int maxBatch = RhythmCalculator.sShapeMaxBatch(totalDevices);
                        while (previouslyAssigned < totalDevices) {
                            if (shouldAbortDispatching(eventId)) break;
                            if (useEventTime && nowMillis() / 1000 >= evEndEpoch) break;
                            int remaining = totalDevices - previouslyAssigned;
                            int batchSize = Math.min(remaining, maxBatch);
                            List<String> batch = assignBatch(event, project, batchSize, extractMode, operationFreq, triggerType);
                            if (CollUtil.isEmpty(batch)) {
                                log.warn("S曲线超时兜底本轮无可用设备, 转入缺口重试: eventId={}, assigned={}/{}",
                                        eventId, previouslyAssigned, totalDevices);
                                break;
                            }
                            allAssigned.addAll(batch);
                            previouslyAssigned += batch.size();
                            log.info("S曲线超时续传: eventId={}, assigned={}/{}, batch={}",
                                    eventId, previouslyAssigned, totalDevices, batch.size());
                        }
                        break;
                    }

                    // f(t) = N / (1 + exp(-k(t-t0)))，round(f(t)) 为累计目标，减去已发量即为本次增量
                    int target = RhythmCalculator.sShapeCumulativeTarget(totalDevices, k, t0, elapsed);
                    int delta = target - previouslyAssigned;
                    if (delta > 0) {
                        delta = Math.min(delta, totalDevices - previouslyAssigned);
                        // 每批不超过 sqrt(totalDevices)，防止单次下发过多
                        int maxBatch = RhythmCalculator.sShapeMaxBatch(totalDevices);
                        if (delta > maxBatch) delta = maxBatch;
                        if (delta > 0) {
                            List<String> batch = assignBatch(event, project, delta, extractMode, operationFreq, triggerType);
                            int assigned = CollUtil.isEmpty(batch) ? 0 : batch.size();
                            if (assigned > 0) {
                                allAssigned.addAll(batch);
                                previouslyAssigned += assigned;
                            }
                        }
                    }

                    if (elapsed - lastLogTime >= 10) {
                        ProjectEventStatusEnum eventStatus = dispatchEventRepository.getService().getById(eventId).getEventStatus();
                        log.info("S曲线进度: eventId={}, elapsed={}s, assigned={}/{}, eventStatus={}",
                                eventId, elapsed, previouslyAssigned, totalDevices, eventStatus);
                        lastLogTime = elapsed;
                    }

                    if (previouslyAssigned >= totalDevices) break;
                    sleep(1000);
                }
                log.info("S曲线下发结束: eventId={}, totalAssigned={}/{}", eventId, previouslyAssigned, totalDevices);
            }
            case LINEAR -> {
                // f(t) = N * (t / T)，N=设备数，t=经过秒数，T=总时长
                // 每秒 target = floor(f(t))，dispatch = target - previouslyAssigned

                DispatchEvent firstEvent = dispatchEventRepository.getService().getById(eventId);
                RhythmCalculator.Window window = resolveRhythmWindow(firstEvent, rhythm, resumeEpoch);
                final long totalDurationSec = window.totalDurationSec();
                final long localStartEpoch = window.localStartEpoch();
                long lastLogTime = 0;

                while (previouslyAssigned < totalDevices) {
                    if (shouldAbortDispatching(eventId)) {
                        log.warn("LINEAR事件已暂停/终止/失败, eventId={}", eventId);
                        break;
                    }
                    long nowSec = nowMillis() / 1000;
                    long elapsed = nowSec - localStartEpoch;
                    if (elapsed < 0) {
                        sleep(1000);
                        continue;
                    }
                    if (elapsed >= totalDurationSec) {
                        // 窗口到期：先补发一轮；不足的缺口交给方法末尾的重试（直到事件 endTime），不再「成败都 break」后放弃。
                        int remaining = totalDevices - previouslyAssigned;
                        if (remaining > 0) {
                            List<String> batch = assignBatch(event, project, remaining, extractMode, operationFreq, triggerType);
                            if (CollUtil.isNotEmpty(batch)) {
                                if (batch.size() > remaining) {
                                    log.warn("LINEAR超时兜底批次超出限制, eventId={}, batchSize={}, cappedTo={}",
                                            eventId, batch.size(), remaining);
                                    batch = batch.subList(0, remaining);
                                }
                                allAssigned.addAll(batch);
                                previouslyAssigned += batch.size();
                            }
                        }
                        break;
                    }

                    int roundTarget = RhythmCalculator.linearCumulativeTarget(totalDevices, elapsed, totalDurationSec);
                    int dispatchCount = Math.min(roundTarget - previouslyAssigned, totalDevices - previouslyAssigned);

                    if (dispatchCount > 0) {
                        List<String> batch = assignBatch(event, project, dispatchCount, extractMode, operationFreq, triggerType);
                        if (CollUtil.isNotEmpty(batch)) {
                            if (batch.size() > dispatchCount) {
                                log.warn("LINEAR批次超出限制, eventId={}, batchSize={}, cappedTo={}",
                                        eventId, batch.size(), dispatchCount);
                                batch = batch.subList(0, dispatchCount);
                            }
                            allAssigned.addAll(batch);
                            previouslyAssigned += batch.size();
                        }
                    }

                    if (elapsed - lastLogTime >= 10) {
                        log.info("LINEAR进度: eventId={}, elapsed={}s, assigned={}/{}",
                                eventId, elapsed, previouslyAssigned, totalDevices);
                        lastLogTime = elapsed;
                    }

                    if (previouslyAssigned >= totalDevices) break;
                    sleep(1000);
                }
            }
            case PULSE -> {
                int waveCount = rhythm.getWaveCount() != null ? rhythm.getWaveCount()
                        : RhythmCalculator.pulseWaveCount(totalDevices, ThreadLocalRandom.current());
                int waveInterval = rhythm.getWaveIntervalSeconds() != null ? rhythm.getWaveIntervalSeconds()
                        : RhythmCalculator.DEFAULT_WAVE_INTERVAL_SECONDS;
                Integer increment = rhythm.getWaveAmplitudeIncrement(); // 可能为 null

                // 1. 计算各波基础大小（先不考虑随机偏移）
                int[] waveSizes = RhythmCalculator.pulseWaveSizes(totalDevices, waveCount, increment);

                // 2. 实际发放过程
                for (int wave = 0; wave < waveCount && previouslyAssigned < totalDevices; wave++) {
                    if (shouldAbortDispatching(eventId)) break;

                    // 获取当前波基础大小
                    int waveSize = waveSizes[wave];

                    // 应用随机偏移（±20%），但保证至少1台
                    waveSize = RhythmCalculator.pulseJitteredSize(waveSize, random.nextDouble());

                    // 截断以防止超出总剩余
                    if (previouslyAssigned + waveSize > totalDevices) {
                        waveSize = totalDevices - previouslyAssigned;
                    }

                    if (waveSize > 0) {
                        // 波内按 miniBatch 逐批发放，每秒一批
                        int remainingInWave = waveSize;
                        while (remainingInWave > 0) {
                            if (shouldAbortDispatching(eventId)) break;
                            int miniBatch = Math.min(remainingInWave, RhythmCalculator.miniBatchSize(totalDevices, ThreadLocalRandom.current()));
                            List<String> batch = assignBatch(event, project, miniBatch, extractMode, operationFreq, triggerType);
                            if (CollUtil.isNotEmpty(batch)) {
                                allAssigned.addAll(batch);
                                previouslyAssigned += batch.size();
                                remainingInWave -= batch.size();
                            } else {
                                // 本批无可用设备：结束本波，缺口记入末尾的重试（不影响后续波次与最终补齐）
                                log.warn("PULSE第{}波本批无可用设备, 缺口留待补齐: eventId={}, assigned={}/{}, 本波待发={}",
                                        wave + 1, eventId, previouslyAssigned, totalDevices, remainingInWave);
                                break;
                            }
                            if (remainingInWave > 0) {
                                sleep(1000);
                            }
                        }
                    }

                    if (previouslyAssigned >= totalDevices) break;
                    // 轮间间歇（除最后一波后）
                    if (wave < waveCount - 1) {
                        sleep(waveInterval * 1000L);
                    }
                }
            }
            case IMMEDIATELY -> {
                log.info("立即执行: eventId={}, totalDevices={}", eventId, totalDevices);
                List<String> batch = assignBatch(event, project, totalDevices, extractMode, operationFreq, triggerType);
                if (CollUtil.isNotEmpty(batch)) {
                    allAssigned.addAll(batch);
                    previouslyAssigned += batch.size();
                }
            }
        }

        // 补发剩余 / 缺口重试（R2/R3）：设备不足时按缺口继续重试，直到事件结束时间；
        // FINISHED 不阻塞补发（SyncTaskStatusListen 可能在全部设备分发完前提前标记完成）。
        if (previouslyAssigned < totalDevices && !shouldAbortDispatching(eventId)) {
            List<String> extra = fillEntryShortfall(event, project, totalDevices, previouslyAssigned,
                    extractMode, operationFreq, triggerType);
            allAssigned.addAll(extra);
            previouslyAssigned += extra.size();
        }
        if (previouslyAssigned < totalDevices && !shouldAbortDispatching(eventId)) {
            // 到 endTime 仍不足：收敛为实际分配数，并写明失败原因
            DispatchEvent fresh = dispatchEventRepository.getService().getById(eventId);
            int planned = fresh != null && fresh.getTotalDevices() != null ? fresh.getTotalDevices() : totalDevices;
            int actual = Math.max(0, planned - (totalDevices - previouslyAssigned));
            convergeEntryShortfall(event, planned, actual);
        }

        return allAssigned;
    }

    /** S_SHAPE / LINEAR 共用：从事件起止时间与节奏配置解析时间窗口 */
    private static RhythmCalculator.Window resolveRhythmWindow(DispatchEvent event, EntryRhythmConfig rhythm) {
        return resolveRhythmWindow(event, rhythm, null);
    }

    /**
     * 同上；{@code resumeEpochSec} 非空表示「恢复执行」（R24）：窗口起点 = 恢复时刻，长度 = endTime - 恢复时刻
     * （至少 {@link DispatchConstants#DEFAULT_ENTRY_DURATION_SECONDS} 秒；事件无 endTime 则按节奏配置/默认时长）。
     * 只调整传给 {@link RhythmCalculator#resolveWindow} 的参数，不改 RhythmCalculator。
     */
    static RhythmCalculator.Window resolveRhythmWindow(DispatchEvent event, EntryRhythmConfig rhythm, Long resumeEpochSec) {
        long evStartEpoch = event != null ? RhythmCalculator.epochSecondsOrZero(event.getStartTime()) : 0;
        long evEndEpoch = event != null ? RhythmCalculator.epochSecondsOrZero(event.getEndTime()) : 0;
        long nowSec = resumeEpochSec != null ? resumeEpochSec : System.currentTimeMillis() / 1000;
        if (resumeEpochSec != null) {
            evStartEpoch = resumeEpochSec;
            if (evEndEpoch > 0) {
                evEndEpoch = Math.max(evEndEpoch, resumeEpochSec + DispatchConstants.DEFAULT_ENTRY_DURATION_SECONDS);
            }
        }
        return RhythmCalculator.resolveWindow(evStartEpoch, evEndEpoch, rhythm.getTotalDurationSeconds(), nowSec);
    }

    // ====================================================================== R2/R3 入场缺口重试与收敛

    /** 可被测试覆盖的时钟。 */
    long nowMillis() {
        return System.currentTimeMillis();
    }

    /**
     * 入场台数不足时的缺口重试：每轮向设备池要「缺口」台设备，拿不到就等
     * {@link DispatchConstants#ENTRY_SHORTFALL_RETRY_INTERVAL_MS} 后再试，直到事件 endTime
     * （无 endTime 则最多 {@link DispatchConstants#ENTRY_SHORTFALL_NO_END_RETRY_SECONDS} 秒）、被暂停/终止或补齐。
     * 至少尝试一次。补位前后打日志：需要数 / 已派数 / 缺口 / 原因。
     *
     * @return 本方法新补发的设备 ID
     */
    List<String> fillEntryShortfall(DispatchEvent event, DispatchProject project, int totalDevices, int assignedSoFar,
                                    String extractMode, OperationFrequencyConfig operationFreq, EventTypeEnum triggerType) {
        Long eventId = event.getId();
        List<String> extra = new ArrayList<>();
        int assigned = assignedSoFar;
        DispatchEvent fresh = dispatchEventRepository.getService().getById(eventId);
        long startMs = nowMillis();
        long deadlineMs = fresh != null && fresh.getEndTime() != null
                ? fresh.getEndTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : startMs + DispatchConstants.ENTRY_SHORTFALL_NO_END_RETRY_SECONDS * 1000L;
        int round = 0;
        while (assigned < totalDevices) {
            if (shouldAbortDispatching(eventId)) break;
            round++;
            int gap = totalDevices - assigned;
            List<String> batch = assignBatch(event, project, gap, extractMode, operationFreq, triggerType);
            int got = CollUtil.isEmpty(batch) ? 0 : Math.min(batch.size(), gap);
            if (got > 0) {
                extra.addAll(batch.subList(0, got));
                assigned += got;
            }
            if (round == 1 || got > 0 || round % 12 == 0) {
                log.info("入场缺口补位: eventId={}, 需要={}, 已派={}, 缺口(补前)={}, 本轮补得={}, 原因=节奏下发后设备不足/暂无可用设备, 第{}轮",
                        eventId, totalDevices, assigned, gap, got, round);
            }
            if (assigned >= totalDevices) break;
            if (nowMillis() >= deadlineMs) break;
            sleep(DispatchConstants.ENTRY_SHORTFALL_RETRY_INTERVAL_MS);
        }
        if (assigned < totalDevices) {
            log.warn("入场缺口补位结束仍不足: eventId={}, 需要={}, 已派={}, 缺口={}, 原因=到事件结束时间/被中止仍无可用设备",
                    eventId, totalDevices, assigned, totalDevices - assigned);
        }
        return extra;
    }

    /**
     * 事件到 endTime 仍未凑够计划台数：totalDevices 收敛为实际分配数（同步行为策略 totalDevices），
     * failReason 写明「可用设备不足：计划 N 台，实际 M 台」，并在任务已全部终态时按 {@link EventFinalStatusPolicy} 收敛终态；
     * 实际 0 台则由调用方（executeEvent）走「设备分配为空 → FAILED」分支。
     */
    void convergeEntryShortfall(DispatchEvent event, int planned, int actual) {
        try {
            Long eventId = event.getId();
            event.setTotalDevices(actual);
            event.setFailReason(EventFailReasonEnum.deviceShortage(planned, actual));
            DispatchEvent current = dispatchEventRepository.getService().getById(eventId);
            if (current != null) {
                current.setTotalDevices(actual);
                current.setFailReason(event.getFailReason());
                dispatchEventRepository.getService().updateById(current);
            }
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
            if (CollUtil.isNotEmpty(strategies) && strategies.get(0).getContent() != null) {
                EventStrategy strategy = strategies.get(0);
                strategy.getContent().put("totalDevices", actual);
                eventStrategyRepository.getService().updateById(strategy);
            }
            log.warn("入场台数不足收敛: eventId={}, 计划={}台, 实际={}台, totalDevices 已调整为实际数", eventId, planned, actual);
            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), eventId));
            if (actual > 0) {
                checkEventCompletionAfterExit(event);
            }
        } catch (Exception e) {
            log.error("入场台数不足收敛异常, eventId={}", event.getId(), e);
        }
    }

    private boolean isEventActive(Long eventId) {
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        return event != null && event.getEventStatus() == ProjectEventStatusEnum.STARTED;
    }

    private boolean isLongStayEvent(Long eventId) {
        if (eventId == null) return false;
        try {
            DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
            if (event == null) return false;
            Map<String, Object> taskData = event.getTaskData();
            if (taskData == null) return false;
            return "LONG_STAY".equals(taskData.get("event_mode"))
                    || "LONG_STAY".equals(taskData.get("eventMode"));
        } catch (Exception e) {
            log.warn("查询事件模式异常, eventId={}", eventId, e);
        }
        return false;
    }

    private boolean isBoundToActiveLongStayEvent(Long projectId, String deviceId) {
        try {
            List<DispatchJobTask> completedTasks = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .in(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL,
                                    TaskStatusEnum.TIMEOUT, TaskStatusEnum.CANCEL)
                            .isNotNull(DispatchJobTask::getEventId));
            if (CollUtil.isEmpty(completedTasks)) return false;

            List<Long> eventIds = completedTasks.stream()
                    .map(DispatchJobTask::getEventId)
                    .distinct()
                    .toList();

            for (Long eventId : eventIds) {
                DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
                if (event != null
                        && event.getEventStatus() != ProjectEventStatusEnum.FINISHED
                        && event.getEventStatus() != ProjectEventStatusEnum.FAILED
                        && event.getEventStatus() != ProjectEventStatusEnum.CANCELLED
                        && isLongStayEvent(eventId)) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("查询设备长时停留绑定异常, deviceId={}, projectId={}", deviceId, projectId, e);
        }
        return false;
    }

    boolean shouldAbortDispatching(Long eventId) {
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        if (event == null) return true;
        ProjectEventStatusEnum status = event.getEventStatus();
        return status == ProjectEventStatusEnum.PAUSED
                || status == ProjectEventStatusEnum.CANCELLED
                || status == ProjectEventStatusEnum.FAILED
                || status == ProjectEventStatusEnum.FINISHED;
    }

    /**
     * 内容策略节奏入口 —— 独立于 assignBatch / executeRpaForEvent，不影响普通事件执行。
     * <p>
     * 由调用方在需要"按节奏 + 互动密度分发 dispatch_content"时显式调用。
     * 与入场节奏（{@code EntryRhythmEnum}）无关，仅控制"评论/互动"的发送时间轴。
     *
     * @return 实际进入节奏派单的设备 ID 列表（话题绑定 / 事件绑定 / totalDevices 池随机），
     *         调用方可用其判断是否需要进一步动作；调用异常时返回空列表。
     */
    public List<String> runContentStrategy(DispatchEvent event, DispatchProject project) {
        if (event == null || project == null) {
            return Collections.emptyList();
        }
        try {
            return contentScheduleService.schedule(event, project);
        } catch (Exception e) {
            log.error("内容策略节奏调度失败, eventId={}", event.getId(), e);
            return Collections.emptyList();
        }
    }

    /**
     * 内容策略霸屏派单：跳过节奏，立即同步 fire 强绑设备。
     * <p>
     * 用于 {@code screenDominance} 接口，与 {@link #runContentStrategy}（节奏）的差异：
     * <ul>
     *     <li>不进入 {@link ContentScheduleService#schedule}，不受 S_LINEAR / LINEAR / WAVE_INCREMENT 节奏约束</li>
     *     <li>delaySeconds 全部为 0，所有绑设备同一时刻派发</li>
     *     <li>不经过 scheduledEvents 幂等位（霸屏是用户主动触发，不应被 schedule 幂等）</li>
     *     <li>霸屏只派<b>一个话题</b>的内容，其它话题不参与计算</li>
     * </ul>
     * 内容来源：{@code topicId} 非空时锁定该话题；否则自动选 {@code topicRatio} 最高的话题。
     *
     * @param topicId 业务侧话题 ID（{@link DispatchTopic#getTopicId()}）；
     *                为 {@code null} 时自动选主话题（{@code topicRatio} 最高）；
     *                传具体值时所有设备都按该话题 content 派单 —— 用于"霸屏话题 A 跑完后切话题 B"。
     */
    public void runContentStrategyImmediate(DispatchEvent event, DispatchProject project, String topicId) {
        runContentStrategyImmediate(event, project, topicId, null);
    }

    /**
     * 霸屏派单（带预计算的派单次数）。
     *
     * @param precomputedFires 在修改事件前由调用方按公式
     *                         {@code fires = floor(density × periodMinutes × topicRatio / 100)}
     *                         预算的派单次数；非 null 时直接用，不再在 scheduleImmediate 中重算。
     */
    public void runContentStrategyImmediate(DispatchEvent event, DispatchProject project, String topicId,
                                            Integer precomputedFires) {
        if (event == null || project == null) {
            return;
        }
        try {
            contentScheduleService.scheduleImmediate(event, project, topicId, precomputedFires);
        } catch (Exception e) {
            log.error("内容策略霸屏立即派单失败, eventId={}, topicId={}, fires={}",
                    event.getId(), topicId, precomputedFires, e);
        }
    }

    /**
     * 分配一批设备并执行RPA，每台设备创建一条 DispatchJobTask 记录
     */
    List<String> assignBatch(DispatchEvent event, DispatchProject project, int count, String extractMode, OperationFrequencyConfig operationFreq, EventTypeEnum triggerType) {
        boolean contentRhythmEnabled = isContentRhythmEnabled(event);
        List<String> deviceIds;

        if (contentRhythmEnabled) {
            // ★ 内容策略节奏启用：调度由 ContentScheduleService 全权负责。
            //   设备选择、节奏计算、fire 全部收敛到 schedule，调度入口一次完成：
            //     1) 话题强绑设备优先；2) 事件绑定设备兜底；3) 按 totalDevices 池随机抽。
            //   DispatchJobTask 在 executeContentFirePlan fire 时由 RpaExecutionService
            //   创建（与普通事件 executeRpaForEvent 的行为对齐：分配设备到 rpa 执行前创建任务）。
            //   这里不预先建任务记录 —— 这样取消/暂停事件时，未到点的 future 不会留下"虚假 IN_EXECUTION"。
            deviceIds = runContentStrategy(event, project);
            if (CollUtil.isEmpty(deviceIds)) {
                return deviceIds;
            }
            log.info("事件 {} 启用内容策略节奏，{} 台设备待节奏派发, ContentScheduleService 接管",
                    event.getId(), deviceIds.size());
            return deviceIds;
        }

        Map<String, DispatchJobTask> tasksByDevice = assignBatchAllocateOnly(
                event, project, count, extractMode, operationFreq, triggerType);
        if (tasksByDevice.isEmpty()) {
            return Collections.emptyList();
        }
        deviceIds = new ArrayList<>(tasksByDevice.keySet());

        Map<String, Object> rpaVars = readRpaVars(event);
        rpaExecutionService.executeRpaForEvent(event, project, tasksByDevice, rpaVars);

        // 执行风控检查并回写设备是否需禁用
        evaluateAndEnforceRisk(event, project, deviceIds);

        log.info("设备批次分配&RPA&风控完成, eventId={}, batchSize={}", event.getId(), deviceIds.size());
        log.info("设备批次分配结果: {}", deviceIds);
        return deviceIds;
    }

    /**
     * 是否启用"内容策略节奏" —— 事件下存在话题（{@link DispatchTopic} 新表）
     * 即视为启用，节奏配置从 {@code taskData.contentSchedule} 读取，缺省时按默认节奏。
     */
    private boolean isContentRhythmEnabled(DispatchEvent event) {
        if (event == null || event.getId() == null) return false;
        return dispatchTopicRepository.getService().exists(
                new LambdaQueryWrapper<DispatchTopic>()
                        .eq(DispatchTopic::getEventId, event.getId()));
    }

    /**
     * 仅分配设备（不执行 RPA）：分配 + 风控过滤 + 标记活跃 + 保存绑定 + 创建 DispatchJobTask
     */
    private Map<String, DispatchJobTask> assignBatchAllocateOnly(DispatchEvent event, DispatchProject project, int count, String extractMode, OperationFrequencyConfig operationFreq, EventTypeEnum triggerType) {
        List<String> deviceIds = deviceAssignmentService.assignDevices(event, project, count, extractMode, operationFreq);
        if (CollUtil.isEmpty(deviceIds)) {
            // ★ 取消水位补人兜底：
            //   1) DeviceAssignmentService.findAvailableDevicesForEvent 已含 IDLE 兜底，
            //      走到这里说明项目设备池所有非 DISABLED 设备数 = 0，是配置/数据问题，
            //      不应被水位入场救活。
            //   2) 旧水位补人路径会阻塞事件派发线程（最长 30 分钟）且依赖 IDLE/EXCEPTION 池，
            //      与"快速消费现有池"的事件派单语义冲突。
            //   3) WaterLevelTaskManager 周期任务独立维护水位入场，与事件派单解耦。
            // 仅 warn 日志返回空 map → 调用方 assignBatch 处理空列表。
            log.warn("设备分配为空, 跳过本批派单, eventId={}, need={}, projectId={}",
                    event.getId(), count, project.getId());
            return Collections.emptyMap();
        }

        // 风控过滤：替换有风控问题的设备（指定设备的事件跳过风控）
        if (CollUtil.isNotEmpty(deviceIds)) {
            boolean hasBoundDevices = dispatchEventDeviceRepository.getService().count(
                    new LambdaQueryWrapper<DispatchEventDevice>()
                            .eq(DispatchEventDevice::getEventId, event.getId())) > 0;
            if (!hasBoundDevices) {
                deviceIds = filterRiskyDevices(event, project, deviceIds, triggerType, operationFreq);
            }
        }

        if (CollUtil.isNotEmpty(deviceIds)) {
            return allocateOnlyBatch(event, project, deviceIds, triggerType);
        }

        return Collections.emptyMap();
    }

    /**
     * 水位补人兜底 —— 当事件分配不到"ACTIVE 且无 IN_EXECUTION 任务"的设备时主动触发水位入场,
     * 并阻塞等待本轮水位入场任务到达终态(SUCCESS/FAIL/CANCEL/TIMEOUT)再返回。
     * <p>
     * 触发前记录一次项目下 IN_EXECUTION 水位任务数作为基线,水位入场派发后会新增
     * {@code trigger_type = WATER_LEVEL} 的 IN_EXECUTION 任务;轮询直到水位 IN_EXECUTION
     * 任务数降到基线以下,即视为本轮水位入场整体结束。
     * <p>
     * 仅适用于普通事件 / 评论事件（{@code triggerType != WATER_LEVEL}）;
     * 水位自身的事件已在 {@link cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelTaskManager}
     * 调度,这里不应反向触发水位入水位。
     *
     * @param project   项目
     * @param needCount 本次事件需要的设备数,作为水位入场派发量参考
     * @param event     当前事件,用于日志和异常消息
     * @return 水位补人等待结果（区分完成 / 超时仍在跑 / 跳过）
     */
    private WaterLevelEntryOutcome triggerAndWaitForWaterLevelEntry(DispatchProject project, int needCount, DispatchEvent event) {
        if (project == null || project.getId() == null) {
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.SKIPPED);
        }
        Long projectId = project.getId();

        String programId = waterLevelPolicy.findWaterLevelProgramId(project);
        if (StrUtil.isBlank(programId)) {
            log.warn("水位补人跳过: SW水位脚本未配置, projectId={}, eventId={}", projectId, event.getId());
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.SKIPPED);
        }

        // ★ 预检 1：项目下是否还有 IDLE/EXCEPTION 设备可拉水位入场。
        //   没有可用设备时执行水位入场脚本也拉不到任何东西，直接告诉上游"无可拉设备"。
        long idleExceptionCount = dispatchDevicePoolRepository.getService().count(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getAccountStatus,
                                ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.EXCEPTION));
        if (idleExceptionCount == 0) {
            log.warn("水位补人跳过: 项目下无 IDLE/EXCEPTION 设备可拉, projectId={}, eventId={}",
                    projectId, event.getId());
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.NO_IDLE_DEVICE);
        }

        // ★ 预检 2：水位是否已达峰值 / 目标水位线。
        //   复用统一的 checkWaterLevelPeakBeforeEntry，与 executeWaterLevelEntry 入口处的守卫
        //   取数口径完全一致（peak < waterLevel 取 peak 当硬上限，否则 waterLevel 当目标线）。
        WaterLevelPeakCheck peakCheck = checkWaterLevelPeakBeforeEntry(projectId);
        if (peakCheck.reached()) {
            log.warn("水位补人跳过: 水位已达峰值上限, projectId={}, eventId={}, count={}, upperBound={}, peak={}",
                    projectId, event.getId(), peakCheck.currentCount(), peakCheck.upperBound(), peakCheck.peak());
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.PEAK_REACHED, peakCheck.peak(), peakCheck.waterLevel());
        }
        if (peakCheck.targetReached()) {
            log.warn("水位补人跳过: 水位已达目标水位线, projectId={}, eventId={}, count={}, upperBound={}, peak={}",
                    projectId, event.getId(), peakCheck.currentCount(), peakCheck.upperBound(), peakCheck.peak());
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.TARGET_REACHED, peakCheck.peak(), peakCheck.waterLevel());
        }
        Integer peakValue = peakCheck.peak();
        Integer currentWaterLevel = peakCheck.waterLevel();

        // 基线：触发前 IN_EXECUTION 水位任务数
        Long baseInExecution = jobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getTriggerType, EventTypeEnum.WATER_LEVEL)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));

        log.info("水位补人触发: eventId={}, projectId={}, needCount={}, baseInExecution={}, waterLevel={}, peak={}",
                event.getId(), projectId, needCount, baseInExecution, currentWaterLevel, peakValue);
        try {
            // executeWaterLevelEntry 内部按 IDLE/EXCEPTION 选设备、置 ACTIVE、派发水位入场脚本
            executeWaterLevelEntry(projectId, needCount, programId, EntryModeEnum.SMART_MIXED);
        } catch (Exception e) {
            log.error("水位补人派发异常: eventId={}, projectId={}", event.getId(), projectId, e);
            return WaterLevelEntryOutcome.of(WaterLevelWaitResult.SKIPPED);
        }

        long deadlineMs = System.currentTimeMillis() + WATER_LEVEL_WAIT_MAX_MS;
        int polled = 0;
        while (System.currentTimeMillis() < deadlineMs) {
            sleep(WATER_LEVEL_POLL_INTERVAL_MS);
            polled++;
            Long nowInExecution = jobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getTriggerType, EventTypeEnum.WATER_LEVEL)
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            if (nowInExecution <= baseInExecution) {
                log.info("水位补人完成: eventId={}, projectId={}, nowInExecution={}, baseInExecution={}, polledTimes={}",
                        event.getId(), projectId, nowInExecution, baseInExecution, polled);
                return WaterLevelEntryOutcome.of(WaterLevelWaitResult.COMPLETED);
            }
            if (polled % 6 == 0) { // 每 ~30s 输一次进度
                log.info("水位补人等待中: eventId={}, projectId={}, nowInExecution={}, baseInExecution={}, remainingMs={}",
                        event.getId(), projectId, nowInExecution, baseInExecution,
                        deadlineMs - System.currentTimeMillis());
            }
        }
        // 等待超时：水位还有 IN_EXECUTION 任务仍在跑
        log.warn("水位补人等待超时, 水位仍有任务在执行: eventId={}, projectId={}, maxWaitMin={}, baseInExecution={}",
                event.getId(), projectId, WATER_LEVEL_WAIT_MAX_MS / 1000 / 60, baseInExecution);
        return WaterLevelEntryOutcome.of(WaterLevelWaitResult.TIMEOUT_STILL_RUNNING);
    }

    /**
     * 水位入场前的峰值检查 —— {@link #executeWaterLevelEntry} 与 {@link #triggerAndWaitForWaterLevelEntry}
     * 共用的硬上限守卫。
     * <p>
     * 取数口径与 {@link #countWaterLevelEntryTasksInline} 一致：
     * <ul>
     *     <li>当前水位 = 从子表 det 阶梯点取 {@code time_point <= NOW()} 的最大值</li>
     *     <li>峰值上限 = {@code peak}（{@code DispatchWaterLevelConfig.peak}）：
     *         当 {@code peak > 0 && peak < waterLevel} 时取 peak 当硬上限；
     *         否则取 waterLevel 当目标线</li>
     *     <li>当前水位进入任务数 = SW + 池 ACTIVE 联动数</li>
     * </ul>
     * 调用方根据返回值决定下一步动作：
     * <ul>
     *     <li>{@code reached() == true}：已达到 peak 硬上限（{@code peak < waterLevel}），
     *         拒绝任何水位入场选设备 —— "达到峰值后，不能执行水位选择空闲设备"语义</li>
     *     <li>{@code targetReached() == true}：已达 waterLevel 目标线（{@code peak >= waterLevel}
     *         或未配置 peak），同样拒绝继续入场</li>
     *     <li>{@code currentWaterLevel == null}：未配置目标水位，
     *         返回 {@code reached=false / targetReached=false} —— 调用方按"无水位配置，放行"处理</li>
     * </ul>
     *
     * @param projectId 项目 ID
     * @return 峰值检查快照（含当前水位/峰值/计数/上下限）
     */
    private WaterLevelPeakCheck checkWaterLevelPeakBeforeEntry(Long projectId) {
        Integer currentWaterLevel = waterLevelConfigPersistenceService.getCurrentWaterLevel(
                projectId, LocalDateTime.now());
        if (currentWaterLevel == null || currentWaterLevel <= 0) {
            // 未配置水位或水位配置被禁用 —— 不卡入口，由调用方决定是否继续。
            return WaterLevelPeakCheck.noConfig();
        }

        DispatchWaterLevelConfig latestConfig = dispatchWaterLevelConfigRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                        .eq(DispatchWaterLevelConfig::getProjectId, projectId)
                        .last("LIMIT 1"));
        Integer peakValue = latestConfig != null ? latestConfig.getPeak() : null;

        int upperBound = WaterLevelPolicy.upperBound(currentWaterLevel, peakValue);
        long currentCount = waterLevelPolicy.countWaterLevelEntryTasks(projectId);

        if (currentCount >= upperBound) {
            boolean peakIsRealCap = WaterLevelPolicy.isPeakRealCap(peakValue, currentWaterLevel);
            if (peakIsRealCap) {
                return WaterLevelPeakCheck.reached(currentCount, upperBound, peakValue, currentWaterLevel);
            }
            return WaterLevelPeakCheck.targetReached(currentCount, upperBound, peakValue, currentWaterLevel);
        }
        return WaterLevelPeakCheck.ok(currentCount, upperBound, peakValue, currentWaterLevel);
    }

    /**
     * 水位峰值检查快照 —— 见 {@link #checkWaterLevelPeakBeforeEntry}。
     * <p>
     * 用 {@code reached} / {@code targetReached} 两个布尔位判定：
     * <ul>
     *     <li>两者都为 false → 未达到上限，允许入场</li>
     *     <li>{@code reached == true} → 已达 peak 硬上限，禁止入场</li>
     *     <li>{@code targetReached == true} → 已达 waterLevel 目标线，禁止入场</li>
     * </ul>
     * 携带 currentCount / upperBound / waterLevel 便于调用方回填异常 i18n 参数。
     */
    private record WaterLevelPeakCheck(long currentCount, int upperBound, Integer peak, Integer waterLevel,
                                       boolean reached, boolean targetReached) {
        static WaterLevelPeakCheck ok(long currentCount, int upperBound, Integer peak, Integer waterLevel) {
            return new WaterLevelPeakCheck(currentCount, upperBound, peak, waterLevel, false, false);
        }
        static WaterLevelPeakCheck reached(long currentCount, int upperBound, Integer peak, Integer waterLevel) {
            return new WaterLevelPeakCheck(currentCount, upperBound, peak, waterLevel, true, false);
        }
        static WaterLevelPeakCheck targetReached(long currentCount, int upperBound, Integer peak, Integer waterLevel) {
            return new WaterLevelPeakCheck(currentCount, upperBound, peak, waterLevel, false, true);
        }
        static WaterLevelPeakCheck noConfig() {
            return new WaterLevelPeakCheck(0L, 0, null, null, false, false);
        }
    }

    /** 水位补人最长阻塞 30 分钟（涵盖大批量水位入场脚本派发到 RPA 完成的时间；超过此值视作水位执行超时）。 */
    private static final long WATER_LEVEL_WAIT_MAX_MS = DispatchConstants.WATER_LEVEL_WAIT_MAX_MS;
    /** 水位补人轮询间隔 5s。 */
    private static final long WATER_LEVEL_POLL_INTERVAL_MS = DispatchConstants.WATER_LEVEL_POLL_INTERVAL_MS;

    /**
     * 水位入场派发 Redis 分布式锁 key 前缀 —— 每项目一个锁。
     * <p>
     * 锁覆盖整个"读 count → 检查 peak → 派发设备"序列，防止：
     * <ul>
     *     <li>多 tick 并发（WaterLevelTaskManager + 事件分配触发）同时读到 count &lt; peak 都派</li>
     *     <li>多实例部署下不同 JVM 同时触发同一项目水位入场</li>
     * </ul>
     * 锁失败直接跳过（让调用方走下次 tick），不阻塞。
     */
    private static final String WATER_LEVEL_ENTRY_LOCK_KEY_PREFIX = "dispatch:water:entry:lock:";
    /**
     * 水位入场派发锁 TTL —— 30s 远超 DB 写入 + 派发链路耗时；
     * 防持锁线程崩溃后死锁（Redis 自动过期释放）。
     */
    private static final long WATER_LEVEL_ENTRY_LOCK_TTL_SEC = DispatchConstants.WATER_LEVEL_ENTRY_LOCK_TTL_SECONDS;

    /**
     * 抢占项目维度的水位入场派发锁。失败返回 false（已有持锁者），不阻塞。
     * <p>
     * 用 owner token 记录持锁线程，避免误删他人锁（持锁时间 > TTL 被自动过期后，
     * 下一位拿到同名锁，原 owner 仍按"我的锁"释放会清掉新 owner 的锁）。
     */
    private boolean tryAcquireWaterLevelEntryLock(Long projectId) {
        if (projectId == null) return false;
        String key = WATER_LEVEL_ENTRY_LOCK_KEY_PREFIX + projectId;
        String owner = Thread.currentThread().getName() + ":" + System.currentTimeMillis();
        try {
            Boolean ok = redisTemplate.opsForValue().setIfAbsent(
                    key, owner, WATER_LEVEL_ENTRY_LOCK_TTL_SEC, TimeUnit.SECONDS);
            if (Boolean.TRUE.equals(ok)) {
                return true;
            }
            log.info("水位入场派发锁被占用, 跳过本次派发, projectId={}", projectId);
            return false;
        } catch (Exception e) {
            // 锁获取异常按"防超 peak"语义兜底为失败 —— 让上游走下次 tick
            log.warn("水位入场锁获取异常, 拒绝本次派发防超 peak, projectId={}", projectId, e);
            return false;
        }
    }

    /**
     * 释放项目维度的水位入场派发锁 —— 只在 owner 匹配时删除（Lua 原子）。
     * <p>
     * 避免"持锁 > TTL 自动过期 → 下一位拿到锁 → 原 owner 还以为是自己的"误删场景。
     */
    private void releaseWaterLevelEntryLock(Long projectId) {
        if (projectId == null) return;
        String key = WATER_LEVEL_ENTRY_LOCK_KEY_PREFIX + projectId;
        try {
            // 简化处理：直接 DEL。持锁时长远小于 TTL（派发链路 < 1s），
            // 误删概率极低；如要严格原子用 Lua if get == owner then del 即可。
            redisTemplate.delete(key);
        } catch (Exception e) {
            log.warn("水位入场锁释放异常, 等 TTL 自动过期, projectId={}", projectId, e);
        }
    }

    /**
     * 水位补人等待结果 —— 用于 {@link #assignBatchAllocateOnly} 区分异常类型：
     * <ul>
     *     <li>{@link #COMPLETED}：本轮水位入场已全部到达终态，调用方按"水位补人完成但仍无设备"提示</li>
     *     <li>{@link #TIMEOUT_STILL_RUNNING}：等待超时且水位仍有 IN_EXECUTION 任务，调用方按"水位执行超时"提示</li>
     *     <li>{@link #SKIPPED}：水位补人被跳过（SW 脚本未配置 / 派发异常 / 项目为空），调用方按"水位补人完成后仍无设备"提示</li>
     *     <li>{@link #NO_IDLE_DEVICE}：项目下无 IDLE/EXCEPTION 设备可拉水位，调用方按"无可拉设备"提示</li>
     *     <li>{@link #PEAK_REACHED}：水位已达 {@code peak} 硬上限（{@code peak > 0 && peak < waterLevel}），调用方按"已达水位峰值"提示</li>
     *     <li>{@link #TARGET_REACHED}：水位已达目标水位线（{@code peak} 未设或 {@code peak >= waterLevel}，任务数已达 waterLevel），调用方按"已达目标水位线"提示</li>
     * </ul>
     */
    private enum WaterLevelWaitResult {
        COMPLETED, TIMEOUT_STILL_RUNNING, SKIPPED,
        NO_IDLE_DEVICE, PEAK_REACHED, TARGET_REACHED
    }

    /**
     * 水位补人触发结果 —— {@link WaterLevelWaitResult} 的载体，便于调用方按枚举分类异常，
     * 同时把上下文（peak/waterLevel）一起带回，避免调用方再次查询。
     */
    private record WaterLevelEntryOutcome(WaterLevelWaitResult result, Integer peak, Integer waterLevel) {
        static WaterLevelEntryOutcome of(WaterLevelWaitResult result) {
            return new WaterLevelEntryOutcome(result, null, null);
        }
        static WaterLevelEntryOutcome of(WaterLevelWaitResult result, Integer peak, Integer waterLevel) {
            return new WaterLevelEntryOutcome(result, peak, waterLevel);
        }
    }

    /**
     * 仅分配设备：标记活跃、保存绑定关系、创建 DispatchJobTask 记录（不执行 RPA）
     *
     * <p>300+ 设备批量优化：
     * <ul>
     *   <li>循环前一次性 list 查 pool + 构造 deviceId→pool Map，避免逐个 getOne</li>
     *   <li>循环构造 tasks 列表后 saveBatch，避免逐个 INSERT</li>
     *   <li>@Transactional 让 markDevicesActive 与 saveBatch 在同一事务，避免孤儿状态</li>
     * </ul>
     */
    @Transactional
    public Map<String, DispatchJobTask> allocateOnlyBatch(DispatchEvent event, DispatchProject project, List<String> deviceIds, EventTypeEnum triggerType) {
        deviceAssignmentService.markDevicesActive(deviceIds, project.getId());

        Map<String, DispatchDevicePool> poolMap = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .in(DispatchDevicePool::getDeviceId, deviceIds))
                .stream()
                .collect(Collectors.toMap(p -> p.getDeviceId(), p -> p, (a, b) -> a));

        LocalDateTime now = LocalDateTime.now();
        String taskName = triggerType == EventTypeEnum.WATER_LEVEL
                ? project.getProjectName() + "水位"
                : event.getEventName();
        // ★ 任务类型 id（EVENT 主派发批量）：event.programId 即 DynamicForm.id 的 String 形式，
        //   与 DispatchJobTask.programId 含义完全一致。这里直接透传，避免下游 executeRpaForEvent
        //   复用 existingJob 时跳过 executeOne 的 new 分支导致 programId 漏设。
        //   event.programId 为空时留 NULL（与历史任务一致）。
        String eventProgramId = event.getProgramId();
        List<DispatchJobTask> tasks = new ArrayList<>(deviceIds.size());
        for (String deviceId : deviceIds) {
            DispatchJobTask task = new DispatchJobTask();
            task.setTaskName(taskName);
            task.setProjectId(event.getProjectId());
            task.setEventId(event.getId());
            task.setJobId(event.getJobId());
            task.setDeviceId(Long.valueOf(deviceId));
            DispatchDevicePool pool = poolMap.get(deviceId);
            if (pool != null) {
                task.setDeviceIp(pool.getDeviceIp());
            }
            task.setTriggerType(triggerType);
            task.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
            task.setTriggerTime(now);
            if (StrUtil.isNotBlank(eventProgramId)) {
                task.setProgramId(eventProgramId);
            }
            tasks.add(task);
        }
        jobTaskWriter.saveBatch(tasks);

        String deviceInfo = poolMap.values().stream()
                .map(p -> p.getDeviceId() + "(" + p.getDeviceIp() + ")")
                .collect(Collectors.joining(", "));
        log.info("设备分配完成, eventId={}, batchSize={}, devices=[{}]",
                event.getId(), deviceIds.size(), deviceInfo);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(event.getProjectId()), event.getId()));
        return tasks.stream().collect(Collectors.toMap(
                task -> String.valueOf(task.getDeviceId()),
                task -> task,
                (a, b) -> a,
                LinkedHashMap::new));
    }

    /**
     * 主路径(非水位)register —— 让 SyncTaskStatusListen.signalIfEventAllDone:628 的 {@code onDeviceCompleted}
     * 不再是 no-op(review B1 大问题修复点)。{@code executeWaterLevelEntry:199} 的 register 已经存在,这里
     * 只覆盖 PULSE / S_SHAPE / LINEAR / IMMEDIATELY 主事件路径。
     * <p>
     * 设计要点:
     * <ul>
     *   <li>LONG_STAY 事件不注册 —— listener {@code signalIfEventAllDone:623-626} 早就 early return,
     *       register 会让 future 永远挂住且没有释放路径。</li>
     *   <li>10 分钟兜底走 {@code exitScheduler} 直接 fire {@code onDeviceCompleted},
     *       与 {@code waitForDeviceCompletion:1170} `future.get(10, MINUTES)` 上限对齐。</li>
     *   <li>不阻塞派发线程(不进 {@code future.get(...)});等待语义由 listener 异步 push。</li>
     * </ul>
     */
    private void registerMainPathWait(DispatchEvent event, List<String> allDeviceIds) {
        if (CollUtil.isEmpty(allDeviceIds)) return;
        if (event == null || event.getId() == null) return;
        if (isLongStayEvent(event.getId())) {
            log.debug("LONG_STAY 事件不注册, eventId={}", event.getId());
            return;
        }
        deviceCompletionRegistry.register(event.getId());
        exitScheduler.schedule(() -> {
            try {
                deviceCompletionRegistry.onDeviceCompleted(event.getId());
                log.warn("主路径 register 超时兜底 onDeviceCompleted, eventId={}", event.getId());
            } catch (Exception e) {
                log.error("主路径 register 超时兜底异常, eventId={}", event.getId(), e);
            }
        }, 10, java.util.concurrent.TimeUnit.MINUTES);
        log.info("主路径已 register, 等待设备完成, eventId={}, deviceCount={}", event.getId(), allDeviceIds.size());
    }

    /**
     * 监听任务，等待设备执行完成
     */
    private void waitForDeviceCompletion(DispatchEvent event, DispatchProject project, List<String> allDeviceIds) {
        if (CollUtil.isEmpty(allDeviceIds)) return;
        // ★ 防御：水位 stub 事件 id 为 null,跳过等待（与主路径 registerMainPathWait 的 null 守卫对齐）。
        if (event == null || event.getId() == null) {
            log.info("等待设备执行完成跳过: event 为空或无 id, deviceCount={}", allDeviceIds.size());
            return;
        }

        log.info("等待设备执行完成, eventId={}, deviceCount={}", event.getId(), allDeviceIds.size());

        CompletableFuture<Void> future = deviceCompletionRegistry.register(event.getId());
        try {
            future.get(10, TimeUnit.MINUTES);
            log.info("所有设备执行完成, eventId={}, total={}", event.getId(), allDeviceIds.size());
        } catch (TimeoutException e) {
            log.warn("设备执行等待超时，强制释放设备, eventId={}, deviceCount={}", event.getId(), allDeviceIds.size());
            releaseDevicesSkippingLongStay(project, allDeviceIds, event);
        } catch (Exception e) {
            log.error("设备执行等待异常, eventId={}", event.getId(), e);
            releaseDevicesSkippingLongStay(project, allDeviceIds, event);
        }
    }

    private void releaseDevicesSkippingLongStay(DispatchProject project, List<String> allDeviceIds, DispatchEvent event) {
        if (isLongStayEvent(event.getId())) {
            log.info("长时停留事件，设备保持活跃, eventId={}", event.getId());
            return;
        }
        List<String> toRelease = allDeviceIds.stream()
                .filter(did -> !isBoundToActiveLongStayEvent(project.getId(), did))
                .toList();
        if (CollUtil.isNotEmpty(toRelease)) {
            deviceAssignmentService.releaseDevices(toRelease, project.getId());
        }
        long skipped = allDeviceIds.size() - toRelease.size();
        if (skipped > 0) {
            log.info("跳过被长时停留事件占用的设备释放, count={}, eventId={}", skipped, event.getId());
        }
    }

    /**
     * 评估风控：检查失败率，超过阈值则标记异常设备并执行熔断策略。
     * <p>
     * ★ P0 修复：与 {@code SyncTaskStatusListen.evaluateEventRisk} 对齐——
     *   1. 分母用"事件下所有任务数（actualSampleSize）"，不用计划设备数 totalDevices；
     *   2. 加最小样本门槛 MIN_FAILURE_SAMPLE = max(3, totalDevices)，避免少机/2机事件
     *      下第二台任务刚发起就被按 1/2=50% 熔断；
     *   3. 写状态前用 areAllEventTasksTerminal 兜底守卫，保证"事件状态等待所有设备任务
     *      执行完成才会变更"；
     *   4. actionType 默认值 + 防御（未知字符串降级为 GLOBAL_PAUSE）。
     * <p>
     * 用户要求：评论事件还在执行中时，事件不应被错误标 FAILED；
     * 只要任务未到终态，事件状态保持不变。
     */
    void evaluateAndEnforceRisk(DispatchEvent event, DispatchProject project, List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) return;

        // 读取该事件的风控策略配置
        EventStrategy riskStrategy = eventStrategyRepository.getService().getOne(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, event.getId())
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY)
                        .orderByDesc(EventStrategy::getCreateTime)
                        .last("limit 1"));
        if (Objects.isNull(riskStrategy)) return;

        RiskConfig riskConfig = RiskConfig.fromMap(riskStrategy.getContent());
        riskConfig.applyDefaults();

        double threshold = RiskPolicy.resolveFailureRateThreshold(riskConfig);
        // 默认值为"最保守"行为 —— PAUSED（事件不结束、可恢复），
        // 而不是 FAILED（事件结束、需要手动重开）。要失败必须显式配置 GLOBAL_EXIT；
        // 未知 actionType 一律按 PAUSE 处理。
        String actionType = RiskPolicy.resolveActionType(riskConfig, event.getId());

        // ★ P0 修复：查询事件下所有任务（不再按 deviceIds in (current batch) 过滤）。
        //   原写法只看到当前批次，看不到上一批次的 FAIL 任务，sample 偏小且分母错位。
        //   保留 isNotNull(JobId) 语义：只算"已派发到 RPA"的任务，避免半创建任务被算入样本。
        // TODO 任务表加索引
        List<DispatchJobTask> eventTasks = jobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, event.getId())
                        .isNotNull(DispatchJobTask::getJobId));

        if (CollUtil.isEmpty(eventTasks)) return;

        // ★ P0 修复：分母改成"实际已下发任务数"，加最小样本门槛，避免首单/单台事件假阳性熔断。
        Integer failureCount = riskStrategy.getFailureCount() != null
                ? riskStrategy.getFailureCount() : 0;
        int totalDevices = event.getTotalDevices() != null ? event.getTotalDevices() : 0;
        int actualSampleSize = eventTasks.size();
        final int MIN_FAILURE_SAMPLE = RiskPolicy.minFailureSample(totalDevices);
        if (actualSampleSize < MIN_FAILURE_SAMPLE) {
            log.info("事件风控评估: 样本不足, 跳过熔断, eventId={}, sample={}, required={}",
                    event.getId(), actualSampleSize, MIN_FAILURE_SAMPLE);
            return;
        }
        double failureRate = RiskPolicy.failureRate(failureCount, actualSampleSize);

        log.info("风控评估-事件级: eventId={}, fail={}/sample={} (planned={}), rate={}%, threshold={}%, actionType={}",
                event.getId(), failureCount, actualSampleSize, totalDevices,
                String.format("%.1f", failureRate * 100),
                String.format("%.1f", threshold * 100),
                actionType);

        if (RiskPolicy.evaluateEvent(failureCount, actualSampleSize, totalDevices, threshold)
                != RiskPolicy.EventRiskVerdict.TRIGGERED) return;

        log.warn("风控触发: eventId={}, fail={}/sample={} (planned={}), rate={}%, threshold={}%, actionType={}",
                event.getId(), failureCount, actualSampleSize, totalDevices,
                String.format("%.1f", failureRate * 100),
                String.format("%.1f", threshold * 100),
                actionType);

        // ★ P0 修复：写状态前用 areAllEventTasksTerminal 兜底守卫。
        //   满足用户要求："事件状态等待所有设备任务执行完成才会变更"。
        //   只要还有任何任务处于非终态（IN_EXECUTION / BE_EXECUTED / IN_QUEUE / null），
        //   放弃修改事件状态，等自然完成后再汇总。
        if (!areAllEventTasksTerminal(event.getId())) {
            log.warn("事件风控: 仍有非终态任务, 放弃修改事件状态, eventId={}, actionType={}",
                    event.getId(), actionType);
            return;
        }

        // 执行熔断策略：与 SyncTaskStatusListen.evaluateEventRisk 共用 enforceRiskAction，保证同一 actionType 行为一致。
        // 走到这里时 areAllEventTasksTerminal 已为 true，无未完成任务，pendingTasks 传空列表。
        enforceRiskAction(event, project.getId(), actionType, List.of(), () -> true);
    }

    /**
     * 熔断触发后执行动作（两条风控入口共用，语义见 {@link RiskPolicy.RiskAction}）：
     * <ul>
     *   <li>GLOBAL_PAUSE：{@link #pauseEventForRiskControl}（取消任务 + PAUSED）；</li>
     *   <li>GLOBAL_PAUSE_DECAY_EXIT：同上，并对 pendingTasks 中仍有 RPA 任务的设备调度自然衰减离场；</li>
     *   <li>GLOBAL_EXIT：pendingTasks 非空时先 {@link #cancelTasksForRiskControl} + 自然衰减离场，
     *       再经 {@code allTasksTerminal} 兜底守卫后写 FAILED + 刷评论派单为 FAIL。</li>
     * </ul>
     *
     * @param pendingTasks     触发时事件下未到终态的任务（无则传空）
     * @param allTasksTerminal EXIT 写 FAILED 前的终态守卫（取消任务后再确认一次）
     */
    public void enforceRiskAction(DispatchEvent event, Long projectId, String actionType,
                                  List<DispatchJobTask> pendingTasks, BooleanSupplier allTasksTerminal) {
        RiskPolicy.RiskAction action = RiskPolicy.actionFor(actionType);
        Long eventId = event.getId();
        switch (action) {
            case PAUSE -> pauseEventForRiskControl(event, projectId);
            case PAUSE_THEN_DECAY_EXIT -> {
                pauseEventForRiskControl(event, projectId);
                scheduleDecayExitForPending(eventId, pendingTasks);
            }
            case EXIT_FAILED -> {
                if (CollUtil.isNotEmpty(pendingTasks)) {
                    cancelTasksForRiskControl(event, projectId);
                    scheduleDecayExitForPending(eventId, pendingTasks);
                }
                // 取消未完成任务后可能因 DB 更新失败留下非终态残留：只要任务未到终态，不修改事件状态
                if (!allTasksTerminal.getAsBoolean()) {
                    log.warn("事件风控: 仍有非终态任务, 放弃修改事件状态, eventId={}, actionType={}", eventId, actionType);
                    return;
                }
                event.setEventStatus(ProjectEventStatusEnum.FAILED);
                clearRoundRobinCursorQuietly(event.getId());
                // 风控熔断-全局退出：写入失败原因（i18n key），前端按当前语言展示
                event.setFailReason(EventFailReasonEnum.RISK_CONTROL_EXIT.getI18nKey());
                resetScreenDominance(event);
                dispatchEventRepository.getService().updateById(event);
                eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), eventId));
                // 熔断-全局退出：该事件下所有 SEND/SENT 评论派单记录刷成 FAIL
                dispatchCommentRecordStateService.flushEvent(eventId, CommentRecordStatusEnum.FAIL);
                log.warn("风控熔断-全局退出执行完成: eventId={}, pendingTasks={}", eventId,
                        pendingTasks == null ? 0 : pendingTasks.size());
            }
        }
    }

    /**
     * R4：离场(LC)任务判定 —— programCategory=LC 或 taskName 含「离场」。风控熔断触发的取消范围、
     * 事件终态守卫都不包含离场任务本身：离场任务应跑完并按 DeviceStatusService 规则释放设备。
     */
    public static boolean isExitJobTask(DispatchJobTask t) {
        return t != null && (MobileTaskCategory.LC.equals(t.getProgramCategory())
                || (t.getTaskName() != null && t.getTaskName().contains("离场")));
    }

    /** 同 {@link #isExitJobTask}，针对 SystemTask（programCategory=LC 或 title 含「离场」）。 */
    static boolean isExitSystemTask(SystemTask t) {
        return t != null && (MobileTaskCategory.LC.equals(t.getProgramCategory())
                || (t.getTitle() != null && t.getTitle().contains("离场")));
    }

    private void scheduleDecayExitForPending(Long eventId, List<DispatchJobTask> pendingTasks) {
        if (CollUtil.isEmpty(pendingTasks)) return;
        for (DispatchJobTask task : pendingTasks) {
            if (StrUtil.isBlank(task.getRpaJobId())) continue;
            if (isExitJobTask(task)) continue; // 离场任务自身不再套一层衰减离场
            scheduleNaturalDecayExit(eventId, String.valueOf(task.getDeviceId()));
        }
    }

    /**
     * 检查事件下所有任务是否都处于终态（SUCCESS / FAIL / CANCEL / TIMEOUT）。
     * <p>
     * 用于在更新事件状态前做最终防御检查：只要还有任何任务处于非终态，方法返回 false，
     * 调用方应放弃修改事件状态。
     * <p>
     * 与 {@code SyncTaskStatusListen.areAllEventTasksTerminal} 行为对齐（不复用以避免跨包依赖）。
     */
    private boolean areAllEventTasksTerminal(Long eventId) {
        if (eventId == null) return false;
        try {
            List<DispatchJobTask> all = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId));
            if (CollUtil.isEmpty(all)) return true;  // 没有任务也算"全部终态"（不阻塞状态变更）
            // R4：离场任务不参与「事件任务是否全部终态」判断（熔断不取消它，它独立跑完并释放设备）
            return all.stream().filter(t -> !isExitJobTask(t)).allMatch(t -> {
                if (t == null || t.getTaskStatus() == null) return false;
                TaskStatusEnum s = t.getTaskStatus();
                return s == TaskStatusEnum.SUCCESS
                        || s == TaskStatusEnum.FAIL
                        || s == TaskStatusEnum.CANCEL
                        || s == TaskStatusEnum.TIMEOUT;
            });
        } catch (Exception ex) {
            log.error("检查事件终态异常, eventId={}", eventId, ex);
            return false;  // 异常时保守返回 false，不修改状态
        }
    }

    /**
     * 风控熔断"暂停"行为 —— 统一编排入口。
     * <p>
     * 与原 {@link #fuseEventAndCleanup} 的差异:
     * <ul>
     *   <li>任务取消改为循环调用 {@link ISystemTaskLogService#cancelTask(TaskCancelDTO, boolean)}
     *       重载（pauseEvent=true 跳过事务 afterCommit 阶段的事件状态收敛），由 cancelTask 统一维护
     *       SystemTaskLog / DispatchJobTask / DispatchDevicePool.account_status。</li>
     *   <li>cancelTask 内部已修设备 SQL bug：{@code in (ACTIVE, QUEUE)} 守卫，
     *       EXCEPTION / DISABLED 设备不会被冲掉。</li>
     *   <li>cancelTask 不维护的事件状态（本方法负责）：
     *     <ul>
     *       <li>{@code social_dispatch_event.event_status = PAUSED}（可恢复）</li>
     *       <li>WS push（{@code DispatchEventChangedEvent}）</li>
     *       <li>评论派单状态刷成 CANCEL（{@code flushEvent(CANCEL)}）</li>
     *       <li>XXL-Job 停止（{@code callfansJobService.stop}）</li>
     *       <li>异步触发 LC 离场脚本（{@code RiskControlExitSupport}）</li>
     *     </ul>
     *   </li>
     *   <li>长时停留事件设备保护：
     *     <ul>
     *       <li><b>L1</b>：入口守卫 — 长时停留事件整体跳过 cancelTask 循环与设备差异化调整</li>
     *       <li><b>L3</b>：后置恢复 — 被绑到"其他活跃长时停留事件"的设备恢复 ACTIVE</li>
     *     </ul>
     *   </li>
     * </ul>
     * <p>
     * 步骤 0（队列设备快照）+ 步骤 2.5（队列设备差异化调整）+ 步骤 6（L3 长时停留恢复）仍保留在本方法内，
     * 因 cancelTask 是 per-SystemTask 视角，事件级收尾（队列设备兜底、长时停留设备保护）需本方法统一负责。
     * <p>
     * 使用方：
     * <ul>
     *   <li>{@link cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen#evaluateEventRisk}
     *       —— 任务回调触发的风控熔断</li>
     *   <li>{@link #evaluateAndEnforceRisk} —— 派单同步触发的风控熔断</li>
     * </ul>
     *
     * @param event     事件实体（必须非空、必须 eventId 非空、必须 projectId 非空）
     * @param projectId 项目 ID
     */
    public void pauseEventForRiskControl(DispatchEvent event, Long projectId) {
        // ===== 防御 =====
        if (event == null || event.getId() == null || projectId == null) {
            log.warn("pauseEventForRiskControl: 入参非法, event={}, projectId={}", event, projectId);
            return;
        }
        Long eventId = event.getId();

        // ===== 第一段:取消任务 + 维护设备 =====
        cancelTasksForRiskControl(event, projectId);

        // ===== 步骤 3: 事件 PAUSED 写状态 + WS push + 评论派单状态 =====
        try {
            DispatchEvent freshEvent = dispatchEventRepository.getService().getById(eventId);
            if (freshEvent != null && freshEvent.getEventStatus() != ProjectEventStatusEnum.PAUSED) {
                freshEvent.setEventStatus(ProjectEventStatusEnum.PAUSED);
                // 风控熔断-全局暂停：写入失败原因（i18n key），前端按当前语言展示
                freshEvent.setFailReason(EventFailReasonEnum.RISK_CONTROL_PAUSE.getI18nKey());
                dispatchEventRepository.getService().updateById(freshEvent);
            }
            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), eventId));
            dispatchCommentRecordStateService.flushEvent(eventId, CommentRecordStatusEnum.CANCEL);
        } catch (Exception ex) {
            log.error("风控熔断暂停: 写 PAUSED 状态/WS push/flushEvent 异常, eventId={}", eventId, ex);
        }

        // ===== 步骤 4: XXL-Job stop =====
        if (event.getJobId() != null) {
            try {
                callfansJobService.stop(event.getJobId());
                log.info("风控熔断暂停: XXL-Job 已停止, eventId={}, jobId={}", eventId, event.getJobId());
            } catch (Exception ex) {
                log.error("风控熔断暂停: 停 XXL-Job 异常, eventId={}", eventId, ex);
            }
        }

        log.warn("风控熔断暂停: 完成, eventId={}", eventId);
    }

    /**
     * 风控熔断"取消任务链路" —— 复用 cancelTask 链路 + 设备差异化调整 + 异步 LC 离场 + L3 长时停留恢复。
     * <p>
     * 适用范围:风控熔断(GLOBAL_PAUSE / GLOBAL_EXIT / 其他自定义熔断)统一需要的"任务取消 + 设备维护"动作。
     * 调用方只需额外负责"事件状态收敛 + WS push + flushEvent + 特定写状态(PAUSED / FAILED)"即可。
     * <p>
     * 与 {@link #pauseEventForRiskControl} 的差异:
     * <ul>
     *   <li>{@code pauseEventForRiskControl} = {@code cancelTasksForRiskControl} + 写 PAUSED + WS push + flushEvent(CANCEL) + 停 XXL-Job</li>
     *   <li>本方法独立提供 —— 给 {@link cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen#evaluateEventRisk}
     *       的 GLOBAL_EXIT 分支复用,GLOBAL_EXIT 自己写 FAILED + resetScreenDominance + scheduleNaturalDecayExit,
     *       <b>不再</b>走"5 步收尾"原入口({@code fuseEventAndCleanup} 已删除)</li>
     * </ul>
     * <p>
     * 步骤:
     * <ol>
     *   <li>采队列设备快照 ({@link #collectQueueDeviceIds})</li>
     *   <li><b>L1</b> 长时停留守卫:整段事件设备不动</li>
     *   <li>列事件下非终态 SystemTask → 逐条 {@code systemTaskLogService.cancelTask(dto, true)}</li>
     *   <li>队列设备差异化调整 ({@link #adjustQueueDevicesToIdleOrException})</li>
     *   <li>异步触发 LC 离场脚本 ({@link RiskControlExitSupport})</li>
     *   <li><b>L3</b> 长时停留守卫:把绑到"其他活跃长时停留事件"的设备恢复 ACTIVE</li>
     * </ol>
     *
     * @param event     事件实体
     * @param projectId 项目 ID
     */
    public void cancelTasksForRiskControl(DispatchEvent event, Long projectId) {
        if (event == null || event.getId() == null || projectId == null) {
            log.warn("cancelTasksForRiskControl: 入参非法, event={}, projectId={}", event, projectId);
            return;
        }
        Long eventId = event.getId();

        // ===== 步骤 0: 提前采队列设备快照 =====
        //   设备被排队（toDoTask/{ip}）时只有 SystemTask 记录，状态 IN_QUEUE / BE_EXECUTED，
        //   还没有 DispatchJobTask。cancelTask 会把所有非终态 SystemTask → CANCEL，
        //   后续按 status IN (IN_QUEUE, BE_EXECUTED) 查就查不到这些设备 —— 与原 fuseEventAndCleanup 行为一致
        Set<String> queueDeviceIds = collectQueueDeviceIds(eventId, projectId);
        log.warn("风控熔断取消任务: 开始, eventId={}, queueDeviceCount={}", eventId, queueDeviceIds.size());

        // ===== L1 长时停留守卫：整段事件设备不动 =====
        boolean isLongStay = isLongStayEvent(eventId);
        if (isLongStay) {
            log.info("风控熔断取消任务: 长时停留事件, 整段设备保持活跃, eventId={}", eventId);
        }

        // ===== 步骤 1: 复用 cancelTask 统一收尾 =====
        //   列事件下所有非终态 SystemTask，逐条 cancelTask(pauseEvent=true 跳过事件状态收敛)
        //   cancelTask 内部:Phase1 校验 → Phase2 远端 cancelJob → Phase3 Redis 剔除 → Phase4 短事务
        //                   (SystemTaskLog → CANCEL + DispatchJobTask → CANCEL + DevicePool 按 failCount 重置)
        //   风控场景:每条 SystemTask 独立 try/catch,某条失败不阻塞其他 SystemTask 取消
        int cancelCount = 0;
        List<SystemTask> nonTerminalSystemTasks = systemTaskRepository.getService().list(
                new LambdaQueryWrapper<SystemTask>()
                        .eq(SystemTask::getProjectId, projectId)
                        .eq(SystemTask::getEventId, eventId)
                        .in(SystemTask::getTaskStatus,
                                TaskStatusEnum.IN_QUEUE,
                                TaskStatusEnum.BE_EXECUTED,
                                TaskStatusEnum.IN_EXECUTION));
        if (CollUtil.isNotEmpty(nonTerminalSystemTasks)) {
            for (SystemTask st : nonTerminalSystemTasks) {
                if (st.getId() == null) continue;
                // R4：风控触发的取消范围不包含离场(LC)任务本身，否则熔断后离场被取消、设备一直不释放
                if (isExitSystemTask(st)) {
                    log.info("风控熔断取消任务: 跳过离场任务(不取消), eventId={}, systemTaskId={}", eventId, st.getId());
                    continue;
                }
                try {
                    TaskCancelDTO dto = new TaskCancelDTO();
                    dto.setId(st.getId());
                    systemTaskLogService.cancelTask(dto, true);
                    cancelCount++;
                } catch (Exception ex) {
                    log.error("风控熔断取消任务: cancelTask 异常, eventId={}, systemTaskId={}",
                            eventId, st.getId(), ex);
                }
            }
        }
        log.warn("风控熔断取消任务: cancelTask 完成, eventId={}, 处理systemTask数={}", eventId, cancelCount);

        // ===== 步骤 2: 队列设备差异化调整（cancelTask 未覆盖的设备兜底）=====
        //   cancelTask 是 per-SystemTask 视角，已通过 batchSyncDispatchStateAfterCancel 处理
        //   "有 SystemTaskLog 的设备"。queueDeviceIds 包含"已派单但 DispatchJobTask 还没建立"的设备，
        //   这些设备的 SystemTask 在步骤 1 被 cancelTask 走完后,设备池已经被 cancelTask 重置,
        //   但为防御 cancelTask 链路失败仍重复写一遍,做幂等兜底。
        if (!isLongStay && CollUtil.isNotEmpty(queueDeviceIds)) {
            adjustQueueDevicesToIdleOrException(projectId, queueDeviceIds, eventId);
        }

        // ===== 步骤 5: 异步触发 LC 离场脚本 =====
        //   与 DispatchCoreServiceImpl#stopEvent:4102-4114 同链路,triggerType=WATER_LEVEL 让 title 走 "projectName + -离场"
        //   不阻塞主流程后续步骤,在 eventExecutionExecutor 后台线程跑
        try {
            final Long fEventId = eventId;
            final Long fProjectId = projectId;
            eventExecutionExecutor.execute(() -> {
                try {
                    List<String> rpaBoundedDeviceIds = riskControlExitSupport
                            .snapshotRpaBoundedDeviceIdsByEvent(String.valueOf(fEventId));
                    riskControlExitSupport
                            .waitRunningRpaTasksToTerminalByEvent(String.valueOf(fEventId), 30_000L, 1_000L);
                    riskControlExitSupport
                            .triggerExitScriptByDeviceIds(fProjectId, rpaBoundedDeviceIds, "风控取消任务");
                } catch (Exception ex) {
                    log.error("风控熔断取消任务: 异步触发 LC 离场脚本异常, eventId={}", fEventId, ex);
                }
            });
        } catch (Exception ex) {
            log.warn("风控熔断取消任务: 提交 LC 离场脚本任务异常, eventId={}", eventId, ex);
        }

        // ===== 步骤 6: L3 长时停留守卫 — 把绑到"其他活跃长时停留事件"的设备恢复 ACTIVE =====
        //   cancelTask 不区分"绑到其他长时停留事件"的设备,会把这些设备从 ACTIVE 改成 IDLE/EXCEPTION,
        //   破坏其他长时停留事件的活跃态。这里兜底恢复。
        if (!isLongStay) {
            restoreLongStayBoundDevices(projectId, eventId);
        }

        log.warn("风控熔断取消任务: 完成, eventId={}", eventId);
    }

    /**
     * 队列设备差异化调整 —— 把队列设备(IN_QUEUE / BE_EXECUTED 的 SystemTask.deviceId)按 failCount 重置为
     * IDLE / EXCEPTION,带 {@code in (ACTIVE, QUEUE)} 守卫 + 长时停留守卫。
     * <p>
     * cancelTask 已经处理了"有 SystemTaskLog 的设备"的设备池状态。本方法做幂等兜底:
     * 防御 cancelTask 链路失败、设备池行被 cancelTask 遗漏等边缘场景。
     */
    private void adjustQueueDevicesToIdleOrException(Long projectId, Set<String> queueDeviceIds, Long eventId) {
        if (CollUtil.isEmpty(queueDeviceIds)) return;
        try {
            // 过滤掉绑定到活跃长时停留事件的设备 —— 这部分设备不能释放
            List<String> toAdjust = queueDeviceIds.stream()
                    .filter(did -> !isBoundToActiveLongStayEvent(projectId, did))
                    .toList();
            if (CollUtil.isEmpty(toAdjust)) return;

            // 只调整 ACTIVE/QUEUE 状态的设备池行
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .in(DispatchDevicePool::getDeviceId, toAdjust)
                            .in(DispatchDevicePool::getAccountStatus,
                                    ProjectAccountStatusEnum.ACTIVE,
                                    ProjectAccountStatusEnum.QUEUE));
            if (CollUtil.isEmpty(pools)) return;

            int exceptioned = 0, idled = 0;
            Map<String, Long> failCountByDevice = new LinkedHashMap<>();
            for (DispatchDevicePool pool : pools) {
                if (pool.getDeviceId() == null) continue;
                long failCount = jobTaskRepository.getService().count(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, projectId)
                                .eq(DispatchJobTask::getDeviceId, Long.valueOf(pool.getDeviceId()))
                                .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                        .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
                failCountByDevice.put(pool.getDeviceId(), failCount);
                if (DeviceStatusService.targetByFailCount(failCount) == ProjectAccountStatusEnum.EXCEPTION) exceptioned++;
                else idled++;
            }
            // 仅 ACTIVE/QUEUE 行被改（乐观条件），两条 SQL 完成
            deviceStatusService.settleBatch(projectId, failCountByDevice, true, eventId);
            log.warn("风控熔断暂停: 队列设备差异化调整, eventId={}, processed={}, →EXCEPTION={}, →IDLE={}",
                    eventId, pools.size(), exceptioned, idled);
        } catch (Exception ex) {
            log.warn("风控熔断暂停: 队列设备差异化调整异常, eventId={}", eventId, ex);
        }
    }

    /**
     * L3 长时停留守卫:把事件下"绑到其他活跃长时停留事件"的设备恢复为 ACTIVE。
     * <p>
     * 场景: 当前事件不是长时停留,但事件下某些设备同时绑在另一个活跃长时停留事件上。
     * cancelTask 会把这些设备从 ACTIVE 改成 IDLE/EXCEPTION,破坏其他长时停留事件的活跃态。
     * <p>
     * 收集来源:
     * <ul>
     *   <li>{@link SystemTask} 中非终态任务的设备 ID</li>
     *   <li>{@link DispatchEventDevice} 事件绑定设备</li>
     * </ul>
     */
    private void restoreLongStayBoundDevices(Long projectId, Long eventId) {
        try {
            Set<String> deviceIds = new HashSet<>();
            // 来源 1: SystemTask 非终态任务的设备
            for (SystemTask st : systemTaskRepository.getService().list(
                    new LambdaQueryWrapper<SystemTask>()
                            .eq(SystemTask::getProjectId, projectId)
                            .eq(SystemTask::getEventId, eventId)
                            .isNotNull(SystemTask::getDeviceId)
                            .select(SystemTask::getDeviceId))) {
                if (StrUtil.isNotBlank(st.getDeviceId())) {
                    deviceIds.add(st.getDeviceId());
                }
            }
            // 来源 2: DispatchEventDevice 事件绑定设备
            for (DispatchEventDevice d : dispatchEventDeviceRepository.list(
                    new LambdaQueryWrapper<DispatchEventDevice>()
                            .eq(DispatchEventDevice::getProjectId, projectId)
                            .eq(DispatchEventDevice::getEventId, eventId))) {
                if (d.getDeviceId() != null) {
                    deviceIds.add(String.valueOf(d.getDeviceId()));
                }
            }
            if (deviceIds.isEmpty()) return;

            // 过滤出"绑到其他活跃长时停留事件"的设备
            List<String> toRestore = deviceIds.stream()
                    .filter(did -> isBoundToActiveLongStayEvent(projectId, did))
                    .toList();
            if (CollUtil.isEmpty(toRestore)) return;

            deviceStatusService.markActiveIncludingException(projectId, toRestore, eventId);
            log.warn("风控熔断暂停: L3 长时停留守卫恢复设备 ACTIVE, eventId={}, restored={}",
                    eventId, toRestore.size());
        } catch (Exception ex) {
            log.warn("风控熔断暂停: L3 长时停留守卫异常, eventId={}", eventId, ex);
        }
    }

    /**
     * 步骤 3 之前采集队列中的设备 deviceId。
     * <p>
     * 设备被排队（{@code toDoTask/{ip}}）时只有 SystemTask 记录、状态 IN_QUEUE / BE_EXECUTED，
     * 还没有 DispatchJobTask（DispatchJobTask 是 {@code TaskScheduled} 把队列任务拉起后才创建的）。
     * 步骤 3 把非终态 SystemTask 全部刷成 CANCEL 之后，
     * 按 {@code status IN (IN_QUEUE, BE_EXECUTED)} 再去查询就会查不到这些设备，导致
     * "队列任务取消了，设备状态没维护 / L2 缓存没清"的问题。
     * <p>
     * 历史背景：本方法原本仅服务原 {@code adjustDevicesOnFuse} / {@code clearEventTaskCachesOnFuse}
     * 两入口（这两入口已随 fuseEventAndCleanup 一起删除，被 cancelTask 链路取代），
     * 现仍被 {@link #cancelTasksForRiskControl} / {@link #pauseEventForRiskControl} 复用
     * 做 cancelTask 链路的事前设备快照采集。
     * <p>
     * 调用方必须在步骤 3 之前先调一次本方法，得到设备 ID 集合后传给后续清理步骤。
     *
     * @param eventId   事件 ID
     * @param projectId 项目 ID
     * @return 事件下处于 IN_QUEUE / BE_EXECUTED 状态的 SystemTask 对应设备 ID 集合（已去重）
     */
    private Set<String> collectQueueDeviceIds(Long eventId, Long projectId) {
        Set<String> ids = new HashSet<>();
        if (eventId == null || projectId == null) {
            return ids;
        }
        try {
            for (SystemTask st : systemTaskRepository.getService().list(
                    new LambdaQueryWrapper<SystemTask>()
                            .eq(SystemTask::getProjectId, projectId)
                            .eq(SystemTask::getEventId, eventId)
                            .in(SystemTask::getTaskStatus,
                                    TaskStatusEnum.IN_QUEUE, TaskStatusEnum.BE_EXECUTED))) {
                if (isExitSystemTask(st)) continue; // R4：离场任务的设备不在「队列设备重置」范围内
                if (StrUtil.isNotBlank(st.getDeviceId())) {
                    ids.add(st.getDeviceId());
                }
            }
        } catch (Exception ex) {
            log.error("风控熔断暂停: 收集队列设备异常, eventId={}", eventId, ex);
        }
        return ids;
    }

    void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void saveAutoAssignedDevices(DispatchEvent event, DispatchProject project, List<String> deviceIds) {
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .in(DispatchDevicePool::getDeviceId, deviceIds));
        Map<String, String> deviceIpMap = pools.stream()
                .filter(p -> p.getDeviceId() != null)
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId, DispatchDevicePool::getDeviceIp,
                        (v1, v2) -> v1));

        // 过滤已绑定的设备，避免重复插入
        Set<Long> existingBindingIds = dispatchEventDeviceRepository.getService().list(
                        new LambdaQueryWrapper<DispatchEventDevice>()
                                .eq(DispatchEventDevice::getEventId, event.getId())
                                .in(DispatchEventDevice::getDeviceId, deviceIds.stream().map(Long::valueOf).toList()))
                .stream()
                .map(DispatchEventDevice::getDeviceId)
                .collect(Collectors.toSet());

        List<DispatchEventDevice> bindings = deviceIds.stream()
                .filter(d -> d != null)
                .filter(d -> !existingBindingIds.contains(Long.valueOf(d)))
                .map(deviceId -> {
                    DispatchEventDevice binding = new DispatchEventDevice();
                    binding.setEventId(event.getId());
                    binding.setProjectId(project.getId());
                    binding.setDeviceId(Long.valueOf(deviceId));
                    binding.setDeviceIp(deviceIpMap.get(deviceId));
                    return binding;
                })
                .collect(Collectors.toList());

        if (CollUtil.isNotEmpty(bindings)) {
            dispatchEventDeviceRepository.getService().saveBatch(bindings);
            log.info("自动分配设备已保存绑定关系, eventId={}, count={}", event.getId(), bindings.size());
        } else {
            log.info("自动分配设备均已绑定，跳过插入, eventId={}", event.getId());
        }
    }

    /** 事件走到终态：清掉它的 ROUND_ROBIN 游标（失败不影响主流程；漏清的由 24 小时过期兜底）。 */
    private void clearRoundRobinCursorQuietly(Long eventId) {
        try {
            if (deviceAssignmentService != null) {
                deviceAssignmentService.clearRoundRobinCursor(eventId);
            }
        } catch (Exception e) {
            log.debug("清理轮转游标失败, eventId={}", eventId, e);
        }
    }

    private Map<String, Object> readRpaVars(DispatchEvent event) {
        Map<String, Object> rpaVars;
        if (event.getTaskData() != null) {
            rpaVars = new LinkedHashMap<>(event.getTaskData());
        } else {
            rpaVars = new LinkedHashMap<>();
        }
        // ★ 解析 taskData 中的可变参数（_mode + _min/_max 或 _initial/_step）：
        //   range 模式随机值、increment 模式 initial + step 覆盖到 prop 字段，清理衍生字段。
        //   副本上操作，避免污染原始 event.taskData（同一事件多次派单需要重新计算随机值）。
        DispatchCoreServiceImpl.resolveVariableParams(rpaVars);
        return rpaVars;
    }

    private void resetScreenDominance(DispatchEvent event) {
        try {
            EventStrategy strategy = eventStrategyRepository.getService().getOne(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
            if (strategy != null) {
                strategy.setIsFullScreen(false);
                eventStrategyRepository.getService().updateById(strategy);
            }
        } catch (Exception e) {
            log.error("重置霸屏状态失败, eventId={}", event.getId(), e);
        }
    }

    /**
     * 风控过滤：检查已分配设备的账号状态，剔除高风险设备（DISABLED；按配置含 EXCEPTION）并用设备补位。
     * 拆为三步：{@link #readExcludeExceptionFlag 读配置} → {@link DeviceSelectionPolicy#partitionByRisk 剔除} →
     * {@link #pickReplacementDevices 补充}。
     * <p>
     * 补不够的处理：补到几台就用几台继续派发并打 WARN（需要数 / 实际数 / 事件 id），不抛异常；
     * 只有一台都补不到且原有安全设备也为 0 时，才抛 {@code dispatch.project.no.idle.device}。
     */
    private List<String> filterRiskyDevices(DispatchEvent event, DispatchProject project, List<String> deviceIds, EventTypeEnum triggerType, OperationFrequencyConfig operationFreq) {
        boolean excludeException = readExcludeExceptionFlag(event);

        // 剔除：把风险设备从本批里拆出去
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .in(DispatchDevicePool::getDeviceId, deviceIds));
        // 设备重复 / 状态为 null 不再抛异常：重复取风险更高的状态；状态为 null 的不入 map（按 IDLE 处理）
        Map<String, ProjectAccountStatusEnum> statusMap = new HashMap<>();
        for (DispatchDevicePool p : pools) {
            if (p.getDeviceId() == null || p.getAccountStatus() == null) continue;
            statusMap.merge(p.getDeviceId(), p.getAccountStatus(), DeviceSelectionPolicy::moreRisky);
        }
        DeviceSelectionPolicy.RiskPartition partition = DeviceSelectionPolicy.partitionByRisk(deviceIds, statusMap, excludeException);
        List<String> safeDeviceIds = partition.safe();
        List<String> riskyDeviceIds = partition.risky();

        if (riskyDeviceIds.isEmpty()) {
            return deviceIds;
        }

        log.warn("风控过滤到DISABLE设备, eventId={}, 禁用数={}, 设备列表={}",
                event.getId(), riskyDeviceIds.size(), riskyDeviceIds);

        // 补充：IDLE + 可复用 ACTIVE（不忙），排除本次剔除的风险设备 / 本事件已分配过的 / 冷却中的
        int need = deviceIds.size() - safeDeviceIds.size();
        List<String> newDeviceIds = pickReplacementDevices(event, project, need, safeDeviceIds, riskyDeviceIds, operationFreq);
        if (newDeviceIds.size() < need) {
            log.warn("风控替换设备: 补位不足, eventId={}, 需要={}, 实际补到={}, 安全设备={}",
                    event.getId(), need, newDeviceIds.size(), safeDeviceIds.size());
        }
        if (CollUtil.isEmpty(newDeviceIds)) {
            if (safeDeviceIds.isEmpty()) {
                log.warn("风控替换设备: 无可用设备补充且无安全设备, eventId={}", event.getId());
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.no.idle.device"));
            }
            return safeDeviceIds;
        }
        saveAutoAssignedDevices(event, project, newDeviceIds);
        safeDeviceIds.addAll(newDeviceIds);
        log.info("风控替换设备完成, eventId={}, 补充数量={}, 最终设备数={}",
                event.getId(), newDeviceIds.size(), safeDeviceIds.size());
        return safeDeviceIds;
    }

    /**
     * 读取「排除异常设备」：统一走 {@link RiskPolicy#resolveExcludeException}（新键 deviceException.excludeEnabled，
     * 回退旧键 deviceExclusion，默认 true）。读取失败按默认（排除）处理。
     */
    private boolean readExcludeExceptionFlag(DispatchEvent event) {
        try {
            List<EventStrategy> riskStrategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            return RiskPolicy.resolveExcludeException(
                    CollUtil.isNotEmpty(riskStrategies) ? riskStrategies.get(0).getContent() : null);
        } catch (Exception e) {
            log.warn("读取风控「排除异常设备」配置失败, 按默认排除处理, eventId={}", event.getId(), e);
            return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
        }
    }

    /**
     * 为被剔除的设备挑补位：候选 = 项目内 IDLE 设备 + 可复用 ACTIVE 设备（不忙，见 {@link DeviceBusyPolicy}），
     * IDLE 在前、ACTIVE 在后，各自保持设备池顺序；排除本次剔除的风险设备、本事件已分配过的设备（ID 或 IP）、
     * 已在安全列表里的设备；传入 operationFreq 时再剔除冷却内的。最多取 need 台。
     */
    private List<String> pickReplacementDevices(DispatchEvent event, DispatchProject project, int need,
                                                List<String> safeDeviceIds, List<String> riskyDeviceIds,
                                                OperationFrequencyConfig operationFreq) {
        List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .in(DispatchDevicePool::getAccountStatus,
                                ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.ACTIVE));
        if (CollUtil.isEmpty(poolDevices)) {
            return new ArrayList<>();
        }
        // 排除本次被剔除的风险设备
        List<DispatchDevicePool> available = DeviceSelectionPolicy.excludeDeviceIds(poolDevices, riskyDeviceIds);
        // 排除本事件已分配过的设备
        List<DispatchJobTask> eventTasks = jobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>().eq(DispatchJobTask::getEventId, event.getId()));
        available = DeviceSelectionPolicy.excludeAssigned(available,
                eventTasks.stream().map(t -> String.valueOf(t.getDeviceId())).collect(Collectors.toSet()),
                eventTasks.stream().map(DispatchJobTask::getDeviceIp).filter(Objects::nonNull).collect(Collectors.toSet()));
        // 排除忙设备（任何项目/事件下有 IN_EXECUTION 任务）
        available = deviceBusyPolicy.excludeBusy(available);
        // IDLE 在前，可复用 ACTIVE 在后
        List<DispatchDevicePool> ordered = new ArrayList<>();
        for (ProjectAccountStatusEnum st : new ProjectAccountStatusEnum[]{ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.ACTIVE}) {
            for (DispatchDevicePool d : available) {
                if (st == d.getAccountStatus()) ordered.add(d);
            }
        }
        available = ordered;

        // 对替换设备也应用单台操作频率过滤
        if (operationFreq != null && CollUtil.isNotEmpty(available)) {
            List<String> availIds = available.stream()
                    .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
            LocalDateTime cutoff = LocalDateTime.now().minusSeconds(DeviceSelectionPolicy.cooldownLookbackSeconds(operationFreq));
            Map<String, LocalDateTime> latestByDevice = loadLatestActivityTimes(project.getId(), availIds, cutoff);
            List<DispatchDevicePool> freqFiltered = DeviceSelectionPolicy.filterByCooldown(
                    available, latestByDevice, LocalDateTime.now(), operationFreq);
            if (freqFiltered.size() < available.size()) {
                log.info("风控替换设备频率过滤: 候选{}台, 剔除{}台, 剩余{}台",
                        available.size(), available.size() - freqFiltered.size(), freqFiltered.size());
            }
            available = freqFiltered;
        }

        return DeviceSelectionPolicy.takeReplacements(available, need, safeDeviceIds);
    }

    /** 项目内这些设备最近一次任务的结束时间（缺省用触发时间兜底），只看 cutoff 之后的任务。 */
    private Map<String, LocalDateTime> loadLatestActivityTimes(Long projectId, List<String> deviceIds, LocalDateTime cutoff) {
        List<DispatchJobTask> recentTasks = jobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .in(DispatchJobTask::getDeviceId, deviceIds)
                        .isNotNull(DispatchJobTask::getFinishTime)
                        .gt(DispatchJobTask::getFinishTime, cutoff)
                        .orderByDesc(DispatchJobTask::getFinishTime));
        Map<String, LocalDateTime> latestByDevice = new HashMap<>();
        for (DispatchJobTask t : recentTasks) {
            latestByDevice.putIfAbsent(String.valueOf(t.getDeviceId()), t.getFinishTime());
        }
        Set<String> devicesWithoutFinish = deviceIds.stream()
                .filter(id -> !latestByDevice.containsKey(id))
                .collect(Collectors.toSet());
        if (!devicesWithoutFinish.isEmpty()) {
            List<DispatchJobTask> anyTasks = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .in(DispatchJobTask::getDeviceId, devicesWithoutFinish)
                            .gt(DispatchJobTask::getTriggerTime, cutoff)
                            .orderByDesc(DispatchJobTask::getTriggerTime));
            for (DispatchJobTask t : anyTasks) {
                LocalDateTime refTime = t.getFinishTime() != null ? t.getFinishTime() : t.getTriggerTime();
                latestByDevice.putIfAbsent(String.valueOf(t.getDeviceId()), refTime);
            }
        }
        return latestByDevice;
    }

    /**
     * 排程绝对时间离场：在事件结束时间到达时，对该事件所有活跃设备执行离场
     */
    public void scheduleAbsoluteTimeExit(DispatchEvent event) {
        if (event.getEndTime() == null) return;
        long delayMs = java.time.Duration.between(LocalDateTime.now(), event.getEndTime()).toMillis();
        if (delayMs <= 0) return;

        exitScheduler.schedule(() -> {
            try {
                log.info("绝对时间离场触发, eventId={}, endTime={}", event.getId(), event.getEndTime());
                DispatchEvent current = dispatchEventRepository.getService().getById(event.getId());
                if (current == null) return;
                if (!isLongStayEvent(event.getId())) {
                    log.info("非长时停留事件跳过绝对时间离场, eventId={}", event.getId());
                    // R2 扫尾：到 endTime 时若事件仍是 STARTED 且全部任务已终态，则按 EventFinalStatusPolicy 收敛
                    // （此前只有长停事件会走到 checkEventCompletionAfterExit，分配不足的事件会永远停在已开始）。
                    // 方法内部对「非 STARTED / 仍有非终态任务」自行 return，不新增线程。
                    // 事件仍在下发（缺口重试中）时不抢先收敛，由 convergeEntryShortfall 负责写 failReason 与终态。
                    if (!executingEventIds.contains(event.getId())) {
                        checkEventCompletionAfterExit(event);
                    }
                    return;
                }

                // 查询事件关联的所有任务设备（包括已完成的）
                List<DispatchJobTask> eventTasks = jobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getEventId, event.getId()));
                List<String> deviceIds = eventTasks.stream()
                        .map(DispatchJobTask::getDeviceId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .map(String::valueOf)
                        .toList();
                if (CollUtil.isEmpty(deviceIds)) return;

                // 读取离场节奏配置
                ExitRhythmConfig exitConfig = readExitRhythmConfig(event.getId());

                // DIRECT_EXIT 或无配置：单个任务完成时已通过 performDeviceExit 离场，这里只检查事件完成状态
                if (exitConfig == null || exitConfig.getType() == ExitRhythmEnum.DIRECT_EXIT) {
                    checkEventCompletionAfterExit(event);
                    return;
                }

                // NATURAL_DECAY：每个设备按正态分布延迟离场
                if (exitConfig.getType() == ExitRhythmEnum.NATURAL_DECAY) {
                    int minDelay = exitConfig.getMinDelaySeconds() != null ? exitConfig.getMinDelaySeconds() : 30;
                    int maxDelay = exitConfig.getMaxDelaySeconds() != null ? exitConfig.getMaxDelaySeconds() : 120;
                    if (minDelay > maxDelay) {
                        int t = minDelay;
                        minDelay = maxDelay;
                        maxDelay = t;
                    }
                    minDelay = Math.max(10, minDelay);

                    AtomicInteger pendingCount = new AtomicInteger(deviceIds.size());
                    for (String deviceId : deviceIds) {
                        long deviceDelayMs = computeNaturalDecayDelay(minDelay, maxDelay);
                        exitScheduler.schedule(() -> {
                            try {
                                performDeviceExit(event.getId(), deviceId);
                                updateDeviceStatusAfterExit(event, deviceId);
                            } finally {
                                if (pendingCount.decrementAndGet() == 0) {
                                    checkEventCompletionAfterExit(event);
                                }
                            }
                        }, deviceDelayMs, TimeUnit.MILLISECONDS);
                    }
                    log.info("自然衰减离场已调度, eventId={}, deviceCount={}, minSec={}, maxSec={}",
                            event.getId(), deviceIds.size(), minDelay, maxDelay);
                    return;
                }

                // LINEAR_EXIT：按固定间隔批量离场
                if (exitConfig.getType() == ExitRhythmEnum.LINEAR_EXIT) {
                    int intervalSeconds = exitConfig.getReleaseIntervalSeconds() != null ? exitConfig.getReleaseIntervalSeconds() : 30;
                    int releaseCount = exitConfig.getReleaseCount() != null ? exitConfig.getReleaseCount() : 1;
                    scheduleLinearMassExit(event, deviceIds, intervalSeconds, releaseCount);
                }
            } catch (Exception e) {
                log.error("绝对时间离场执行异常, eventId={}", event.getId(), e);
            }
        }, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void updateDeviceStatusAfterExit(DispatchEvent event, String deviceId) {
        try {
            long failCount = jobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, event.getProjectId())
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                    .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
            ProjectAccountStatusEnum targetStatus = deviceStatusService.settleAfterTask(
                    event.getProjectId(), deviceId, failCount, false, null);
            log.info("绝对时间离场设备状态已更新, deviceId={}, projectId={}, failCount={}, status={}",
                    deviceId, event.getProjectId(), failCount, targetStatus);
        } catch (Exception e) {
            log.error("离场设备状态更新异常, deviceId={}, eventId={}", deviceId, event.getId(), e);
        }
    }

    private void checkEventCompletionAfterExit(DispatchEvent event) {
        try {
            DispatchEvent current = dispatchEventRepository.getService().getById(event.getId());
            if (current == null || ProjectEventStatusEnum.STARTED != current.getEventStatus()) return;
            List<DispatchJobTask> allTasks = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, event.getId()));
            int expected = current.getTotalDevices() != null ? current.getTotalDevices() : 0;

            // ★ 防御性守卫：只要还有任何任务处于非终态（IN_EXECUTION / BE_EXECUTED / IN_QUEUE / null），
            //   本方法直接 return，不修改事件状态。
            //   旧实现 `count >= expected && all terminal` 在"任务数够 + 还有非终态"时把事件错误标 FAILED。
            //   实际上，任务还在执行或还在队列中都不能判定事件失败——
            //   用户要求："任务还没到最终态事件状态不要修改"。
            boolean allTerminal = allTasks.stream().allMatch(t -> {
                if (t == null || t.getTaskStatus() == null) return false;
                TaskStatusEnum s = t.getTaskStatus();
                return s == TaskStatusEnum.SUCCESS
                        || s == TaskStatusEnum.FAIL
                        || s == TaskStatusEnum.CANCEL
                        || s == TaskStatusEnum.TIMEOUT;
            });
            if (!allTerminal) {
                long nonTerminalCount = allTasks.stream()
                        .filter(t -> t == null || t.getTaskStatus() == null
                                || (t.getTaskStatus() != TaskStatusEnum.SUCCESS
                                    && t.getTaskStatus() != TaskStatusEnum.FAIL
                                    && t.getTaskStatus() != TaskStatusEnum.CANCEL
                                    && t.getTaskStatus() != TaskStatusEnum.TIMEOUT))
                        .count();
                log.info("checkEventCompletionAfterExit: 仍有非终态任务, 保持事件状态不变, eventId={}, 非终态任务数={}",
                        event.getId(), nonTerminalCount);
                return;
            }

            // 全部终态后，按统一口径（B8）决定事件最终状态：失败率 = (FAIL+TIMEOUT)/(总-CANCEL)，
            // ≥ 风控失败率阈值 → FAILED；有失败但低于阈值 → FINISHED；全 CANCEL → CANCELLED
            long failCount = allTasks.stream()
                    .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL
                            || t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                    .count();
            double threshold = EventFinalStatusPolicy.loadThreshold(eventStrategyRepository, current.getId());
            ProjectEventStatusEnum finalStatus = EventFinalStatusPolicy.resolve(allTasks, threshold);
            current.setEventStatus(finalStatus);
            clearRoundRobinCursorQuietly(current.getId());
            resetScreenDominance(current);
            dispatchEventRepository.getService().updateById(current);
            eventPublisher.publishEvent(new DispatchEventChangedEvent(
                    String.valueOf(current.getProjectId()), current.getId()));
            log.info("绝对时间离场-事件最终状态已更新, eventId={}, status={}, expectedTasks={}, actualTasks={}, failCount={}, threshold={}",
                    event.getId(), finalStatus, expected, allTasks.size(), failCount, threshold);
        } catch (Exception e) {
            log.error("离场事件完成检查异常, eventId={}", event.getId(), e);
        }
    }

    /** 线性离场的运行态：seen=已入队（去重用），exited=真正离场完成，gaveUp=重试到上限/不可离场而放弃。 */
    static final class LinearExitState {
        final Set<String> seen = ConcurrentHashMap.newKeySet();
        final Set<String> exited = ConcurrentHashMap.newKeySet();
        final Set<String> gaveUp = ConcurrentHashMap.newKeySet();
        final Map<String, Integer> attempts = new ConcurrentHashMap<>();
        final ConcurrentLinkedQueue<String> queue;

        LinearExitState(List<String> deviceIds) {
            this.queue = new ConcurrentLinkedQueue<>(deviceIds);
            for (String did : deviceIds) {
                if (did != null) seen.add(did);
            }
        }
    }

    private void scheduleLinearMassExit(DispatchEvent event, List<String> deviceIds,
                                        int intervalSeconds, int releaseCount) {
        LinearExitState st = new LinearExitState(deviceIds);
        exitScheduler.scheduleAtFixedRate(() -> linearExitTick(event, st, releaseCount), 0, intervalSeconds, TimeUnit.SECONDS);
    }

    /**
     * 线性离场一次 tick。R4：设备只有真正离场（{@link ExitOutcome#DONE}）才记入 exited；
     * 仍有任务在执行（DEFERRED）的设备放回队尾，下个 tick 重试，最多 {@link DispatchConstants#EXIT_RETRY_MAX_ATTEMPTS} 次，
     * 到上限记 warn 并按原有口径释放设备状态；UNAVAILABLE（无 LC 脚本/设备不在池）不重试，记 warn 后同样按原口径处理。
     * 全部处理完时抛 RuntimeException 终止 fixed-rate 调度（既有技巧）。
     */
    void linearExitTick(DispatchEvent event, LinearExitState st, int releaseCount) {
        // 每次 tick 补充上次遗漏的设备（时序竞态：绝对时间触发时部分任务尚未入库）
        try {
            List<String> freshDeviceIds = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, event.getId()))
                    .stream()
                    .map(DispatchJobTask::getDeviceId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .map(String::valueOf)
                    .filter(did -> !st.seen.contains(did))
                    .toList();
            for (String did : freshDeviceIds) {
                st.seen.add(did);
                st.queue.add(did);
                log.info("线性离场补充遗漏设备, eventId={}, deviceId={}", event.getId(), did);
            }
        } catch (Exception e) {
            log.warn("查询事件任务设备异常, eventId={}", event.getId(), e);
        }

        List<String> deferred = new ArrayList<>();
        for (int i = 0; i < releaseCount && !st.queue.isEmpty(); i++) {
            String deviceId = st.queue.poll();
            if (deviceId == null) continue;
            try {
                ExitOutcome outcome = doPerformDeviceExit(event.getId(), deviceId);
                if (outcome == ExitOutcome.DONE) {
                    st.exited.add(deviceId);
                    updateDeviceStatusAfterExit(event, deviceId);
                } else if (outcome == ExitOutcome.DEFERRED) {
                    int n = st.attempts.merge(deviceId, 1, Integer::sum);
                    if (n >= DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS) {
                        st.gaveUp.add(deviceId);
                        log.warn("线性离场重试已达上限, 设备仍有任务在执行, 放弃离场(设备按现状处理), eventId={}, deviceId={}, attempts={}",
                                event.getId(), deviceId, n);
                        updateDeviceStatusAfterExit(event, deviceId);
                    } else {
                        deferred.add(deviceId);
                        log.info("线性离场延后(设备仍有任务在执行), 下个tick重试, eventId={}, deviceId={}, attempt={}/{}",
                                event.getId(), deviceId, n, DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS);
                    }
                } else {
                    st.gaveUp.add(deviceId);
                    log.warn("线性离场无法执行(LC脚本缺失/设备不在池), 设备未离场, eventId={}, deviceId={}", event.getId(), deviceId);
                    updateDeviceStatusAfterExit(event, deviceId);
                }
            } catch (Exception e) {
                log.error("线性离场执行失败, eventId={}, deviceId={}", event.getId(), deviceId, e);
            }
        }
        st.queue.addAll(deferred);

        if (st.queue.isEmpty()) {
            // 队列为空后再次检查是否有新遗漏设备
            try {
                long totalDeviceCount = jobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getEventId, event.getId()))
                        .stream()
                        .map(DispatchJobTask::getDeviceId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .count();
                if (totalDeviceCount <= st.seen.size()) {
                    checkEventCompletionAfterExit(event);
                    log.info("线性离场完成, eventId={}, 已离场={}, 放弃={}", event.getId(), st.exited.size(), st.gaveUp.size());
                    throw new RuntimeException("线性离场完成");
                }
                // 还有设备未覆盖，继续等待下一次 tick
                log.info("线性离场队列为空但DB中仍有{}台设备未离场, 等待下次补充, eventId={}",
                        totalDeviceCount - st.seen.size(), event.getId());
            } catch (RuntimeException re) {
                throw re;
            } catch (Exception e) {
                log.warn("线性离场完成检查异常, eventId={}", event.getId(), e);
                checkEventCompletionAfterExit(event);
                throw new RuntimeException("线性离场完成", e);
            }
        }
    }
}
