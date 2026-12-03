package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceSelectionPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * 直播线索转化 XXL-Job 执行器（由 XXL-Job 按 CRON 调度，每分钟一次，每项目独立 Job）。
 * <p>
 * Job 参数：项目 ID（字符串，对应 social_dispatch_project.id）。
 * <p>
 * 业务逻辑：
 * <ol>
 *     <li>校验项目存在且处于 EXECUTING；否则静默跳过；</li>
 *     <li>按项目维度拉取 {@code appId} 下类别为 {@link MobileTaskCategory#CLUE}（直播线索转化）的脚本；
 *         查不到则跳过；</li>
 *     <li>对每个 CLUE 脚本，按"水位池 → 待命池"两段式筛选可用设备：
 *         <ul>
 *             <li>第一优先（水位池）：{@code accountStatus = ACTIVE} 且当前没有
 *                 {@code DispatchJobTask.taskStatus = IN_EXECUTION} 的手机 —— 这些是水位/事件
 *                 已在派单中、当前空档的活跃手机，优先复用避免反复激活新设备；风控「排除异常设备」
 *                 关闭时才并入不忙的 EXCEPTION 设备（默认开启＝排除）；</li>
 *             <li>后备（待命池）：{@code accountStatus = IDLE} 的设备；</li>
 *             <li>两类都按 {@code operationNum} 升序（最闲的先派）。</li>
 *         </ul>
 *         从候选中优先挑未被本轮其他脚本认领的设备（避免多 DynamicForm 共用同一台设备），
 *         调用 {@link RpaExecutionService#executeEntryScript(DispatchProject, DispatchDevicePool, DynamicForm)}
 *         投递 RPA 任务；</li>
 *     <li>同一项目下的多个 CLUE 脚本并行执行（共享 {@code clueConvertExecutor} 线程池），不阻塞 XXL-Job tick。
 *         并发派单通过本轮 tick 共享的"设备认领集合"做去重 —— 第一轮优先认领空闲设备；
 *         仅当所有候选都被认领（=已无可分设备）时才退化为允许共用。</li>
 * </ol>
 * <p>
 * 设备筛选语义对齐 {@code DeviceAssignmentService.findAvailableDevicesPrioritizingWaterLevel :695-737} 的
 * EVENT 段（不是水位段，因为 CLUE 是普通事件派单）；区别是 CLUE 每次只挑 1 台，不需要走节奏派单。
 * <p>
 * 注册 / 启动 / 暂停 / 恢复 / 删除 由 {@link ClueConvertJobLifecycleManager} 管理。
 */
@Slf4j
@Component
public class ClueConvertDispatchJob {

    /** 线索转化并行派单线程池：与 {@link RpaExecutionService#DISPATCH_RPC_PERMITS} 思路一致，靠 RPC 限流控制并发。 */
    private static final int CLUE_CONVERT_THREADS = Math.max(4, Runtime.getRuntime().availableProcessors());

    /** 同一 DynamicForm（脚本）同一时间最多并行执行的手机数。 */
    private static final int MAX_CONCURRENT_PER_SCRIPT = 2;
    private static final AtomicInteger POOL_IDX = new AtomicInteger(0);
    private final ExecutorService clueConvertExecutor = Executors.newFixedThreadPool(CLUE_CONVERT_THREADS,
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "clue-convert-" + POOL_IDX.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                }
            });

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DynamicFormMapper dynamicFormMapper;

    @Resource
    private RpaExecutionService rpaExecutionService;

    @Resource
    private DeviceAssignmentService deviceAssignmentService;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @XxlJob("clueConvertDispatchJob")
    public void execute() {
        String param = XxlJobHelper.getJobParam();
        if (StrUtil.isBlank(param)) {
            log.error("clueConvertDispatchJob 参数为空, 跳过");
            return;
        }
        Long projectId;
        try {
            projectId = Long.parseLong(param.trim());
        } catch (NumberFormatException nfe) {
            log.error("clueConvertDispatchJob 参数非法, param={}", param);
            return;
        }
        executeCheck(projectId);
    }

    /**
     * 单轮检查：与 {@link LiveRoomViewerMonitorJobHandler#executeCheck(Long)} 同形态。
     */
    void executeCheck(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project == null) {
                log.info("线索转化: 项目不存在, projectId={}", projectId);
                return;
            }
            if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
                log.info("线索转化: 项目非执行中, 跳过本轮, projectId={}, status={}",
                        projectId, project.getProjectStatus());
                return;
            }
            // 防御：线索转化为直播间专属能力，仅直播间运营业务启用（避免历史残留 job 继续派单）
            if (project.getBusiness() == null || !project.getBusiness().isLiveRoomLike()) {
                log.info("线索转化: 项目业务类型非直播间运营, 跳过本轮, projectId={}", projectId);
                return;
            }
            dispatchOneProject(project);
        } catch (Exception e) {
            log.error("线索转化检查异常, projectId={}", projectId, e);
        }
    }

    /**
     * 单项目派单：拉 CLUE 脚本 → 多脚本并行 → 每脚本挑 1 台设备执行。
     * <p>
     * 并发派单通过本轮 tick 共享的"设备认领集合"做去重 —— 详见
     * {@link #dispatchOneScript(DispatchProject, DynamicForm, Set)}。
     */
    private void dispatchOneProject(DispatchProject project) {
        Long projectId = project.getId();
        // 二次状态校验（防止并发状态切换）
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("线索转化: 项目非执行中, 跳过, projectId={}, status={}",
                    projectId, project.getProjectStatus());
            return;
        }
        List<DynamicForm> clueForms = findClueForms(project);
        if (CollUtil.isEmpty(clueForms)) {
            log.debug("线索转化: 项目未配置 CLUE 脚本, projectId={}", projectId);
            return;
        }

        // ★ 两个抓取开关各自独立：
        //   1) 直播间观众清单抓取（audienceListCapture）→ 控制"观众清单"类 CLUE 脚本的派单
        //   2) 直播间评论用户抓取（commentUserCapture）→ 控制"评论用户"类 CLUE 脚本的派单
        //   哪个开关开启才执行对应的脚本派单，没开启的不执行。
        //   开关与脚本的对应关系通过 programName 关键词识别（见 partitionClueForms）。
        boolean audienceOn = Boolean.TRUE.equals(project.getAudienceListCapture());
        boolean commentOn = Boolean.TRUE.equals(project.getCommentUserCapture());

        // 跨脚本共享：本轮 tick 内已被脚本"认领"的设备 ID 集合（线程安全）。
        // 解决同一 tick 内多脚本并发派单时抢同一台设备的竞态：
        //   · 认领集合为空 → 所有候选均可选，正常认领空闲设备；
        //   · 认领集合已包含某些候选 → 这些设备被其他脚本先到先得，跳过；
        //   · 所有候选均已被认领（=无空闲设备）→ 退化为允许共用。
        // 仅在本 tick 内有效，跨 tick 由 executingDeviceIds（DB IN_EXECUTION 查询）兜底。
        Set<String> reservedDevicesInThisTick = ConcurrentHashMap.newKeySet();

        // 按 programName 关键词把 CLUE 脚本分流到两条派单路径：
        //   audienceForms → 受 audienceListCapture 控制
        //   commentForms  → 受 commentUserCapture 控制
        // 不属于这两类的 CLUE 脚本不进派单（与历史"全部派单"语义不同；如需保留旧行为
        // 在此扩 otherForms 分支即可）。
        PartitionResult partition = partitionClueForms(clueForms);

        List<CompletableFuture<Void>> futures = new ArrayList<>(clueForms.size());
        if (audienceOn) {
            for (DynamicForm clueForm : partition.audienceForms) {
                futures.add(CompletableFuture.runAsync(
                        () -> dispatchOneScript(project, clueForm, reservedDevicesInThisTick),
                        clueConvertExecutor));
            }
        } else if (CollUtil.isNotEmpty(partition.audienceForms)) {
            log.info("线索转化: 观众清单抓取开关未开启, 跳过{}个观众类脚本, projectId={}",
                    partition.audienceForms.size(), projectId);
        }
        if (commentOn) {
            for (DynamicForm clueForm : partition.commentForms) {
                futures.add(CompletableFuture.runAsync(
                        () -> dispatchOneScript(project, clueForm, reservedDevicesInThisTick),
                        clueConvertExecutor));
            }
        } else if (CollUtil.isNotEmpty(partition.commentForms)) {
            log.info("线索转化: 评论用户抓取开关未开启, 跳过{}个评论类脚本, projectId={}",
                    partition.commentForms.size(), projectId);
        }

        log.info("线索转化: 开始派单, projectId={}, audienceScriptCount={}, commentScriptCount={}, " +
                        "audienceOn={}, commentOn={}, dispatched={}",
                projectId, partition.audienceForms.size(), partition.commentForms.size(),
                audienceOn, commentOn, futures.size());
    }

    /**
     * 按 programName 关键词把 CLUE 脚本拆成"观众清单抓取 / 评论用户抓取"两类。
     * <p>
     * 关键词识别规则（大小写不敏感）：
     * <ul>
     *     <li>观众清单抓取：programName 含 {@code 观众} 或 {@code audience}</li>
     *     <li>评论用户抓取：programName 含 {@code 评论} 或 {@code comment}</li>
     * </ul>
     * <b>独立判断</b>（不是互斥分流）：一个 CLUE 脚本可以同时归入两类（programName
     * 同时含"观众"和"评论"，如 i18n 中"线索-互动观众"会被归入 audienceForms；
     * 若同时含"评论"也会归入 commentForms），由对应开关各自控制派单。
     * <p>
     * 既不匹配观众也不匹配评论的 CLUE 脚本不归入任何一类。如需保留旧"全部 CLUE 都派"语义，
     * 在 {@link #dispatchOneProject} 加一个 {@code otherForms} 分支即可。
     *
     * @param clueForms CLUE 脚本全集（来自 {@link #findClueForms}）
     * @return 分流结果
     */
    private PartitionResult partitionClueForms(List<DynamicForm> clueForms) {
        PartitionResult result = new PartitionResult();
        for (DynamicForm f : clueForms) {
            String pn = f.getProgramName();
            if (StrUtil.isBlank(pn)) {
                continue;
            }
            String lower = pn.toLowerCase();
            // ★ 独立判断（非互斥）：同时含"观众"/"评论"的 programName（如"线索-互动观众"）
            //   会同时进两个桶，由对应开关各自控制派单。两个开关都开启 → 双发，符合
            //   "哪个开关开启执行哪个脚本"语义。
            boolean isAudience = lower.contains("在线用户") || lower.contains("audience");
            boolean isComment = lower.contains("实时评论") || lower.contains("comment");
            if (isAudience) {
                result.audienceForms.add(f);
            }
            if (isComment) {
                result.commentForms.add(f);
            }
            // 其他 CLUE 脚本：既非观众也非评论 → 不归入本轮分流
        }
        return result;
    }

    /**
     * {@link #partitionClueForms} 的分流结果。
     */
    private static final class PartitionResult {
        final List<DynamicForm> audienceForms = new ArrayList<>();
        final List<DynamicForm> commentForms = new ArrayList<>();
    }

    /**
     * 单脚本派单：
     * <ol>
     *     <li>同一 DynamicForm 同一时间最多 {@value #MAX_CONCURRENT_PER_SCRIPT} 台手机并行 —— 超限跳过；</li>
     *     <li>水位池：{@code ACTIVE + 当前无 IN_EXECUTION} —— 复用活跃但当前空档的手机；</li>
     *     <li>待命池：{@code IDLE + 当前无 IN_EXECUTION} —— 真正的空闲手机；</li>
     *     <li>两类都按 {@code operationNum} 升序，跨脚本通过 {@code reservedDevicesInThisTick}
     *         做设备认领去重 —— 优先挑未被本轮其他脚本认领的设备，避免多 DynamicForm 共用同一台设备；
     *         仅当所有候选都已被认领（=已无可分设备）时才退化为允许共用；</li>
     *     <li>调 {@code rpaExecutionService.executeEntryScript} 投递 RPA。</li>
     * </ol>
     * <p>
     * IN_EXECUTION 过滤同时覆盖两类池：防御 {@code markActive} 异步延迟或状态机回写时序差
     * 导致的"池 IDLE 但任务已 IN_EXECUTION"窗口，与
     * {@code DeviceAssignmentService.findAvailableDevicesPrioritizingWaterLevel} WATER_LEVEL 段同形态。
     * <p>
     * 设备筛选逻辑与 {@code DeviceAssignmentService.findAvailableDevicesPrioritizingWaterLevel} EVENT 段对齐。
     *
     * @param reservedDevicesInThisTick 本轮 tick 内已被其他脚本"认领"的设备 ID 集合（线程安全），
     *                                  用于跨脚本去重；同一 tick 内每次 {@code dispatchOneProject}
     *                                  调用都会新建一个。
     */
    private void dispatchOneScript(DispatchProject project, DynamicForm clueForm,
                                   Set<String> reservedDevicesInThisTick) {
        Long projectId = project.getId();
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("线索转化: 项目非执行中, 跳过脚本派单, projectId={}, scriptId={}",
                    projectId, clueForm.getId());
            return;
        }

        // 0) 同一 DynamicForm 同一时间最多 MAX_CONCURRENT_PER_SCRIPT 台手机并行：
        //    用 taskName(=programName) 标识脚本（CLUE 类目下项目内 programName 唯一，
        //    等同于 DynamicForm.id 维度；DispatchJobTask 暂无 DynamicForm FK）。
        long sameScriptRunning = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getTaskName, clueForm.getProgramName())
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
        if (sameScriptRunning >= MAX_CONCURRENT_PER_SCRIPT) {
            log.info("线索转化: 脚本并行已达上限({}/{}), 跳过本次派单, projectId={}, scriptId={}, programName={}",
                    sameScriptRunning, MAX_CONCURRENT_PER_SCRIPT,
                    projectId, clueForm.getId(), clueForm.getProgramName());
            return;
        }

        // 1) 拉项目下"非 DISABLED"的所有设备池（与 DeviceAssignmentService:698 同样的过滤）
        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED));
        if (CollUtil.isEmpty(allPools)) {
            log.debug("线索转化: 项目设备池为空或全 DISABLED, projectId={}, scriptId={}",
                    projectId, clueForm.getId());
            return;
        }

        // 2) 项目下所有非 DISABLED 设备中正在执行任务的设备 ID 集合。
        //    查询范围覆盖 ACTIVE + IDLE 双池：防御"池 IDLE 但任务已 IN_EXECUTION"的
        //    状态机时序差窗口（markActive 异步延迟、RPA 回调改状态与 markActive 竞争）。
        Set<String> candidateDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());

        // 忙 = 任何项目/事件下有 IN_EXECUTION 任务（统一入口 DeviceBusyPolicy）
        Set<String> executingDeviceIds = deviceBusyPolicy.findBusyDeviceIds(candidateDeviceIds);

        // 3) 第一优先：水位池 —— ACTIVE 且无 IN_EXECUTION 的设备；风控「排除异常设备」关闭时才并入 EXCEPTION
        //   （默认开启＝排除；读取口径见 readExcludeException / RiskPolicy.resolveExcludeException）。
        //   operationNum 升序，同 operationNum 内随机打散（DeviceSelectionPolicy.sortByOperationNumWithShuffle）
        boolean excludeException = readExcludeException(projectId);
        List<DispatchDevicePool> candidates = new ArrayList<>(DeviceSelectionPolicy.sortByOperationNumWithShuffle(
                selectWaterLevelPool(allPools, executingDeviceIds, excludeException),
                ThreadLocalRandom.current()));

        int waterLevelPoolSize = candidates.size();

        // 4) 后备：待命池 —— IDLE 且无 IN_EXECUTION 的设备（按 operationNum 升序）。
        //    双重排除确保"任务 IN_EXECUTION 时设备不可用"，无论池状态是否已切到 ACTIVE。
        candidates.addAll(DeviceSelectionPolicy.sortByOperationNumWithShuffle(
                allPools.stream()
                        .filter(d -> ProjectAccountStatusEnum.IDLE == d.getAccountStatus())
                        .filter(d -> !executingDeviceIds.contains(d.getDeviceId()))
                        .filter(d -> StrUtil.isNotBlank(d.getDeviceId()))
                        .collect(Collectors.toList()),
                ThreadLocalRandom.current()));

        if (candidates.isEmpty()) {
            log.warn("线索转化: 项目无可用设备(水位池+待命池均无), projectId={}, scriptId={}, " +
                            "activeNotExecuting={}, idleCount={}",
                    projectId, clueForm.getId(),
                    waterLevelPoolSize,
                    allPools.stream()
                            .filter(d -> ProjectAccountStatusEnum.IDLE == d.getAccountStatus())
                            .count());
            return;
        }

        // 5) 跨脚本设备认领：优先挑未被本轮其他脚本认领的设备；
        //    当所有候选都已被认领（=已无可分设备）时退化为允许共用同一台。
        DispatchDevicePool target = claimDevice(candidates, reservedDevicesInThisTick);

        // 派单前最后一道状态校验（防御并发状态切换）
        if (project.getProjectStatus() != ProjectStatusEnum.EXECUTING) {
            log.info("线索转化: 项目非执行中, 跳过派单, projectId={}, deviceId={}",
                    projectId, target.getDeviceId());
            return;
        }
        String processId = clueForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("线索转化: RPA流程ID为空, projectId={}, scriptId={}",
                    projectId, clueForm.getId());
            return;
        }
        String title = clueForm.getProgramName();
        // 复用 RpaExecutionService.executeOne 单设备工作原语（与 executeScriptsBatch 同形态，
        // 但不走 batch，而是单设备派单 —— permit / send / saveTask 全套流程共享）
        List<DispatchJobTask> newJobTasks = new ArrayList<>();
        List<String> sentDeviceIds = new ArrayList<>();
        try {
            rpaExecutionService.executeOne(
                    project,
                    target,
                    processId,
                    title,
                    EventTypeEnum.EVENT,
                    clueForm,
                    Collections.emptyMap(),     // 线索转化无 deviceVars
                    title,                      // contentText 退化为 title（与 executeScriptsBatch 同形态）
                    null,                       // eventId=null（不绑具体事件，避免污染事件最终状态聚合）
                    null,                       // existingJob=null
                    newJobTasks,
                    sentDeviceIds);
            // 单设备场景下 finishScriptsBatch 仍走一遍：saveBatch + operation_num +1（permit/send 失败已在 executeOne 内清掉）
            // 见 RpaExecutionService.finishScriptsBatch:1087-1103
            rpaExecutionService.finishScriptsBatch(project, newJobTasks, sentDeviceIds);

            // ★ 修复：CLUE 派单不走 ContentScheduleService（不像水位有 markDevicesActive 链路），
            //   RpaExecutionService.executeOne / finishScriptsBatch 都不会主动把池改 ACTIVE，
            //   导致设备池一直停在 IDLE，下一轮 tick 还会重复认领同一台设备，且
            //   WaterLevelLogPersistenceService 统计 entryDeviceNum=0（因为设备池没人 ACTIVE）。
            //   此处显式调用 markDevicesActive，把刚刚 send 成功的设备池置为 ACTIVE，
            //   与水位/事件派单链路语义对齐。设备释放由 SyncTaskStatusListen 任务完成时统一回 IDLE。
            if (CollUtil.isNotEmpty(sentDeviceIds)) {
                try {
                    deviceAssignmentService.markDevicesActive(sentDeviceIds, projectId);
                    log.info("线索转化: 设备置为ACTIVE, projectId={}, deviceIds={}, scriptId={}",
                            projectId, sentDeviceIds, clueForm.getId());
                } catch (Exception markEx) {
                    log.error("线索转化: markDevicesActive 异常, projectId={}, deviceIds={}",
                            projectId, sentDeviceIds, markEx);
                }
            }

            String poolSource = waterLevelPoolSize > 0 && candidates.indexOf(target) < waterLevelPoolSize
                    ? "水位池" : "待命池";
            log.info("线索转化: 脚本已投递, projectId={}, deviceId={}, scriptId={}, 来源={}, 水位池候选={}/总候选={}",
                    projectId, target.getDeviceId(), clueForm.getId(), poolSource,
                    waterLevelPoolSize, candidates.size());
        } catch (Exception e) {
            log.error("线索转化: 脚本执行异常, projectId={}, deviceId={}, scriptId={}",
                    projectId, target.getDeviceId(), clueForm.getId(), e);
        }
    }

    /**
     * 水位池候选（未排序）：ACTIVE 且不忙；{@code excludeException=false} 时额外并入 EXCEPTION（不忙）。
     * 忙的判定由调用方传入的 {@code busyDeviceIds}（{@link DeviceBusyPolicy}）决定。
     */
    List<DispatchDevicePool> selectWaterLevelPool(List<DispatchDevicePool> allPools, Set<String> busyDeviceIds,
                                                  boolean excludeException) {
        return allPools.stream()
                .filter(d -> ProjectAccountStatusEnum.ACTIVE == d.getAccountStatus()
                        || (!excludeException && ProjectAccountStatusEnum.EXCEPTION == d.getAccountStatus()))
                .filter(d -> !busyDeviceIds.contains(d.getDeviceId()))
                .filter(d -> StrUtil.isNotBlank(d.getDeviceId()))
                .collect(Collectors.toList());
    }

    /**
     * 读取项目的风控「排除异常设备」开关。线索转化没有单一事件上下文，因此取项目下未结束事件
     * （未开始 / 进行中 / 暂停）各自的 RISK_STRATEGY，口径见 {@link RiskPolicy#resolveExcludeExceptionForEvents}：
     * 任一事件要求排除即排除；没有事件 / 没有风控策略 / 读取失败 → 默认排除。
     */
    boolean readExcludeException(Long projectId) {
        try {
            List<DispatchEvent> events = dispatchEventRepository.getService().list(
                    new LambdaQueryWrapper<DispatchEvent>()
                            .eq(DispatchEvent::getProjectId, projectId)
                            .in(DispatchEvent::getEventStatus, ProjectEventStatusEnum.NOT_STARTED,
                                    ProjectEventStatusEnum.STARTED, ProjectEventStatusEnum.PAUSED));
            if (CollUtil.isEmpty(events)) {
                return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
            }
            List<Long> eventIds = events.stream().map(DispatchEvent::getId).filter(Objects::nonNull).toList();
            if (eventIds.isEmpty()) {
                return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
            }
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .in(EventStrategy::getEventId, eventIds)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            Map<Long, Map<String, Object>> contentByEvent = new HashMap<>();
            if (strategies != null) {
                for (EventStrategy es : strategies) {
                    contentByEvent.putIfAbsent(es.getEventId(), es.getContent());
                }
            }
            List<Map<String, Object>> contents = new ArrayList<>();
            for (Long eid : eventIds) {
                contents.add(contentByEvent.get(eid));
            }
            return RiskPolicy.resolveExcludeExceptionForEvents(contents);
        } catch (Exception e) {
            log.warn("线索转化: 读取风控「排除异常设备」配置失败, 按默认排除处理, projectId={}", projectId, e);
            return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
        }
    }

    /**
     * 跨脚本设备认领：本轮 tick 内多个脚本并发派单时，保证同一台设备优先只被一个 DynamicForm 占用。
     * <p>
     * 策略：
     * <ol>
     *     <li>候选已按 operationNum 升序、同次数组内随机打散，不再整体 shuffle（避免排序白做、轮换失效）；</li>
     *     <li>第一轮：按候选顺序遍历，调用 {@link Set#add(Object)}（线程安全）做"先到先得"式认领；
     *         返回值为 true 即抢到，返回 false 已被其他脚本抢走；</li>
     *     <li>第二轮：所有候选均已被认领（=无空闲设备可分）时，从原候选中随机选一台允许共用，
     *         即"除非现在只剩下一个设备可用"的退路。</li>
     * </ol>
     * <p>
     * 该集合仅在本 tick 内有效，跨 tick 由 {@code executingDeviceIds}（DB IN_EXECUTION 查询）兜底。
     */
    private DispatchDevicePool claimDevice(List<DispatchDevicePool> candidates,
                                           Set<String> reservedDevicesInThisTick) {
        // 第一轮：按候选顺序（operationNum 升序、同次数已打散）依次认领第一个未被本轮其他脚本占用的设备
        //（Set.add 原子：返回 true 即抢到）。不再对候选整体 shuffle，operationNum 排序才真正生效。
        for (DispatchDevicePool c : candidates) {
            if (reservedDevicesInThisTick.add(c.getDeviceId())) {
                return c;
            }
        }
        // 第二轮：所有候选都已本轮其他脚本占满 → 无空闲设备可分，退化为允许共用（随机一台）
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    /**
     * 按项目 appId 查 CLUE（直播线索转化）脚本。查不到返回空列表。
     */
    private List<DynamicForm> findClueForms(DispatchProject project) {
        if (project == null || StrUtil.isBlank(project.getAppId())) {
            return Collections.emptyList();
        }
        List<DynamicForm> forms = dynamicFormMapper.selectList(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getApplicationManagementId, project.getAppId())
                        .eq(DynamicForm::getProgramCategory, MobileTaskCategory.CLUE));
        if (CollUtil.isEmpty(forms)) {
            return Collections.emptyList();
        }
        return forms.stream()
                .filter(f -> StrUtil.isNotBlank(f.getScriptId()))
                .toList();
    }
}