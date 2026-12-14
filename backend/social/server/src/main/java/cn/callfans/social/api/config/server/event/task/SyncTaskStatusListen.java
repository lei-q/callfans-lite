package cn.callfans.social.api.config.server.event.task;

import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notify.NotifyFacade;
import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IDispatchJobTaskInteractionService;
import cn.callfans.social.api.config.api.service.lark.LarkBotService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceCompletionRegistry;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.EventFinalStatusPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy;
import cn.hutool.core.collection.CollUtil;
import java.util.Collections;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class SyncTaskStatusListen {

    // ===== 方案 D：终态由 RPA 回调 / TaskServiceJob（20min）/ TimeoutGuardJob（5h）推进，
    //       本类不再 while+sleep 轮询，原轮询间隔/超时上限常量已移除 =====

    // ===== RPA 状态优先级（聚合子任务用）：数值越大越优先，糟糕终态要盖过成功态 =====
    private static final int STATE_PRIORITY_FAILED = 60;
    private static final int STATE_PRIORITY_TIMEOUT = 50;
    private static final int STATE_PRIORITY_CANCELED = 40;
    private static final int STATE_PRIORITY_SUCCESSFUL = 30;
    private static final int STATE_PRIORITY_WAITING = 20;
    private static final int STATE_PRIORITY_RUNNING = 10;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private SystemTaskRepository taskRepository;

    @Resource
    private ApplicationRepository applicationRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private LarkBotService larkBotService;

    @Resource
    private org.springframework.beans.factory.ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;

    @Resource
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository> taskScheduleRepositoryProvider;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 评论派单记录状态写入门面 —— 熔断场景（事件级 PAUSED / FAILED）下批量刷 SEND/SENT 记录。
     * <p>
     * 任务级终态同步仍由本类的 {@code DispatchCommentRecordStateService#syncTaskTerminal} 处理；本 bean 只负责
     * "事件级批量终态"——熔断改写事件状态时同步刷新该事件下所有 SEND/SENT 记录。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DispatchCommentRecordStateService dispatchCommentRecordStateService;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志。本类所有 DispatchJobTask 的写操作都必须走它，
     * 不要直接用 dispatchJobTaskRepository 写。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DispatchJobTaskWriter jobTaskWriter;

    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Resource
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @Resource
    private DeviceCompletionRegistry deviceCompletionRegistry;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private EventExecutionService eventExecutionService;

    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DeviceDisableCacheService deviceDisableCacheService;

    @Resource
    private DeviceStatusService deviceStatusService;

    /** R19：RC 入场成功设备的保留标记（事件选设备 / 水位离场排除）。 */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.RcReservedDeviceRegistry rcReservedDeviceRegistry;

    /**
     * 内容策略节奏服务 —— 仅在 PL 评论任务（programCategory=PL）终态时调用其
     * {@link cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService#tryMaintainEventFinalStatus}，
     * 主动维护事件最终状态。这是 SyncTaskStatusListen.signalIfEventAllDone 的兜底：
     * signalIfEventAllDone 依赖 {@code expectedTotal = resolveExpectedTaskCount} 判断，
     * 而 PL 任务实际派发量由 {@code event.topicContentQuantity} JSON 决定，
     * 两者不一致或仍有 LC 离场任务在跑时事件状态可能停在 STARTED，
     * 故每个 PL 任务到达终态都重试一次事件状态收敛。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService contentScheduleService;

    /**
     * JobTask 维度 点赞数 + 评论数 累计统计 —— 任务终态时累加 / 清理。
     * <p>
     * SUCCESS 时读临时 cache 的 like_count → DB UPSERT → 同步写运行时 Hash 计数器；
     * FAIL/CANCEL/TIMEOUT 时仅清 cache，不累加。
     */
    @Resource
    private IDispatchJobTaskInteractionService dispatchJobTaskInteractionService;

    /**
     * 通知门面 —— 任务终态时定向推送任务创建人。
     * <p>
     * social/server pom 已依赖 mobile/server，可直接注入。
     * 通知场景：{@link NotifyScene#TASK_COMPLETED}/{@link NotifyScene#TASK_FAILED}/
     * {@link NotifyScene#TASK_CANCELED}/{@link NotifyScene#TASK_TIMEOUT}。
     * 通知对象：{@link TaskStatusEventSource#getUserId()}（事件发布时由 systemTaskLog.creator_id 填入）。
     */
    @Resource
    private NotifyFacade notifyFacade;

    @Resource
    private cn.callfans.social.api.config.server.job.BoardQueueService boardQueueService;

//    @Resource
//    private SendMessageProducer sendMessageProducer;

    @Value("${callfans.rpa.logUrl}")
    private String rpaLogUrl;

    @Value("${message.send_app:DEFAULT}")
    private MessageChannelEnum sendApp;

    @SneakyThrows
    @Async("listenEventThreadPool")
    @EventListener
    public void listenSyncPostTaskStatusEvent(LoopTaskStatusEvent event) {
        log.info("同步任务状态事件：{}", JSONUtil.toJsonStr(event));
        TaskStatusEventSource source = (TaskStatusEventSource) event.getSource();
        SystemTask systemTask = source.getSystemTask();
        SystemTaskLog systemTaskLog = source.getSystemTaskLog();
        Long userId = source.getUserId();
        // RPA 主动回调携带的任务结束时间（秒级），非回调场景为 null
        Long callbackEndTime = source.getEndTime();
        // ★ 方案 D：RPA 回调携带的终态 state（非回调场景为 null）
        String callbackState = source.getCallbackState();

        // ★ 方案 D：只处理带终态 state 的事件（RPA 回调 / TimeoutGuardJob 兜底）。
        //   callbackState 为 null 或非终态的事件直接忽略——终态推进由以下两条链路保障，
        //   不再 while+sleep 阻塞 listenEventThreadPool 线程：
        //   ① RPA 回调 → MobileController 发带终态 state 的事件（<1s，正常路径）
        //   ② TimeoutGuardJob 扫描 task:timeout:guard 到期任务（5h 最终强制 FAIL）
        if (callbackState == null || !isFinalState(callbackState)) {
            log.warn("非终态事件已忽略, 不进入轮询, rpaJobId={}, callbackState={}, " +
                            "终态将由 RPA 回调/TimeoutGuardJob 推进",
                    systemTaskLog.getRpaJobId(), callbackState);
            return;
        }

        log.info("方案D: 回调已带终态, 跳过轮询, rpaJobId={}, callbackState={}",
                systemTaskLog.getRpaJobId(), callbackState);
        String mainState = callbackState;
        // 子任务查一次（非阻塞），无结果则沿用主任务 state
        SubTaskResult subTaskResult = querySubTaskOnce(systemTaskLog.getRpaJobId(), mainState);

        String finalState = subTaskResult.aggregatedState;
        List<GetTasksVo.RpaTask> subTaskList = subTaskResult.subTaskList;

        log.info("查询事件执行结果：主任务 state={}, 子任务聚合 state={}", mainState, finalState);

        // 清理一级缓存 + 排队设备缓存
        clearLevel1Cache(systemTaskLog);

        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            return;
        }

        // 选代表子任务（填充 startTime/finishTime/phoneIp 等字段）
        // ★ 修复：子任务列表为空（RPA getTasks 返回空/异常）时，rpaTask 置 null，
        //   仍按回调终态推进任务状态，避免任务永久卡在 IN_EXECUTION。
        //   回调已明确告知终态（callbackState），子任务详情缺失不应阻断状态机推进。
        GetTasksVo.RpaTask rpaTask = null;
        if (CollUtil.isNotEmpty(subTaskList)) {
            rpaTask = selectRepresentativeTask(subTaskList, finalState);
            log.info("rpa 子任务详情：聚合 state={}, 代表子任务 state={}, id={}, 子任务总数={}",
                    finalState, rpaTask.getState(), rpaTask.getId(), subTaskList.size());
        } else {
            log.warn("子任务列表为空, 按回调终态推进任务状态, rpaJobId={}, callbackState={}, finalState={}",
                    systemTaskLog.getRpaJobId(), mainState, finalState);
        }

        ApplicationManagement applicationManagement = applicationRepository.getById(systemTask.getAppId());
        Account account = resolveAccount(applicationManagement, systemTaskLog.getDeviceIp());
        // 子任务为空时跳过执行时间填充（无 rpaTask 数据可用），终态状态仍由 checkStatus 推进
        if (rpaTask != null) {
            fillExecutionTimeIfValid(systemTask, systemTaskLog, rpaTask, account, callbackEndTime);
        }

        // 以子任务聚合状态为最终显示状态
        checkStatus(finalState, rpaTask, systemTask, userId, systemTaskLog, account, applicationManagement);

        // 任务终态通知（任务创建人定向推送，跨终端触达）
        sendTaskCompletedNotify(finalState, systemTask, systemTaskLog, userId);
    }

    /**
     * 任务终态通知：按 finalState 映射到 {@link NotifyScene}，定向推送给任务创建人。
     * <p>
     * 设计要点：
     * <ul>
     *   <li>通知对象取 {@code userId}（事件源 {@link TaskStatusEventSource#getUserId()} 已填好，
     *       等价于 SystemTaskLog.creator_id，不回查 DB）；</li>
     *   <li>通知粒度按 SystemTaskLog（一次事件 → 一条通知），与现有安装/卸载按 InstallRecord 维度发通知保持一致；</li>
     *   <li>异常吞掉不上抛，避免影响主业务（{@link NotifyFacade#notify} 内部已 catch，本方法再 catch 一层兜底）；</li>
     *   <li>未识别的 finalState 跳过通知（与现有 mapRpaStateToEnum 行为一致）。</li>
     * </ul>
     *
     * @param finalState    RPA 子任务聚合状态（{@link RunProcessVo.State}）
     * @param systemTask    任务实体
     * @param systemTaskLog 任务日志实体
     * @param userId        任务创建人 ID（来自事件源）
     */
    private void sendTaskCompletedNotify(String finalState, SystemTask systemTask,
                                          SystemTaskLog systemTaskLog, Long userId) {
        // 兜底：事件源未传 userId 时，从 systemTaskLog.creatorId（任务创建人）取
        if (userId == null && systemTaskLog != null && StrUtil.isNotBlank(systemTaskLog.getCreatorId())) {
            try {
                userId = Long.valueOf(systemTaskLog.getCreatorId());
            } catch (NumberFormatException ignored) {
                // creatorId 非数字，保持 null
            }
        }
        if (userId == null) {
            log.debug("task 终态通知跳过：userId 为空（事件源未传且 taskLog.creatorId 也为空）, taskId={}", systemTask.getId());
            return;
        }
        NotifyScene scene = mapStateToScene(finalState);
        if (scene == null) {
            log.debug("task 终态通知跳过：未识别 finalState={}, taskId={}", finalState, systemTask.getId());
            return;
        }
        // 通知中心 N3 先落库+推送，不能被旧 SystemNotify 落库异常阻断
        try {
            reportNoticeCenterTaskState(finalState, systemTask, systemTaskLog, userId);
        } catch (Exception e) {
            log.error("通知中心终态上报异常, taskId={}, userId={}, finalState={}",
                    systemTask.getId(), userId, finalState, e);
        }
        try {
            String taskTitle = StrUtil.isNotBlank(systemTask.getTitle())
                    ? systemTask.getTitle() : systemTask.getAppName();
            String content = String.format("%s-%s", taskTitle, finalState);
            String deviceIp = systemTaskLog.getDeviceIp();
            // 标题带设备IP，前端一眼定位是哪台设备的发帖任务
            String title = "任务执行-" + (StrUtil.isNotBlank(deviceIp) ? deviceIp : systemTask.getId());
            // 简介带任务名 + 结果
            String desc = String.format("任务：%s %s", taskTitle, scene.getResultText());
            Map<String, Object> payload = new HashMap<>();
            payload.put("taskId", systemTask.getId());
            payload.put("taskName", systemTask.getTitle());
            payload.put("appName", systemTask.getAppName());
            payload.put("appId", systemTask.getAppId());
            payload.put("projectId", systemTask.getProjectId());
            payload.put("deviceIp", deviceIp);
            payload.put("deviceAliases", systemTaskLog.getDeviceAliases());
            payload.put("finalState", finalState);
            payload.put("async", true);
            notifyFacade.notify(scene, userId.toString(), title, desc, content, payload);
        } catch (Exception e) {
            log.error("旧 SystemNotify 终态通知发送异常, taskId={}, userId={}, finalState={}",
                    systemTask.getId(), userId, finalState, e);
        }
    }

    /**
     * S3 N3 打样：任务失败进入通知中心，成功时按同一聚合键 resolve。
     * 目前与既有 SystemNotify 并存，旧铃铛下线后只保留通知中心。
     */
    private void reportNoticeCenterTaskState(String finalState, SystemTask systemTask,
                                             SystemTaskLog systemTaskLog, Long userId) {
        try {
            boolean failed = RunProcessVo.State.FAILED.equals(finalState);
            boolean success = RunProcessVo.State.SUCCESSFUL.equals(finalState);
            if (!failed && !success) return;

            // 网络类失败归因到 N2，避免误报成 N3
            if (failed && isNetworkFailure(systemTaskLog)) {
                reportTaskNetworkFailure(systemTask, systemTaskLog, userId);
                return;
            }
            if (success) {
                resolveTaskNetworkFailure(systemTaskLog);
            }
            // 登录态失效归因到 N1，避免再产生一条 N3 任务失败
            if (failed && isLoginFailure(systemTaskLog) && systemTaskLog.getAccId() != null) {
                reportAccountLogout(systemTask, systemTaskLog, userId);
                return;
            }
            if (success && systemTaskLog.getAccId() != null) {
                reportAccountRecovered(systemTaskLog, userId);
            }

            reportN3(finalState, systemTask, systemTaskLog, userId);
        } catch (Exception e) {
            log.warn("通知中心 N3 上报失败, taskId={}, finalState={}", systemTask.getId(), finalState, e);
        }
    }

    /** 从已持久化的失败记录补发 N3，避免重放任务状态变更和旧消息。 */
    public void backfillFailedTaskNotice(SystemTask task, SystemTaskLog taskLog, Long userId) {
        if (isNetworkFailure(taskLog) || (taskLog.getAccId() != null && isLoginFailure(taskLog))) {
            return;
        }
        reportN3(RunProcessVo.State.FAILED, task, taskLog, userId);
    }

    private void reportN3(String state, SystemTask task, SystemTaskLog taskLog, Long userId) {
        boolean failed = RunProcessVo.State.FAILED.equals(state);
        NoticeReportParam param = new NoticeReportParam();
        param.setEventId("task-notice-" + taskLog.getId() + "-" + taskRunKey(taskLog) + "-" + state);
        param.setNoticeType("N3");
        param.setPhase(failed ? "open" : "resolve");
        param.setStage(3);
        param.setLevel("AMBER");
        param.setTitle(failed ? "任务执行失败" : "任务执行成功");
        param.setImpactText(failed ? "任务：" + StrUtil.blankToDefault(task.getTitle(), task.getAppName()) : null);
        param.setActionText(failed ? "查看失败任务" : null);
        param.setBizType("task");
        param.setBizId(String.valueOf(task.getId()));
        if (taskLog.getAccId() != null) {
            LocalDate day = failed && taskLog.getEndTime() != null
                    ? taskLog.getEndTime().toLocalDate() : LocalDate.now();
            param.setAggregationKey("N3:account:" + taskLog.getAccId()
                    + ":script:" + StrUtil.blankToDefault(task.getProgramId(), "0") + ":" + day);
        } else {
            param.setAggregationKey("N3:task:" + task.getId());
        }
        param.setReasonCode("TASK_ERROR");
        param.setBizLink("/Task");
        if (userId != null) {
            param.setTargetUserIds(List.of(userId.toString()));
        }
        param.setBadge(failed);
        Map<String, Object> filter = new HashMap<>();
        filter.put("taskStatus", failed ? "FAIL" : "SUCCESS");
        filter.put("taskName", task.getTitle());
        param.setFilterPayload(filter);
        noticeCenterServiceProvider.getObject().report(param);
    }

    /** 账号重新登录并成功执行任务后，关闭对应 N1。 */
    private void resolveN1Account(String accId, Long userId) {
        try {
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n1-account-recovered-" + accId + "-" + userId);
            param.setNoticeType("N1");
            param.setPhase("resolve");
            param.setAggregationKey("N1:account:" + accId);
            param.setBizType("account");
            param.setBizId(accId);
            param.setTargetUserIds(List.of(userId.toString()));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("N1 账号级 resolve 失败, accId={}", accId, e);
        }
    }

    private void reportAccountRecovered(SystemTaskLog systemTaskLog, Long userId) {
        try {
            resolveN1Account(String.valueOf(systemTaskLog.getAccId()), userId);
            Account account = systemTaskLog.getAccId() == null ? null
                    : accountRepository.getById(systemTaskLog.getAccId());
            String deviceId = account == null ? null : account.getDeviceId();
            if (StrUtil.isNotBlank(deviceId) && !"-".equals(deviceId)) {
                String setKey = "notice:n1:device:" + deviceId + ":accounts";
                redisTemplate.opsForSet().remove(setKey, String.valueOf(systemTaskLog.getAccId()));
                redisTemplate.opsForSet().remove(setKey + ":user:" + userId, String.valueOf(systemTaskLog.getAccId()));
                Long size = redisTemplate.opsForSet().size(setKey);
                if (size != null) {
                    NoticeReportParam deviceResolve = new NoticeReportParam();
                    deviceResolve.setEventId("n1-device-recovered-" + systemTaskLog.getId() + "-" + deviceId);
                    deviceResolve.setNoticeType("N1");
                    deviceResolve.setPhase("resolve");
                    deviceResolve.setAggregationKey("N1:device:" + deviceId);
                    deviceResolve.setBizType(size < 2 ? "device" : "account");
                    deviceResolve.setBizId(size < 2 ? deviceId : String.valueOf(systemTaskLog.getAccId()));
                    deviceResolve.setTargetUserIds(List.of(userId.toString()));
                    noticeCenterServiceProvider.getObject().report(deviceResolve);
                }
            }
        } catch (Exception e) {
            log.warn("通知中心 N1 恢复失败, accId={}", systemTaskLog.getAccId(), e);
        }
    }

    /**
     * 暂停账号后续计划：只处理未来时间且当前启用（is_active=0）的日程。
     * 用户重新登录后可在计划页重新启用，不在通知服务里做不可逆操作。
     */
    private long pauseFutureSchedules(Long accountId) {
        if (accountId == null) return 0;
        try {
            LambdaQueryWrapper<cn.callfans.social.api.config.api.entities.SystemTaskSchedule> query =
                    Wrappers.<cn.callfans.social.api.config.api.entities.SystemTaskSchedule>lambdaQuery()
                            .eq(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getAccountId, accountId)
                            .gt(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getNextTime, LocalDateTime.now())
                            .eq(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getIsActive, 0);
            long count = taskScheduleRepositoryProvider.getObject().getService().count(query);
            if (count <= 0) return 0;
            taskScheduleRepositoryProvider.getObject().getService().update(null,
                    Wrappers.<cn.callfans.social.api.config.api.entities.SystemTaskSchedule>lambdaUpdate()
                            .eq(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getAccountId, accountId)
                            .gt(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getNextTime, LocalDateTime.now())
                            .eq(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getIsActive, 0)
                            .set(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getIsActive, 1)
                            .set(cn.callfans.social.api.config.api.entities.SystemTaskSchedule::getUpdateTime, LocalDateTime.now()));
            return count;
        } catch (Exception e) {
            log.warn("N1 暂停账号计划失败, accountId={}", accountId, e);
            return 0;
        }
    }

    /**
     * 任务执行时的网络类失败归因：网络不可用 / 代理不通 / 连接失败。
     */
    private boolean isNetworkFailure(SystemTaskLog systemTaskLog) {
        String reason = systemTaskLog == null ? null : systemTaskLog.getFailReason();
        if (StrUtil.isBlank(reason)) return false;
        String lower = reason.toLowerCase();
        return reason.contains("网络") || reason.contains("断网") || reason.contains("代理")
                || reason.contains("连接失败") || lower.contains("network")
                || lower.contains("connect refused") || lower.contains("timeout");
    }

    private void reportTaskNetworkFailure(SystemTask systemTask, SystemTaskLog systemTaskLog, Long userId) {
        try {
            String deviceId = StrUtil.blankToDefault(systemTaskLog.getDeviceId(), systemTaskLog.getDeviceIp());
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n2-task-" + systemTaskLog.getId());
            param.setNoticeType("N2");
            param.setPhase("open");
            param.setStage(3);
            param.setLevel("RED");
            param.setTitle("设备网络异常，任务未执行");
            param.setImpactText("设备：" + StrUtil.blankToDefault(deviceId, "-")
                    + "，任务：" + StrUtil.blankToDefault(systemTask.getTitle(), systemTask.getAppName()));
            param.setActionText("检查网络");
            param.setBizType("device");
            param.setBizId(deviceId);
            param.setAggregationKey("N2:device:" + deviceId);
            param.setReasonCode("TASK_NETWORK_ERROR");
            param.setBizLink("/Device/MobileManage");
            param.setBadge(true);
            if (userId != null) param.setTargetUserIds(List.of(userId.toString()));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("通知中心 N2 任务网络归因失败, taskId={}", systemTask.getId(), e);
        }
    }

    private void resolveTaskNetworkFailure(SystemTaskLog systemTaskLog) {
        try {
            String deviceId = StrUtil.blankToDefault(systemTaskLog.getDeviceId(), systemTaskLog.getDeviceIp());
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n2-task-resolve-" + systemTaskLog.getId());
            param.setNoticeType("N2");
            param.setPhase("resolve");
            param.setAggregationKey("N2:device:" + deviceId);
            param.setBizId(deviceId);
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("通知中心 N2 任务网络恢复 resolve 失败, taskId={}", systemTaskLog.getId(), e);
        }
    }

    private boolean isLoginFailure(SystemTaskLog systemTaskLog) {
        String reason = systemTaskLog == null ? null : systemTaskLog.getFailReason();
        if (StrUtil.isBlank(reason)) return false;
        String lower = reason.toLowerCase();
        return reason.contains("未登录") || reason.contains("退登")
                || reason.contains("登录失效") || reason.contains("登录状态")
                || lower.contains("logged_out") || lower.contains("not login");
    }

    /** N1 账号退登：先接入任务执行时的归因通知，自动暂停后续任务待账号计划服务接入。 */
    private void reportAccountLogout(SystemTask systemTask, SystemTaskLog systemTaskLog, Long userId) {
        try {
            long paused = pauseFutureSchedules(systemTaskLog.getAccId());
            Account account = systemTaskLog.getAccId() == null ? null
                    : accountRepository.getById(systemTaskLog.getAccId());
            String deviceId = account == null ? null : account.getDeviceId();
            String aggKey = "N1:account:" + systemTaskLog.getAccId();
            String title = "账号退登，任务未执行";
            String bizType = "account";
            String bizId = String.valueOf(systemTaskLog.getAccId());
            List<String> affectedAccounts = List.of(bizId);
            String impactText = "账号 ID：" + systemTaskLog.getAccId()
                    + "，任务：" + StrUtil.blankToDefault(systemTask.getTitle(), systemTask.getAppName())
                    + (paused > 0 ? "，已暂停 " + paused + " 个待执行计划" : "");
            if (StrUtil.isNotBlank(deviceId) && !"-".equals(deviceId)) {
                String setKey = "notice:n1:device:" + deviceId + ":accounts";
                String userSetKey = setKey + ":user:" + userId;
                redisTemplate.opsForSet().add(setKey, bizId);
                redisTemplate.opsForSet().add(userSetKey, bizId);
                // 与设备级卡的存活周期对齐，避免 24h 后 Set 过期导致重新发单卡
                redisTemplate.expire(setKey, java.time.Duration.ofDays(7));
                redisTemplate.expire(userSetKey, java.time.Duration.ofDays(7));
                Set<Object> userMembers = redisTemplate.opsForSet().members(userSetKey);
                if (userMembers != null && userMembers.size() >= 2) {
                    aggKey = "N1:device:" + deviceId;
                    affectedAccounts = userMembers.stream().map(String::valueOf).toList();
                    title = "设备 " + deviceId + " 下 " + affectedAccounts.size() + " 个账号退登";
                    affectedAccounts.forEach(accId -> resolveN1Account(accId, userId));
                    impactText = "请重新登录受影响的账号"
                            + (paused > 0 ? "，已暂停 " + paused + " 个待执行计划" : "");
                }
            }
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("account-logout-" + systemTaskLog.getId() + "-" + systemTaskLog.getAccId());
            param.setNoticeType("N1");
            param.setPhase("open");
            param.setStage(3);
            param.setLevel("RED");
            param.setTitle(title);
            param.setImpactText(impactText);
            param.setActionText("重新登录");
            param.setBizType(bizType);
            param.setBizId(bizId);
            param.setBizIds(affectedAccounts);
            param.setAggregationKey(aggKey);
            param.setReasonCode("LOGGED_OUT");
            param.setBizLink("/Account");
            param.setTargetUserIds(List.of(userId.toString()));
            param.setBadge(true);
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("通知中心 N1 上报失败, taskId={}, accId={}",
                    systemTask.getId(), systemTaskLog.getAccId(), e);
        }
    }

    /**
     * RPA 终态字符串 → 通知场景映射。
     * 未识别返回 null（不通知），与 {@link #mapRpaStateToEnum} 行为一致。
     */
    private NotifyScene mapStateToScene(String finalState) {
        if (RunProcessVo.State.SUCCESSFUL.equals(finalState)) return NotifyScene.TASK_COMPLETED;
        if (RunProcessVo.State.FAILED.equals(finalState))     return NotifyScene.TASK_FAILED;
        if (RunProcessVo.State.CANCELED.equals(finalState))   return NotifyScene.TASK_CANCELED;
        if (RunProcessVo.State.TIMEOUT.equals(finalState))    return NotifyScene.TASK_TIMEOUT;
        return null;
    }

    /** 子任务查询返回值封装（Java 8 无 record，用静态内部类） */
    private static class SubTaskResult {
        final String aggregatedState;
        final List<GetTasksVo.RpaTask> subTaskList;

        SubTaskResult(String aggregatedState, List<GetTasksVo.RpaTask> subTaskList) {
            this.aggregatedState = aggregatedState;
            this.subTaskList = subTaskList;
        }
    }

    /** 清理一级缓存 + 盒子满载时的排队缓存 */
    private void clearLevel1Cache(SystemTaskLog logItem) {
        String deviceIp = logItem.getDeviceIp();
        if (deviceIp != null && deviceIp.contains(":")) {
            deviceIp = deviceIp.substring(0, deviceIp.indexOf(":"));
        }
        MobileDevice device = null;
        String deviceId = logItem.getDeviceId();
        // 清理当前设备一级缓存
        try {
            if (deviceIp != null) {
                redisTemplate.delete("task/" + deviceIp);
                log.info("删除一级缓存成功：{}", deviceIp);
            }
        } catch (Exception e) {
            log.error("删除一级缓存异常", e);
        }
        // 盒子满载时清理排队设备一级缓存，让 TaskScheduled 继续派单
        try {
            if (deviceId != null) {
                device = mobileDeviceService.getById(deviceId);
            }
            if (device != null && StrUtil.isNotBlank(device.getNodeIp())) {
                String pendingSetKey = "boxPendingSet:" + device.getNodeIp();
                Set<Object> pendingIps = redisTemplate.opsForSet().members(pendingSetKey);
                if (CollUtil.isNotEmpty(pendingIps)) {
                    log.info("盒子满载，清理排队设备一级缓存, nodeIp={}, pendingCount={}",
                            device.getNodeIp(), pendingIps.size());
                    for (Object ip : pendingIps) {
                        redisTemplate.delete("task/" + ip.toString());
                    }
                    redisTemplate.delete(pendingSetKey);
                }
            }
        } catch (Exception e) {
            log.error("清理排队设备一级缓存异常", e);
        }
        // 释放板卡槽位并发布唤醒事件
        try {
            if (device == null && deviceId != null) {
                device = mobileDeviceService.getById(deviceId);
            }
            if (device != null && StrUtil.isNotBlank(device.getNodeIp()) && deviceIp != null) {
                boardQueueService.clearInflight(device.getNodeIp(), deviceIp);
                eventPublisher.publishEvent(
                        new AiboxSlotReleasedEvent(this, device.getNodeIp(), deviceIp, "RPA_CALLBACK"));
            }
        } catch (Exception e) {
            log.warn("释放板卡槽位并唤醒队列异常, deviceIp={}", deviceIp, e);
        }
    }

    /**
     * 从子任务列表中选一条「代表子任务」，用于填充 rpaTaskId/startTime/finishTime 等字段。
     * 优先级：state 匹配聚合结果的子任务 > FAIL/TIMEOUT 异常子任务 > 第一条。
     */
    private GetTasksVo.RpaTask selectRepresentativeTask(List<GetTasksVo.RpaTask> subTasks, String aggregatedState) {
        return subTasks.stream()
                .filter(t -> aggregatedState.equals(t.getState()))
                .findFirst()
                .orElseGet(() -> subTasks.stream()
                        .filter(t -> RunProcessVo.State.FAILED.equals(t.getState())
                                || RunProcessVo.State.TIMEOUT.equals(t.getState()))
                        .findFirst()
                        .orElse(subTasks.get(0)));
    }

    /** 查询账号：无 application 时直接返回 null，避免 NPE 调用 getApplicationName().toUpperCase() */
    private Account resolveAccount(ApplicationManagement applicationManagement, String deviceIp) {
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            return null;
        }
        return accountRepository.getOne(new LambdaQueryWrapper<Account>()
                .eq(Account::getDeviceIp, deviceIp)
                .eq(Account::getAppName, applicationManagement.getApplicationName().toUpperCase()));
    }

    /**
     * RPA 子任务 state 到本地 TaskStatusEnum 的统一映射（替换多段 if-else）。
     * 未识别 state 返回 null，调用方按"未识别"处理（不改状态、不触发熔断）。
     */
    private TaskStatusEnum mapRpaStateToEnum(String state) {
        if (RunProcessVo.State.SUCCESSFUL.equals(state)) return TaskStatusEnum.SUCCESS;
        if (RunProcessVo.State.FAILED.equals(state)) return TaskStatusEnum.FAIL;
        if (RunProcessVo.State.CANCELED.equals(state)) return TaskStatusEnum.CANCEL;
        if (RunProcessVo.State.TIMEOUT.equals(state)) return TaskStatusEnum.TIMEOUT;
        return null;
    }

    /** 工具：判断 state 是否属于 RUNNING/WAITING 中间态 */
    private static boolean isRunningOrWaiting(String state) {
        return RunProcessVo.State.RUNNING.equals(state) || RunProcessVo.State.WAITING.equals(state);
    }

    /**
     * 方案 D：判断 RPA state 是否为终态（SUCCESSFUL/FAILED/CANCELED/TIMEOUT）。
     * 用于回调到达时跳过 while+sleep 轮询。
     */
    private static boolean isFinalState(String state) {
        return RunProcessVo.State.SUCCESSFUL.equals(state)
                || RunProcessVo.State.FAILED.equals(state)
                || RunProcessVo.State.CANCELED.equals(state)
                || RunProcessVo.State.TIMEOUT.equals(state);
    }

    /**
     * 方案 D：子任务查一次（非阻塞），不进 while 循环。
     * <p>
     * 回调路径专用：回调已带终态，只需查一次子任务详情用于填充 startTime/finishTime 等字段，
     * 无结果时沿用主任务 state。
     */
    private SubTaskResult querySubTaskOnce(String rpaJobId, String mainState) {
        try {
            GetTasksVo rpaTasks = rpaClient.getTasks(rpaJobId);
            if (rpaTasks == null || CollUtil.isEmpty(rpaTasks.getResults())) {
                log.info("方案D: 子任务查一次无结果, 沿用主任务 state={}, rpaJobId={}", mainState, rpaJobId);
                return new SubTaskResult(mainState, Collections.emptyList());
            }
            List<GetTasksVo.RpaTask> subTaskList = rpaTasks.getResults();
            boolean anyRunning = subTaskList.stream().anyMatch(t -> isRunningOrWaiting(t.getState()));
            String aggregated = anyRunning ? mainState : aggregateSubTaskState(subTaskList);
            log.info("方案D: 子任务查一次完成, aggregated={}, 子任务数={}, rpaJobId={}",
                    aggregated, subTaskList.size(), rpaJobId);
            return new SubTaskResult(aggregated, subTaskList);
        } catch (Exception e) {
            log.warn("方案D: 子任务查一次异常, 沿用主任务 state={}, rpaJobId={}", mainState, rpaJobId, e);
            return new SubTaskResult(mainState, Collections.emptyList());
        }
    }

    /**
     * 填充开始/结束时间、养号时长、发帖链接；时间合法时再累计账号活跃分钟数。
     */
    private void fillExecutionTimeIfValid(SystemTask systemTask, SystemTaskLog systemTaskLog,
                                          GetTasksVo.RpaTask rpaTask, Account account, Long callbackEndTime) {
        Long start = rpaTask.getStartTime();
        // RPA 回调携带的结束时间优先；为空时回退到轮询 RPA 返回的 finishTime
        Long finish = (callbackEndTime != null && callbackEndTime > 0) ? callbackEndTime : rpaTask.getFinishTime();
        if (start == null || start <= 0 || finish == null || finish <= 0) {
            return;
        }
        LocalDateTime startDt = LocalDateTime.ofInstant(Instant.ofEpochSecond(start), ZoneId.systemDefault());
        LocalDateTime endDt = LocalDateTime.ofInstant(Instant.ofEpochSecond(finish), ZoneId.systemDefault());
        long minutes = Duration.between(startDt, endDt).toMinutes();

        systemTaskLog.setStartTime(startDt);
        systemTaskLog.setEndTime(endDt);
        systemTask.setExecutionTimeRange(DateUtil.date(startDt) + "-" + DateUtil.date(endDt));
        systemTask.setRaisingTime((int) minutes);
        systemTaskLog.setRpaTaskId(rpaTask.getId());

        try {
            JobResultVo<String> linkVo = rpaClient.getLink(systemTaskLog.getRpaJobId());
            if (EmptyUtil.isNotNullOrEmpty(linkVo)) {
                systemTaskLog.setPostLink(linkVo.getData());
            }
        } catch (Exception e) {
            log.warn("获取发帖链接失败, rpaJobId={}", systemTaskLog.getRpaJobId(), e);
        }
        systemTaskLogRepository.updateById(systemTaskLog);

        accumulateAccountActiveMinutes(account, minutes);
    }

    /** 账号累计活跃分钟数：无 key 时直接 set，有 key 时累加 */
    private void accumulateAccountActiveMinutes(Account account, long minutes) {
        if (EmptyUtil.isNullOrEmpty(account)) return;
        String key = RedisKeyUtils.CURRENT_ACTIVE_KEY + account.getId();
        if (Boolean.FALSE.equals(redisTemplate.hasKey(key))) {
            redisTemplate.opsForValue().set(key, minutes);
            return;
        }
        Object existing = redisTemplate.opsForValue().get(key);
        if (existing == null) {
            redisTemplate.opsForValue().set(key, minutes);
            return;
        }
        int existingValue = Integer.parseInt(Objects.requireNonNull(existing.toString()));
        redisTemplate.opsForValue().set(key, existingValue + minutes);
    }

    /**
     * 聚合多个 RPA 子任务的 state，返回优先级最高的终态。
     * 优先级：FAILED > TIMEOUT > CANCELED > SUCCESSFUL > 其余中间态/未知。
     */
    private String aggregateSubTaskState(List<GetTasksVo.RpaTask> subTasks) {
        if (CollUtil.isEmpty(subTasks)) {
            return RunProcessVo.State.FAILED;
        }
        int bestPriority = Integer.MIN_VALUE;
        String bestState = subTasks.get(0).getState();
        for (GetTasksVo.RpaTask t : subTasks) {
            int p = statePriority(t.getState());
            if (p > bestPriority) {
                bestPriority = p;
                bestState = t.getState();
            }
        }
        return bestState;
    }

    private int statePriority(String state) {
        if (RunProcessVo.State.FAILED.equals(state)) return STATE_PRIORITY_FAILED;
        if (RunProcessVo.State.TIMEOUT.equals(state)) return STATE_PRIORITY_TIMEOUT;
        if (RunProcessVo.State.CANCELED.equals(state)) return STATE_PRIORITY_CANCELED;
        if (RunProcessVo.State.SUCCESSFUL.equals(state)) return STATE_PRIORITY_SUCCESSFUL;
        if (RunProcessVo.State.WAITING.equals(state)) return STATE_PRIORITY_WAITING;
        if (RunProcessVo.State.RUNNING.equals(state)) return STATE_PRIORITY_RUNNING;
        return 0;
    }

    /**
     * 统计 (projectId, deviceId) 下 DispatchJobTask 的 FAIL + TIMEOUT 总次数。
     * <p>
     * 阿里巴巴编码规约：重复查询抽为单一方法，避免改阈值时 7 处同步遗漏。
     *
     * @return FAIL + TIMEOUT 的任务条数；参数无效返回 0
     */
    private long countDeviceFailures(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) {
            return 0L;
        }
        return dispatchJobTaskRepository.getService().count(new LambdaQueryWrapper<DispatchJobTask>()
                .eq(DispatchJobTask::getProjectId, projectId)
                .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                        .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
    }

    /**
     * 按失败次数更新设备状态：failCount ≥ FAILURE_COUNT_THRESHOLD → EXCEPTION，否则 → IDLE。
     * <p>
     * 同时触发 DispatchEventChangedEvent（eventId == null 则触发 projectId 级别的设备池广播）。
     *
     * @return 最终被写入的 AccountStatus；参数无效返回 null（调用方自行处理）
     */
    private ProjectAccountStatusEnum updateDeviceStatusByFailures(Long projectId, String deviceId, Long eventId, String logContext) {
        if (projectId == null || StrUtil.isBlank(deviceId)) {
            return null;
        }
        // ★ 人工调度禁用的设备：保持 DISABLED，不被失败次数逻辑覆盖为 IDLE/EXCEPTION
        if (deviceDisableCacheService.isManuallyDisabled(projectId, deviceId)) {
            log.info("{} 设备人工禁用中，跳过失败次数状态更新, deviceId={}, projectId={}", logContext, deviceId, projectId);
            return ProjectAccountStatusEnum.DISABLED;
        }
        long failCount = countDeviceFailures(projectId, deviceId);
        // 统一入口：失败次数达阈值 → EXCEPTION，否则 IDLE；DISABLED 行保持不动；有行被改时推送（带 eventId）
        ProjectAccountStatusEnum targetStatus = deviceStatusService.settleAfterTask(
                projectId, deviceId, failCount, false, eventId);
        log.info("{} 设备状态已更新, deviceId={}, projectId={}, eventId={}, failCount={}, status={}",
                logContext, deviceId, projectId, eventId, failCount, targetStatus);
        return targetStatus;
    }

    /**
     * 检查任务状态
     *
     * @param state         最终 state（来自子任务聚合）
     * @param rpaTask       代表子任务
     * @param task          任务
     * @param userId        用户id
     * @param systemTaskLog 任务记录
     */
    private void checkStatus(String state, GetTasksVo.RpaTask rpaTask, SystemTask task, Long userId, SystemTaskLog systemTaskLog, Account account, ApplicationManagement applicationManagement) {
        TaskStatusEnum mappedStatus = mapRpaStateToEnum(state);
        if (mappedStatus != null) {
            // rpaTask 可能为 null（子任务列表为空场景），用 deviceIp 兜底打日志
            String phoneIp = rpaTask != null ? rpaTask.getPhoneIp() : systemTaskLog.getDeviceIp();
            log.warn("{} 任务执行结果 state={}, mapped={}", phoneIp, state, mappedStatus);
            systemTaskLog.setTaskStatus(mappedStatus);
            // RPA 子任务 remark 是下载报告最后一行失败原因的来源，随终态一起落库
            if ((TaskStatusEnum.FAIL.equals(mappedStatus) || TaskStatusEnum.TIMEOUT.equals(mappedStatus))
                    && rpaTask != null && StrUtil.isNotBlank(rpaTask.getRemark())) {
                systemTaskLog.setFailReason(rpaTask.getRemark().trim());
            }
        }
        // 终态写入检查乐观锁结果：回调+轮询双通道并发处理同一任务时，@Version 冲突方更新行数为0，
        // 属预期（另一方已成功写入终态），记 warn 即可，无需重试
        int logUpdatedRows = systemTaskLogRepository.updateById(systemTaskLog);
        if (logUpdatedRows <= 0) {
            log.warn("SystemTaskLog 终态写入因版本冲突被跳过（并发更新已生效）, logId={}, rpaJobId={}, targetStatus={}",
                    systemTaskLog.getId(), systemTaskLog.getRpaJobId(), mappedStatus);
        }

        Long projectId = task.getProjectId();
        String deviceId = task.getDeviceId();

        // 同步更新 DispatchJobTask 状态
        if (projectId != null && StrUtil.isNotBlank(deviceId)) {
            try {
                LambdaQueryWrapper<DispatchJobTask> jobTaskQuery = new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                        .eq(DispatchJobTask::getRpaJobId, systemTaskLog.getRpaJobId())
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION);
                // 防止跨事件误匹配：若 SystemTask 携带 eventId，则按 eventId 精确锁定目标 jobTask
                if (task.getEventId() != null) {
                    jobTaskQuery.eq(DispatchJobTask::getEventId, task.getEventId());
                }
                DispatchJobTask jobTask = dispatchJobTaskRepository.getService().getOne(
                        jobTaskQuery.orderByDesc(DispatchJobTask::getTriggerTime).last("LIMIT 1"));
                if (Objects.nonNull(jobTask)) {
                    // 用统一映射函数：RUNNING/WAITING 中间态返回 null，未知 state 也返回 null
                    // 未识别 → 不改状态不触发熔断，由下次轮询或扫描处理。
                    TaskStatusEnum taskStatus = mapRpaStateToEnum(state);
                    boolean stateRecognized = taskStatus != null;
                    if (!stateRecognized) {
                        if (isRunningOrWaiting(state)) {
                            log.warn("子任务仍处于中间态，本次跳过 DispatchJobTask 更新, "
                                            + "rpaJobId={}, projectId={}, deviceId={}, state={}",
                                    systemTaskLog.getRpaJobId(), projectId, deviceId, state);
                        } else {
                            log.warn("未知 RPA state, 跳过 DispatchJobTask 状态更新, "
                                            + "rpaJobId={}, projectId={}, deviceId={}, state={}",
                                    systemTaskLog.getRpaJobId(), projectId, deviceId, state);
                        }
                        try {
                            String deviceIpForRelease = systemTaskLog.getDeviceIp();
                            if (deviceIpForRelease != null && deviceIpForRelease.contains(":")) {
                                deviceIpForRelease = deviceIpForRelease.substring(0, deviceIpForRelease.indexOf(":"));
                            }
                            redisTemplate.delete("task/" + deviceIpForRelease);
                        } catch (Exception ignore) {
                            // best-effort
                        }
                        return;
                    }
                    // 在 setter 前捕获 before，让门面的热路径走显式重载，省掉一次回读
                    TaskStatusEnum before = jobTask.getTaskStatus();
                    jobTask.setTaskStatus(taskStatus);
                    jobTask.setFinishTime(LocalDateTime.now());
                    jobTask.setRpaJobId(systemTaskLog.getRpaJobId());
                    jobTaskWriter.updateById(jobTask, before);

                    // ★ JobTask 维度 点赞数 + 评论数 累计统计
                    //   SUCCESS：读 cache（like_count）→ DB UPSERT → 同步写运行时 Hash 计数器
                    //   FAIL/CANCEL/TIMEOUT：仅清 cache，不累加
                    //   内部 try/catch 兜底，不影响主链路状态变更
                    try {
                        boolean isSuccess = TaskStatusEnum.SUCCESS.equals(taskStatus);
                        boolean isCommentTask = MobileTaskCategory.PL.equals(jobTask.getProgramCategory());
                        if (isSuccess) {
                            dispatchJobTaskInteractionService.accumulateOnSuccess(
                                    jobTask.getId(),
                                    jobTask.getProjectId(),
                                    jobTask.getEventId(),
                                    jobTask.getDeviceId(),
                                    systemTaskLog != null ? systemTaskLog.getId() : null,
                                    isCommentTask);
                        } else {
                            dispatchJobTaskInteractionService.clearLikeCountCache(
                                    systemTaskLog != null ? systemTaskLog.getId() : null);
                        }
                    } catch (Exception statEx) {
                        log.error("JobTask统计累加处理异常, jobTaskId={}, taskStatus={}",
                                jobTask.getId(), taskStatus, statEx);
                    }

                    // ★ 评论派单记录终态同步：
                    //   不再限制 programCategory=PL —— ContentScheduleService 在
                    //   "设备选内容、调 RPA 前"会对任何类目都发 SEND（占位），但
                    //   RpaExecutionService 仅对 PL 任务发 SENT。
                    //   若只对 PL 做同步 → 非 PL 任务的 SEND 记录永远卡在 SEND。
                    //   改为：所有到达终态的任务，都把"该任务"对应的最新 SEND/SENT 记录刷成终态。
                    //   TIMEOUT 等其他终态暂不映射（前端矩阵只关心 SUCCESS/FAIL/CANCEL）。
                    //   映射与合法转换统一收口在 DispatchCommentRecordStateService（TIMEOUT 等无映射则不处理）。
                    dispatchCommentRecordStateService.syncTaskTerminal(projectId, jobTask.getEventId(), deviceId,
                            jobTask.getId(), taskStatus);

                    // ★ R19：RC（直播间人数）入场设备保留。入场 SUCCESS → 保留（之后设备会被释放回 IDLE，
                    //   但不得被事件选设备 / 水位离场选走）；RC 失败/取消/超时 → 取消保留；
                    //   LC 离场 SUCCESS（设备真的离场了）→ 取消保留。
                    try {
                        maintainRcReservation(jobTask, taskStatus, projectId, deviceId);
                    } catch (Exception rcEx) {
                        log.warn("维护RC入场设备保留标记异常, jobTaskId={}, deviceId={}", jobTask.getId(), deviceId, rcEx);
                    }

                    // 入场脚本执行失败时：风控评估 + 释放设备回池（不再触发 retryFailedDevice，原 LiveRoomEntryManager 已删除）
                    if (TaskStatusEnum.FAIL.equals(taskStatus)
                            && jobTask.getTaskName() != null
                            && jobTask.getTaskName().contains("入场")) {
                        // 风控评估：失败 >= 5 自动 EXCEPTION，否则按 releaseDeviceToPool 释放回 IDLE
                        if (!evaluateDeviceRisk(projectId, deviceId)) {
                            releaseDeviceToPool(projectId, deviceId);
                        }
                    }

                    // 水位任务执行失败/超时/取消：按设备失败次数决定状态（>= 5 → EXCEPTION；< 5 → IDLE）
                    //   水位离场任务（taskName 包含"离场"）走 releaseDeviceAfterWaterLevelExit，**跳过 LONG_STAY 检查**，
                    //   避免 performWaterLevelExit 选中 LONG_STAY 占用设备发起离场后被 releaseDeviceToPool 第一道
                    //   LONG_STAY 拦截 return，设备永远停在 ACTIVE → 死循环。
                    //   水位入场任务仍走 handleWaterLevelFailure，保留 LONG_STAY 保护语义。
                    // ★ CANCEL 也加入：水位入场 CANCEL 此前不在该分支判断里，池永远 ACTIVE，
                    //   countWaterLevelEntryTasks 虚高卡死下一分钟水位入场（用户反馈"取消后下一分钟没派水位"）。
                    if ((TaskStatusEnum.FAIL.equals(jobTask.getTaskStatus())
                            || TaskStatusEnum.TIMEOUT.equals(jobTask.getTaskStatus())
                            || TaskStatusEnum.CANCEL.equals(jobTask.getTaskStatus()))
                            && EventTypeEnum.WATER_LEVEL.equals(jobTask.getTriggerType())) {
                        boolean isExitTask = StrUtil.isNotBlank(jobTask.getTaskName())
                                && jobTask.getTaskName().contains("离场");
                        if (isExitTask) {
                            releaseDeviceAfterWaterLevelExit(projectId, deviceId);
                        } else {
                            handleWaterLevelFailure(projectId, deviceId);
                        }
                    }


                    // 水位离场任务完成后释放设备到IDLE（离场任务没有eventId，triggerType=WATER_LEVEL）
                    //   修复：原写法 "离场".contains(jobTask.getTaskName()) 永远返回 false
                    //   （"离场" 长度 2 远短于 "测试123-离场" 长度 7，短的 contains 长的语义就是不对），
                    //   导致水位离场 SUCCESS 后设备状态从未真正被 releaseDeviceToPool 释放。
                    //   正确判断：jobTask.getTaskName().contains("离场")。
                    // ★ 水位离场 SUCCESS 走 releaseDeviceAfterWaterLevelExit（**不检查 LONG_STAY**）：
                    //   performWaterLevelExit 选中 LONG_STAY 占用设备发起离场后，若走 releaseDeviceToPool，
                    //   第一道 LONG_STAY 检查直接 return，设备永远 ACTIVE，下一分钟又被选中 → 死循环。
                    if (TaskStatusEnum.SUCCESS.equals(jobTask.getTaskStatus()) && jobTask.getEventId() == null && EventTypeEnum.WATER_LEVEL.equals(jobTask.getTriggerType())) {
                        assert jobTask.getTaskName() != null;
                        if (jobTask.getTaskName().contains("离场")) {
                            releaseDeviceAfterWaterLevelExit(projectId, deviceId);
                        }
                    }

                    // 长时停留 vs 非长时停留事件分支：
                    //   - 长时停留事件：设备保持活跃，不在单个任务完成时触发离场（统一由事件结束/线性离场节奏处理）
                    //   - 非长时停留事件：任务完成后立即按离场节奏触发离场（DIRECT_EXIT / NATURAL_DECAY / LINEAR_EXIT）
                    //   - 入场任务（isEntryTask）：是直播间的入场动作，不触发离场，仅按失败次数维护设备状态
                    boolean isEventTask = jobTask.getEventId() != null
                            && EventTypeEnum.WATER_LEVEL != jobTask.getTriggerType();
                    boolean isEntryTask = jobTask.getEventId() == null
                            && EventTypeEnum.EVENT.equals(jobTask.getTriggerType())
                            && StrUtil.isNotBlank(jobTask.getTaskName())
                            && jobTask.getTaskName().contains("入场");
                    if (isEventTask || isEntryTask) {
                        DispatchEvent taskEvent = jobTask.getEventId() != null
                                ? dispatchEventRepository.getService().getById(jobTask.getEventId())
                                : null;
                        // 入场任务无 eventId → taskEvent == null → longStay == false
                        boolean longStay = taskEvent != null && isLongStayEvent(taskEvent.getTaskData());

                        if (longStay) {
                            // ★ 长时停留事件：保持设备活动，不在单个任务完成时触发离场
                            //   设备状态维护规则：
                            //     - 任务 SUCCESS / CANCEL 且 非离场任务 → 设备保持活跃，不修改状态
                            //     - 任务 FAIL / TIMEOUT                       → 按失败次数维护（≥5 → EXCEPTION，否则 IDLE）
                            //     - 离场任务（事件结束触发的最后离场）            → 按失败次数维护（释放设备回池）
                            //   离场动作统一由事件结束时间 (scheduleAbsoluteTimeExit) 或 LINEAR_EXIT 节奏触发。
                            TaskStatusEnum currentStatus = jobTask.getTaskStatus();
                            boolean isExitTask = StrUtil.isNotBlank(jobTask.getTaskName())
                                    && jobTask.getTaskName().contains("离场");
                            // ★ 修复：原条件只判 SUCCESS，会把 CANCEL 任务错误落到 else-if
                            //   分支按失败次数释放设备，与上方注释"SUCCESS/CANCEL 且非离场
                            //   任务→保持活跃"语义不一致；LONG_STAY 事件期间任何非离场任务
                            //   （无论 SUCCESS 还是 CANCEL）都不应触发设备释放。
                            boolean keepActive = (TaskStatusEnum.SUCCESS.equals(currentStatus))
                                    && !isExitTask;

                            if (keepActive) {
                                // 成功/取消 且 非离场任务：保持设备活跃（不修改设备状态）
                                log.info("长时停留事件任务完成({}), 设备保持活跃, deviceId={}, projectId={}, taskName={}",
                                        currentStatus, deviceId, projectId, jobTask.getTaskName());
                                // ★ 防御兜底：长时停留事件期间显式写一次 ACTIVE，挡住此前任何路径
                                //   （race / 异常重试 / 其他模块写）误把设备置 IDLE/EXCEPTION。
                                if (StrUtil.isNotBlank(deviceId)) {
                                    try {
                                        deviceStatusService.markActiveIncludingException(
                                                projectId, List.of(deviceId), jobTask.getEventId());
                                    } catch (Exception ex) {
                                        log.warn("长时停留事件设备状态兜底置 ACTIVE 异常, deviceId={}, projectId={}",
                                                deviceId, projectId, ex);
                                    }
                                }
                            } else if (StrUtil.isNotBlank(deviceId)) {
                                // 失败 / 超时 / 离场任务：按失败次数维护设备状态
                                ProjectAccountStatusEnum targetStatus =
                                        updateDeviceStatusByFailures(projectId, deviceId, null, "长时停留事件(" + isExitTask + "/" + currentStatus + ")");
                            }
                        } else if (isEventTask) {
                            // ★ 非长时停留事件任务：单个任务完成后立即按离场节奏触发离场
                            //   - NATURAL_DECAY：按正态分布延迟离场（更自然的退场节奏）
                            //   - DIRECT_EXIT / null：立即执行离场脚本
                            //   - LINEAR_EXIT：跳过任务结束离场，等待事件结束时间统一离场
                            //   设备状态由"按失败次数维护"的常规逻辑统一处理。
                            // ★ 防御性 LONG_STAY 守卫：若任务被另一个未在本回调识别的长时停留事件占用
                            //   （例如 taskEvent 查不到 / 字段命名差异导致 isLongStayEvent 返回 false），
                            //   本分支绝对不能释放设备/触发离场 —— 长时停留设备必须保持 ACTIVE。
                            boolean boundToLongStay = isBoundToActiveLongStayEvent(projectId, deviceId);
                            ExitRhythmEnum rhythm = readExitRhythmType(jobTask.getEventId());
                            if (!boundToLongStay) {
                                if (rhythm == ExitRhythmEnum.NATURAL_DECAY) {
                                    eventExecutionService.scheduleNaturalDecayExit(
                                            jobTask.getEventId(), deviceId);
                                    log.info("非长时停留事件-自然衰减离场已调度, eventId={}, deviceId={}",
                                            jobTask.getEventId(), deviceId);
                                } else if (rhythm == ExitRhythmEnum.DIRECT_EXIT || rhythm == null) {
                                    eventExecutionService.performDeviceExit(jobTask.getEventId(), deviceId);
                                    log.info("非长时停留事件-立即离场脚本已执行, eventId={}, deviceId={}",
                                            jobTask.getEventId(), deviceId);
                                } else {
                                    log.info("非长时停留事件-LINEAR_EXIT离场节奏, 跳过任务结束离场, 等待事件结束时间离场, eventId={}, deviceId={}",
                                            jobTask.getEventId(), deviceId);
                                }
                            } else {
                                log.info("防御守卫: 设备被长时停留事件占用, 跳过非长时停留离场节奏触发, eventId={}, deviceId={}",
                                        jobTask.getEventId(), deviceId);
                            }
                            // 按失败次数维护设备状态（RiskPolicy.isDeviceFailureReached(failCount) → EXCEPTION；否则 → IDLE）
                            if (StrUtil.isNotBlank(deviceId)) {
                                if (boundToLongStay) {
                                    deviceStatusService.markActiveIncludingException(
                                            projectId, List.of(deviceId), jobTask.getEventId());
                                    log.info("防御守卫: 长时停留事件设备强制保持 ACTIVE, deviceId={}, projectId={}, eventId={}",
                                            deviceId, projectId, jobTask.getEventId());
                                } else {
                                    updateDeviceStatusByFailures(projectId, deviceId, null, "非长时停留事件");
                                }
                            }
                        } else {
                            // ★ 入场任务（直播间入场）：不触发离场，仅按失败次数维护设备状态
                            //   直播间入场 SUCCESS = 0 失败 → IDLE（与原普通事件 SUCCESS 行为一致）；
                            //   直播间入场 FAIL 由 L304-L312 releaseDeviceToPool 已先把设备置 IDLE/EXCEPTION，
                            //   同步路径在 failCount 重新计数后可能切到 EXCEPTION（≥5 次）。
                            // ★ 防御性 LONG_STAY 守卫：若入场目标项目已被某长时停留事件占用（即设备已被某个
                            //   LONG_STAY 事件绑成 ACTIVE），入场 SUCCESS 后不能直接把设备置 IDLE，
                            //   否则长时停留事件中的设备被错误释放。
                            if (StrUtil.isNotBlank(deviceId)) {
                                boolean boundToLongStay = isBoundToActiveLongStayEvent(projectId, deviceId);
                                if (boundToLongStay) {
                                    deviceStatusService.markActiveIncludingException(
                                            projectId, List.of(deviceId), jobTask.getEventId());
                                    log.info("防御守卫: 长时停留事件期间入场任务完成, 设备保持 ACTIVE, deviceId={}, projectId={}",
                                            deviceId, projectId);
                                } else {
                                    updateDeviceStatusByFailures(projectId, deviceId, null, "入场任务");
                                }
                            }
                        }
                    }

                    // 水位任务进入直播间保持活跃状态
                    // ★ 排除离场任务：水位离场 SUCCESS 由 L397-402 的 releaseDeviceToPool 释放回 IDLE/EXCEPTION，
                    //   本块位于 L397-402 之后，若不过滤掉离场任务，会反向把刚刚释放的设备再覆盖回 ACTIVE，
                    //   设备永远停在活动状态，永远不会回到 IDLE 池。
                    if (TaskStatusEnum.SUCCESS.equals(jobTask.getTaskStatus())
                            && EventTypeEnum.WATER_LEVEL.equals(jobTask.getTriggerType())
                            && (jobTask.getTaskName() == null || !jobTask.getTaskName().contains("离场"))) {
                        Long targetDeviceId = jobTask.getDeviceId();
                        if (targetDeviceId != null) {
                            // ★ 修复：必须按 (projectId, deviceId) 双键过滤 —— 同一台 device 被多个历史项目复用时,
                            //   不带 projectId 会把所有项目下这台设备的池记录都刷成 ACTIVE,
                            //   导致历史项目的设备池里残留 ACTIVE。
                            deviceStatusService.markActiveIncludingException(
                                    projectId, List.of(String.valueOf(targetDeviceId)));
                        }
                    }


                    // ★ 线索转化（CLUE 类目）任务执行结束（SUCCESS / FAIL / CANCEL）释放设备回 IDLE
                    //   背景：线索转化派单 eventId=null + triggerType=EVENT + taskName=programName（无 "入场"/"离场" 关键字），
                    //   既不进 isEventTask 分支（无 eventId）也不进 isEntryTask 分支（无 "入场"），
                    //   设备从水位池派出去后永远停在 ACTIVE。现通过 programCategory=CLUE 显式识别。
                    //   failCount >= 5 → EXCEPTION；否则 → IDLE。
                    //   注：必须放在 WATER_LEVEL 分支之后，避免与水位入场/离场路径串扰。
                    //        且必须放在 evaluateEventRisk 之前，因为线索转化无 eventId 不需要熔断评估。
                    if (jobTask.getEventId() == null
                            && MobileTaskCategory.CLUE.equals(jobTask.getProgramCategory())
                            && (TaskStatusEnum.SUCCESS.equals(taskStatus)
                                    || TaskStatusEnum.FAIL.equals(taskStatus)
                                    || TaskStatusEnum.CANCEL.equals(taskStatus))) {
                        releaseDeviceToPool(projectId, deviceId);
                        log.info("线索转化任务完成，设备已释放, deviceId={}, projectId={}, taskStatus={}, programName={}",
                                deviceId, projectId, taskStatus, jobTask.getTaskName());
                    }

                    // 事件风控校验：只在任务 FAIL 时累加风控失败次数并评估熔断
                    //   修复：原本无论 SUCCESS/FAIL 都调用 evaluateEventRisk，会读
                    //   eventStrategy.failureCount 与 totalDevices 计算"累计失败率"。
                    //   场景：之前有过失败任务累计 failureCount=1（霸屏重试前的旧任务），
                    //   新一轮两个任务都 SUCCESS 时，累计 failureRate=1/2=50% ≥ 阈值 20%，
                    //   熔断被"假阳性"触发 → 事件被错误标 FAILED，
                    //   覆盖 signalIfEventAllDone → updateEventFinalStatus 设的 FINISHED。
                    //   正确做法：熔断只在真有新失败时评估；SUCCESS 任务不重新触发历史失败率。
                    if (jobTask.getEventId() != null && TaskStatusEnum.FAIL.equals(taskStatus)) {
                        evaluateEventRisk(jobTask.getEventId(), projectId, taskStatus);
                    }

                    // 通知等待方（任意触发类型，包含 WATER_LEVEL），全部完成时顺带更新事件最终状态
                    if (jobTask.getEventId() != null) {
                        signalIfEventAllDone(jobTask.getEventId(), projectId);
                    }

                    // ★ 评论任务（PL）收尾兜底：每个 PL 评论任务到达终态都重试一次事件状态收敛。
                    //   原因：signalIfEventAllDone 走 expectedTotal=resolveExpectedTaskCount 判断，
                    //   PL 实际派发量由 event.topicContentQuantity 决定，可能与 expectedTotal 不一致；
                    //   且 event 下若有 LC 离场任务在跑，signalIfEventAllDone 看到非终态会跳过收敛。
                    //   本兜底只看"内容任务"（taskName 不含"入场/离场"），不影响 exit/entry 路径。
                    //   仅在 taskStatus 进入终态（SUCCESS/FAIL/CANCEL/TIMEOUT）时调用，
                    //   tryMaintainEventFinalStatus 内部对非终态内容任务会自行 return。
                    if (jobTask.getEventId() != null
                            && MobileTaskCategory.PL.equals(jobTask.getProgramCategory())
                            && (TaskStatusEnum.SUCCESS.equals(taskStatus)
                                    || TaskStatusEnum.FAIL.equals(taskStatus)
                                    || TaskStatusEnum.CANCEL.equals(taskStatus)
                                    || TaskStatusEnum.TIMEOUT.equals(taskStatus))) {
                        try {
                            contentScheduleService.tryMaintainEventFinalStatus(jobTask.getEventId());
                        } catch (Exception csEx) {
                            log.warn("PL 评论任务收尾兜底维护事件状态异常, eventId={}, jobTaskId={}, taskStatus={}",
                                    jobTask.getEventId(), jobTask.getId(), taskStatus, csEx);
                        }
                    }

                    // 任务状态、设备池状态、事件状态全部变更完成后统一推送（任务WS + 设备池WS）
                    eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), jobTask.getEventId()));
                }
            } catch (Exception e) {
                log.error("更新DispatchJobTask状态异常, deviceId={}, projectId={}", deviceId, projectId, e);
            }
        }

        String taskId = task.getId().toString();
        String subTaskKey = "subtask:processed:" + taskId + ":" + systemTaskLog.getId();
        // 6小时TTL：防止子任务卡中间态/RPA丢单时 key 永久残留 Redis
        redisTemplate.opsForValue().set(subTaskKey, true, 6, TimeUnit.HOURS);

        List<SystemTaskLog> allSubTasks = systemTaskLogRepository.list(
                Wrappers.lambdaQuery(SystemTaskLog.class)
                        .eq(SystemTaskLog::getSystemTaskId, task.getId())
        );

        boolean allProcessed = allSubTasks.stream().allMatch(log -> {
            String key = "subtask:processed:" + taskId + ":" + log.getId();
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        });

        if (allProcessed) {
            // 聚合互斥：回调+轮询双通道下，最后多个子任务可能并发到达终态，
            // 仅抢到锁的线程执行父任务聚合，避免重复聚合与重复推送
            String finishLockKey = "task:finish:update:" + taskId;
            Boolean locked = redisTemplate.opsForValue().setIfAbsent(finishLockKey, "1", 5, TimeUnit.MINUTES);
            if (Boolean.TRUE.equals(locked)) {
                try {
                    updateParentTaskStatus(task);
                } finally {
                    redisTemplate.delete(finishLockKey);
                }
            }
        }
    }

    private void updateParentTaskStatus(SystemTask task) {
        List<SystemTaskLog> systemTaskLogs = systemTaskLogRepository.list(
                Wrappers.lambdaQuery(SystemTaskLog.class).eq(SystemTaskLog::getSystemTaskId, task.getId())
        );
        if (EmptyUtil.isNullOrEmpty(systemTaskLogs)) {
            log.error("任务日志不存在");
            return;
        }

        List<TaskStatusEnum> taskStatusEnums = systemTaskLogs.stream()
                .map(SystemTaskLog::getTaskStatus)
                .toList();

        TaskStatusEnum[] priorityOrder = {
                TaskStatusEnum.FAIL,
                TaskStatusEnum.TIMEOUT,
                TaskStatusEnum.IN_EXECUTION,
                TaskStatusEnum.IN_QUEUE,
                TaskStatusEnum.BE_EXECUTED,
                TaskStatusEnum.SUCCESS,
                TaskStatusEnum.CANCEL
        };

        for (TaskStatusEnum status : priorityOrder) {
            if (taskStatusEnums.contains(status)) {
                task.setTaskStatus(status);
                break;
            }
        }

        taskRepository.updateById(task);

        // 所有子任务完成，删除对应的 subtask:processed:* keys
        systemTaskLogs.forEach(log -> {
            String subTaskKey = "subtask:processed:" + task.getId() + ":" + log.getId();
            redisTemplate.delete(subTaskKey);
        });
    }

    /**
     * 事件下所有 DispatchJobTask 到达终态时，通知 DeviceCompletionRegistry（任意触发类型）
     */
    private void signalIfEventAllDone(Long eventId, Long projectId) {
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        if (event == null) return;

        List<DispatchJobTask> allTasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eventId));
        if (CollUtil.isEmpty(allTasks)) return;

        // 检查已创建的任务是否全部完成
        boolean allExistingDone = allTasks.stream().allMatch(t ->
                t.getTaskStatus() == TaskStatusEnum.SUCCESS
                        || t.getTaskStatus() == TaskStatusEnum.FAIL
                        || t.getTaskStatus() == TaskStatusEnum.CANCEL
                        || t.getTaskStatus() == TaskStatusEnum.TIMEOUT);
        if (!allExistingDone) return;

        // ★ 霸屏分支：霸屏进行中 + 霸屏任务全部终态 → 重置霸屏标记并重新调度剩余设备
        //    这段必须在 resolveExpectedTaskCount 之前，因为霸屏后还要继续派单，
        //    allTasks.size() 暂时 == expectedTotal 但事件不应结束。
        if (isScreenDominanceActive(eventId) && allScreenDominanceTasksDone(eventId)) {
            log.info("霸屏任务全部终态, 重置霸屏标记并重新调度事件, eventId={}", eventId);
            // 重置 CONTENT_STRATEGY.isFullScreen = false
            EventStrategy contentStrategy = eventStrategyRepository.getService().getOne(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
            if (contentStrategy != null) {
                contentStrategy.setIsFullScreen(false);
                eventStrategyRepository.getService().updateById(contentStrategy);
            }
            // 仅清除霸屏任务标记 Set（让下一轮霸屏重新计数）：
            //   dispatch:event:screen-dominance:{eventId}
            // R7：不再清空 dispatch:topic:used:{eventId}:*（话题已用行号），否则霸屏结束后话题评论
            //     从头复用，会再次发出已发过的评论。
            try {
                redisTemplate.delete("dispatch:event:screen-dominance:" + eventId);
                redisTemplate.delete("dispatch:event:screen-dominance-topic:" + eventId);
            } catch (Exception ex) {
                log.warn("清空霸屏任务集合失败, eventId={}", eventId, ex);
            }
            // 触发事件重新调度（@Async 异步，不阻塞当前回调）
            try {
                eventExecutionService.executeEvent(eventId, EventTypeEnum.EVENT);
            } catch (Exception ex) {
                log.error("霸屏结束后重新调度事件失败, eventId={}", eventId, ex);
            }
            // ★ 霸屏完成兜底：硬上限 hardCap < topic_content_quantity 时（如 3 < 5），
            //   executeEvent 可能因事件 endTime 已到、设备池耗尽等没能再派发新任务，
            //   本方法提前 return 后不会再有"任务完成 → signalIfEventAllDone"回调，
            //   事件状态会永远停在 STARTED。显式调一次 tryMaintainEventFinalStatus：
            //   - executeEvent 已派新任务（非终态 IN_EXECUTION/IN_QUEUE）→ 内部 allTerminal=false 直接 return
            //   - executeEvent 没派新任务（endTime 到 / 池耗尽）→ 3 个内容任务已终态 → 收敛到 FINISHED/FAILED
            // 不依赖 programCategory=PL 的兜底（L706-718）——霸屏事件 programCategory 不一定是 PL。
            try {
                contentScheduleService.tryMaintainEventFinalStatus(eventId);
            } catch (Exception csEx) {
                log.warn("霸屏收尾兜底维护事件状态异常, eventId={}", eventId, csEx);
            }
            return;
        }

        // 检查是否所有预期设备都已创建任务
        // 优先级：事件有话题（启用 ContentScheduleService 节奏路径）→ 期望任务数 = 话题绑设备总数
        //        否则 → 期望任务数 = event.totalDevices
        int expectedTotal = resolveExpectedTaskCount(event);
        if (allTasks.size() < expectedTotal) {
            log.info("事件任务尚未全部下发, eventId={}, existing={}, expected={}",
                    eventId, allTasks.size(), expectedTotal);
            return;
        }

        // LONG_STAY 事件同样需要更新事件最终状态：
        //   - 设备状态保持活跃由 checkStatus 中的 longStay 分支独立维护（SUCCESS/CANCEL+非离场任务保持活跃，FAIL/TIMEOUT/离场任务按失败次数维护）
        //   - 事件状态由 updateEventFinalStatus 统一改写为 FINISHED/FAILED
        //   原实现早返回 → 长时停留事件的任务即使全部完成，事件状态仍停留在 STARTED，前端误以为事件没结束
        if (isLongStayEvent(event.getTaskData())) {
            log.info("长时停留事件任务全部完成，开始更新事件最终状态, eventId={}", eventId);
        }

        // ★ 长时停留事件兜底：若 resolveExpectedTaskCount 因 totalDevices/topicBoundCount 计算异常
        //   （例如 event.totalDevices=0 但派了 1 单，或话题配置遗留）导致 expectedTotal > allTasks.size()
        //   提前 return → 事件状态停留在 STARTED，前端误以为事件没结束。这里在原 expectedTotal 检查之后
        //   再做一次"是否所有 dispatched 任务都已结束且确实属于该事件"的判定：
        //     - 若 isLongStayEvent → 跳过 expectedTotal 检查（每个 dispatched 任务跑完就算一轮结束）
        //     - 内容策略 LONG_STAY 也会在这里 FINISHED —— 这是用户期望的行为
        //       （event.endTime 后续还会再触发 scheduleAbsoluteTimeExit，但 FINISHED 是幂等覆盖）
        if (!isScreenDominanceActive(eventId)
                && isLongStayEvent(event.getTaskData())
                && event.getEventStatus() != ProjectEventStatusEnum.FINISHED
                && event.getEventStatus() != ProjectEventStatusEnum.FAILED
                && event.getEventStatus() != ProjectEventStatusEnum.CANCELLED) {
            boolean isEventType = allTasks.stream()
                    .anyMatch(t -> EventTypeEnum.EVENT == t.getTriggerType());
            if (isEventType) {
                log.info("长时停留事件兜底更新事件最终状态, eventId={}, allTasks={}",
                        eventId, allTasks.size());
                updateEventFinalStatus(event, allTasks);
                eventPublisher.publishEvent(new DispatchEventChangedEvent(
                        String.valueOf(event.getProjectId()), event.getId()));
                return;
            }
        }

        deviceCompletionRegistry.onDeviceCompleted(eventId);
        log.info("事件所有任务执行完毕，已通知等待方, eventId={}", eventId);

        // 全部完成后顺带更新事件最终状态（仅 EVENT 触发类型）
        boolean isEventType = allTasks.stream().anyMatch(t -> EventTypeEnum.EVENT == t.getTriggerType());
        if (isEventType) {
            updateEventFinalStatus(event, allTasks);
        }
    }

    /**
     * 判断事件是否处于霸屏进行中：CONTENT_STRATEGY.isFullScreen = true。
     */
    private boolean isScreenDominanceActive(Long eventId) {
        try {
            EventStrategy s = eventStrategyRepository.getService().getOne(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
            return s != null && Boolean.TRUE.equals(s.getIsFullScreen());
        } catch (Exception e) {
            log.warn("查询霸屏标记异常, eventId={}", eventId, e);
            return false;
        }
    }

    /**
     * 判断事件的霸屏派单任务是否全部终态。
     * <p>
     * 霸屏任务由 {@code ContentScheduleService.scheduleImmediate} 在 fire 时写入
     * Redis Set {@code dispatch:event:screen-dominance:{eventId}}，元素是 DispatchJobTask.id 字符串。
     * 任务来源识别**不依赖 taskName 后缀**——最小侵入，只用 Redis 一份标记。
     * <p>
     * 集合为空（霸屏未触发过）→ 返回 true，不影响主流程。
     */
    private boolean allScreenDominanceTasksDone(Long eventId) {
        try {
            String key = "dispatch:event:screen-dominance:" + eventId;
            Set<Object> ids = redisTemplate.opsForSet().members(key);
            if (CollUtil.isEmpty(ids)) {
                return true;
            }
            List<Long> jobTaskIds = ids.stream()
                    .map(this::toLongSafely)
                    .filter(Objects::nonNull)
                    .toList();
            if (jobTaskIds.isEmpty()) {
                return true;
            }
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().listByIds(jobTaskIds);
            if (CollUtil.isEmpty(tasks)) {
                // Redis 里有但 DB 里查不到（重启后 ID 重用）→ 当作"任务不存在"算终态
                return true;
            }
            return tasks.stream().allMatch(t ->
                    t.getTaskStatus() == TaskStatusEnum.SUCCESS
                            || t.getTaskStatus() == TaskStatusEnum.FAIL
                            || t.getTaskStatus() == TaskStatusEnum.CANCEL
                            || t.getTaskStatus() == TaskStatusEnum.TIMEOUT);
        } catch (Exception e) {
            log.warn("查询霸屏任务状态异常, eventId={}", eventId, e);
            return false;
        }
    }

    private Long toLongSafely(Object o) {
        if (o == null) return null;
        try {
            return Long.parseLong(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 用 SCAN 替代 KEYS 按前缀批量删除 Redis 键（生产环境禁用 KEYS）。
     * <p>
     * 霸屏结束后清空事件维度的 Redis 状态：
     * <ul>
     *     <li>{@code dispatch:event:screen-dominance:{eventId}} — 霸屏派单任务 Set</li>
     *     <li>{@code dispatch:topic:used:{eventId}:*} — 话题内容已用行号 Set（一个事件下可能有多个话题）</li>
     * </ul>
     */
    private void scanDeleteByPrefix(String prefix) {
        if (StrUtil.isBlank(prefix)) {
            return;
        }
        ScanOptions options = ScanOptions.scanOptions().match(prefix + "*").count(200).build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            List<String> batch = new ArrayList<>(256);
            while (cursor.hasNext()) {
                batch.add(cursor.next());
                if (batch.size() >= 200) {
                    redisTemplate.delete(batch);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                redisTemplate.delete(batch);
            }
        } catch (Exception e) {
            log.warn("霸屏结束 SCAN 删除前缀键异常, prefix={}", prefix, e);
        }
    }

    /**
     * 解析事件期望任务总数。
     * <p>
     * 行为策略：
     * <ul>
     *     <li>事件下有任何话题且话题内容池非空 → 返回"各话题内容池行数总和"
     *         （设备复用派发场景下，期望任务数 = 总内容数，而不是设备数）</li>
     *     <li>事件无话题或话题内容池全空 → 返回话题绑设备总数（每台设备派一单）</li>
     *     <li>以上都为空 → 返回 event.totalDevices</li>
     * </ul>
     * <p>
     * 背景：事件绑定话题且内容池行数 > 绑设备数时，ContentScheduleService 的续派 watcher
     * 会复用设备派发剩余内容行。如果仍按"绑设备数"做 expectedTotal，会在第一轮派单完成后
     * 就判定"事件已全部完成"并把事件置为 FINISHED，导致续派 watcher 提前取消、剩余内容行无法派发。
     */
    private int resolveExpectedTaskCount(DispatchEvent event) {
        Long eventId = event.getId();

        // 1) 累计事件下所有话题的内容池行数
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
        int totalContentLines = 0;
        if (CollUtil.isNotEmpty(topics)) {
            for (DispatchTopic t : topics) {
                String raw = StrUtil.isNotBlank(t.getContent())
                        ? t.getContent() : t.getPresetTopicPoolContent();
                if (StrUtil.isNotBlank(raw)) {
                    totalContentLines += raw.split("\n").length;
                }
            }
        }
        if (totalContentLines > 0) {
            // ★ 设备复用场景：期望任务数 = 内容池行数总和
            //   例：2 台设备 + 4 条内容 → expectedTotal = 4（watcher 续派 2 次）
            log.debug("resolveExpectedTaskCount: 设备复用场景, eventId={}, totalContentLines={}",
                    eventId, totalContentLines);
            return totalContentLines;
        }

        // 2) 退化：按话题绑设备总数（每台派一单，无复用）
        long topicBoundCount = dispatchTopicDeviceRepository.getService().count(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, eventId)
                        .isNotNull(DispatchTopicDevice::getDeviceId));
        if (topicBoundCount > 0) {
            return (int) topicBoundCount;
        }

        // 3) 兜底：event.totalDevices
        return event.getTotalDevices() != null ? event.getTotalDevices() : 0;
    }

    /**
     * 更新事件最终状态：仅看 {@code EVENT} 触发类型的任务，WATER_LEVEL（水位入场/离场）任务的
     * 失败不影响事件最终状态。
     * <p>
     * 规则：
     * <ul>
     *     <li>任意 {@code EVENT} 任务 FAIL 或 TIMEOUT → 事件置 FAILED</li>
     *     <li>全部 {@code EVENT} 任务为 SUCCESS / CANCEL → 事件置 FINISHED</li>
     * </ul>
     * <p>
     * 防御性守卫：只要任务列表中存在非终态（{@code IN_EXECUTION} / {@code BE_EXECUTED} / {@code IN_QUEUE}）
     * 任务，本方法直接 return，不更新事件状态。即使任务状态发生窗口期（上游调用方在
     * {@code allExistingDone} 检查与本方法执行之间又被插入了新任务）也应保持事件原有状态，
     * 避免事件被错误标 FAILED。
     */
    private void updateEventFinalStatus(DispatchEvent event, List<DispatchJobTask> allTasks) {
        // ★ 防御性检查：所有任务必须都是终态，否则放弃更新事件状态
        //   终态 = SUCCESS / FAIL / CANCEL / TIMEOUT
        //   非终态（IN_EXECUTION / BE_EXECUTED / IN_QUEUE / null）→ 直接 return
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
            log.warn("updateEventFinalStatus: 检测到非终态任务, 放弃更新事件状态, eventId={}, 非终态任务数={}",
                    event.getId(), nonTerminalCount);
            return;
        }

        // ★ 只对 EVENT 触发类型的任务判断成功/失败。
        //   WATER_LEVEL 任务的失败/超时不应让整个事件失败 —— 否则水位监控在项目末期的
        //   几次失败就会让事件被错误标 FAILED，前端误以为事件没成功完成。
        // ★ 排除离场任务（taskName 含"离场"）：
        //   离场是事件结束后的清理动作（事件结束后由 scheduleAbsoluteTimeExit / LINEAR_EXIT
        //   节奏触发，或事件被标 FAILED 后补触发），不应参与事件本身的成功/失败判定。
        //   旧实现会把离场 SUCCESS 算进 eventTasks，反向覆盖事件为 FINISHED：
        //     1) 原任务过半失败 → updateEventFinalStatus 写 FAILED
        //     2) 触发离场 → 离场任务 SUCCESS
        //     3) signalIfEventAllDone 看到全终态 → 再次 updateEventFinalStatus
        //        → 这次 failedCount 不再过半（离场是 SUCCESS） → 事件被改成 FINISHED ❌
        //   排除离场后，eventTasks 仅包含"事件本体的入场/任务派单"，过半失败判定与事件真实语义对齐。
        List<DispatchJobTask> eventTasks = allTasks.stream()
                .filter(t -> EventTypeEnum.EVENT == t.getTriggerType())
                .filter(t -> StrUtil.isBlank(t.getTaskName()) || !t.getTaskName().contains("离场"))
                .toList();
        long failedCount = eventTasks.stream()
                .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL
                        || t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                .count();
        // 终态口径（B8，用户确认）：失败率 = (FAIL+TIMEOUT) / (总 - CANCEL)；≥ 风控失败率阈值 → FAILED，
        // 有失败但低于阈值 → FINISHED；全部 CANCEL → CANCELLED。纯水位事件（无 EVENT 任务）→ FINISHED。
        long totalEventTasks = eventTasks.size();
        double threshold = EventFinalStatusPolicy.loadThreshold(eventStrategyRepository, event.getId());
        ProjectEventStatusEnum resolved = EventFinalStatusPolicy.resolve(eventTasks, threshold);
        event.setEventStatus(resolved);
        if (resolved == ProjectEventStatusEnum.FINISHED) {
            resetScreenDominance(event);
        }
        dispatchEventRepository.getService().updateById(event);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(event.getProjectId()), event.getId()));
        log.info("事件最终状态已更新, eventId={}, status={}, eventTasks={}, failedCount={}, threshold={}, rate={}, allTasks={}",
                event.getId(), event.getEventStatus(), eventTasks.size(), failedCount, threshold,
                failedCount + "/" + totalEventTasks + "("
                        + (totalEventTasks > 0 ? String.format("%.1f", failedCount * 100.0 / totalEventTasks) : "0.0")
                        + "%)",
                allTasks.size());
    }

    /**
     * 任务通过取消路径到达终态后，维护事件最终状态。
     * <p>
     * 与 {@link #updateEventFinalStatus} 的差别：本方法新增
     * 「EVENT 任务全 CANCEL → 事件 CANCELLED」的收敛规则，与
     * {@code DispatchCoreServiceImpl.TerminationEvent}（整个事件被强制终止时置 CANCELLED）语义对齐。
     * <p>
     * 调用方：{@code SystemTaskLogServiceImpl.cancelTask}（取消任务主记录更新后）。
     * <p>
     * 防御策略：
     * <ul>
     *     <li>eventId 为空直接 return（非事件触发的任务）</li>
     *     <li>事件已处于 FINISHED / FAILED / CANCELLED 直接 return（幂等防御）</li>
     *     <li>EVENT 触发类型的任务存在非终态直接 return（避免部分收敛）</li>
     *     <li>EVENT 任务为空直接 return（纯水位事件不在此维护）</li>
     * </ul>
     */
    public void handleEventAfterTaskCancelled(Long eventId, Long projectId) {
        if (eventId == null) {
            return;
        }
        DispatchEvent event = dispatchEventRepository.getService().getById(eventId);
        if (event == null) {
            log.debug("handleEventAfterTaskCancelled: 事件不存在, eventId={}", eventId);
            return;
        }
        ProjectEventStatusEnum current = event.getEventStatus();
        if (current == ProjectEventStatusEnum.FINISHED
                || current == ProjectEventStatusEnum.FAILED
                || current == ProjectEventStatusEnum.CANCELLED) {
            log.debug("handleEventAfterTaskCancelled: 事件已终态, 跳过, eventId={}, current={}",
                    eventId, current);
            return;
        }

        List<DispatchJobTask> allTasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eventId));
        if (CollUtil.isEmpty(allTasks)) {
            return;
        }

        // 仅看 EVENT 触发类型的任务；WATER_LEVEL 任务的失败/超时不影响事件最终状态
        // （与 updateEventFinalStatus:1213-1215 的过滤规则一致）
        List<DispatchJobTask> eventTasks = allTasks.stream()
                .filter(t -> EventTypeEnum.EVENT == t.getTriggerType())
                .toList();
        if (eventTasks.isEmpty()) {
            log.debug("handleEventAfterTaskCancelled: 事件下无 EVENT 任务, eventId={}", eventId);
            return;
        }

        // 全部终态才收敛（非终态说明还有任务在跑或排队，不应推进事件状态）
        boolean allTerminal = eventTasks.stream().allMatch(t -> {
            if (t == null || t.getTaskStatus() == null) return false;
            TaskStatusEnum s = t.getTaskStatus();
            return s == TaskStatusEnum.SUCCESS
                    || s == TaskStatusEnum.FAIL
                    || s == TaskStatusEnum.CANCEL
                    || s == TaskStatusEnum.TIMEOUT;
        });
        if (!allTerminal) {
            log.debug("handleEventAfterTaskCancelled: EVENT 任务存在非终态, 跳过, eventId={}", eventId);
            return;
        }

        long failedCount = eventTasks.stream()
                .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL
                        || t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                .count();
        long cancelCount = eventTasks.stream()
                .filter(t -> t.getTaskStatus() == TaskStatusEnum.CANCEL)
                .count();

        // 与 updateEventFinalStatus 同一口径（B8）：失败率排除 CANCEL，≥ 阈值 FAILED，否则 FINISHED，全 CANCEL → CANCELLED
        ProjectEventStatusEnum newStatus = EventFinalStatusPolicy.resolve(
                eventTasks, EventFinalStatusPolicy.loadThreshold(eventStrategyRepository, event.getId()));
        event.setEventStatus(newStatus);
        dispatchEventRepository.getService().updateById(event);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(event.getProjectId()), event.getId()));
        log.info("handleEventAfterTaskCancelled: 事件状态已更新, eventId={}, from={}, to={}, eventTasks={}, failedCount={}, cancelCount={}",
                event.getId(), current, newStatus, eventTasks.size(), failedCount, cancelCount);
    }

    private void resetScreenDominance(DispatchEvent event) {
        try {
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
            if (CollUtil.isNotEmpty(strategies)) {
                EventStrategy es = strategies.get(0);
                es.setIsFullScreen(false);
                eventStrategyRepository.getService().updateById(es);
            }
        } catch (Exception e) {
            log.warn("重置全屏标记失败, eventId={}", event.getId(), e);
        }
    }

    /** R19：按任务终态维护 RC 入场设备保留标记（见调用处说明）。 */
    void maintainRcReservation(DispatchJobTask jobTask, TaskStatusEnum taskStatus, Long projectId, String deviceId) {
        if (rcReservedDeviceRegistry == null || jobTask == null || projectId == null || StrUtil.isBlank(deviceId)) {
            return;
        }
        if (MobileTaskCategory.RC.equals(jobTask.getProgramCategory())) {
            if (TaskStatusEnum.SUCCESS.equals(taskStatus)) {
                rcReservedDeviceRegistry.reserve(projectId, deviceId);
            } else if (TaskStatusEnum.FAIL.equals(taskStatus) || TaskStatusEnum.CANCEL.equals(taskStatus)
                    || TaskStatusEnum.TIMEOUT.equals(taskStatus)) {
                rcReservedDeviceRegistry.release(projectId, deviceId);
            }
        } else if (MobileTaskCategory.LC.equals(jobTask.getProgramCategory())
                && TaskStatusEnum.SUCCESS.equals(taskStatus)) {
            rcReservedDeviceRegistry.release(projectId, deviceId);
        }
    }

    private void releaseDeviceToPool(Long projectId, String deviceId) {
        if (isBoundToActiveLongStayEvent(projectId, deviceId)) {
            log.info("设备被长时停留事件占用，保持活跃, deviceId={}, projectId={}", deviceId, projectId);
            return;
        }
        // ★ 三次检查：设备还有 IN_EXECUTION 任务时不释放回 IDLE。
        //   场景：旧任务 X 完成回调触发本方法，但设备已被另一个新任务 A 派发（A 正在执行）。
        //   若直接 set IDLE，新任务 A 还在执行但设备状态变成 IDLE，前端/调度会误以为设备空闲。
        //   此时应保持 ACTIVE，等所有 IN_EXECUTION 任务都完成后再释放。
        long inExecution = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
        if (inExecution > 0) {
            log.info("设备仍有 {} 个 IN_EXECUTION 任务，保持活跃, deviceId={}, projectId={}",
                    inExecution, deviceId, projectId);
            return;
        }
        // 二次检查：失败 >= FAILURE_COUNT_THRESHOLD 次的设备不允许释放回池
        long fail = countDeviceFailures(projectId, deviceId);
        if (RiskPolicy.isDeviceFailureReached(fail)) {
            log.warn("风控设备释放回池被拦截: deviceId={}, failCount={}, state=EXCEPTION", deviceId, fail);
            deviceStatusService.markException(projectId, List.of(deviceId));
            return;
        }
        // ★ 人工调度禁用的设备：保持 DISABLED，不恢复 IDLE
        //   （用户点击"调度禁用"后，在途任务自然完成，但设备仍应被排除出调度候选池）
        if (deviceDisableCacheService.isManuallyDisabled(projectId, deviceId)) {
            log.info("设备人工禁用中，释放时保持 DISABLED 不恢复 IDLE, deviceId={}, projectId={}", deviceId, projectId);
            return;
        }
        // 统一入口：一次 SQL 释放回 IDLE（DISABLED 行本就不会被改），有行被改时推送设备池 WS
        if (deviceStatusService.releaseToIdle(projectId, List.of(deviceId))) {
            log.info("设备释放回池, deviceId={}, projectId={}", deviceId, projectId);
        }
    }

    /**
     * 水位任务失败/超时：按设备失败次数决定状态。
     * <ul>
     *     <li>失败（含超时）>= 5 次 → EXCEPTION（风控禁用）</li>
     *     <li>失败 < 5 次 → IDLE（可继续派单）</li>
     *     <li>长时停留事件占用中 → 保持 ACTIVE（不打扰占用状态）</li>
     * </ul>
     * 与 {@link #releaseDeviceToPool} 同源的逻辑（按失败次数决定设备状态），但入口是水位任务失败回调而非离场任务完成回调。
     */
    private void handleWaterLevelFailure(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) return;
        // 长时停留事件占用中 → 保持 ACTIVE（与 releaseDeviceToPool 一致语义）
        if (isBoundToActiveLongStayEvent(projectId, deviceId)) {
            log.info("水位任务失败但设备被长时停留事件占用, 保持 ACTIVE, deviceId={}, projectId={}", deviceId, projectId);
            return;
        }
        try {
            // 累计该设备在本项目下 FAIL + TIMEOUT 的任务数，决定 EXCEPTION / IDLE
            long fail = countDeviceFailures(projectId, deviceId);
            ProjectAccountStatusEnum targetStatus = DeviceStatusService.targetByFailCount(fail);
            log.info("水位任务失败后设备状态更新: deviceId={}, failCount={}, 状态→{}", deviceId, fail, targetStatus);
            // 统一入口（含 DISABLED 保护与设备池 WS 推送）
            deviceStatusService.settleAfterTask(projectId, deviceId, fail, false, null);
        } catch (Exception ex) {
            log.error("水位任务失败处理异常, projectId={}, deviceId={}", projectId, deviceId, ex);
        }
    }

    /**
     * 水位离场完成后释放设备到 IDLE/EXCEPTION —— releaseDeviceToPool 的水位离场专用旁路。
     * <p>
     * 与 {@link #releaseDeviceToPool} / {@link #handleWaterLevelFailure} 的差别：
     * <ul>
     *     <li><b>不做 LONG_STAY 绑定检查</b>：水位离场是"直播间超员 → 必须腾位置"的硬性动作，
     *         不能因设备被 LONG_STAY 事件占用就拦下不释放 → 否则 performWaterLevelExit 选中 LONG_STAY
     *         设备发起离场后永远释放不出去，下一分钟又被选中 → 死循环。</li>
     *     <li><b>不影响 LONG_STAY 逻辑</b>：本方法只在"水位离场 SUCCESS / FAIL / TIMEOUT"
     *         三个回调点调用，LONG_STAY 事件本身的派单、keepActive、isBoundToActiveLongStayEvent 等
     *         逻辑全部不动。</li>
     *     <li><b>保留 IN_EXECUTION 检查</b>：设备还在跑别的任务时不释放（避免打断 EVENT 派单链）。</li>
     *     <li><b>保留失败次数检查</b>：failCount >= 5 → EXCEPTION，否则 IDLE（与 releaseDeviceToPool 一致）。</li>
     * </ul>
     */
    private void releaseDeviceAfterWaterLevelExit(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) return;
        try {
            // 仍有 IN_EXECUTION 任务时不释放（与 releaseDeviceToPool 语义一致）
            long inExecution = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            if (inExecution > 0) {
                log.info("水位离场后设备仍有 {} 个 IN_EXECUTION 任务, 保持活跃, deviceId={}, projectId={}",
                        inExecution, deviceId, projectId);
                return;
            }
            // 按失败次数决定 IDLE / EXCEPTION（与 releaseDeviceToPool 一致,无 LONG_STAY 检查）
            updateDeviceStatusByFailures(projectId, deviceId, null, "水位离场释放");
        } catch (Exception ex) {
            log.error("水位离场设备释放异常, projectId={}, deviceId={}", projectId, deviceId, ex);
        }
    }

    private boolean isBoundToActiveLongStayEvent(Long projectId, String deviceId) {
        try {
            List<DispatchJobTask> completedTasks = dispatchJobTaskRepository.getService().list(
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
                        && isLongStayEvent(event.getTaskData())) {
                    return true;
                }
            }
        } catch (Exception e) {
            log.warn("查询设备长时停留绑定异常, deviceId={}, projectId={}", deviceId, projectId, e);
        }
        return false;
    }

    private boolean isLongStayEvent(Map<String, Object> taskData) {
        if (taskData == null) return false;
        return "LONG_STAY".equals(taskData.get("event_mode"))
                || "LONG_STAY".equals(taskData.get("eventMode"));
    }

    private ExitRhythmEnum readExitRhythmType(Long eventId) {
        if (eventId == null) return null;
        try {
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
            if (CollUtil.isNotEmpty(strategies)) {
                Map<String, Object> content = strategies.get(0).getContent();
                if (content != null && content.containsKey("exitRhythm")) {
                    Object exitRhythmVal = content.get("exitRhythm");
                    String exitRhythmStr = exitRhythmVal instanceof String s ? s
                            : exitRhythmVal instanceof Enum<?> e ? e.name() : null;
                    if (exitRhythmStr != null) {
                        return ExitRhythmEnum.valueOf(exitRhythmStr);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("读取离场节奏配置异常, eventId={}", eventId, e);
        }
        // 默认为 DIRECT_EXIT（兼容无配置的场景）
        return ExitRhythmEnum.DIRECT_EXIT;
    }

    private boolean evaluateDeviceRisk(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) return false;
        try {
            long fail = countDeviceFailures(projectId, deviceId);
            log.info("风控评估: deviceId={}, failCount={}", deviceId, fail);

            if (RiskPolicy.isDeviceFailureReached(fail)) {
                deviceStatusService.markException(projectId, List.of(deviceId));
                log.warn("风控触发-设备禁用: deviceId={}, failCount={}", deviceId, fail);
                return true;
            }
        } catch (Exception e) {
            log.error("风控评估异常, projectId={}, deviceId={}", projectId, deviceId, e);
        }
        return false;
    }

    private void evaluateEventRisk(Long eventId, Long projectId, TaskStatusEnum taskStatus) {
        if (eventId == null || projectId == null) return;
        try {
            List<EventStrategy> riskStrategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            if (CollUtil.isEmpty(riskStrategies)) return;

            EventStrategy eventStrategy = riskStrategies.get(0);
            RiskConfig riskConfig = RiskConfig.fromMap(eventStrategy.getContent());
            riskConfig.applyDefaults();

            double threshold = RiskPolicy.resolveFailureRateThreshold(riskConfig);
            // 默认值是"最保守"行为——PAUSED（事件不结束、可恢复），而不是 FAILED（事件结束、需要手动重开）。
            // 要失败必须显式配置 GLOBAL_EXIT；未知 actionType 一律按 PAUSE 处理。
            String actionType = RiskPolicy.resolveActionType(riskConfig, eventId);

            // 任务失败时累加事件风控策略的失败次数（原子自增，避免并发任务回调丢失更新）
            if (TaskStatusEnum.FAIL.equals(taskStatus)) {
                eventStrategyRepository.getService().update(
                        new LambdaUpdateWrapper<EventStrategy>()
                                .eq(EventStrategy::getId, eventStrategy.getId())
                                .setSql("failure_count = COALESCE(failure_count, 0) + 1"));
                int updatedCount = (eventStrategy.getFailureCount() != null
                        ? eventStrategy.getFailureCount() : 0) + 1;
                eventStrategy.setFailureCount(updatedCount);
                log.info("事件风控失败次数累加: eventId={}, failureCount={}", eventId, updatedCount);
            }

            List<DispatchJobTask> eventTasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId));
            if (CollUtil.isEmpty(eventTasks)) return;

            DispatchEvent riskEvent = dispatchEventRepository.getService().getById(eventId);
            if (riskEvent == null) return;

            int failureCount = eventStrategy.getFailureCount() != null
                    ? eventStrategy.getFailureCount() : 0;
            // ★ P0-1 修复：分母从 totalDevices（计划设备数）改为 eventTasks.size()（实际已下发任务数）。
            //   原因：少机/单机事件下，1/1=100% 必熔断，与"累计失败率"语义不符。
            //   实际已下发的任务数才是真正的样本基数。
            // 同时加最小样本门槛（>= MIN_FAILURE_SAMPLE），避免首单就熔断。
            int totalDevices = riskEvent.getTotalDevices() != null
                    ? riskEvent.getTotalDevices() : 0;
            int actualSampleSize = eventTasks.size();
            final int MIN_FAILURE_SAMPLE = RiskPolicy.minFailureSample(totalDevices);
            if (actualSampleSize < MIN_FAILURE_SAMPLE) {
                log.info("事件风控评估: 样本不足, 跳过熔断, eventId={}, sample={}, required={}",
                        eventId, actualSampleSize, MIN_FAILURE_SAMPLE);
                return;
            }
            double failureRate = RiskPolicy.failureRate(failureCount, actualSampleSize);

            log.info("事件风控评估: eventId={}, fail={}/sample={} (planned={}), rate={}%, threshold={}%, actionType={}",
                    eventId, failureCount, actualSampleSize, totalDevices,
                    String.format("%.1f", failureRate * 100),
                    String.format("%.1f", threshold * 100),
                    actionType);

            if (RiskPolicy.evaluateEvent(failureCount, actualSampleSize, totalDevices, threshold)
                    != RiskPolicy.EventRiskVerdict.TRIGGERED) return;

            // 查找事件下所有未完成（非终态）的任务
            // R4：风控取消范围不包含离场(LC)任务本身 —— 离场任务应跑完并按 DeviceStatusService 规则释放设备
            //（此前「离场任务全部维护成取消」会让熔断后离场被取消、设备一直不释放）。「暂停=取消」语义对入场/内容任务不变。
            List<DispatchJobTask> pendingTasks = eventTasks.stream()
                    .filter(t -> !EventExecutionService.isExitJobTask(t))
                    .filter(t -> t.getTaskStatus() != TaskStatusEnum.SUCCESS
                            && t.getTaskStatus() != TaskStatusEnum.FAIL
                            && t.getTaskStatus() != TaskStatusEnum.CANCEL
                            && t.getTaskStatus() != TaskStatusEnum.TIMEOUT)
                    .toList();

            log.warn("熔断触发: eventId={}, fail={}/{}, rate={}%, actionType={}, pendingTasks={}",
                    eventId, failureCount, totalDevices,
                    String.format("%.1f", failureRate * 100),
                    actionType, pendingTasks.size());

            // 与 EventExecutionService.evaluateAndEnforceRisk 共用同一动作实现，保证同一 actionType 行为一致：
            //   GLOBAL_PAUSE → 暂停；GLOBAL_PAUSE_DECAY_EXIT → 暂停 + 自然衰减离场；GLOBAL_EXIT → 取消 + 衰减离场 + FAILED。
            //   （修复：原先 pendingTasks 为空时，即使是 GLOBAL_PAUSE 也会落到"写 FAILED"）
            eventExecutionService.enforceRiskAction(riskEvent, projectId, actionType, pendingTasks,
                    () -> areAllEventTasksTerminal(eventId));
        } catch (Exception e) {
            log.error("事件风控评估异常, eventId={}", eventId, e);
        }
    }

    /**
     * 检查事件下所有任务是否都处于终态（SUCCESS / FAIL / CANCEL / TIMEOUT）。
     * <p>
     * 用于在更新事件状态前做最终防御检查：只要还有任何任务处于非终态（{@code IN_EXECUTION} /
     * {@code BE_EXECUTED} / {@code IN_QUEUE} / 状态为 null），方法返回 false，调用方应放弃
     * 修改事件状态。
     * <p>
     * 用户要求：评论事件还在执行中时，事件不应被错误标 FAILED；只要任务未到终态，事件状态保持不变。
     */
    private boolean areAllEventTasksTerminal(Long eventId) {
        if (eventId == null) return false;
        try {
            List<DispatchJobTask> all = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eventId));
            if (CollUtil.isEmpty(all)) return true;  // 没有任务也算"全部终态"（不阻塞状态变更）
            // R4：离场任务不参与判断（熔断不取消它，它独立跑完并释放设备）
            return all.stream().filter(t -> !EventExecutionService.isExitJobTask(t)).allMatch(t -> {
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
     * 每轮执行的稳定标识：startTime → endTime → rpaJobId 哈希。
     * 同一轮回调重发命中同一 eventId；重跑会产生新的时间。
     */
    private String taskRunKey(SystemTaskLog systemTaskLog) {
        if (systemTaskLog == null) return "0";
        if (systemTaskLog.getStartTime() != null) {
            // 正常链路 startTime 每轮重跑都会重置；保持毫秒格式，长度 13
            return String.valueOf(systemTaskLog.getStartTime()
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        // 同步失败可能只有 endTime，没有 startTime/rpaJobId
        if (systemTaskLog.getEndTime() != null) {
            return String.valueOf(systemTaskLog.getEndTime()
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        if (StrUtil.isNotBlank(systemTaskLog.getRpaJobId())) {
            // rpaJobId 最长 255，不能直接拼；取 16 位哈希，event_id 总长 59
            return cn.hutool.crypto.digest.DigestUtil
                    .sha256Hex(systemTaskLog.getRpaJobId()).substring(0, 16);
        }
        return "0";
    }

}
