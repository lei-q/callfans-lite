package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.utils.EmptyUtil;
import cn.hutool.core.util.StrUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.CacheTask;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import cn.callfans.social.api.config.api.repository.AccountInfoRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 定时扫描待执行任务。
 * <p>
 * 触达点：每 10 秒扫一次 Redis {@code toDoTask*} 队列。
 * <p>
 * 本类只承担"调度决策"（何时该执行）：
 * <ol>
 *     <li>统计运行中任务数，超过 20 不再启动新任务</li>
 *     <li>一级缓存占位（避免同一设备并发执行）</li>
 *     <li>READY 才弹出队列并交给 {@link TaskExecutorService#submit} 提交（AIBOX 设备由派发窗口按优先级出队）</li>
 * </ol>
 * <b>AIBOX_L02 设备的槽位抢占（AIBOX 容量/换机）已下沉到 {@link TaskExecutorService#execute} 内部，
 * 由其统一处理</b>。这样无论任务从本定时扫描、{@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer}
 * （RocketMQ/XxlJob）还是其他未来入口进来，AIBOX_L02 设备都遵循"按规则开启"的抢占语义，不会被绕过。
 * <p>
 * 执行/入队动作本身已下沉到 {@link TaskExecutorService}，与 {@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer} 共享同一份代码。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class TaskScheduled {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private ISystemTaskService taskService;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    @SuppressWarnings("unused")
    private IMobileSuiteOrgService mobileSuiteOrgService;

    @Resource
    private IApplicationManagementService applicationManagementService;

    @Resource
    @SuppressWarnings("unused")
    private ISystemTaskLogService systemTaskLogService;

    @Resource
    private AccountInfoRepository accountInfoRepository;

    @Resource
    private TaskExecutorService taskExecutorService;
    @Resource
    private BoardQueueService boardQueueService;
    @Resource
    private SlotAdmissionService slotAdmissionService;
    @Resource
    private QueueDiagnosisService queueDiagnosisService;
    @Resource
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    /** 扫描唤醒盒子探测节流 key 前缀：aibox:queueWake:{nodeIp} */
    private static final String WAKE_PROBE_KEY_PREFIX = "aibox:queueWake:";
    /** 同一板卡两次盒子探测的最小间隔（秒） */
    private static final long WAKE_PROBE_SECONDS = 30L;
    /** 每轮扫描最多探测的板卡数，避免同步 HTTP 探测阻塞扫描线程 */
    private static final int WAKE_MAX_NODES_PER_ROUND = 5;

    // 每 10 秒执行一次
    @Scheduled(cron = "*/10 * * * * ?")
    public void scanToDoTask() {
        // 1) 统计运行中任务数（taskExecutorService 内已封装扫描 + 计数）
        long currentRunningCount = taskExecutorService.countRunningTasks();

        // 超过 20 不再启动新任务
        if (currentRunningCount >= 20) {
            // 占位键 task/{deviceIp} TTL 1h，RPA 未回调/回调 IP 不一致时会残留，
            // 累计到 20 个就再也起不了新任务（表现为所有任务一直"队列中"且设备不开机）。
            log.warn("运行中占位数已达上限 20, 本轮不启动新任务; 若并非真有 20 个任务在执行, 检查是否存在残留的 task/* 键");
            return;
        }

        int remainingSlots = 20 - (int) currentRunningCount;

        // 2) 扫 toDoTask* 的 key
        ScanOptions scanOptions = ScanOptions.scanOptions().match("toDoTask*").build();
        try (Cursor<String> cursor = redisTemplate.scan(scanOptions)) {

        String key = "";
        SystemTaskMessageDTO taskMessage = null;
        int startedTasks = 0;

        while (cursor.hasNext() && startedTasks < remainingSlots) {
            String currentKey = "";
            SystemTaskMessageDTO currentMsg = null;
            String occupiedIp = null;
            boolean popped = false;
            boolean submitted = false;
            try {
                currentKey = cursor.next();
                key = currentKey;
                // 获取二级缓存值
                taskMessage = (SystemTaskMessageDTO) redisTemplate.opsForList().index(key, 0);
                currentMsg = taskMessage;
                if (EmptyUtil.isNullOrEmpty(taskMessage)) {
                    continue;
                }
                MobileDevice mobileDevice = mobileDeviceService.getById(taskMessage.getDeviceId());
                if (EmptyUtil.isNullOrEmpty(mobileDevice)) {
                    // 只跳过这一条：用 return 会中断整轮扫描，一条设备已删除的残留消息
                    // 就能让队列里其它任务永远排不上（一直显示队列中）。
                    log.warn("队列消息对应设备不存在, 跳过, key={}, deviceId={}", key, taskMessage.getDeviceId());
                    queueDiagnosisService.diagnoseQueued(
                            "", taskMessage,
                            TaskQueueReasonEnum.BOARD_UNREACHABLE, "队列消息对应设备不存在");
                    continue;
                }

                if (EmptyUtil.isNotNullOrEmpty(taskMessage.getSystemTask())) {
                    SystemTaskLog systemTaskLog = taskMessage.getSystemTaskLog();

                    // 3) 一级缓存占位（先占位再做决策，避免任务进入 RUN_PROCESS 中途才发现队列已被另一实例弹出）
                    if (!taskExecutorService.tryOccupy(mobileDevice.getDeviceIp())) {
                        // 该设备已有占位（上一条任务还没回调释放），任务会一直留在队列里
                        log.warn("设备已有运行中任务占位, 本轮跳过, deviceIp={}, key={}",
                                mobileDevice.getDeviceIp(), key);
                        // 排队诊断：把"设备被占 / 上次任务未释放"写进任务 AI 诊断日志
                        queueDiagnosisService.diagnoseQueued(
                                mobileDevice.getNodeIp(), taskMessage,
                                TaskQueueReasonEnum.DEVICE_BUSY,
                                "设备 " + mobileDevice.getDeviceIp() + " 仍有上一任务的占位未释放");
                        continue;
                    }

                    occupiedIp = mobileDevice.getDeviceIp();

                    // 4) 弹出队列 + 计数
                    redisTemplate.opsForList().leftPop(key);
                    popped = true;
                    startedTasks++;

                    // 5) 查应用信息（applicationManagement 为空时直接返回）
                    ApplicationManagement applicationManagement =
                            applicationManagementService.getById(taskMessage.getSystemTask().getAppId());
                    if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
                        // 释放一级缓存占位并放回队列头，等应用配置恢复后重试（不能把消息吞掉让任务永远排队）
                        taskExecutorService.releaseOccupy(mobileDevice.getDeviceIp());
                        occupiedIp = null;
                        if (popped) {
                            redisTemplate.opsForList().leftPush(key, taskMessage);
                            popped = false;
                            startedTasks--;
                        }
                        log.warn("队列消息对应应用不存在, 跳过, key={}, appId={}",
                                key, taskMessage.getSystemTask().getAppId());
                        continue;
                    }

                    // 6) 交给 TaskExecutorService 提交任务（含 AIBOX 抢占 + 跑 RPA + 保存 + 回写 + 发事件）；
                    //    AIBOX 设备会先入板卡队列，由派发窗口按优先级统一出队
                    taskExecutorService.submit(taskMessage, mobileDevice, applicationManagement);
                    submitted = true;
                    occupiedIp = null; // 交给下游执行/排队后占位由下游管理，失败不再重复释放

                    // 9) 更新用户维度的 cacheTask（"我的任务"列表）；缓存刷新失败不能影响已提交的主流程
                    try {
                        refreshUserCacheTask(taskMessage, systemTaskLog, applicationManagement);
                    } catch (Exception cacheEx) {
                        log.warn("刷新用户任务缓存失败(不影响任务执行), key={}, err={}", key, cacheEx.getMessage());
                    }
                } else {
                    // ============ accountInfo 路径（systemTask 为空）============
                    AccountInfo accountInfo = taskMessage.getAccountInfo();
                    String deviceIp = accountInfo.getDeviceIp();

                    // 一级缓存占位
                    if (taskExecutorService.tryOccupy(deviceIp)) {
                        // 占位成功：弹出队列 + 计数
                        redisTemplate.opsForList().leftPop(key);
                        startedTasks++;
                    } else {
                        continue;
                    }

                    // 调 RPA（accountInfo 路径）；「未绑定板卡」时补注册并重试一次
                    cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo<
                            cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo> runProcess =
                            taskExecutorService.executeRpaWithBoardFallback(
                                    taskMessage.getRunJobBody(), mobileDevice);

                    // 更新 accountInfo 状态
                    accountInfo.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
                    accountInfo.setJobId(runProcess.getJob_id());
                    accountInfoRepository.saveOrUpdate(accountInfo);
                }
            } catch (Exception e) {
                log.error("代办任务执行失败: {}", e.getMessage(), e);
                // 弹出后提交失败：释放设备占位并把消息放回队首，下一轮扫描重试，避免任务永远卡在队列中
                if (occupiedIp != null) {
                    try { taskExecutorService.releaseOccupy(occupiedIp); } catch (Exception ignored) { }
                }
                if (popped && !submitted && currentMsg != null && StrUtil.isNotBlank(currentKey)
                        && !isMessageTerminal(currentMsg)) {
                    try {
                        redisTemplate.opsForList().leftPush(currentKey, currentMsg);
                        startedTasks = Math.max(0, startedTasks - 1);
                    } catch (Exception pushEx) {
                        log.error("代办任务回队失败, key={}, err={}", currentKey, pushEx.getMessage());
                    }
                }
            }
        }
        }

        // 7) 板卡队列主动唤醒：不能只靠"槽位释放事件"（事件丢失 / 进程重启后任务会一直排队）。
        //    每轮扫描检查一次有排队的板卡，有空槽就直接唤醒；没空槽则把原因写进任务 AI 诊断日志。
        wakeBoardQueues();
    }

    /**
     * 扫描线程内主动唤醒板卡队列。
     * <p>
     * 与 {@link #reconcileBoardQueue()} 的区别：对账是 2 分钟低频兜底，这里是 10 秒一轮，
     * 让"明明有空槽却一直排队"的窗口从分钟级降到秒级。
     * <p>
     * 为控制盒子探测压力：
     * <ul>
     *     <li>每块板卡 30 秒最多探测一次（{@code aibox:queueWake:{nodeIp}}）</li>
     *     <li>每轮最多探测 {@value #WAKE_MAX_NODES_PER_ROUND} 块板卡，避免阻塞扫描线程</li>
     * </ul>
     * 无空闲槽位时把"为什么还在排队"（槽位被哪个设备 IP 占用、下次何时重试）写进
     * 队首任务的 AI 诊断日志，用户在任务列表就能看到原因。
     */
    private void wakeBoardQueues() {
        int probed = 0;
        int woken = 0;
        ScanOptions options = ScanOptions.scanOptions()
                .match(BoardQueueService.BOARD_QUEUE_KEY_PREFIX + "*").build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext() && probed < WAKE_MAX_NODES_PER_ROUND) {
                String key = cursor.next();
                String nodeIp = key.substring(BoardQueueService.BOARD_QUEUE_KEY_PREFIX.length());
                long queueSize = boardQueueService.queueSize(nodeIp);
                if (queueSize <= 0) {
                    continue;
                }
                Boolean firstProbe = redisTemplate.opsForValue().setIfAbsent(
                        WAKE_PROBE_KEY_PREFIX + nodeIp, "1", WAKE_PROBE_SECONDS, TimeUnit.SECONDS);
                if (!Boolean.TRUE.equals(firstProbe)) {
                    continue;
                }
                probed++;
                SystemTaskMessageDTO headMsg = boardQueueService.peek(nodeIp);
                SlotAdmissionService.WakeDecision wake = slotAdmissionService.evaluateWake(nodeIp);
                if (wake.isFreeSlot()) {
                    log.info("[scan-wake] 检测到空闲槽位, 唤醒板卡队列, nodeIp={}, queueSize={}, 占槽明细={}",
                            nodeIp, queueSize, boardQueueService.describeInflight(nodeIp));
                    eventPublisher.publishEvent(new AiboxSlotReleasedEvent(this, nodeIp, null, "SCAN"));
                    woken++;
                } else {
                    log.info("[scan-wake] 无空闲槽位, 任务继续排队, nodeIp={}, queueSize={}, inflight={}/{}, reason={}, 占槽明细={}",
                            nodeIp, queueSize, wake.getInflight(), wake.getCapacity(), wake.getReason(),
                            boardQueueService.describeInflight(nodeIp));
                    queueDiagnosisService.diagnoseQueued(
                            nodeIp, headMsg, wake.getReason(), null, wake.getCapacity());
                }
            }
        } catch (Exception e) {
            log.warn("[scan-wake] 板卡队列唤醒异常", e);
        }
        if (woken > 0) {
            log.info("[scan-wake] 本轮唤醒 {} 个板卡的排队任务", woken);
        }
    }

    /**
     * 板卡队列低频对账：每 2 分钟扫描 {@code boardQueue:*}，
     * 对"有排队且存在空闲槽位"的板卡发布 {@link AiboxSlotReleasedEvent}，
     * 兜住事件丢失 / 进程重启导致的排队任务无法唤醒。
     */
    @Scheduled(cron = "0 */2 * * * ?")
    public void reconcileBoardQueue() {
        ScanOptions scanOptions = ScanOptions.scanOptions()
                .match(BoardQueueService.BOARD_QUEUE_KEY_PREFIX + "*").build();
        try (Cursor<String> cursor = redisTemplate.scan(scanOptions)) {
            int triggered = 0;
            while (cursor.hasNext()) {
                String key = cursor.next();
                String nodeIp = key.substring(BoardQueueService.BOARD_QUEUE_KEY_PREFIX.length());
                long queueSize = boardQueueService.queueSize(nodeIp);
                if (queueSize <= 0) continue;
                // 占槽计数是缓存，可能虚高（开机换 IP 未平移 / 终态未释放）：
                // 计数已满时先让准入侧用盒子实况复核并清理虚占，再决定是否唤醒，
                // 否则明明有空槽也会一直不唤醒，任务躺满兜底时长后被置失败。
                SlotAdmissionService.WakeDecision wake = slotAdmissionService.evaluateWake(nodeIp);
                if (wake.isFreeSlot()) {
                    log.info("[queue-reconcile] 触发队列唤醒, nodeIp={}, queueSize={}, inflight={}/{}, 占槽明细={}",
                            nodeIp, queueSize, wake.getInflight(), wake.getCapacity(),
                            boardQueueService.describeInflight(nodeIp));
                    eventPublisher.publishEvent(new AiboxSlotReleasedEvent(this, nodeIp, null, "RECONCILE"));
                    triggered++;
                } else {
                    log.info("[queue-reconcile] 无空闲槽位, 不唤醒, nodeIp={}, queueSize={}, inflight={}/{}, reason={}, 占槽明细={}",
                            nodeIp, queueSize, wake.getInflight(), wake.getCapacity(), wake.getReason(),
                            boardQueueService.describeInflight(nodeIp));
                }
            }
            if (triggered > 0) {
                log.info("[queue-reconcile] 本轮触发 {} 个板卡的队列唤醒", triggered);
            }
        } catch (Exception e) {
            log.error("[queue-reconcile] 对账异常", e);
        }
    }

    /**
     * 对账清理一级缓存占位键（task/{deviceIp}）。
     * <p>
     * 触发点：每 2 分钟执行一次。
     * <p>
     * 兜底场景：
     * <ul>
     *     <li>RPA 回调 IP 与占位 key 不一致（AIBOX 重启换 IP）→ releaseOccupy 删不到旧 key</li>
     *     <li>任务执行异常路径没走 releaseOccupy（旧代码遗漏的分支）</li>
     *     <li>1h TTL 到期前任务已终态但 key 未被主动释放</li>
     * </ul>
     * 残留占位累计到 20 就会触发 {@link #scanToDoTask()} 的全局闸门，<b>所有新任务永远不再启动</b>。
     * <p>
     * 判定逻辑：对每个 task/{deviceIp} 占位键，查最近 {@code ACTIVE_WINDOW_MINUTES} 分钟内
     * 是否有 taskStatus=IN_EXECUTION 且 deviceIp 匹配的活跃执行记录；没有就是孤儿占位，
     * 立即释放。同时检查 toDoTask/{deviceIp} 队列，若有排队消息打 warn 提示"清理了孤儿占位 + 有待执行"。
     */
    @Scheduled(cron = "0 */2 * * * ?")
    public void cleanupStaleOccupiedKeys() {
        ScanOptions scanOptions = ScanOptions.scanOptions()
                .match(TaskExecutorService.TASK_KEY_PREFIX + "*").build();
        int cleaned = 0;
        int checked = 0;
        try (Cursor<String> cursor = redisTemplate.scan(scanOptions)) {
        while (cursor.hasNext()) {
            String key = cursor.next();
            checked++;
            String deviceIp = key.substring(TaskExecutorService.TASK_KEY_PREFIX.length());
            if (deviceIp.isEmpty()) {
                redisTemplate.delete(key);
                cleaned++;
                continue;
            }
            try {
                // DB 查询: taskStatus=IN_EXECUTION 且 deviceIp 精确匹配的活跃记录（长任务超过 10 分钟也不能误清占位）。
                // 旧实现用 create_time 近 10 分钟 + like 子串匹配：长任务占位被误删导致同设备并发，且 10.0.0.1 会误匹配 10.0.0.10。
                long activeCount = systemTaskLogService.count(
                        new LambdaQueryWrapper<SystemTaskLog>()
                                .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                                .and(w -> w.eq(SystemTaskLog::getDeviceIp, deviceIp)
                                        .or().eq(SystemTaskLog::getDeviceIp, deviceIp + ":5555")));
                if (activeCount > 0) {
                    continue; // 确有活跃执行记录，保留占位
                }
                // 没有活跃记录 — 孤儿占位，释放
                redisTemplate.delete(key);
                cleaned++;
                // 释放后唤醒板卡排队队列
                try {
                    MobileDevice dev = mobileDeviceService.getOne(
                            new LambdaQueryWrapper<MobileDevice>()
                                    .eq(MobileDevice::getDeviceIp, deviceIp)
                                    .last("LIMIT 1"));
                    if (dev != null && dev.getNodeIp() != null) {
                        eventPublisher.publishEvent(
                                new AiboxSlotReleasedEvent(this, dev.getNodeIp(), deviceIp, "OCCUPY_CLEANUP"));
                    }
                } catch (Exception ex) {
                    log.warn("孤儿占位释放后唤醒队列异常, deviceIp={}", deviceIp, ex);
                }
                log.info("对账清理孤儿占位键, 无对应活跃 IN_EXECUTION 记录, 占位已释放, deviceIp={}", deviceIp);
            } catch (Exception e) {
                log.warn("对账清理占位键异常, deviceIp={}", deviceIp, e);
            }
        }
        }
        if (cleaned > 0 || checked > 0) {
            log.info("对账清理占位键完成, checked={}, cleaned={}", checked, cleaned);
        }
    }

    /** 队列消息对应的任务/日志是否已落终态（终态任务不允许再回队重试，避免 RPA 失败后被无限重放）。 */
    private boolean isMessageTerminal(SystemTaskMessageDTO msg) {
        try {
            if (msg == null) return false;
            if (msg.getSystemTaskLog() != null && msg.getSystemTaskLog().getId() != null) {
                SystemTaskLog cur = systemTaskLogService.getById(msg.getSystemTaskLog().getId());
                if (cur != null && isTerminalStatus(cur.getTaskStatus())) return true;
            }
            if (msg.getSystemTask() != null && msg.getSystemTask().getId() != null) {
                SystemTask cur = taskService.getById(msg.getSystemTask().getId());
                if (cur != null && isTerminalStatus(cur.getTaskStatus())) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static boolean isTerminalStatus(TaskStatusEnum st) {
        return st == TaskStatusEnum.SUCCESS || st == TaskStatusEnum.FAIL
                || st == TaskStatusEnum.CANCEL || st == TaskStatusEnum.TIMEOUT;
    }

    /**
     * 更新用户维度的 cacheTask（"我的任务"实时列表）：
     * <ol>
     *     <li>删除之前 IN_QUEUE 状态的同名 cacheTask</li>
     *     <li>push 新的 IN_EXECUTION 状态的 cacheTask</li>
     * </ol>
     * 这是 TaskScheduled 独有的逻辑（SystemTaskConsumer 不维护该缓存），保留在此处。
     */
    private void refreshUserCacheTask(SystemTaskMessageDTO taskMessage, SystemTaskLog systemTaskLog,
                                      ApplicationManagement applicationManagement) {
        String userTaskCacheKey = "task:" + taskMessage.getUserId();

        // 删除旧的 IN_QUEUE 缓存任务
        List<Object> rawCacheTasks = redisTemplate.opsForList().range(userTaskCacheKey, 0, -1);
        if (rawCacheTasks == null) {
            rawCacheTasks = new ArrayList<>();
        }
        for (Object raw : rawCacheTasks) {
            if (raw instanceof CacheTask) {
                CacheTask cacheTask = (CacheTask) raw;
                if (cacheTask.getTaskId() != null
                        && cacheTask.getTaskId().equals(systemTaskLog.getId())
                        && TaskStatusEnum.IN_QUEUE.getContent().equals(cacheTask.getTaskStatus())) {
                    redisTemplate.opsForList().remove(userTaskCacheKey, 1, cacheTask);
                }
            }
        }

        // 加入新的 IN_EXECUTION 缓存任务
        CacheTask newCacheTask = new CacheTask();
        newCacheTask.setDeviceNum(taskMessage.getSystemTask().getDeviceNum());
        newCacheTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION.getContent());
        newCacheTask.setTaskType(applicationManagement.getApplicationName()
                + taskMessage.getDynamicForm().getProgramName());
        newCacheTask.setLocalDateTime(java.time.LocalDateTime.now());
        newCacheTask.setTaskId(systemTaskLog.getId());
        redisTemplate.opsForList().leftPush(userTaskCacheKey, newCacheTask);
    }
}