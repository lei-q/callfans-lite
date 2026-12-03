package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerCache;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelLogPersistenceService;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 直播间人数监控 XXL-Job 执行器（由 XXL-Job 按 CRON 调度，默认每分钟一次）。
 * <p>
 * Job 参数：项目 ID（字符串，对应 social_dispatch_project.id）。
 * <p>
 * 执行逻辑：
 * <ol>
 *     <li>校验项目存在且处于 EXECUTING；</li>
 *     <li>读取 Redis 缓存 {@code dispatch:live:room:viewer:{projectId}}，解析为多条
 *         {@code {"viewerCount":N,"timestamp":M}}（按存储顺序，最新一条在末尾）；</li>
 *     <li>把最新一条 {@code Cache} 写入 {@code social_dispatch_water_level_log}（{@code currentLevel = viewerCount}，
 *         {@code recordTime = now()}）；</li>
 *     <li>触发判定：取最新一条缓存的时间戳与当前时间比对，相差 ≥ 1 分钟即触发入场脚本派单
 *         （挑 1 台 IDLE/EXCEPTION 设备执行 RC 入场脚本）。</li>
 * </ol>
 */
@Slf4j
@Component
public class LiveRoomViewerMonitorJobHandler {

    /** 缓存数据时间戳与当前时间相差 ≥ 1 分钟 → 触发入场脚本（视为直播间 1 分钟内未推送新数据） */
    private static final long STALE_INTERVAL_MILLIS = 60_000L;

    /** 每个项目最多并行持有的 RC 入场派单 ACTIVE 手机数 —— 硬上限 2。 */
    private static final long MAX_RC_SCRIPTS_PER_PROJECT = 2L;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    // ★ waterLevelLogRepository 已迁出：本类不再直接写 water_level_log
    //   由 WaterLevelLogPersistenceService 独立处理（分钟级 + entryDeviceNum 自动计算）
    @Resource
    private WaterLevelLogPersistenceService waterLevelLogPersistenceService;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private WaterLevelPolicy waterLevelPolicy;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private DynamicFormMapper dynamicFormMapper;

    @Resource
    private RpaExecutionService rpaExecutionService;

    @XxlJob("liveRoomViewerMonitorJob")
    public void execute() {
        String param = XxlJobHelper.getJobParam();
        if (StrUtil.isBlank(param)) {
            log.error("liveRoomViewerMonitorJob 参数为空, 跳过");
            return;
        }
        Long projectId;
        try {
            projectId = Long.parseLong(param.trim());
        } catch (NumberFormatException nfe) {
            log.error("liveRoomViewerMonitorJob 参数非法, param={}", param);
            return;
        }
        executeCheck(projectId);
    }

