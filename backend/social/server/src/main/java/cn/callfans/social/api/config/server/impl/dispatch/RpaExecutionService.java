package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ScriptPriorityEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.server.event.DispatchCommentRecordEvent;
import cn.callfans.social.api.config.server.producer.SystemTaskProducer;
import cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.social.api.config.api.dto.network.MobileNetworkTestDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.vo.network.MobileNetworkTestVO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.social.api.config.api.service.IDispatchJobTaskInteractionService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RpaExecutionService {

    @Resource
    private SystemTaskProducer systemTaskProducer;

    /**
     * 业务表（{@link SystemTask} / {@link SystemTaskLog}）写入门面：本类所有新增 / 状态更新<b>一律</b>走它，
     * 不要再注入 {@code ISystemTaskService} / {@code ISystemTaskLogService}。
     * 保持 {@code RpaExecutionService} 专注于 RunJobBody 构建与 RPA 投递，解除与
     * {@code SystemTaskServiceImpl} 之间的循环依赖。
     */
    @Resource
    private SystemTaskDispatchWriter systemTaskWriter;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private IDynamicFormService dynamicFormService;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    /** 内容派单开火前再判一次忙/排队（R8/R17）。 */
    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志，供指令控制台展示指令流水。
     * 本类所有 DispatchJobTask 的写操作都必须走它，不要直接用 dispatchJobTaskRepository 写。
     */
    @Resource
    private DispatchJobTaskWriter jobTaskWriter;

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;

    /**
     * 云机执行地址解析：云机的 RPA 地址要换成「执行 IP + ADB 隧道端口」
     */
    @Resource
    private CloudDeviceRpaAddressResolver cloudDeviceRpaAddressResolver;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private NetworkService networkService;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;


    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    /**
     * JobTask 维度 点赞数 + 评论数 累计统计 —— 派单成功时把随机 like_count 写入临时 Redis 缓存。
     * <p>
     * 任务 SUCCESS 时由 {@code SyncTaskStatusListen} 端 {@link IDispatchJobTaskInteractionService#accumulateOnSuccess}
     * 读 cache 累加到 DB。失败 / 取消路径仅清 cache，不累加。
     */
    @Resource
    private IDispatchJobTaskInteractionService dispatchJobTaskInteractionService;

    private static final String PORT = "5555";

    /**
     * 派发侧 RPC 限流：避免 300+ 设备 PULSE 波峰瞬时打爆 RPA/下游网关。
     * 与关闭侧 {@code TERMINATE_RPC_PERMITS=50} 对齐，策略相同：permit 用完时打 warn 并跳过本次派单，
     * 不阻塞派发循环（{@code assignWithRhythm} 每 tick 会自然 retry 缺口）。
     */
    private static final int DISPATCH_RPC_PERMITS = 80;

    private static final long DISPATCH_RPC_TIMEOUT_MS = 3_000L;

    private final java.util.concurrent.Semaphore dispatchPermits = new java.util.concurrent.Semaphore(DISPATCH_RPC_PERMITS);

    /**
     * 解析投递给 RPA 的设备地址。
     * <p>云机 ADB 走本机隧道，要用「执行 IP + 隧道端口」；其余设备沿用 {@code device_ip:5555}。
     * 设备自身 IP 仍用于任务表 / 日志表落库，不参与这里的拼接。
     *
     * @param deviceId 设备 id
     * @param deviceIp 设备自身 IP
     * @return RPA 侧的设备地址
     */
    private boolean precheckNetwork(DispatchDevicePool pool, DispatchProject project, String title) {
        try {
            if (StrUtil.isBlank(pool.getAccountId())) return true;
            Account account = accountRepository.getById(Long.valueOf(pool.getAccountId()));
            if (account == null || StrUtil.isBlank(account.getProxyIp())) return true;
            MobileNetwork network = mobileNetworkRepository.getOne(
                    new LambdaQueryWrapper<MobileNetwork>()
                            .eq(MobileNetwork::getDeleted, false)
                            .and(w -> w.eq(MobileNetwork::getProxyIp, account.getProxyIp())
                                    .or().eq(MobileNetwork::getIp, account.getProxyIp()))
                            .last("LIMIT 1"));
            if (network == null) return true;
            Boolean available;
            try {
                MobileNetworkTestDTO testDTO = new MobileNetworkTestDTO();
                testDTO.setIds(List.of(String.valueOf(network.getId())));
                List<MobileNetworkTestVO> results = networkService.testNetwork(testDTO);
                available = results == null || results.isEmpty() ? null : results.get(0).getAvailable();
            } catch (Exception e) {
                log.warn("N2 实时网络测试失败，回退缓存, networkId={}", network.getId(), e);
                available = networkService.getCachedAvailable(network.getId());
            }
            if (Boolean.FALSE.equals(available)) {
                NoticeReportParam param = new NoticeReportParam();
                param.setEventId("n2-precheck-" + pool.getDeviceId() + "-" + network.getId() + "-" + LocalDate.now());
                param.setNoticeType("N2");
                param.setPhase("open");
                param.setStage(3);
                param.setLevel("RED");
                param.setTitle("设备网络异常，任务未启动");
                param.setImpactText("设备 " + StrUtil.blankToDefault(pool.getDeviceIp(), pool.getDeviceId())
                        + " 代理不可用，任务已拦截");
                param.setActionText("检查网络");
                param.setBizType("device");
                param.setBizId(pool.getDeviceId());
                param.setAggregationKey("N2:device:" + pool.getDeviceId());
                param.setReasonCode("PRECHECK_NETWORK_ERROR");
                param.setBizLink("/Device/MobileManage");
                param.setBadge(true);
                noticeCenterServiceProvider.getObject().report(param);
                saveNotExecutedTask(pool, project, title);
                return false;
            }
        } catch (Exception e) {
            log.warn("N2 启动前网络预检异常，按可用继续, deviceId={}", pool.getDeviceId(), e);
        }
        return true;
    }

    private void saveNotExecutedTask(DispatchDevicePool pool, DispatchProject project, String title) {
        try {
            SystemTask task = new SystemTask();
            task.setTitle(StrUtil.blankToDefault(title, "因网络未执行"));
            task.setAppId(String.valueOf(project.getAppId()));
            task.setAppName(project.getAppName());
            task.setDeviceId(pool.getDeviceId());
            task.setDeviceIp(StrUtil.blankToDefault(pool.getDeviceIp(), ""));
            task.setTaskStatus(TaskStatusEnum.NOT_EXECUTED);
            task.setDeviceNum("");
            task.setExecutionTimeRange("");
            task.setProjectId(project.getId());
            task.setProjectName(project.getProjectName());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("reason", "NETWORK_NOT_EXECUTED");
            data.put("reasonText", "任务启动前网络预检未通过，任务未执行");
            data.put("accountId", pool.getAccountId());
            task.setTaskData(data);
            systemTaskRepository.getService().save(task);
        } catch (Exception e) {
            log.warn("N2 保存未执行任务失败, deviceId={}", pool.getDeviceId(), e);
        }
    }

    private String resolveRpaPhone(String deviceId, String deviceIp) {
        String cloudAddress = cloudDeviceRpaAddressResolver.resolveByDeviceId(deviceId);
        return cloudAddress != null ? cloudAddress : deviceIp + ":" + PORT;
    }

    /**
     * 派发侧限流等待：tryAcquire 立即返回（非阻塞），permit 用完时阻塞等待最多 {@link #DISPATCH_RPC_TIMEOUT_MS}ms。
     * @return true=获得 permit 可继续派发；false=本次派单跳过
     */
    private boolean tryAcquireDispatchPermit() {
        try {
            return dispatchPermits.tryAcquire(DISPATCH_RPC_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 内容策略节奏 —— 到点执行一次 dispatch_content 派单。
     * <p>
     * 由 {@link cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService}
     * 在 DelayQueue 到点时调用。完全独立于入场节奏（{@code EntryRhythmEnum}）和
     * 现有 {@link #executeRpaForEvent}，不修改任何已有逻辑。
     *
     * @param event    事件
     * @param project  项目
     * @param firePlan 单台设备的一次投递计划（dispatch_content + 话题元数据 + 延迟已结算）
     */
    public Long executeContentFirePlan(DispatchEvent event, DispatchProject project, FirePlan firePlan) {
        if (event == null || project == null || firePlan == null) {
            return null;
        }
        DynamicForm dynamicForm = resolveDynamicForm(event);
        String processId = dynamicForm != null ? dynamicForm.getScriptId() : null;
        if (StrUtil.isBlank(processId)) {
            log.warn("内容策略节奏派单: RPA流程ID为空, eventId={}, programId={}", event.getId(), event.getProgramId());
            return null;
        }

        // 风控校验：阈值超限则跳过本次内容节奏派单（不创建任务、不投递 RPA）
        if (isRiskThresholdExceeded(event)) {
            log.warn("风控阈值已超，跳过内容节奏派单: eventId={}, deviceId={}",
                    event.getId(), firePlan.getDeviceId());
            return null;
        }

        Map<String, Object> rpaVars = buildContentRpaVars(event, firePlan);

        // 找到设备池 —— 找设备策略：
        // 1) 优先用 firePlan.deviceId（话题明确指定设备）
        // 2) 否则从 DispatchEventDevice（事件与设备绑定表）随机选
        // 3) 再退到项目设备池随机抽
        DispatchDevicePool pool = resolveDevicePoolForFire(project, event, firePlan);
        if (pool == null) {
            log.warn("内容策略节奏派单: 找不到可用设备, eventId={}, fireDeviceId={}",
                    event.getId(), firePlan.getDeviceId());
            return null;
        }

        try {
            Long jobTaskId = createAndDispatchTaskContent(event, project, pool, processId,
                    firePlan.getDispatchContent(), dynamicForm, rpaVars);
            publishContentFired(event, project, pool, firePlan, jobTaskId);
            log.info("内容策略节奏派单成功, eventId={}, deviceId={}, topicId={}, delaySec={}",
                    event.getId(), firePlan.getDeviceId(),
                    firePlan.getTopicId(), firePlan.getDelaySeconds());
            return jobTaskId;
        } catch (Exception e) {
            log.error("内容策略节奏派单异常, eventId={}, deviceId={}",
                    event.getId(), firePlan.getDeviceId(), e);
            return null;
        }
    }

    /**
     * 组装变量：以 dispatch_content 为主，附加话题元数据 + 事件 taskData 中的脚本参数
     * （例如 target_url / key_word / text 等）。
     * ★ range 模式随机值、increment 模式 initial + step 覆盖到 prop 字段，避免污染 event.taskData。
     */
    private Map<String, Object> buildContentRpaVars(DispatchEvent event, FirePlan firePlan) {
        Map<String, Object> rpaVars = new LinkedHashMap<>();
        rpaVars.put("dispatch_content", firePlan.getDispatchContent());
        if (firePlan.getExtraVars() != null) {
            rpaVars.putAll(firePlan.getExtraVars());
        }
        if (event.getTaskData() != null && !event.getTaskData().isEmpty()) {
            for (Map.Entry<String, Object> entry : event.getTaskData().entrySet()) {
                rpaVars.putIfAbsent(entry.getKey(), entry.getValue());
            }
            DispatchCoreServiceImpl.resolveVariableParams(rpaVars);
        }
        return rpaVars;
    }

    /**
     * 派单成功后发布：SEND 评论记录事件（jobTask save 之后发布，可携带 jobTaskId，
     * 精确归属，避免离场/RC 入场/水位入场等其他任务回调误覆盖）+ 事件变更推送（池状态变 ACTIVE）。
     */
    private void publishContentFired(DispatchEvent event, DispatchProject project, DispatchDevicePool pool,
                                     FirePlan firePlan, Long jobTaskId) {
        if (jobTaskId != null && StrUtil.isNotBlank(firePlan.getDispatchContent())) {
            DispatchJobTask justCreated = dispatchJobTaskRepository.getService().getById(jobTaskId);
            if (justCreated != null) {
                publishContentSelectEvent(project, event, justCreated, pool, firePlan);
            }
        }
        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(project.getId()), event.getId()));
    }

    /**
     * 选择设备池 —— 优先 firePlan.deviceId，未命中则从事件设备绑定表随机选，
     * 再退到项目设备池随机抽。
     */
    private DispatchDevicePool resolveDevicePoolForFire(DispatchProject project,
                                                        DispatchEvent event,
                                                        FirePlan firePlan) {
        // 1) 优先用 firePlan 指定设备（R17：DISABLED 绝不派；开火前再判一次，其余忙/冷却由调用方 fire 前延后处理）
        if (StrUtil.isNotBlank(firePlan.getDeviceId())) {
            DispatchDevicePool specified = dispatchDevicePoolRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .eq(DispatchDevicePool::getDeviceId, firePlan.getDeviceId()));
            if (specified != null) {
                if (specified.getAccountStatus() == ProjectAccountStatusEnum.DISABLED) {
                    log.warn("内容策略节奏派单: 指定设备已禁用, 不派, eventId={}, deviceId={}",
                            event.getId(), firePlan.getDeviceId());
                } else {
                    return specified;
                }
            }
        }

        // 2) 事件设备绑定表（social_dispatch_event_device）随机选：只在非 DISABLED 且不忙/排队的设备里选
        List<DispatchEventDevice> eventDevices = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>()
                        .eq(DispatchEventDevice::getProjectId, project.getId())
                        .eq(DispatchEventDevice::getEventId, event.getId()));
        if (CollUtil.isNotEmpty(eventDevices)) {
            List<DispatchEventDevice> shuffled = new ArrayList<>(eventDevices);
            Collections.shuffle(shuffled, new Random());
            for (DispatchEventDevice picked : shuffled) {
                DispatchDevicePool bound = dispatchDevicePoolRepository.getService().getOne(
                        new LambdaQueryWrapper<DispatchDevicePool>()
                                .eq(DispatchDevicePool::getProjectId, project.getId())
                                .eq(DispatchDevicePool::getDeviceId, picked.getDeviceId()));
                if (bound != null && !usableForContentFire(List.of(bound)).isEmpty()) {
                    return bound;
                }
            }
        }

        // 3) 项目设备池随机抽：同样排除 DISABLED 与忙/排队设备
        List<DispatchDevicePool> pools = usableForContentFire(dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())));
        if (CollUtil.isEmpty(pools)) {
            return null;
        }
        return pools.get(new Random().nextInt(pools.size()));
    }

    /** 内容开火可用设备：非 DISABLED，且不在忙 / 排队（IN_EXECUTION / BE_EXECUTED / IN_QUEUE）。 */
    private List<DispatchDevicePool> usableForContentFire(List<DispatchDevicePool> pools) {
        if (CollUtil.isEmpty(pools)) return new ArrayList<>();
        List<DispatchDevicePool> enabled = pools.stream()
                .filter(d -> d.getAccountStatus() != ProjectAccountStatusEnum.DISABLED)
                .collect(Collectors.toList());
        return deviceBusyPolicy != null ? deviceBusyPolicy.excludeBusyOrQueued(enabled) : enabled;
    }

    /**
     * "陈旧孤儿任务"判定阈值：超过此时间的 IN_EXECUTION 任务被视为"已无意义"（孤儿），
     * 会在下次 fire 时被取消重建。
     * <p>阈值经验值：
     * <ul>
     *   <li>短于任何正常 RPA 执行时长（即使是慢脚本也很少超 5 分钟）</li>
     *   <li>长于"事件暂停-恢复"的人工操作窗口（用户不太可能在 5 分钟内连续暂停-恢复）</li>
     * </ul>
     * 设计目的：区分"同设备短时间内多次 fire（如 expansion_count > 1）"与"事件恢复时清理孤儿"两种场景，
     * 避免误取消还在跑的实际 RPA 任务。
     */
    private static final long STALE_ORPHAN_THRESHOLD_MINUTES = DispatchConstants.STALE_ORPHAN_THRESHOLD_MINUTES;

    /**
     * 内容策略节奏派单 —— 创建 SystemTask / Log / JobTask / 投递 RPA / 自增 operation_num。
     * 唯一差别是写入了包含 dispatch_content 的 rpaVars。
     */
    private Long createAndDispatchTaskContent(DispatchEvent event, DispatchProject project,
                                              DispatchDevicePool pool, String processId,
                                              String contentText, DynamicForm dynamicForm,
                                              Map<String, Object> rpaVars) {
        String deviceId = pool.getDeviceId();
        String deviceIp = pool.getDeviceIp();
        String phone = resolveRpaPhone(deviceId, deviceIp);

        TaskDTO taskDTO = new TaskDTO();
        taskDTO.setAppId(project.getAppId());
        taskDTO.put("title", event.getEventName());
        taskDTO.setProgramId(event.getProgramId());

        // ★ 账号 ID 透传：设备池 accountId 即 social_account.id，RPA 评论脚本需要它定位登录账号；
        //   同时写入 taskData，供"立即执行"直接复用。
        Map<String, Object> contentVars = withAccountId(rpaVars, pool);
        SystemTask systemTask = buildContentSystemTask(event, project, pool, dynamicForm, contentVars);

        // ★ 设备分组 + SystemTask + BE_EXECUTED SystemTaskLog 都在 SystemTaskDispatchWriter 里
        //   （分组反查便于任务管理页按"分组"维度筛选；未配置分组的设备不影响主流程）
        SystemTaskLog systemTaskLog = systemTaskWriter.saveDispatchTask(systemTask);

        RunJobBody runJobBody = buildRunJobBody(event, project, processId, phone, contentText, contentVars);

        cancelStaleOrphanJobTask(event, project, deviceId);
        DispatchJobTask dispatchJobTask = saveContentJobTask(event, project, deviceId, deviceIp, dynamicForm);

        if (!sendWithPermit(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, systemTaskLog,
                dispatchJobTask, event, project)) {
            return null;
        }

        // ★ 本次随机出的点赞数写入临时缓存（systemTaskLogId 维度，任务 SUCCESS 时消费）。
        //   key 用 systemTaskLogId 而非 dispatchJobTask.id：systemTaskLog.id 总是同步可用。
        cacheLikeCountFromVars(contentVars, systemTaskLog);

        dispatchDevicePoolRepository.getService().update(
                new LambdaUpdateWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .setSql("operation_num = operation_num + 1"));

        log.debug("内容策略节奏派单已投递, deviceId={}, taskId={}, dispatchJobTaskId={}, jobName={}",
                deviceId, systemTask.getId(), dispatchJobTask.getId(), runJobBody.getJob_name());

        // ★ 返回 dispatchJobTask.id，让霸屏派单路径能记录霸屏任务到 Redis Set
        return dispatchJobTask.getId();
    }

    /** 拷贝一份 rpaVars 并补上设备池账号 ID（不污染入参）。 */
    private static Map<String, Object> withAccountId(Map<String, Object> rpaVars, DispatchDevicePool pool) {
        Map<String, Object> contentVars = rpaVars == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(rpaVars);
        if (StrUtil.isNotBlank(pool.getAccountId())) {
            contentVars.putIfAbsent("accountId", pool.getAccountId());
        }
        return contentVars;
    }

    private SystemTask buildContentSystemTask(DispatchEvent event, DispatchProject project,
                                              DispatchDevicePool pool, DynamicForm dynamicForm,
                                              Map<String, Object> taskData) {
        SystemTask systemTask = new SystemTask();
        systemTask.setTitle(event.getEventName());
        systemTask.setAppId(String.valueOf(project.getAppId()));
        systemTask.setAppName(project.getAppName());
        systemTask.setDeviceId(pool.getDeviceId());
        // 设备 IP 落库不再拼 ADB 端口;phone(带端口, 云机为执行 IP + 隧道端口)仍用于 RunJobBody / RPA 执行
        systemTask.setDeviceIp(pool.getDeviceIp());
        systemTask.setProgramId(event.getProgramId());
        systemTask.setTaskType(dynamicForm != null ? dynamicForm.getProgramName() : project.getAppName());
        systemTask.setTaskTypeId(dynamicForm != null ? dynamicForm.getId() : null);
        // 执行优先级：脚本优先级优先，项目优先级兜底，默认中级
        systemTask.setPriority(ScriptPriorityEnum.resolve(
                dynamicForm != null ? dynamicForm.getPriority() : null, project.getPriority()));
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTask.setProjectId(project.getId());
        systemTask.setProjectName(project.getProjectName());
        systemTask.setEventId(event.getId());
        systemTask.setTaskData(taskData);
        return systemTask;
    }

    /**
     * 只取消"陈旧孤儿"任务（trigger_time 早于 {@link #STALE_ORPHAN_THRESHOLD_MINUTES} 分钟前的 IN_EXECUTION）。
     * 不过滤时间的话，同设备短时间内多次 fire（如 expansion_count > 1）会把还在跑的任务误标 CANCEL。
     * 事件被恢复 / 异常中断后留下的超时 IN_EXECUTION 被标终态，随后由调用方新写一条。
     */
    private void cancelStaleOrphanJobTask(DispatchEvent event, DispatchProject project, String deviceId) {
        DispatchJobTask existingJobTask = dispatchJobTaskRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, project.getId())
                        .eq(DispatchJobTask::getEventId, event.getId())
                        .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                        .lt(DispatchJobTask::getTriggerTime,
                                LocalDateTime.now().minusMinutes(STALE_ORPHAN_THRESHOLD_MINUTES))
                        .orderByDesc(DispatchJobTask::getTriggerTime)
                        .last("LIMIT 1"));
        if (existingJobTask != null) {
            log.warn("内容策略 fire 发现陈旧孤儿任务, 取消重建: eventId={}, deviceId={}, " +
                            "staleTaskId={}, staleTriggerTime={}, thresholdMinutes={}",
                    event.getId(), deviceId, existingJobTask.getId(),
                    existingJobTask.getTriggerTime(), STALE_ORPHAN_THRESHOLD_MINUTES);
            existingJobTask.setTaskStatus(TaskStatusEnum.CANCEL);
            existingJobTask.setFinishTime(LocalDateTime.now());
            jobTaskWriter.updateById(existingJobTask);
        }
    }

    /** fire 时建任务，状态 IN_EXECUTION（与普通事件 executeRpaForEvent 路径同位次），对前端展示真实进度。 */
    private DispatchJobTask saveContentJobTask(DispatchEvent event, DispatchProject project, String deviceId,
                                               String deviceIp, DynamicForm dynamicForm) {
        DispatchJobTask dispatchJobTask = new DispatchJobTask();
        dispatchJobTask.setTaskName(event.getEventName());
        dispatchJobTask.setProjectId(event.getProjectId());
        dispatchJobTask.setEventId(event.getId());
        dispatchJobTask.setDeviceId(Long.valueOf(deviceId));
        dispatchJobTask.setDeviceIp(deviceIp);
        dispatchJobTask.setTriggerTime(LocalDateTime.now());
        dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        dispatchJobTask.setTriggerType(EventTypeEnum.EVENT);
        // ★ 任务类型 id（霸屏 / 内容策略节奏派单）：与 programCategory（MobileTaskCategory 枚举）正交
        if (dynamicForm != null && dynamicForm.getId() != null) {
            dispatchJobTask.setProgramId(String.valueOf(dynamicForm.getId()));
            dispatchJobTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
            if (dynamicForm.getProgramCategory() != null) {
                dispatchJobTask.setProgramCategory(dynamicForm.getProgramCategory());
            }
        }
        jobTaskWriter.save(dispatchJobTask);
        return dispatchJobTask;
    }

    /**
     * 取 permit → 投递任务消息；任何一步失败都走 {@link #rollbackContentDispatch} 回滚。
     *
     * @return true=已投递；false=拿不到 permit 或 sendTaskMessage 抛异常（均已回滚，不向上抛）。
     */
    private boolean sendWithPermit(TaskDTO taskDTO, SystemTask systemTask, RunJobBody runJobBody,
                                   String deviceId, DynamicForm dynamicForm, SystemTaskLog systemTaskLog,
                                   DispatchJobTask dispatchJobTask, DispatchEvent event, DispatchProject project) {
        if (!tryAcquireDispatchPermit()) {
            log.warn("派发限流permit获取失败, 跳过本次派单: eventId={}, deviceId={}", event.getId(), deviceId);
            // 拿不到 permit 时消息未发出，SystemTask/Log 沿用原行为不动（仅删任务行 + 释放设备）
            rollbackContentDispatch(null, null, dispatchJobTask, deviceId, event, project,
                    "内容策略派发限流permit失败");
            return false;
        }
        try {
            systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, null,
                    systemTaskLog, dispatchJobTask);
            return true;
        } catch (Exception e) {
            // 只记异常类型与 id，不记任务内容
            log.warn("内容策略下发消息失败, 已回滚: eventId={}, deviceId={}, jobTaskId={}, errType={}",
                    event.getId(), deviceId, dispatchJobTask.getId(), e.getClass().getSimpleName());
            rollbackContentDispatch(systemTask, systemTaskLog, dispatchJobTask, deviceId, event, project,
                    CONTENT_SEND_FAIL_REASON);
            return false;
        } finally {
            dispatchPermits.release();
        }
    }

    /** SystemTaskLog.fail_reason 写入的下发失败原因。 */
    private static final String CONTENT_SEND_FAIL_REASON = "内容策略下发消息失败";

    /**
     * 内容派单回滚（permit 失败 / 发送异常共用）：删本次建的 DispatchJobTask、释放设备回 IDLE
     * （失败次数 ≥5 → EXCEPTION，DISABLED 由 DeviceStatusService 保护），
     * 并在 systemTaskLog 非空时把本次 SystemTask/SystemTaskLog 标 FAIL 且写 fail_reason。
     * <p>
     * 评论记录：SEND 记录由 {@code publishContentFired} 在 {@code createAndDispatchTaskContent} 成功返回
     * <b>之后</b>才发布，发送失败时尚未发布，故无需刷 FAIL。
     * <p>
     * 每一步独立 try/catch：回滚自身的异常只记日志，不外抛，也不影响后续步骤与 permit 归还。
     */
    private void rollbackContentDispatch(SystemTask systemTask, SystemTaskLog systemTaskLog,
                                         DispatchJobTask dispatchJobTask, String deviceId,
                                         DispatchEvent event, DispatchProject project, String reason) {
        try {
            // 删除已创建的 DispatchJobTask，避免永久 IN_EXECUTION 孤儿
            jobTaskWriter.removeById(dispatchJobTask.getId());
        } catch (Exception ex) {
            log.warn("内容策略回滚: 删除任务行异常, eventId={}, jobTaskId={}, errType={}",
                    event.getId(), dispatchJobTask.getId(), ex.getClass().getSimpleName());
        }
        // releaseDeviceToIdleSafely 内部已 try/catch
        releaseDeviceToIdleSafely(deviceId, project.getId(), event.getId(), reason);
        if (systemTaskLog != null) {
            try {
                systemTaskWriter.markDispatchFailed(systemTask, systemTaskLog, reason);
            } catch (Exception ex) {
                log.warn("内容策略回滚: 标记SystemTask/Log失败状态异常, eventId={}, logId={}, errType={}",
                        event.getId(), systemTaskLog.getId(), ex.getClass().getSimpleName());
            }
        }
    }

    /**
     * 内容策略派单失败兜底：把设备从 ACTIVE 释放回 IDLE。
     * <p>
     * 调用场景：{@link #createAndDispatchTaskContent} 在 permit 失败 / sendTaskMessage 失败时，
     * {@code ContentScheduleService.scheduleImmediate/scheduleWithRhythm/watcher} 已经把设备置 ACTIVE，
     * 但本方法后续失败时只删 dispatchJobTask 不释放设备，会让设备池 accountStatus 永远卡在 ACTIVE。
     * <p>
     * 用户原话："设备发起任务后，任务结束，相关的设备状态还在执行中，没有维护"——
     * send 失败路径下任务根本不会真正跑到 SyncTaskStatusListen，必须在这里主动 release。
     * <p>
     * 风控：失败次数 ≥ 5 → EXCEPTION（沿用 SyncTaskStatusListen 同一口径，避免被滥用做"快速恢复"）。
     *
     * @param deviceId 设备 ID
     * @param projectId 项目 ID
     * @param eventId 事件 ID（仅日志用）
     * @param reason 失败原因（仅日志用，便于排查）
     */
    private void releaseDeviceToIdleSafely(String deviceId, Long projectId, Long eventId, String reason) {
        if (StrUtil.isBlank(deviceId) || projectId == null) {
            return;
        }
        try {
            // 累计该设备在本项目下 FAIL + TIMEOUT 的任务数（与 SyncTaskStatusListen 同口径）
            long fail = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                    .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
            ProjectAccountStatusEnum targetStatus = deviceStatusService.settleAfterTask(
                    projectId, deviceId, fail, false, null);
            log.info("内容策略派单失败兜底释放设备, eventId={}, deviceId={}, projectId={}, reason={}, status={}",
                    eventId, deviceId, projectId, reason, targetStatus);
        } catch (Exception ex) {
            log.warn("内容策略派单失败兜底释放设备异常, eventId={}, deviceId={}, reason={}",
                    eventId, deviceId, reason, ex);
        }
    }

    /**
     * 派发多设备的 RPA 任务。在 300+ 设备 PULSE 波峰下避免 per-device 串行往返:
     * <ul>
     *   <li>循环前一次性 list 查现有 IN_EXECUTION DispatchJobTask，构造 deviceId→latest Map，避免逐设备 getOne。</li>
     *   <li>循环里只 save SystemTask/SystemTaskLog（强依赖 ID）+ permit + sendTaskMessage，
     *       permit 仍 per-device 以保留 80 张 permit 的 back-pressure 语义。</li>
     *   <li>循环结束后批量 jobTaskWriter.saveBatch + 池子 operation_num +1 单条 UPDATE（in 一次）。</li>
     *   <li>permit / sendTaskMessage 失败的设备根本不进 batch save,设备保持 ACTIVE,下一 tick {@code assignWithRhythm} 自然重试;
     *       行为上对应 commit 6c454aa7 的孤儿清理模式 + send 失败路径扩展。</li>
     * </ul>
     * 三原则与 EventExecutionService.allocateOnlyBatch (commit 94476610) 一致：list→Map / saveBatch / 同一调用栈原子化。
     * <p>
     * SystemTask / SystemTaskLog 仍 per-device save（{@code IdType.AUTO} 下 saveBatch 不回填 ID；SystemTaskLog.systemTaskId 强依赖 SystemTask.id）。
     */
    public void executeRpaForEvent(DispatchEvent event, DispatchProject project,
                                   Map<String, DispatchJobTask> tasksByDevice,
                                   Map<String, Object> rpaVars) {
        if (CollUtil.isEmpty(tasksByDevice)) {
            log.warn("无可用设备，跳过任务创建, eventId={}", event.getId());
            return;
        }
        List<String> deviceIds = new ArrayList<>(tasksByDevice.keySet());

        // 确保进入模式 entry_mode 透传到 RPA 脚本（来自 event.taskData 或外部注入）
        if (rpaVars == null) {
            rpaVars = new LinkedHashMap<>();
        }
        if (!rpaVars.containsKey("entry_mode") && event.getTaskData() != null
                && event.getTaskData().get("entry_mode") != null) {
            rpaVars.put("entry_mode", event.getTaskData().get("entry_mode"));
        }

        DynamicForm dynamicForm = resolveDynamicForm(event);
        String processId = dynamicForm != null ? dynamicForm.getScriptId() : null;
        if (StrUtil.isBlank(processId)) {
            log.warn("RPA流程ID为空, eventId={}, programId={}", event.getId(), event.getProgramId());
            return;
        }

        // 1) 一次查询设备池；DispatchJobTask 复用 allocateOnlyBatch 已持久化的记录
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .in(DispatchDevicePool::getDeviceId, deviceIds)
                        .eq(DispatchDevicePool::getProjectId, project.getId()));
        Map<String, DispatchDevicePool> poolMap = pools.stream()
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId, p -> p));

        // 2) 改用新表 social_dispatch_topic（话题主表）+ social_dispatch_topic_device（设备关联）
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>()
                        .eq(DispatchTopic::getEventId, event.getId()));

        // 3) 准备批量收尾容器
        List<DispatchJobTask> newJobTasks = new ArrayList<>(deviceIds.size());
        List<String> sentDeviceIds = new ArrayList<>(deviceIds.size());

        // 4) per-device 循环：构造 SystemTask / SystemTaskLog / dispatchJobTask，permit + sendTaskMessage。
        //    DispatchJobTask 不在这里 save，而是循环后 batch；permit/send 失败的设备从 newJobTasks 中移除。
        if (CollUtil.isNotEmpty(topics)) {
            Map<String, Map<String, Object>> extraVarsPerDevice = new LinkedHashMap<>();
            Map<String, String> deviceContents = distributeContents(topics, deviceIds, extraVarsPerDevice);
            for (String deviceId : deviceIds) {
                DispatchDevicePool pool = poolMap.get(deviceId);
                if (pool == null) {
                    log.warn("设备不在项目池中, deviceId={}, projectId={}", deviceId, project.getId());
                    continue;
                }
                try {
                    Map<String, Object> deviceVars = mergeDeviceVars(rpaVars, extraVarsPerDevice.get(deviceId));
                    String contentText = deviceContents.getOrDefault(deviceId, event.getEventName());
                    createAndDispatchOne(event, project, pool, processId, contentText, dynamicForm, deviceVars,
                            tasksByDevice.get(deviceId), newJobTasks, sentDeviceIds);
                } catch (Exception e) {
                    log.error("创建任务失败, deviceId={}, eventId={}", deviceId, event.getId(), e);
                }
            }
            log.info("话题内容分发调度完成, eventId={}, total={}", event.getId(), deviceIds.size());
        } else {
            String contentText = extractContentText(event, rpaVars);
            for (String deviceId : deviceIds) {
                DispatchDevicePool pool = poolMap.get(deviceId);
                if (pool == null) {
                    log.warn("设备不在项目池中, deviceId={}, projectId={}", deviceId, project.getId());
                    continue;
                }
                try {
                    createAndDispatchOne(event, project, pool, processId, contentText, dynamicForm, rpaVars,
                            tasksByDevice.get(deviceId), newJobTasks, sentDeviceIds);
                } catch (Exception e) {
                    log.error("创建任务失败, deviceId={}, eventId={}", deviceId, event.getId(), e);
                }
            }
            log.info("调度任务创建完成(降级), eventId={}, total={}", event.getId(), deviceIds.size());
        }

        // 5) 循环后批量收尾
        finishDispatchBatch(project, event, newJobTasks, sentDeviceIds);
    }

    /**
     * 单设备工作单元（共享原语）:save SystemTask + SystemTaskLog + 构造 DispatchJobTask + permit + sendTaskMessage。
     * DispatchJobTask 不在这里 save,由外层 {@link #finishDispatchBatch} 一次 saveBatch。
     * SystemTask/SystemTaskLog 仍 per-device save({@code IdType.AUTO} 下 saveBatch 不回填 ID，SystemTaskLog.systemTaskId 强依赖 SystemTask.id)。
     * <p>
     * permit/send 失败时 {@code newJobTasks} 中相应记录会被 remove 并跳过入库，
     * 设备保持 ACTIVE,下一 tick 自然重试 —— 6c454aa7 模式的扩展版(本轮还扩了 send 失败路径)。
     * <p>
     * title/triggerType/processId 三个参数走调用方传入,覆盖两条路径:
     * <ul>
     *   <li>{@link #createAndDispatchOne}(EVENT 分发) —— title 用 event name,triggerType 固定 EVENT,eventId 必填</li>
     *   <li>{@link #executeScriptsBatch}(WATER_LEVEL/EVENT 离场) —— title 用 project + "-离场",triggerType 由调用方传入,eventId 可空</li>
     *   <li>{@code ClueConvertDispatchJob}(线索转化) —— title 用 "线索转化",triggerType=EVENT,eventId=null</li>
     * </ul>
     */
    public void executeOne(DispatchProject project, DispatchDevicePool pool,
                            String processId, String title, EventTypeEnum triggerType,
                            DynamicForm dynamicForm, Map<String, Object> deviceVars,
                            String contentText, Long eventId,
                            DispatchJobTask existingJob,
                            List<DispatchJobTask> newJobTasks,
                            List<String> sentDeviceIds) {
        String deviceId = pool.getDeviceId();
        String deviceIp = pool.getDeviceIp();
        // N2 任务启动前网络预检：缓存明确不可用则不启动任务
        if (!precheckNetwork(pool, project, title)) {
            log.warn("N2 任务启动前网络预检未通过, deviceId={}, accountId={}", deviceId, pool.getAccountId());
            return;
        }
        String phone = resolveRpaPhone(deviceId, deviceIp);

        TaskDTO taskDTO = new TaskDTO();
        taskDTO.setAppId(project.getAppId());
        taskDTO.put("title", title);
        // ★ 统一回填 programId：SystemTask 落库后「立即执行」要靠它反查 DynamicForm。
        //   EVENT 分支此前未写，导致 perform 报「应用功能不存在」。
        if (dynamicForm != null && dynamicForm.getId() != null) {
            taskDTO.setProgramId(String.valueOf(dynamicForm.getId()));
        }

        // SystemTask 仍逐设备 save（IdType.AUTO，saveBatch 不回填 ID）
        SystemTask systemTask = new SystemTask();
        systemTask.setTitle(title);
        systemTask.setAppId(String.valueOf(project.getAppId()));
        systemTask.setAppName(project.getAppName());
        systemTask.setDeviceId(deviceId);
        // 设备 IP 落库不再拼 ADB 端口;phone(带端口, 云机为执行 IP + 隧道端口)仍用于 RunJobBody / RPA 执行
        systemTask.setDeviceIp(deviceIp);
        systemTask.setProgramId(taskDTO.getProgramId());
        systemTask.setTaskType(dynamicForm != null ? dynamicForm.getProgramName() : project.getAppName());
        systemTask.setTaskTypeId(dynamicForm != null ? dynamicForm.getId() : null);
        // 执行优先级：脚本优先级优先，项目优先级兜底，默认中级
        systemTask.setPriority(ScriptPriorityEnum.resolve(
                dynamicForm != null ? dynamicForm.getPriority() : null, project.getPriority()));
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTask.setProjectId(project.getId());
        systemTask.setProjectName(project.getProjectName());
        if (eventId != null) {
            systemTask.setEventId(eventId);
        }
        // ★ 账号 ID 透传：派单链路此前未下发 accountId，RPA 脚本（如口碑维护评论）会因缺参失败。
        //   取设备池已有的 social_account.id；同时写入 taskData，供"立即执行"直接复用。
        Map<String, Object> vars = deviceVars == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(deviceVars);
        if (StrUtil.isNotBlank(pool.getAccountId())) {
            vars.putIfAbsent("accountId", pool.getAccountId());
        }
        deviceVars = vars;
        systemTask.setTaskData(deviceVars);
        // ★ 设备分组 + SystemTask + BE_EXECUTED SystemTaskLog 都在 SystemTaskDispatchWriter 里
        SystemTaskLog systemTaskLog = systemTaskWriter.saveDispatchTask(systemTask);

        // EVENT 主派发复用 allocateOnlyBatch 已持久化的任务；离场路径仍创建新任务。
        boolean reuseExistingTask = existingJob != null;

        // 离场脚本 path 不需要 event 上下文，传 eventId=null/title=project+"-离场"
        DispatchEvent eventForVars = eventId == null ? null : new DispatchEvent();
        if (eventForVars != null) {
            // ★ 基础信息透传：带上 event_id，buildRunJobBody 统一下发 event_id / event_name
            eventForVars.setId(eventId);
            eventForVars.setEventName(title);
            eventForVars.setProgramId(taskDTO.getProgramId());
        }
        RunJobBody runJobBody = buildRunJobBody(eventForVars == null ? stubEvent(title, taskDTO.getProgramId()) : eventForVars,
                project, processId, phone, contentText, deviceVars);

        DispatchJobTask dispatchJobTask = existingJob;
        // ★ 已持久化标记:existingJob 路径(EVENT 主派发)复用已 save 的任务,直接为 true;
        //   离场批量(existingJob=null)路径在下方 save 后置 true。
        //   cleanupUnsentJobTask 据此走 removeById 而不是 newJobTasks.remove,
        //   保证"已 save 但 send 失败"的孤儿被正确清理。
        boolean alreadyPersisted = reuseExistingTask;
        if (!reuseExistingTask) {
            dispatchJobTask = new DispatchJobTask();
            dispatchJobTask.setTaskName(title);
            dispatchJobTask.setProjectId(project.getId());
            if (eventId != null) {
                dispatchJobTask.setEventId(eventId);
            }
            dispatchJobTask.setDeviceId(Long.valueOf(deviceId));
            dispatchJobTask.setDeviceIp(deviceIp);
            dispatchJobTask.setTriggerTime(LocalDateTime.now());
            dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
            dispatchJobTask.setTriggerType(triggerType != null ? triggerType : EventTypeEnum.WATER_LEVEL);
            // ★ 冗余类目（CLUE / PL / RC / LIKE / FOLLOW ...）—— 监听器据此识别
            //   线索转化（CLUE）等无 eventId / 非入场的任务，释放设备回 IDLE。
            if (dynamicForm != null && dynamicForm.getProgramCategory() != null) {
                dispatchJobTask.setProgramCategory(dynamicForm.getProgramCategory());
            }
            // ★ 任务类型 id（DynamicForm 主键，Long 转 String），与 programCategory 正交：
            //   同一类目（如 CLUE）下可有多个 program_id。dynamicForm 为 null 时跳过，历史任务留 NULL。
            if (dynamicForm != null && dynamicForm.getId() != null) {
                dispatchJobTask.setProgramId(String.valueOf(dynamicForm.getId()));
            }
            // 执行优先级快照：脚本优先级优先，项目优先级兜底，默认中级
            dispatchJobTask.setPriority(ScriptPriorityEnum.resolve(
                    dynamicForm != null ? dynamicForm.getPriority() : null, project.getPriority()));
            // ★ P0 修复：立即 save 到 DB,而非依赖 finishScriptsBatch 批量 INSERT。
            //   原因：sendTaskMessage 同步走 @EventListener → TaskExecutorService.execute →
            //   executeRpa（可能抛异常）/updateDispatchJobTaskRpaJobId（updateById 需要有效 id）。
            //   旧实现 in-memory dispatchJobTask(id=null) →
            //     (a) markDispatchFailedOnRpaError 既不满足 id!=null 也不满足==null,
            //         两支全跳过 → DispatchJobTask 永远停在 IN_EXECUTION,水位任务失败无记录;
            //     (b) updateDispatchJobTaskRpaJobId updateById null id → 0 行,
            //         rpaJobId 仅挂在内存对象上,saveBatch 时才落 DB(且与 async listener
            //         存在竞态)。
            //   per-device save 后:
            //     - markDispatchFailedOnRpaError 能按 id 标 FAIL → handleWaterLevelFailure
            //       按失败次数正确切换设备状态(IDLE/EXCEPTION);
            //     - updateDispatchJobTaskRpaJobId 按 id 写 rpaJobId → SyncTaskStatusListen
            //       checkStatus 能按 rpaJobId 找到任务;
            //     - send 失败时 cleanupUnsentJobTask 用 alreadyPersisted=true 走 removeById
            //       删 DB 行,不留孤儿。
            jobTaskWriter.save(dispatchJobTask);
            alreadyPersisted = true;
            newJobTasks.add(dispatchJobTask);
        }

        if (!tryAcquireDispatchPermit()) {
            cleanupUnsentJobTask(dispatchJobTask, alreadyPersisted, newJobTasks);
            log.warn("派发限流permit获取失败, 跳过本次派单: eventId={}, deviceId={}", eventId, deviceId);
            return;
        }
        boolean sent = false;
        try {
            systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, null, systemTaskLog, dispatchJobTask);
            sent = true;
        } catch (Exception ex) {
            log.warn("投任务消息异常, 转入清理: eventId={}, deviceId={}", eventId, deviceId, ex);
        } finally {
            dispatchPermits.release();
        }
        if (!sent) {
            // alreadyPersisted=true 时走 removeById 删 DB 行(false 时原逻辑仅从 newJobTasks 移除)。
            cleanupUnsentJobTask(dispatchJobTask, alreadyPersisted, newJobTasks);
            log.warn("投任务消息失败, 入库行清理: eventId={}, deviceId={}, persisted={}", eventId, deviceId, alreadyPersisted);
            return;
        }
        // ★ 本次随机出的点赞数写入临时缓存（systemTaskLogId 维度）。
        //   key 用 systemTaskLogId 而非 dispatchJobTask.id：reuseExistingTask==true 时 id 已 set；
        //   reuseExistingTask==false 时 id 已在 executeOne 头部 per-device save 后立即可用；
        //   systemTaskLog.id 总是同步可用,此处统一用 systemTaskLog.id 做 key 兜底。
        cacheLikeCountFromVars(deviceVars, systemTaskLog);

        sentDeviceIds.add(deviceId);

        // 评论脚本（programCategory=PL）派单成功 → 异步发布事件，由
        // DispatchCommentRecordListener 消费后落 social_dispatch_comment_record，
        // 供"项目简报"导出的"矩阵评论明细" sheet 读取。
        // ★ 仅在 send 成功路径触发；异步不阻塞主链路，try/catch 兜底避免污染外层。
        // ★ 携带 dispatchJobTask.getId() —— 让 SEND/SENT 记录精确归属到本次任务，
        //   SyncTaskStatusListen.updateLatestCommentRecord 按 jobTaskId 匹配，
        //   避免离场/RC 入场/水位入场等其他任务回调时误覆盖主派单记录。
        if (dynamicForm != null && MobileTaskCategory.PL.equals(dynamicForm.getProgramCategory())) {
            try {
                publishCommentRecordEvent(project, dynamicForm, deviceId, deviceIp,
                        pool, eventId, deviceVars, dispatchJobTask);
            } catch (Exception ex) {
                log.warn("评论派单事件发布失败, 不影响派单: eventId={}, deviceId={}",
                        eventId, deviceId, ex);
            }
        }
    }

    /**
     * 构造并发布 {@link cn.callfans.social.api.config.server.event.DispatchCommentRecordEvent}。
     * <p>
     * 评论内容 key 兼容两种历史拼写：
     * <ul>
     *     <li>{@code dispatchContent}（camelCase，来自 ContentStrategyExecutor:165）</li>
     *     <li>{@code dispatch_content}（snake_case，来自 RpaExecutionService:135/998）</li>
     * </ul>
     * 话题名取 {@code topicContents[0].name}（ContentStrategyExecutor:181 写入）。
     * <p>
     * 不抛异常 —— 调用方已经在 try/catch 里兜底，本方法内部仍做 null 防御。
     */
    private void publishCommentRecordEvent(DispatchProject project,
                                           DynamicForm dynamicForm,
                                           String deviceId,
                                           String deviceIp,
                                           DispatchDevicePool pool,
                                           Long eventId,
                                           Map<String, Object> deviceVars,
                                           DispatchJobTask dispatchJobTask) {
        if (project == null || project.getId() == null || dynamicForm == null) {
            return;
        }
        // 评论内容：兼容两种 key
        String commentContent = null;
        if (deviceVars != null) {
            Object camel = deviceVars.get("dispatchContent");
            if (camel != null) {
                commentContent = String.valueOf(camel);
            } else {
                Object snake = deviceVars.get("dispatch_content");
                if (snake != null) {
                    commentContent = String.valueOf(snake);
                }
            }
        }
        // 话题名：取 topicContents[0].name（Map 结构见 ContentStrategyExecutor:178-198）
        String topicName = null;
        if (deviceVars != null) {
            Object topicContents = deviceVars.get("topicContents");
            if (topicContents instanceof List<?> list && !list.isEmpty()) {
                Object first = list.get(0);
                if (first instanceof Map<?, ?> map) {
                    Object name = map.get("name");
                    if (name != null) {
                        topicName = String.valueOf(name);
                    }
                }
            }
        }
        DispatchCommentRecordEvent event = new DispatchCommentRecordEvent();
        event.setProjectId(project.getId());
        event.setEventId(eventId);
        event.setDynamicFormId(dynamicForm.getId());
        event.setDynamicFormName(dynamicForm.getProgramName());
        event.setDeviceId(parseDeviceIdLong(deviceId));
        event.setDeviceIp(deviceIp);
        if (pool != null) {
            event.setAccountId(parseAccountIdLong(pool.getAccountId()));
            event.setAccountName(pool.getAccountName());
        }
        event.setTopicName(topicName);
        event.setCommentContent(commentContent);
        // ★ trigger_time 用 jobTask.triggerTime（SAVE 后取值）—— 便于 SyncTaskStatusListen
        //   按 trigger_time <= jobTask.triggerTime 兜底匹配；与 setJobTaskId 配合后，
        //   主路径直接按 jobTaskId 精确匹配，trigger_time 仅作冗余校验。
        event.setTriggerTime(dispatchJobTask != null && dispatchJobTask.getTriggerTime() != null
                ? dispatchJobTask.getTriggerTime() : LocalDateTime.now());
        // ★ 关键：让 SEND/SENT 记录归属到具体 DispatchJobTask
        if (dispatchJobTask != null && dispatchJobTask.getId() != null) {
            event.setJobTaskId(dispatchJobTask.getId());
        }
        event.setStatus(CommentRecordStatusEnum.SENT);
        eventPublisher.publishEvent(event);
    }

    /**
     * 内容策略节奏派单 SEND 事件（jobTaskId 已知的"延迟发送"版本）。
     * <p>
     * 由 {@link #executeContentFirePlan} 在 {@code createAndDispatchTaskContent} 拿到 jobTaskId 之后调用。
     * 与 {@code ContentScheduleService} 历史上"fire 时提前发 SEND"路径等价，但此时
     * {@code dispatchJobTask.id} 已落库，可以携带 jobTaskId，让 SEND 记录精确归属到
     * 具体的 DispatchJobTask。{@code SyncTaskStatusListen.updateLatestCommentRecord} 按
     * jobTaskId 精确匹配时不会误覆盖其他任务留下的 SEND/SENT。
     * <p>
     * 与 {@link #publishCommentRecordEvent}（PL send 成功后发 SENT，携带 dispatchJobTask）
     * 互补：SEND 是"内容已选、RPA 即将发"，SENT 是"send 已成功"。
     * <p>
     * 不抛异常 —— 调用方已经在 try/catch 里兜底，本方法内部再做 null 防御。
     *
     * @param project         项目（projectId 来源）
     * @param event           事件（eventId 来源；可 null，霸屏派单场景）
     * @param dispatchJobTask 已 save 的任务（jobTaskId / triggerTime 来源）
     * @param pool            设备池（accountId / accountName / deviceIp 来源）
     * @param firePlan        派单计划（topicName / dispatchContent 来源）
     */
    private void publishContentSelectEvent(DispatchProject project,
                                           DispatchEvent event,
                                           DispatchJobTask dispatchJobTask,
                                           DispatchDevicePool pool,
                                           FirePlan firePlan) {
        if (project == null || project.getId() == null
                || dispatchJobTask == null || dispatchJobTask.getId() == null
                || firePlan == null) {
            return;
        }
        try {
            DispatchCommentRecordEvent ev = new DispatchCommentRecordEvent();
            ev.setProjectId(project.getId());
            ev.setEventId(event != null ? event.getId() : null);
            // ★ 关键：让 SEND 记录归属到具体 DispatchJobTask，规避跨任务覆盖
            ev.setJobTaskId(dispatchJobTask.getId());
            ev.setDeviceId(parseDeviceIdLong(firePlan.getDeviceId()));
            ev.setDeviceIp(firePlan.getDeviceIp());
            if (pool != null) {
                ev.setAccountId(parseAccountIdLong(pool.getAccountId()));
                ev.setAccountName(pool.getAccountName());
            }
            // 话题名由 FirePlan 提供（topicName 已冗余到 FirePlan）；topicId 主键未在 FirePlan 携带，
            // 但对 SyncTaskStatusListen 同步逻辑无影响 —— jobTaskId 已是精确匹配维度。
            if (StrUtil.isNotBlank(firePlan.getTopicName())) {
                ev.setTopicName(firePlan.getTopicName());
            }
            ev.setCommentContent(firePlan.getDispatchContent());
            ev.setTriggerTime(dispatchJobTask.getTriggerTime() != null
                    ? dispatchJobTask.getTriggerTime() : LocalDateTime.now());
            ev.setStatus(CommentRecordStatusEnum.SEND);
            eventPublisher.publishEvent(ev);
            log.debug("内容选择事件已发布(jobTaskId={}), projectId={}, eventId={}, deviceId={}, topicName={}",
                    dispatchJobTask.getId(), project.getId(),
                    event != null ? event.getId() : null,
                    firePlan.getDeviceId(), firePlan.getTopicName());
        } catch (Exception ex) {
            log.warn("内容选择事件发布失败, 不影响派单, jobTaskId={}, projectId={}, deviceId={}",
                    dispatchJobTask.getId(), project.getId(), firePlan.getDeviceId(), ex);
        }
    }

    private static Long parseDeviceIdLong(String deviceId) {
        if (StrUtil.isBlank(deviceId)) return null;
        try {
            return Long.valueOf(deviceId.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }

    private static Long parseAccountIdLong(String accountId) {
        if (StrUtil.isBlank(accountId)) return null;
        try {
            return Long.valueOf(accountId.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }

    private void cleanupUnsentJobTask(DispatchJobTask task, boolean persisted, List<DispatchJobTask> newJobTasks) {
        if (persisted) {
            if (task != null && task.getId() != null) {
                jobTaskWriter.removeById(task.getId());
            }
        } else {
            newJobTasks.remove(task);
        }
    }

    /**
     * 离场路径需要一个完整的 {@code DispatchEvent}（{@code buildRunJobBody} 引用 {@code event.getProgramId()} 等）。
     * 水位/事件离场传 eventId=null 时,这里用最小替身填充 title/programId。
     */
    private DispatchEvent stubEvent(String title, String programId) {
        DispatchEvent stub = new DispatchEvent();
        stub.setEventName(title);
        stub.setProgramId(programId);
        return stub;
    }

    /**
     * {@code executeRpaForEvent} 的 per-device 薄包装 —— 原 API 不变,把 EVENT 硬编码参数 + 已分配任务注入到 {@link #executeOne}。
     */
    private void createAndDispatchOne(DispatchEvent event, DispatchProject project,
                                      DispatchDevicePool pool, String processId,
                                      String contentText, DynamicForm dynamicForm,
                                      Map<String, Object> deviceVars,
                                      DispatchJobTask existingJob,
                                      List<DispatchJobTask> newJobTasks,
                                      List<String> sentDeviceIds) {
        String title = event.getEventName();
        executeOne(project, pool, processId, title, EventTypeEnum.EVENT,
                dynamicForm, deviceVars, contentText, event.getId(),
                existingJob, newJobTasks, sentDeviceIds);
    }

    /**
     * 批量收尾：EVENT 主派发路径的任务已在 {@code allocateOnlyBatch} 持久化,这里只更新池子 operation_num。
     * 离场路径仍走 saveBatch（见 {@link #finishScriptsBatch}）。
     */
    private void finishDispatchBatch(DispatchProject project, DispatchEvent event,
                                     List<DispatchJobTask> newJobTasks,
                                     List<String> sentDeviceIds) {
        // (a) EVENT 主派发不再二次 saveBatch；离场路径永远 newJobTasks 为空，此分支实际不进入
        if (!newJobTasks.isEmpty()) {
            try {
                jobTaskWriter.saveBatch(newJobTasks);
            } catch (Exception e) {
                log.error("批量入库 DispatchJobTask 失败, eventId={}, size={}", event.getId(), newJobTasks.size(), e);
            }
        }
        // (b) 池子 operation_num +1 批量 UPDATE（in 一次而不是 per-device）
        if (!sentDeviceIds.isEmpty()) {
            dispatchDevicePoolRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchDevicePool>()
                            .in(DispatchDevicePool::getDeviceId, sentDeviceIds)
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .setSql("operation_num = operation_num + 1"));
        }
    }

    private Map<String, String> distributeContents(
            List<DispatchTopic> topics, List<String> deviceIds,
            Map<String, Map<String, Object>> extraVarsPerDevice) {

        // 按业务 topicId 去重（保留每个 topic 的第一条）
        Map<String, DispatchTopic> topicMap = new LinkedHashMap<>();
        for (DispatchTopic t : topics) {
            if (t.getTopicId() != null) {
                topicMap.putIfAbsent(t.getTopicId(), t);
            }
        }
        if (topicMap.isEmpty()) {
            return Collections.emptyMap();
        }

        int totalRatio = 0;
        for (DispatchTopic t : topicMap.values()) {
            totalRatio += t.getTopicRatio() != null ? t.getTopicRatio() : 0;
        }
        if (totalRatio == 0) {
            totalRatio = topicMap.size();
        }

        List<String> shuffledDevices = new ArrayList<>(deviceIds);
        Collections.shuffle(shuffledDevices);

        List<Map.Entry<String, DispatchTopic>> topicEntries = new ArrayList<>(topicMap.entrySet());
        Map<String, List<String>> topicDeviceMap = new LinkedHashMap<>();
        for (Map.Entry<String, DispatchTopic> entry : topicEntries) {
            topicDeviceMap.put(entry.getKey(), new ArrayList<>());
        }

        int deviceIdx = 0;
        for (Map.Entry<String, DispatchTopic> entry : topicEntries) {
            String topicId = entry.getKey();
            int ratio = entry.getValue().getTopicRatio() != null ? entry.getValue().getTopicRatio() : 0;
            int share = totalRatio > 0 ? (ratio * deviceIds.size()) / totalRatio : 0;
            List<String> devices = topicDeviceMap.get(topicId);
            for (int i = 0; i < share && deviceIdx < shuffledDevices.size(); i++) {
                devices.add(shuffledDevices.get(deviceIdx++));
            }
        }
        if (deviceIdx < shuffledDevices.size() && !topicEntries.isEmpty()) {
            List<String> lastDevices = topicDeviceMap.get(topicEntries.get(topicEntries.size() - 1).getKey());
            while (deviceIdx < shuffledDevices.size()) {
                lastDevices.add(shuffledDevices.get(deviceIdx++));
            }
        }

        Map<String, String> deviceContentMap = new LinkedHashMap<>();

        for (Map.Entry<String, DispatchTopic> entry : topicMap.entrySet()) {
            String topicId = entry.getKey();
            DispatchTopic topic = entry.getValue();
            List<String> devicesForTopic = topicDeviceMap.getOrDefault(topicId, Collections.emptyList());
            if (devicesForTopic.isEmpty()) continue;

            String rawContent = StrUtil.isNotBlank(topic.getPresetTopicPoolContent())
                    ? topic.getPresetTopicPoolContent() : topic.getContent();
            List<String> contentPool;
            if (StrUtil.isNotBlank(rawContent)) {
                contentPool = Arrays.asList(rawContent.split("\n"));
            } else {
                contentPool = new ArrayList<>();
            }

            int cycleCount = topic.getExpansionCount() != null ? topic.getExpansionCount() : 1;
            List<String> expandedPool = new ArrayList<>();
            for (int i = 0; i < cycleCount; i++) {
                expandedPool.addAll(contentPool);
            }

            String mode = topic.getExpansionMode() != null ? topic.getExpansionMode().toUpperCase() : "RANDOM";
            int needed = devicesForTopic.size();
            List<String> selected;

            if ("ORDERED".equals(mode)) {
                selected = new ArrayList<>();
                for (int i = 0; i < needed; i++) {
                    if (expandedPool.isEmpty()) {
                        selected.add(topic.getTopicName() != null ? topic.getTopicName() : "");
                    } else {
                        selected.add(expandedPool.get(i % expandedPool.size()));
                    }
                }
            } else {
                List<String> shuffled = new ArrayList<>(expandedPool);
                Collections.shuffle(shuffled);
                selected = new ArrayList<>();
                for (int i = 0; i < needed; i++) {
                    if (shuffled.isEmpty()) {
                        selected.add(topic.getTopicName() != null ? topic.getTopicName() : "");
                    } else {
                        selected.add(shuffled.get(i % shuffled.size()));
                    }
                }
            }

            for (int i = 0; i < devicesForTopic.size(); i++) {
                String deviceId = devicesForTopic.get(i);
                String assignedContent = i < selected.size() ? selected.get(i)
                        : (topic.getTopicName() != null ? topic.getTopicName() : "");
                deviceContentMap.put(deviceId, assignedContent);

                Map<String, Object> vars = new LinkedHashMap<>();
                vars.put("dispatch_content", assignedContent);
                extraVarsPerDevice.put(deviceId, vars);
            }
        }

        return deviceContentMap;
    }

    private Map<String, Object> mergeDeviceVars(Map<String, Object> baseVars, Map<String, Object> deviceVars) {
        Map<String, Object> merged = new LinkedHashMap<>(baseVars);
        if (deviceVars != null) {
            merged.putAll(deviceVars);
        }
        return merged;
    }

    /**
     * 判断事件风控是否已超过熔断阈值：failureCount / totalDevices >= circuitBreaker.failureRateThreshold。
     * <p>
     * 派发前拦截用：超限则不再向 RPA 投递新任务。{@code executeEvent} 入口调用拦截主派发入口；
     * 水位等绕过主入口的路径在事件触发器侧再做一次判定（{@code createAndDispatchTask} 兜底分支已删除，由上层
     * {@code EventExecutionService} 统一调用本方法）。
     *
     * @param event 事件（需携带 totalDevices）
     * @return true 表示已超过风控阈值，应停止派发
     */
    /**
     * 解析事件期望的总派单数（用于内容策略场景下的风控分母）。
     * <p>
     * 优先级：
     * <ol>
     *   <li>{@link DispatchEvent#getTopicContentQuantity()}（addEvent 按 density 公式写下的 JSON Map）</li>
     *   <li>实时按"density × periodMinutes × topicRatio / 100"重新计算（topicContentQuantity 缺失时）</li>
     *   <li>返回 0（让上层退化到 {@code event.totalDevices}）</li>
     * </ol>
     */
    private int resolveExpectedFireCount(DispatchEvent event) {
        if (event == null || event.getId() == null) return 0;
        // 1) topicContentQuantity JSON
        String json = event.getTopicContentQuantity();
        if (StrUtil.isNotBlank(json)) {
            try {
                cn.hutool.json.JSONObject obj = cn.hutool.json.JSONUtil.parseObj(json);
                int total = 0;
                boolean anyPositive = false;
                for (Object v : obj.values()) {
                    int n = 0;
                    if (v instanceof Number) n = ((Number) v).intValue();
                    else if (v != null) {
                        try { n = Integer.parseInt(v.toString()); } catch (NumberFormatException ignore) {}
                    }
                    if (n > 0) anyPositive = true;
                    total += n;
                }
                if (anyPositive) return total;
            } catch (Exception ex) {
                log.warn("解析 topicContentQuantity 失败, fallback 到实时计算, eventId={}", event.getId(), ex);
            }
        }
        // 2) 实时算：density × periodMinutes × topicRatio / 100
        try {
            List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DispatchTopic>()
                            .eq(DispatchTopic::getEventId, event.getId()));
            if (CollUtil.isEmpty(topics)) return 0;
            int density = 10;
            try {
                Object of = event.getTaskData() != null ? event.getTaskData().get("contentSchedule") : null;
                if (of instanceof Map) {
                    Object d = ((Map<String, Object>) of).get("interactionDensity");
                    if (d instanceof Number) density = ((Number) d).intValue();
                    else if (d != null) {
                        try { density = Integer.parseInt(d.toString()); } catch (NumberFormatException ignore) {}
                    }
                }
            } catch (Exception ignore) {}
            if (density <= 0) density = 10;
            int periodMinutes = 10;
            if (event.getStartTime() != null && event.getEndTime() != null) {
                long sec = java.time.Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
                if (sec > 0) periodMinutes = Math.max(1, (int) (sec / 60));
            }
            int total = 0;
            boolean anyPositive = false;
            for (DispatchTopic t : topics) {
                Integer ratio = t.getTopicRatio();
                if (ratio == null || ratio <= 0) continue;
                int q = (int) Math.floor((double) density * periodMinutes * ratio / 100.0);
                if (q > 0) anyPositive = true;
                total += q;
            }
            if (anyPositive) return total;
        } catch (Exception ex) {
            log.warn("实时计算期望派单数失败, eventId={}", event.getId(), ex);
        }
        return 0;
    }

    public boolean isRiskThresholdExceeded(DispatchEvent event) {
        if (event == null || event.getId() == null) {
            return false;
        }
        try {
            EventStrategy riskStrategy = eventStrategyRepository.getService().getOne(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY)
                            .orderByDesc(EventStrategy::getCreateTime)
                            .last("limit 1"));
            if (riskStrategy == null) {
                return false;
            }
            RiskConfig riskConfig = RiskConfig.fromMap(riskStrategy.getContent());
            riskConfig.applyDefaults();
            double threshold = RiskPolicy.resolveFailureRateThreshold(riskConfig);

            int failureCount = riskStrategy.getFailureCount() != null ? riskStrategy.getFailureCount() : 0;
            // ★ 内容策略事件下，每台设备会 fire 多次（density × topic 数量），failureCount 可能远超 totalDevices。
            //   原公式 failureCount / totalDevices 让 3 台设备 / 期望 9 次派单的事件在第 3 次失败时就达到 100% 触发熔断，
            //   与用户期望"全部派完才触发"不符。
            //   改为：内容策略用"期望总派单数"作分母（topic_content_quantity 各 topic 之和）；
            //   非内容策略保持原 totalDevices。
            int expectedTotal = resolveExpectedFireCount(event);
            int denominator = expectedTotal > 0 ? expectedTotal
                    : (event.getTotalDevices() != null ? event.getTotalDevices() : 0);
            if (denominator <= 0) {
                return false;
            }
            double failureRate = RiskPolicy.failureRate(failureCount, denominator);
            if (RiskPolicy.isRateAtOrAboveThreshold(failureCount, denominator, threshold)) {
                log.warn("风控阈值已超: eventId={}, fail={}/{}, rate={}%, threshold={}%, isContent={}",
                        event.getId(), failureCount, denominator,
                        String.format("%.1f", failureRate * 100),
                        String.format("%.1f", threshold * 100),
                        expectedTotal > 0);
                return true;
            }
            return false;
        } catch (Exception e) {
            log.error("风控阈值校验异常, eventId={}", event.getId(), e);
            return false;
        }
    }

    private RunJobBody buildRunJobBody(DispatchEvent event, DispatchProject project,
                                       String processId, String phone, String contentText,
                                       Map<String, Object> rpaVars) {
        RunJobBody body = new RunJobBody();

        String jobName = String.format("%s_%s_%d_%d",
                project.getAppName(), event.getEventName(), event.getId(), System.currentTimeMillis());
        body.setJob_name(jobName);
        body.setProcess_id(processId);
        body.setInterval(1);

        List<String> phones = new ArrayList<>();
        phones.add(phone);
        body.setPhones_run(phones);

//        if (StrUtil.isNotBlank(contentText)) {
//            body.addVar(var -> var.id("")
//                    .name("text")
//                    .value(contentText)
//                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
//        }

        // ★ 基础信息统一透传（不区分核心业务场景）：项目 ID/名称、事件 ID/名称。
        //   口碑维护等业务不再依赖 target_url / anchor_* 是否配置，项目与事件维度信息始终下发。
        Set<String> addedVarNames = new HashSet<>();
        addBaseInfoVars(body, project, event, addedVarNames);

        if (StrUtil.isNotBlank(project.getTargetUrl())) {
            addVarIfAbsent(body, addedVarNames, "target_url", project.getTargetUrl());
        }
        if (StrUtil.isNotBlank(project.getAnchorId())) {
            addVarIfAbsent(body, addedVarNames, "anchor_id", project.getAnchorId());
        }
        if (StrUtil.isNotBlank(project.getAnchorName())) {
            addVarIfAbsent(body, addedVarNames, "anchor_name", project.getAnchorName());
        }

        // 从调用方传入的RPA变量注入到body（与基础信息重名的 key 跳过，项目/事件维度值优先）
        if (rpaVars != null) {
            for (Map.Entry<String, Object> entry : rpaVars.entrySet()) {
                try {
                    if (entry.getValue() == null || addedVarNames.contains(entry.getKey())) {
                        continue;
                    }
                    String jsonValue;
                    if (entry.getValue() instanceof String || entry.getValue() instanceof Number) {
                        jsonValue = entry.getValue().toString();
                    } else {
                        jsonValue = objectMapper.writeValueAsString(entry.getValue());
                    }
                    body.addVar(var -> var.id("")
                            .name(entry.getKey())
                            .value(jsonValue)
                            .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
                    addedVarNames.add(entry.getKey());
                } catch (Exception e) {
                    log.error("RPA变量序列化失败, field={}, eventId={}", entry.getKey(), event.getId(), e);
                }
            }
        }

        return body;
    }

    /**
     * 追加基础信息变量（项目 / 事件维度），不区分核心业务场景。
     * <p>
     * 仅下发非空值；{@code event} 为 null 或事件 ID 为空（水位、线索转化、手动控制等无事件上下文）
     * 时只下发项目维度信息。
     */
    private void addBaseInfoVars(RunJobBody body, DispatchProject project, DispatchEvent event,
                                 Set<String> addedVarNames) {
        if (project != null) {
            addVarIfAbsent(body, addedVarNames, "project_id", project.getId());
            addVarIfAbsent(body, addedVarNames, "project_name", project.getProjectName());
        }
        if (event != null && event.getId() != null) {
            addVarIfAbsent(body, addedVarNames, "event_id", event.getId());
            addVarIfAbsent(body, addedVarNames, "event_name", event.getEventName());
        }
    }

    /**
     * 追加一个字符串型 RPA 变量：空值 / 重名直接跳过，避免同一 RunJobBody 出现同名变量。
     */
    private void addVarIfAbsent(RunJobBody body, Set<String> addedVarNames, String name, Object value) {
        if (body == null || StrUtil.isBlank(name) || value == null || addedVarNames.contains(name)) {
            return;
        }
        String text = String.valueOf(value);
        if (StrUtil.isBlank(text) || "null".equalsIgnoreCase(text)) {
            return;
        }
        body.addVar(var -> var.id("")
                .name(name)
                .value(text)
                .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        addedVarNames.add(name);
    }

    private DynamicForm resolveDynamicForm(DispatchEvent event) {
        if (StrUtil.isBlank(event.getProgramId())) {
            return DynamicForm.builder()
                    .programName("dispatch_" + event.getEventName())
                    .form(new ArrayList<>())
                    .build();
        }
        try {
            Long formId = Long.parseLong(event.getProgramId());
            DynamicForm form = dynamicFormService.getById(formId);
            if (form != null) return form;
        } catch (NumberFormatException e) {
            log.warn("programId格式异常, programId={}", event.getProgramId());
        }
        return DynamicForm.builder()
                .programName("dispatch_" + event.getEventName())
                .form(new ArrayList<>())
                .build();
    }

    private String extractContentText(DispatchEvent event, Map<String, Object> rpaVars) {

        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>()
                        .eq(DispatchTopic::getEventId, event.getId()));

        if (CollUtil.isNotEmpty(topics)) {
            int totalWeight = topics.stream()
                    .filter(t -> t.getWeight() != null)
                    .mapToInt(DispatchTopic::getWeight)
                    .sum();
            if (totalWeight == 0) totalWeight = topics.size() * 100;

            int roll = new Random().nextInt(totalWeight);
            int cumulative = 0;
            for (DispatchTopic topic : topics) {
                int w = topic.getWeight() != null ? topic.getWeight() : 100;
                cumulative += w;
                if (roll < cumulative) {
                    String contentText = StrUtil.isNotBlank(topic.getContent())
                            ? topic.getContent() : topic.getPresetTopicPoolContent();
                    if (StrUtil.isNotBlank(contentText)) {
                        rpaVars.put("dispatch_content", contentText);
                        List<String> pool = Arrays.asList(contentText.split("\n"));
                        return pool.get(new Random().nextInt(pool.size()));
                    }
                    return topic.getTopicName() != null ? topic.getTopicName() : event.getEventName();
                }
            }
        }

        List<EventStrategy> contentStrategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, event.getId())
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));

        if (CollUtil.isEmpty(contentStrategies)) {
            return event.getEventName();
        }

        Map<String, Object> content = contentStrategies.get(0).getContent();
        if (content == null) return event.getEventName();

        List<String> pool = extractContentPool(content);
        if (CollUtil.isNotEmpty(pool)) {
            return pool.get(new Random().nextInt(pool.size()));
        }

        return event.getEventName();
    }

    @SuppressWarnings("unchecked")
    private List<String> extractContentPool(Map<String, Object> content) {
        if (content.containsKey("topics") && content.get("topics") instanceof List) {
            List<Object> topics = (List<Object>) content.get("topics");
            if (CollUtil.isNotEmpty(topics)) {
                Map<String, Object> firstTopic = (Map<String, Object>) topics.get(0);
                if (firstTopic.containsKey("contentPool") && firstTopic.get("contentPool") instanceof List) {
                    return ((List<Object>) firstTopic.get("contentPool")).stream()
                            .map(Object::toString)
                            .collect(Collectors.toList());
                }
            }
        }

        if (content.containsKey("contentPool") && content.get("contentPool") instanceof List) {
            return ((List<Object>) content.get("contentPool")).stream()
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }

        return Collections.emptyList();
    }

    /**
     * 批量执行离场脚本(主要为水位离场)。300+ 设备时一次性 {@code jobTaskWriter.saveBatch} +
     * 单条 {@code .in()} UPDATE 池子 {@code operation_num +1},避免 per-device 串行往返。
     * <p>
     * 单设备短路:当 {@code deviceIds.size() == 1} 直接走现有 {@link #executeScript},保持单设备路径不变。
     * <p>
     * 三原则与 {@link cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService#allocateOnlyBatch} (commit 94476610) 对齐。
     *
     * @param triggerType WATER_LEVEL / EVENT,影响 {@code dispatchJobTask.triggerType}
     * @param event       可空 —— WATER_LEVEL 路径不绑具体事件时传 null;为 null 时 {@code dispatchJobTask.eventId} 留空,
     *                    title 用 {@code project.getProjectName() + "-离场"}。
     */
    public void executeScriptsBatch(DispatchProject project, DynamicForm dynamicForm,
                                    List<String> deviceIds, EventTypeEnum triggerType,
                                    DispatchEvent event) {
        if (CollUtil.isEmpty(deviceIds)) {
            return;
        }
        // 单设备短路 —— 走成熟的单设备路径,不重建
        if (deviceIds.size() == 1) {
            DispatchDevicePool single = dispatchDevicePoolRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .eq(DispatchDevicePool::getDeviceId, deviceIds.get(0)));
            if (single == null) {
                log.warn("离场批量(单设备短路):设备不在项目池中, deviceId={}, projectId={}", deviceIds.get(0), project.getId());
                return;
            }
            executeScript(project, single, dynamicForm, triggerType, event);
            return;
        }

        // 1) 一次性 list 池子构 Map
        Map<String, DispatchDevicePool> poolMap = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .in(DispatchDevicePool::getDeviceId, deviceIds)
                        .eq(DispatchDevicePool::getProjectId, project.getId()))
                .stream()
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId, p -> p, (a, b) -> a));

        // 2) 计算 title / programId —— 离场固定 title
        String title = EventTypeEnum.WATER_LEVEL.equals(triggerType)
                ? project.getProjectName() + "-离场"
                : (event != null ? event.getEventName() + "-离场" : project.getProjectName() + "-离场");
        String programId = String.valueOf(dynamicForm.getId());
        String processId = dynamicForm.getScriptId();
        Long eventId = event != null ? event.getId() : null;

        // 3) 收尾容器
        List<DispatchJobTask> newJobTasks = new ArrayList<>(deviceIds.size());
        List<String> sentDeviceIds = new ArrayList<>(deviceIds.size());

        // 4) per-device 循环:走共享原语 executeOne,permit 仍 per-call(保留 80 张 permit 的 back-pressure)
        for (String deviceId : deviceIds) {
            DispatchDevicePool pool = poolMap.get(deviceId);
            if (pool == null) {
                log.warn("离场批量:设备不在项目池中, deviceId={}, projectId={}", deviceId, project.getId());
                continue;
            }
            try {
                executeOne(project, pool, processId, title, triggerType, dynamicForm,
                        Collections.emptyMap(),     // 离场脚本无 deviceVars
                        title,                      // contentText 退化为 title（runJobBody 不消费此处的字符串）
                        eventId, null,
                        newJobTasks, sentDeviceIds);
            } catch (Exception e) {
                log.error("离场批量: 单设备失败, deviceId={}, eventId={}", deviceId, eventId, e);
            }
        }

        // 5) 批量收尾 —— 复用水位 executeOne 路径上的 finishDispatchBatch
        finishScriptsBatch(project, newJobTasks, sentDeviceIds);
    }

    /**
     * {@link #executeScriptsBatch} 的批量收尾:同 {@link #finishDispatchBatch} 形态但 eventId 跨空安全。
     * permit/send 失败的设备在 {@link #executeOne} 中已经 {@code remove},不残留孤儿行。
     * <p>
     * 包级可见：由 {@code ClueConvertDispatchJob}(线索转化)单设备派单路径复用。
     */
    public void finishScriptsBatch(DispatchProject project,
                                    List<DispatchJobTask> newJobTasks,
                                    List<String> sentDeviceIds) {
        // ★ P0 修复:不再调用 saveBatch —— executeOne 已 per-device save(详见该方法内 P0 注释)。
        //   旧实现依赖此处批量 INSERT,但 in-memory 派单会让失败任务行丢失
        //   (markDispatchFailedOnRpaError 因 id==null 跳过更新,send 失败时
        //    cleanupUnsentJobTask 从 newJobTasks 移除导致行从未入库)。
        //   此处仅剩"池子 operation_num +1"批量更新;DispatchJobTask 的入库由 executeOne 负责。
        if (!sentDeviceIds.isEmpty()) {
            dispatchDevicePoolRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchDevicePool>()
                            .in(DispatchDevicePool::getDeviceId, sentDeviceIds)
                            .eq(DispatchDevicePool::getProjectId, project.getId())
                            .setSql("operation_num = operation_num + 1"));
        }
    }

    public void executeScript(DispatchProject project, DispatchDevicePool pool, DynamicForm dynamicForm, EventTypeEnum triggerType, DispatchEvent event) {
        String deviceId = pool.getDeviceId();
        String deviceIp = pool.getDeviceIp();
        String phone = resolveRpaPhone(deviceId, deviceIp);
        String processId = dynamicForm.getScriptId();

        TaskDTO taskDTO = new TaskDTO();
        taskDTO.setAppId(project.getAppId());
        taskDTO.put("title", project.getProjectName() + "-离场");
        taskDTO.setProgramId(String.valueOf(dynamicForm.getId()));

        SystemTask systemTask = new SystemTask();
        if (EventTypeEnum.WATER_LEVEL.equals(triggerType)) {
            systemTask.setTitle(project.getProjectName() + "-离场");
        } else if (EventTypeEnum.EVENT.equals(triggerType) && ObjectUtil.isNotEmpty(event)) {
            systemTask.setTitle(event.getEventName() + "-离场");
        }
        systemTask.setAppId(String.valueOf(project.getAppId()));
        systemTask.setAppName(project.getAppName());
        systemTask.setDeviceId(deviceId);
        // 设备 IP 落库不再拼 ADB 端口;phone(带端口, 云机为执行 IP + 隧道端口)仍用于 RunJobBody / RPA 执行
        systemTask.setDeviceIp(deviceIp);
        systemTask.setProgramId(String.valueOf(dynamicForm.getId()));
        systemTask.setTaskType(dynamicForm.getProgramName());
        systemTask.setTaskTypeId(dynamicForm.getId());
        // 执行优先级：脚本优先级优先，项目优先级兜底，默认中级
        systemTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTask.setProjectId(project.getId());
        systemTask.setProjectName(project.getProjectName());
        if (ObjectUtil.isNotEmpty(event)) {
            systemTask.setEventId(event.getId());
        }
        // ★ 设备分组 + SystemTask + BE_EXECUTED SystemTaskLog 都在 SystemTaskDispatchWriter 里
        SystemTaskLog systemTaskLog = systemTaskWriter.saveDispatchTask(systemTask);

        DispatchJobTask dispatchJobTask = new DispatchJobTask();
        if (EventTypeEnum.WATER_LEVEL.equals(triggerType)) {
            dispatchJobTask.setTaskName(project.getProjectName() + "-离场");
        } else if (EventTypeEnum.EVENT.equals(triggerType) && ObjectUtil.isNotEmpty(event)) {
            dispatchJobTask.setTaskName(event.getEventName() + "-离场");
        }
        dispatchJobTask.setProjectId(project.getId());
        if (ObjectUtil.isNotEmpty(event)) {
            dispatchJobTask.setEventId(event.getId());
        }
        dispatchJobTask.setDeviceId(Long.valueOf(deviceId));
        dispatchJobTask.setDeviceIp(deviceIp);
        dispatchJobTask.setTriggerTime(LocalDateTime.now());
        dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        dispatchJobTask.setTriggerType(triggerType != null ? triggerType : EventTypeEnum.WATER_LEVEL);
        // ★ 任务类型 id（单设备离场 LC：EVENT 离场 / 自然衰减离场 / 线性离场 / 水位离场单设备高斯延迟）
        //   dynamicForm 入参可用；缺失时留 NULL（与历史任务一致）。
        if (dynamicForm != null && dynamicForm.getId() != null) {
            dispatchJobTask.setProgramId(String.valueOf(dynamicForm.getId()));
            dispatchJobTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
            if (dynamicForm.getProgramCategory() != null) {
                dispatchJobTask.setProgramCategory(dynamicForm.getProgramCategory());
            }
        }
        jobTaskWriter.save(dispatchJobTask);

        dispatchDevicePoolRepository.getService().update(
                new LambdaUpdateWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .setSql("operation_num = operation_num + 1"));

        RunJobBody runJobBody = new RunJobBody();
        String jobName = project.getProjectName() + "-离场";
        runJobBody.setJob_name(jobName);
        runJobBody.setProcess_id(processId);
        runJobBody.setInterval(1);
        List<String> phones = new ArrayList<>();
        phones.add(phone);
        runJobBody.setPhones_run(phones);

        // ★ 基础信息统一透传（项目/事件维度，不区分核心业务场景）
        Set<String> addedVarNames = new HashSet<>();
        addBaseInfoVars(runJobBody, project, event, addedVarNames);
        addVarIfAbsent(runJobBody, addedVarNames, "accountId", pool.getAccountId());

        if (!tryAcquireDispatchPermit()) {
            // 离场限流失败：删除 task，离场幂等集合（Caffeine）也会自然过期，不释放设备（离场设备本来就 ACTIVE）
            // 模式与 6c454aa7 一致。
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("派发限流permit获取失败, 跳过本次离场: eventId={}, deviceId={}", event != null ? event.getId() : null, deviceId);
            return;
        }
        boolean sent = false;
        try {
            systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, null, systemTaskLog, dispatchJobTask);
            sent = true;
        } finally {
            dispatchPermits.release();
        }
        // 扩 6c454aa7 清理模式：sendTaskMessage 抛异常时也要清掉入参行。
        if (!sent) {
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("离场投任务消息失败, 删除入参行避免孤儿: eventId={}, deviceId={}", event != null ? event.getId() : null, deviceId);
            return;
        }

        log.info("离场脚本已投递, deviceId={}, taskId={}, processId={}", deviceId, systemTask.getId(), processId);
    }

    /**
     * 执行入场脚本（RC）：项目开始时让设备进入直播间
     */
    public void executeEntryScript(DispatchProject project, DispatchDevicePool pool, DynamicForm dynamicForm) {
        String deviceId = pool.getDeviceId();
        String deviceIp = pool.getDeviceIp();
        String phone = resolveRpaPhone(deviceId, deviceIp);
        String processId = dynamicForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("入场脚本: RPA流程ID为空, formId={}", dynamicForm.getId());
            return;
        }
        String entryTitle = project.getProjectName() + "入场";

        TaskDTO taskDTO = new TaskDTO();
        taskDTO.setAppId(project.getAppId());
        taskDTO.put("title", entryTitle);
        taskDTO.setProgramId(String.valueOf(dynamicForm.getId()));

        SystemTask systemTask = new SystemTask();
        systemTask.setTitle(entryTitle);
        systemTask.setAppId(String.valueOf(project.getAppId()));
        systemTask.setAppName(project.getAppName());
        systemTask.setDeviceId(deviceId);
        // 设备 IP 落库不再拼 ADB 端口;phone(带端口, 云机为执行 IP + 隧道端口)仍用于 RunJobBody / RPA 执行
        systemTask.setDeviceIp(deviceIp);
        systemTask.setProgramId(String.valueOf(dynamicForm.getId()));
        systemTask.setTaskType(dynamicForm.getProgramName());
        systemTask.setTaskTypeId(dynamicForm.getId());
        // 执行优先级：脚本优先级优先，项目优先级兜底，默认中级
        systemTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTask.setProjectId(project.getId());
        systemTask.setProjectName(project.getProjectName());
        // ★ 设备分组 + SystemTask + BE_EXECUTED SystemTaskLog 都在 SystemTaskDispatchWriter 里
        SystemTaskLog systemTaskLog = systemTaskWriter.saveDispatchTask(systemTask);

        DispatchJobTask dispatchJobTask = new DispatchJobTask();
        dispatchJobTask.setTaskName(entryTitle);
        dispatchJobTask.setProjectId(project.getId());
        dispatchJobTask.setDeviceId(Long.valueOf(deviceId));
        dispatchJobTask.setDeviceIp(deviceIp);
        dispatchJobTask.setTriggerTime(LocalDateTime.now());
        dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        dispatchJobTask.setTriggerType(EventTypeEnum.EVENT);
        // ★ 任务类型 id（RC 入场 / 直播间入场补人）：dynamicForm 入参可用
        if (dynamicForm != null && dynamicForm.getId() != null) {
            dispatchJobTask.setProgramId(String.valueOf(dynamicForm.getId()));
            dispatchJobTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
            if (dynamicForm.getProgramCategory() != null) {
                dispatchJobTask.setProgramCategory(dynamicForm.getProgramCategory());
            }
        }
        jobTaskWriter.save(dispatchJobTask);

        dispatchDevicePoolRepository.getService().update(
                new LambdaUpdateWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .setSql("operation_num = operation_num + 1"));

        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name(entryTitle);
        runJobBody.setProcess_id(processId);
        runJobBody.setInterval(1);
        List<String> phones = new ArrayList<>();
        phones.add(phone);
        runJobBody.setPhones_run(phones);

        // ★ 基础信息统一透传（入场脚本无事件上下文，只下发项目维度）
        Set<String> addedVarNames = new HashSet<>();
        addBaseInfoVars(runJobBody, project, null, addedVarNames);
        addVarIfAbsent(runJobBody, addedVarNames, "accountId", pool.getAccountId());

        if (StrUtil.isNotBlank(project.getTargetUrl())) {
            runJobBody.addVar(var -> var.id("")
                    .name("target_url")
                    .value(project.getTargetUrl())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }
        if (StrUtil.isNotBlank(project.getAnchorId())) {
            runJobBody.addVar(var -> var.id("")
                    .name("anchor_id")
                    .value(project.getAnchorId())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }
        if (StrUtil.isNotBlank(project.getAnchorName())) {
            runJobBody.addVar(var -> var.id("")
                    .name("anchor_name")
                    .value(project.getAnchorName())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }

        if (!tryAcquireDispatchPermit()) {
            // 入场限流失败：删除 task，避免永久 IN_EXECUTION 孤儿
            // 模式与 6c454aa7 一致。
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("派发限流permit获取失败, 跳过本次入场: projectId={}, deviceId={}", project.getId(), deviceId);
            return;
        }
        boolean sent = false;
        try {
            systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, null, systemTaskLog, dispatchJobTask);
            sent = true;
        } finally {
            dispatchPermits.release();
        }
        // 扩 6c454aa7 清理模式：sendTaskMessage 抛异常时也要清掉入参行。
        if (!sent) {
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("入场投任务消息失败, 删除入参行避免孤儿: projectId={}, deviceId={}", project.getId(), deviceId);
            return;
        }

        log.info("入场脚本已投递, deviceId={}, taskId={}, processId={}", deviceId, systemTask.getId(), processId);
    }

    /**
     * 水位入场脚本执行（无事件,项目级直接触发）。
     * <p>
     * 与 {@link #executeEntryScript} 形态一致,但关键差异:
     * <ul>
     *     <li>{@code taskName} = {@code projectName + "水位"}（区别于入场"入场"）</li>
     *     <li>{@code triggerType} = {@link EventTypeEnum#WATER_LEVEL}</li>
     *     <li>{@code DispatchJobTask.eventId} = {@code null}（水位是项目级,不依赖任何事件）</li>
     *     <li>RPA 变量额外带 {@code entry_mode}（透传自 {@link EntryModeEnum}），
     *         让 SW 入场脚本能按进入模式分支</li>
     * </ul>
     * <p>
     * 适用调用方:水位未达阈值、{@link cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelTaskManager}
     * 直接补设备入场,无需经过 {@link cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService}
     * 的事件-based 派单链路。
     */
    public void executeWaterLevelEntryScript(DispatchProject project, DispatchDevicePool pool,
                                             DynamicForm dynamicForm, EntryModeEnum entryMode) {
        String deviceId = pool.getDeviceId();
        String deviceIp = pool.getDeviceIp();
        String phone = resolveRpaPhone(deviceId, deviceIp);
        String processId = dynamicForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("水位入场脚本: RPA流程ID为空, formId={}", dynamicForm.getId());
            return;
        }
        EntryModeEnum resolvedEntryMode = entryMode != null ? entryMode : EntryModeEnum.SMART_MIXED;
        String waterTitle = project.getProjectName() + "水位";

        TaskDTO taskDTO = new TaskDTO();
        taskDTO.setAppId(project.getAppId());
        taskDTO.put("title", waterTitle);
        taskDTO.setProgramId(String.valueOf(dynamicForm.getId()));

        SystemTask systemTask = new SystemTask();
        systemTask.setTitle(waterTitle);
        systemTask.setAppId(String.valueOf(project.getAppId()));
        systemTask.setAppName(project.getAppName());
        systemTask.setDeviceId(deviceId);
        // 设备 IP 落库不再拼 ADB 端口;phone(带端口, 云机为执行 IP + 隧道端口)仍用于 RunJobBody / RPA 执行
        systemTask.setDeviceIp(deviceIp);
        systemTask.setProgramId(String.valueOf(dynamicForm.getId()));
        systemTask.setTaskType(dynamicForm.getProgramName());
        systemTask.setTaskTypeId(dynamicForm.getId());
        // 执行优先级：脚本优先级优先，项目优先级兜底，默认中级
        systemTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTask.setProjectId(project.getId());
        systemTask.setProjectName(project.getProjectName());
        // ★ eventId 留 null:水位无真实事件, listener 端 signalIfEventAllDone 会因 eventId=null early return,
        //   不会触发"事件完成"误判。
        // ★ 设备分组 + SystemTask + BE_EXECUTED SystemTaskLog 都在 SystemTaskDispatchWriter 里
        SystemTaskLog systemTaskLog = systemTaskWriter.saveDispatchTask(systemTask);

        DispatchJobTask dispatchJobTask = new DispatchJobTask();
        dispatchJobTask.setTaskName(waterTitle);
        dispatchJobTask.setProjectId(project.getId());
        // ★ eventId 显式为 null:水位是项目级任务,不挂任何事件
        dispatchJobTask.setDeviceId(Long.valueOf(deviceId));
        dispatchJobTask.setDeviceIp(deviceIp);
        dispatchJobTask.setTriggerTime(LocalDateTime.now());
        dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        dispatchJobTask.setTriggerType(EventTypeEnum.WATER_LEVEL);
        // ★ 任务类型 id（水位入场 SW：项目级水位补人）：dynamicForm 入参可用
        if (dynamicForm != null && dynamicForm.getId() != null) {
            dispatchJobTask.setProgramId(String.valueOf(dynamicForm.getId()));
            dispatchJobTask.setPriority(ScriptPriorityEnum.resolve(dynamicForm.getPriority(), project.getPriority()));
            if (dynamicForm.getProgramCategory() != null) {
                dispatchJobTask.setProgramCategory(dynamicForm.getProgramCategory());
            }
        }
        jobTaskWriter.save(dispatchJobTask);

        dispatchDevicePoolRepository.getService().update(
                new LambdaUpdateWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .setSql("operation_num = operation_num + 1"));

        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name(waterTitle);
        runJobBody.setProcess_id(processId);
        runJobBody.setInterval(1);
        List<String> phones = new ArrayList<>();
        phones.add(phone);
        runJobBody.setPhones_run(phones);

        // ★ 基础信息统一透传（水位脚本无事件上下文，只下发项目维度）
        Set<String> addedVarNames = new HashSet<>();
        addBaseInfoVars(runJobBody, project, null, addedVarNames);
        addVarIfAbsent(runJobBody, addedVarNames, "accountId", pool.getAccountId());

        // 透传进入模式 → SW 入场脚本按此分支
        runJobBody.addVar(var -> var.id("")
                .name("entry_mode")
                .value(resolvedEntryMode.name())
                .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        if (StrUtil.isNotBlank(project.getTargetUrl())) {
            runJobBody.addVar(var -> var.id("")
                    .name("target_url")
                    .value(project.getTargetUrl())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }
        if (StrUtil.isNotBlank(project.getAnchorId())) {
            runJobBody.addVar(var -> var.id("")
                    .name("anchor_id")
                    .value(project.getAnchorId())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }
        if (StrUtil.isNotBlank(project.getAnchorName())) {
            runJobBody.addVar(var -> var.id("")
                    .name("anchor_name")
                    .value(project.getAnchorName())
                    .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
        }

        if (!tryAcquireDispatchPermit()) {
            // 入场限流失败：删除 task，避免永久 IN_EXECUTION 孤儿
            // 模式与 6c454aa7 一致。
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("水位入场派发限流permit获取失败, 跳过本次水位入场: projectId={}, deviceId={}",
                    project.getId(), deviceId);
            return;
        }
        boolean sent = false;
        try {
            systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, null, systemTaskLog, dispatchJobTask);
            sent = true;
        } finally {
            dispatchPermits.release();
        }
        // 扩 6c454aa7 清理模式：sendTaskMessage 抛异常时也要清掉入参行。
        if (!sent) {
            jobTaskWriter.removeById(dispatchJobTask.getId());
            log.warn("水位入场投任务消息失败, 删除入参行避免孤儿: projectId={}, deviceId={}",
                    project.getId(), deviceId);
            return;
        }

        log.info("水位入场脚本已投递, projectId={}, deviceId={}, taskId={}, entryMode={}",
                project.getId(), deviceId, systemTask.getId(), resolvedEntryMode);
    }

    /**
     * 从 rpaVars / deviceVars 中取出 {@code like_count} 写入临时 Redis 缓存。
     * <p>
     * 调用方：
     * <ul>
     *     <li>{@link #executeContentFirePlan}（霸屏节奏派单，rpaVars 由 event.taskData + extraVars + resolveVariableParams 组装）</li>
     *     <li>{@link #executeOne}（事件主派发 / 离场路径，deviceVars 来自 readRpaVars 已经随机化）</li>
     * </ul>
     * <p>
     * 离场 / 入场 / 水位入场脚本（{@code executeScript / executeEntryScript / executeWaterLevelEntryScript}）
     * 没有 rpaVars/deviceVars，不参与 like_count 累计（统计表对它们自然不入库）。
     * <p>
     * 失败仅 warn，不抛异常 —— 与派单主链路解耦。
     */
    private void cacheLikeCountFromVars(Map<String, Object> vars, SystemTaskLog systemTaskLog) {
        if (vars == null || vars.isEmpty() || systemTaskLog == null || systemTaskLog.getId() == null) {
            return;
        }
        Object likeCountRaw = vars.get("like_count");
        if (likeCountRaw == null) {
            return;
        }
        long likeCount;
        try {
            // resolveVariableParams 把数字按 precision 格式化为字符串，这里兼容数字与字符串
            likeCount = Long.parseLong(String.valueOf(likeCountRaw));
        } catch (NumberFormatException nfe) {
            log.warn("派单点赞数解析失败, systemTaskLogId={}, raw={}",
                    systemTaskLog.getId(), likeCountRaw);
            return;
        }
        if (likeCount <= 0L) {
            return;
        }
        dispatchJobTaskInteractionService.cacheLikeCount(systemTaskLog.getId(), likeCount);
    }
}