    /**
     * 项目启动立即触发一次：跳过缓存比对，直接派一次 RC 入场脚本。
     * <p>
     * 调用方：{@link cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerMonitorJob#triggerImmediately(Long)}
     * 在 {@code DispatchCoreServiceImpl.start()} 阶段调用一次。
     * <p>
     * 与 {@link #executeCheck(Long)} 的差异：本方法不做"缓存两条时间戳 + 数据是否变化"的判定，
     * 直接调 {@link #triggerEntry(DispatchProject)} 派一次入场。
     */
    public void triggerEntryDirectly(Long projectId) {
        if (projectId == null) {
            return;
        }
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null) {
                log.info("直播间入场立即触发: 项目不存在, projectId={}", projectId);
                return;
            }
            if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                log.info("直播间入场立即触发: 项目非执行中, projectId={}, status={}",
                        projectId, project.getProjectStatus());
                return;
            }
            // 防御：仅直播间运营业务启用，避免历史残留调用对口碑维护等项目派发入场脚本
            if (project.getBusiness() == null || !project.getBusiness().isLiveRoomLike()) {
                log.info("直播间入场立即触发: 项目业务类型非直播间运营, 跳过, projectId={}", projectId);
                return;
            }
            log.info("直播间入场立即触发: projectId={}", projectId);
            triggerEntry(project);
        } catch (Exception e) {
            log.error("直播间入场立即触发异常, projectId={}", projectId, e);
        }
    }

    /**
     * 单轮检查：
     * 1) 校验项目存在且处于 EXECUTING；否则静默跳过；
     * 2) 读取 Redis 缓存 list；
     * 3) 把最新一条写入 social_dispatch_water_level_log（委托给 WaterLevelLogPersistenceService）；
     * 4) 触发判定：取最新一条缓存的时间戳与当前时间比对，相差 ≥ 1 分钟即触发入场脚本派单。
     * <p>
     * 不再做"缓存两条数据 + viewerCount 是否变化"的判定 —— 业务语义简化为：
     * "外部直播人数缓存超过 1 分钟没更新" → 视为直播间已停止活跃，由本 Job 派一次入场补救。
     */
    void executeCheck(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null) {
                log.info("直播间人数监控: 项目不存在, projectId={}", projectId);
                return;
            }
            // 防御：项目非 EXECUTING 时不触发入场脚本
            if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                log.info("直播间人数监控: 项目非执行中, 跳过本轮, projectId={}, status={}",
                        projectId, project.getProjectStatus());
                return;
            }
            // 防御：仅直播间运营业务启用，避免历史残留 job 继续对口碑维护等项目派发入场脚本
            if (project.getBusiness() == null || !project.getBusiness().isLiveRoomLike()) {
                log.info("直播间人数监控: 项目业务类型非直播间运营, 跳过本轮, projectId={}", projectId);
                return;
            }

            // 1) 读取 Redis 缓存 list（最新一条在末尾）
            List<LiveRoomViewerCache.Cache> caches =
                    LiveRoomViewerCache.readList(redisTemplate, objectMapper, projectId);
            if (CollUtil.isEmpty(caches)) {
                // ★ 修复：缓存为空不再跳过，而是触发入场（启动直播，让缓存开始有数）。
                //   旧逻辑的"鸡生蛋"问题：第一次入场失败 → 缓存没数据 → 定时任务跳过 →
                //   缓存还是没数据 → 直播间永远拉不起来。
                //   现在直接 fire 一台 IDLE 设备入场，下一轮定时任务看到缓存非空就走正常逻辑。
                //   防重复：triggerEntry 选 IDLE 设备（被选的会 IN_EXECUTION 从候选中过滤），不会重复触发同一台。
                log.info("直播间人数监控: 缓存为空, 触发入场启动直播, projectId={}", projectId);
                triggerEntry(project);
                return;
            }
            LiveRoomViewerCache.Cache latest = caches.get(caches.size() - 1);
            if (latest == null || latest.timestamp == null) {
                log.info("直播间人数监控: 最新一条缓存无效, 触发入场启动直播, projectId={}", projectId);
                triggerEntry(project);
                return;
            }

            // 2) 写数据库：取最新一条的数据
            // ★ 已委托给 WaterLevelLogPersistenceService 独立处理（分钟级 + entryDeviceNum 自动计算）
            waterLevelLogPersistenceService.persistOneMinute(projectId, latest.viewerCount, null, null);

            // 3) 触发判定：最新缓存数据的时间戳与当前时间相差 ≥ 1 分钟 → 触发入场脚本派单
            long nowMs = System.currentTimeMillis();
            long diffFromNowMs = nowMs - latest.timestamp;
            if (diffFromNowMs >= STALE_INTERVAL_MILLIS) {
                log.info("直播间人数监控: 最新缓存时间戳与当前时间差≥1分钟, 触发入场脚本, " +
                                "projectId={}, viewerCount={}, timestamp={}, diffFromNowMs={}, threshold={}",
                        projectId, latest.viewerCount, latest.timestamp,
                        diffFromNowMs, STALE_INTERVAL_MILLIS);
                triggerEntry(project);
            } else {
                log.info("直播间人数监控: 最新缓存时间戳与当前时间差<1分钟, 仅落库不触发, " +
                                "projectId={}, viewerCount={}, diffFromNowMs={}, threshold={}",
                        projectId, latest.viewerCount, diffFromNowMs, STALE_INTERVAL_MILLIS);
            }
        } catch (Exception e) {
            log.error("直播间人数监控检查异常, projectId={}", projectId, e);
        }
    }

    /**
     * 历史占位：原本由本类直接写 water_level_log，已迁出。
     * <p>
     * 现统一由 {@link cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelLogPersistenceService}
     * 处理（分钟级 + entryDeviceNum 自动计算 + dropRate 集中计算）。
     * <p>
     * 方法已删除（之前最后一次重构后已无调用方），保留此注释便于后人理解归档。
     */

    /**
     * 触发入场脚本派单：
     * 1) 校验项目 EXECUTING；
     * 2) 查询 RC 入场脚本 DynamicForm；
     * 3) 从设备池挑 1 台 IDLE/EXCEPTION 设备执行入场脚本。
     * <p>
     * 因本 Job 周期性调度，不需要在本方法内做重试跟踪：
     * 被派入的设备其状态会从 IDLE → IN_EXECUTION → 自然从候选中过滤掉，
     * 下一轮调度自然切到其它设备；若入场后水位仍超阈值，下轮继续派单。
     * <p>
     * <b>入场未结束守护：</b>如果项目下 RC 入场任务还处于
     * {@link TaskStatusEnum#IN_QUEUE} / {@link TaskStatusEnum#BE_EXECUTED} / {@link TaskStatusEnum#IN_EXECUTION}
     * （即"未结束"），则本次不再触发。
     */
    private void triggerEntry(DispatchProject project) {
        Long projectId = project.getId();
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("入场脚本触发跳过, 项目非执行中, projectId={}", projectId);
            return;
        }
        // ★ 守护（R6 恢复）：上一次 RC 入场任务尚未结束（IN_QUEUE / BE_EXECUTED / IN_EXECUTION）则本次跳过。
        //   避免 job 每分钟调一次时,上一个入场任务还在排队/未回执就又派一台,导致短时间内重复触发入场脚本。
        //   与下面的「RC 并发上限 2」叠加：守护挡住「已有未结束入场」，上限作为兜底保留。
        if (hasPendingEntryTask(projectId)) {
            log.info("入场脚本触发跳过, 上一次入场任务尚未结束(排队中/待执行/执行中), projectId={}", projectId);
            return;
        }
        // ★ RC 派单上限守护：每个项目最多并行持有 MAX_RC_SCRIPTS_PER_PROJECT 个执行中的 RC 入场脚本。
        //   取数口径:social_dispatch_job_task 中 project_id=当前项目 且 program_category=RC 且
        //   task_status=IN_EXECUTION 的任务数(直接按任务表的执行中记录计数)。
        //   当 RC 任务终态(SUCCESS/FAIL/CANCEL/TIMEOUT)后,count 自动下降,下一轮可重新拉起。
        //   硬编码 2,不走水位配置表。
        long executingRcCount = countExecutingRcScripts(projectId);
        if (executingRcCount >= MAX_RC_SCRIPTS_PER_PROJECT) {
            log.info("入场脚本触发跳过, 当前项目 RC IN_EXECUTION 任务数已达上限, projectId={}, executing={}, max={}",
                    projectId, executingRcCount, MAX_RC_SCRIPTS_PER_PROJECT);
            return;
        }
        DynamicForm rcForm = findRcForm(project);
        if (rcForm == null) {
            log.error("RC入场脚本未配置, 跳过入场派单, projectId={}", projectId);
            return;
        }
        // 设备候选：项目下 IDLE/EXCEPTION 的设备
        // ★ 兜底：当 IDLE/EXCEPTION 都为空时，回退到 ACTIVE 且无 IN_EXECUTION 任务的设备（水位空闲复用）。
        //   业务场景：水位长时间挂着大量 ACTIVE 设备，RC 入场定时任务轮询时 IDLE 池已空，
        //   不兜底就会卡死直播间；水位设备的任务空闲即可拉走再派 RC。
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getAccountStatus,
                                ProjectAccountStatusEnum.IDLE, ProjectAccountStatusEnum.EXCEPTION));
        // ★ 忙过滤（安全网）：任何项目/事件下仍有 IN_EXECUTION 任务的设备不选；过滤后为空同样走「ACTIVE 且不忙」兜底
        pools = deviceBusyPolicy.excludeBusy(pools);
        if (CollUtil.isEmpty(pools)) {
            List<DispatchDevicePool> fallback = waterLevelPolicy.findActiveReusableDevices(projectId);
            if (CollUtil.isEmpty(fallback)) {
                log.error("入场脚本触发: 项目无可用设备(IDLE/EXCEPTION/ACTIVE-无任务), projectId={}", projectId);
                return;
            }
            log.info("入场脚本触发: IDLE/EXCEPTION 为空, 回退到 ACTIVE 无IN_EXECUTION设备, projectId={}, fallback={}",
                    projectId, fallback.size());
            pools = fallback;
        }
        // 随机挑 1 台可用设备（deviceId 非空）：
        //   之前用 findFirst() 会固定选第一台，导致每次触发都是同一台派单；
        //   改为从 IDLE/EXCEPTION 候选中随机取一台，避免热设备、负载更均衡。
        List<DispatchDevicePool> candidates = pools.stream()
                .filter(p -> p.getDeviceId() != null)
                .toList();
        if (candidates.isEmpty()) {
            log.error("入场脚本触发: 候选设备均无 deviceId, projectId={}", projectId);
            return;
        }
        DispatchDevicePool target = candidates.get(
                ThreadLocalRandom.current().nextInt(candidates.size()));
        log.debug("入场脚本触发: 候选设备数={}, 选中 deviceId={}",
                candidates.size(), target.getDeviceId());
        // 二次防御：再次校验项目状态（防止并发状态切换）
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("入场脚本派单跳过, 项目非执行中, projectId={}, deviceId={}",
                    projectId, target.getDeviceId());
            return;
        }
        // ★ 修复：选中设备（IDLE 或 EXCEPTION）派单前先把设备置为 ACTIVE。
        //   现象：EXCEPTION 设备被本 Job 选中执行入场任务，但下游 SyncTaskStatusListen 入场任务 SUCCESS
        //   分支默认按 failCount 写回 IDLE/EXCEPTION（见 SyncTaskStatusListen:600-640），而 failCount 不被
        //   SUCCESS 抵消，导致设备卡在 EXCEPTION 永远恢复不了。
        //   改为：派单前立即显式置 ACTIVE，下游状态变更以本处的 ACTIVE 为准，前端能看到"已选中即活动中"。
        try {
            // IDLE 或 EXCEPTION 设备 → ACTIVE（EXCEPTION 设备被明确选中入场，允许）；DISABLED 不动
            deviceStatusService.markActiveIncludingException(projectId, java.util.List.of(target.getDeviceId()));
            log.info("入场脚本触发: 设备状态已置为 ACTIVE, projectId={}, deviceId={}",
                    projectId, target.getDeviceId());
        } catch (Exception e) {
            // 状态置位失败不阻塞派单,仅记录日志
            log.warn("入场脚本触发: 设备状态置 ACTIVE 失败, 继续派单, projectId={}, deviceId={}",
                    projectId, target.getDeviceId(), e);
        }
        try {
            rpaExecutionService.executeEntryScript(project, target, rcForm);
            log.info("入场脚本已投递, projectId={}, deviceId={}", projectId, target.getDeviceId());
        } catch (Exception e) {
            log.error("入场脚本执行异常, projectId={}, deviceId={}", projectId, target.getDeviceId(), e);
        }
    }

    /**
     * 查询项目对应的 RC 入场脚本 DynamicForm。
     */
    private DynamicForm findRcForm(DispatchProject project) {
        if (project == null || project.getAppId() == null) {
            return null;
        }
        List<DynamicForm> forms = dynamicFormMapper.selectList(new LambdaQueryWrapper<DynamicForm>()
                .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        if (CollUtil.isEmpty(forms)) {
            return null;
        }
        return forms.stream()
                .filter(f -> MobileTaskCategory.RC.equals(f.getProgramCategory()))
                .findFirst().orElse(null);
    }

    /**
     * 检测该项目下是否还有"未结束"的 RC 入场任务。
     * <p>
     * 未结束态：{@link TaskStatusEnum#IN_QUEUE} / {@link TaskStatusEnum#BE_EXECUTED} / {@link TaskStatusEnum#IN_EXECUTION}
     * （R6：此前只看 BE_EXECUTED/IN_EXECUTION，排队中的入场不计数，缓存持续过期时每分钟都再发）。
     * 结束态：SUCCESS / FAIL / CANCEL / TIMEOUT。
     * <p>
     * 识别入场任务按 {@code programCategory = RC}（与 {@link #countExecutingRcScripts} 同口径），
     * 而不是 taskName LIKE '%入场%'：后者会把水位入场 / 事件入场任务也算进来，导致 RC 入场被误拦。
     */
    boolean hasPendingEntryTask(Long projectId) {
        if (projectId == null) {
            return false;
        }
        try {
            Long count = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getProgramCategory, MobileTaskCategory.RC)
                            .in(DispatchJobTask::getTaskStatus,
                                    TaskStatusEnum.IN_QUEUE,
                                    TaskStatusEnum.BE_EXECUTED,
                                    TaskStatusEnum.IN_EXECUTION));
            return count != null && count > 0;
        } catch (Exception ex) {
            // 守护失败不要阻塞主流程：查询异常时按"无未结束任务"处理,允许本次触发
            log.warn("检测未结束入场任务异常, 按无未结束处理, projectId={}", projectId, ex);
            return false;
        }
    }

    /**
     * 统计当前项目 RC 入场脚本中处于 IN_EXECUTION 状态的任务数 —— 用作 RC 派单上限守护的"执行中 RC 数"。
     * <p>
     * 取数逻辑:social_dispatch_job_task 中 project_id=当前项目 且 program_category=RC 且
     * task_status=IN_EXECUTION 的任务数,直接按任务表的执行中记录 count。
     * <p>
     * 相比"按设备池 ACTIVE 手机数"计数,本方法只看 dispatch_job_task 表的执行中记录,语义更精确:
     * RC 任务终态(SUCCESS/FAIL/CANCEL/TIMEOUT)后即使设备仍维持 ACTIVE,也不计入。
     *
     * @param projectId 项目ID
     * @return IN_EXECUTION 状态的 RC 任务数;查询异常时按 0 处理,放行 triggerEntry
     */
    private long countExecutingRcScripts(Long projectId) {
        if (projectId == null) {
            return 0L;
        }
        try {
            Long count = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getProgramCategory, MobileTaskCategory.RC)
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            return count != null ? count : 0L;
        } catch (Exception ex) {
            log.warn("统计 RC IN_EXECUTION 任务数异常, 按 0 处理, projectId={}", projectId, ex);
            return 0L;
        }
    }
}
