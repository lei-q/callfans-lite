package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceSlotAcquireResultEnum;
import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.forest.client.RpaBoardRegistrationService;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.impl.task.TaskTimeoutGuardService;
import cn.callfans.social.api.config.server.event.task.LoopTaskStatusEvent;
import cn.callfans.social.api.config.server.event.task.TaskStatusEventSource;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.gy.android.cmd.ConnectCmd;
import com.gy.android.cmdexec.local.ExecLocal;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 任务执行公共服务 —— 统一封装"执行一个 systemTask" 与"把任务放回 toDoTask 排队"
 * 两个动作，供 {@link TaskScheduled}（定时轮询）与 {@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer}
 * （xxl_job / RocketMQ 入口）共享。两者入口的差异仅在于"何时该执行"的决策逻辑
 * （并发上限、占位、AIBOX 槽位抢占等），动作层统一收敛到此 Service。
 * <p>
 * <b>RPA 同步失败兜底：</b>{@link #execute(SystemTaskMessageDTO, MobileDevice, ApplicationManagement)}
 * 在调用 {@link #executeRpa} 时包了 try/catch —— 若 RPA 端 HTTP 5xx / 连接异常 / 任何未受检异常,
 * 走 {@link #markDispatchFailedOnRpaError} 兜底,把 {@code SystemTask / SystemTaskLog / DispatchJobTask}
 * 同步标 FAIL(避免永久 IN_EXECUTION 孤儿),再 rethrow 让上游 consumer 释放一级缓存占位。
 * <p>
 * <b>为什么这里兜底：</b>RPA 端异常(foreign key / 流程备份丢失 / 服务不可达)发生时,
 * 任务链路在 msg 投递后即失败,不会有 RPA 异步回调;若不本地立刻落 FAIL,
 * {@code DispatchJobTask.taskStatus = IN_EXECUTION} 会卡到永久,下次水位扫描
 * {@link cn.callfans.social.api.config.server.job.LiveRoomViewerMonitorJobHandler#hasPendingEntryTask}
 * 不能识别（任务名是"水位"不含"入场"）,导致同设备反复派单失败 + 累积孤儿。
 */
@Slf4j
@Service
public class TaskExecutorService {

    // 一级缓存 key（运行中任务占位）
    public static final String TASK_KEY_PREFIX = "task" + StrUtil.C_SLASH;

    // 二级缓存 key（待执行任务队列）
    public static final String TODO_TASK_KEY_PREFIX = "toDoTask" + StrUtil.C_SLASH;

    // adb 端口
    public static final String ADB_PORT = "5555";

    /**
     * 槽位抢占失败原因 key（与 mobile 侧 {@code MobileDeviceServiceImpl.SLOT_ERROR_KEY_PREFIX} 约定一致）。
     * <p>mobile 侧把盒子原始拒绝报文写进 {@code aibox:slotError:{deviceId}}，
     * 这里读出来放进 {@code taskQueueMeta.lastError}，让排队中的任务能看到"为什么起不来"。</p>
     */
    public static final String SLOT_ERROR_KEY_PREFIX = "aibox:slotError:";

    /**
     * AIBOX 槽位抢占连续失败的容忍时长（毫秒）。
     * <p>
     * 盒子满 / 开机失败时任务会被放回队列等下一轮扫描，但若无上限，任务会永远停在"队列中"
     * 且设备始终不开机。超过该时长仍抢占不到槽位，直接把任务置 FAIL 让用户看到明确结果。
     * 10 分钟 ≈ 60 轮扫描（每 10 秒一轮），足够覆盖临时满负荷。
     */
    public static final long AIBOX_SLOT_FAIL_TIMEOUT_MILLIS = 10 * 60 * 1000L;

    @Resource
    private RpaClient rpaClient;
    @Resource
    private ISystemTaskService taskService;
    @Resource
    private ISystemTaskLogService systemTaskLogService;
    @Resource
    private cn.callfans.social.api.config.api.repository.SystemTaskLogRepository systemTaskLogRepository;
    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService deviceStatusService;
    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志。本类所有 DispatchJobTask 的写操作都必须走它，
     * 不要直接用 dispatchJobTaskRepository 写。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DispatchJobTaskWriter jobTaskWriter;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private com.gy.event.ApplicationDelayEventPublisher applicationDelayEventPublisher;

    @Resource
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen> syncTaskStatusListenProvider;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private IArmServerService armServerService;
    /**
     * 任务超时兜底服务（方案 D）：execute 调 RPA 成功后注册，5h 未回调则强制 FAIL。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.task.TaskTimeoutGuardService taskTimeoutGuardService;
    @Resource
    private BoardQueueService boardQueueService;
    @Resource
    private SlotAdmissionService slotAdmissionService;
    @Resource
    private QueueDiagnosisService queueDiagnosisService;
    @Resource
    private cn.callfans.mobile.server.impl.notify.NotifyFacade notifyFacade;
    /**
     * 板卡注册服务：RPA 报「设备未绑定板卡」时兜底补注册（开机校准后的 diff 推送在 mobile 侧完成）。
     */
    @Resource
    private RpaBoardRegistrationService rpaBoardRegistrationService;

    /**
     * 派发窗口时长（毫秒）：AIBOX 设备空闲时也先入队等这么久，让同一批到达的任务
     * 按优先级排序后再派发。取值要覆盖"同一秒批量生成任务"的到达抖动，又不能太长，默认 500ms。
     */
    @Value("${callfans.task.dispatch-window-millis:500}")
    private long dispatchWindowMillis;

    /**
     * 提交任务：先入板卡队列并开一个短派发窗口，再由派发侧按优先级统一出队。
     * <p>
     * 与 {@link #execute} 的分工：{@code submit} 只把任务交给队列，{@code execute} 才是
     * "当前就可以跑"的执行动作（由 {@link SlotDispatchListener} 在槽位/设备就绪后调用）。
     * <p>
     * <b>为什么空闲也不直接执行：</b>同一时刻到达的多条任务里，最先到达的那条会直接抢到
     * 空闲设备并开始跑，之后到达的高优先级任务只能排在它后面 —— 优先级对"第一批任务"完全失效。
     * 入队 + 窗口的意义就是先收集再排序。
     * <p>
     * 调用方（{@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer} /
     * {@link TaskScheduled}）已用 {@code tryOccupy} 做过设备忙检查，这里会释放该占位，
     * 占位统一由派发侧在执行前重新获取；否则设备会被白占一整个窗口，窗口到期自己反而拿不到占位。
     *
     * @param msg    任务消息
     * @param device 目标设备
     * @param app    应用（可为 null）
     */
    public void submit(SystemTaskMessageDTO msg, MobileDevice device, ApplicationManagement app) {
        if (msg == null || device == null) {
            return;
        }
        // 非 AIBOX 设备没有板卡槽位队列，也就不存在排队顺序 → 保持立即执行
        if (!slotAdmissionService.isAiboxDevice(device)) {
            execute(msg, device, app);
            return;
        }
        String nodeIp = device.getNodeIp();
        if (StrUtil.isBlank(nodeIp)) {
            // 板卡节点缺失（数据异常）：没有队列维度，退回原立即执行路径，避免任务被吞
            execute(msg, device, app);
            return;
        }
        // 队列里已有等待中的任务 → 直接让位排队，新任务不能插到它们前面
        boolean hasWaiting = boardQueueService.queueSize(nodeIp) > 0;
        releaseOccupy(device.getDeviceIp());
        if (!hasWaiting) {
            // 队列为空：开窗口收集同批任务，到期后由 DispatchWindowScheduler 统一派发
            boardQueueService.holdDispatch(nodeIp, dispatchWindowMillis);
        }
        enqueue(msg, device, ProjectAccountStatusEnum.QUEUE, TaskQueueReasonEnum.PRIORITY_WINDOW);
    }

    /**
     * 执行一个任务：跑 RPA → 回填 systemTask/systemTaskLog → 回写 DispatchJobTask.rpaJobId
     * → 更新设备池状态为 ACTIVE → 注册超时兜底（方案 D，终态由 RPA 回调/扫描 Job 推进）。
     * <p>
     * 执行前会对 AIBOX_L02 设备做槽位抢占（{@link IMobileDeviceService#acquireDeviceSlot(String)}）：
     * <ul>
     *     <li>READY → 继续执行</li>
     *     <li>NEED_QUEUE / FAILURE → 释放一级缓存占位，把任务重新入队 {@code toDoTask/{deviceIp}}，等待下次扫描</li>
     * </ul>
     * 这一层保护保证无论从 {@link TaskScheduled}（定时轮询）还是
     * {@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer}（RocketMQ/XxlJob）
     * 进入，AIBOX_L02 设备都遵循"按规则开启"的抢占语义。
     *
     * @param msg     任务消息（包含 systemTask/systemTaskLog/runJobBody 等）
     * @param device  执行设备
     * @param app     应用（用于解析 taskType 等扩展字段，可为 null）
     */
    public void execute(SystemTaskMessageDTO msg, MobileDevice device, ApplicationManagement app) {
        execute(msg, device, app, false);
    }

    /**
     * 执行任务（可声明槽位准入已由调用方完成）。
     * <p>
     * {@link SlotDispatchListener} 在派发前已经调用过 {@code slotAdmissionService.admit(device)}
     * 并预占了槽位；如果这里再调用一次，会把自己的预占当成"已满"：
     * 板卡只剩最后一个槽位（或容量为 1）时永远无法放行，任务被反复回队。
     *
     * @param slotAdmitted true 表示调用方已完成准入并预占槽位，这里不再重复准入
     */
    public void execute(SystemTaskMessageDTO msg, MobileDevice device, ApplicationManagement app, boolean slotAdmitted) {
        ensureTaskLogId(msg, device);
        // 0) 槽位准入（快速决策 + 预占槽位），非派发入口统一在此完成
        if (!slotAdmitted) {
            SlotAdmissionService.AdmissionResult admission;
            try {
                admission = slotAdmissionService.admit(device);
            } catch (Exception admEx) {
                log.error("槽位准入异常, 回队重试, deviceId={}, deviceIp={}",
                        device.getId(), device.getDeviceIp(), admEx);
                releaseOccupy(device.getDeviceIp());
                enqueue(msg, device, ProjectAccountStatusEnum.QUEUE, TaskQueueReasonEnum.BOARD_UNREACHABLE);
                return;
            }
            if (!admission.isRunNow()) {
                releaseOccupy(device.getDeviceIp());
                enqueue(msg, device, ProjectAccountStatusEnum.QUEUE, admission.getReason());
                return;
            }
        }

        // 1) AIBOX_L02 设备：执行前必须先抢占 AI Box 槽位（容量/换机）
        //    若抢占失败则释放占位 + 重新入队，由 SlotDispatchListener / 对账任务唤醒
        boolean slotReady;
        try {
            slotReady = tryAcquireAiboxSlotOrEnqueue(msg, device);
        } catch (Exception acquireEx) {
            // 此时消息已从二级队列弹出：若异常直接冒泡，scan 只打一行日志就结束，
            // 任务会永远停在"队列中"且设备也不会被开机。释放占位后放回队列，下轮扫描重试。
            log.error("AIBOX 槽位抢占异常, 释放占位并回队重试, deviceId={}, deviceIp={}",
                    device.getId(), device.getDeviceIp(), acquireEx);
            releaseOccupy(device.getDeviceIp());
            // 异常可能发生在开机中途（含换 IP 后）：不清占槽就会留下永远等不到回调的幽灵记录，
            // 而 enqueue 在任务已终态时会提前返回，不能把清理只放在入队路径。
            boardQueueService.clearInflightIfPresent(device.getNodeIp(), device.getDeviceIp());
            enqueue(msg, device, ProjectAccountStatusEnum.QUEUE);
            return;
        }
        if (!slotReady) {
            return;
        }

        // 0.5) 设备已就绪（含开机后的 IP 校准），先把发帖素材推到设备本地再下发 RPA：
        //      派单阶段设备可能尚未开机，那时用旧 IP 推送必然失败，发帖任务就会缺图缺视频。
        if (msg.getSystemTask() != null) {
            try {
                if (!taskService.pushMaterialToDevice(msg.getSystemTask(), device)) {
                    log.warn("素材推送未全部成功, 继续下发 RPA, taskId={}, deviceId={}",
                            msg.getSystemTask().getId(), device.getId());
                }
            } catch (Exception e) {
                log.error("素材推送异常, 继续下发 RPA, taskId={}, deviceId={}",
                        msg.getSystemTask().getId(), device.getId(), e);
            }
        }

        // 1) 执行 RPA 脚本 —— 同步失败兜底:
        //    若 runProcess() 抛任何异常(ForestNetworkException / 连接超时 / 反序列化失败 等),
        //    立即把 SystemTask / SystemTaskLog / DispatchJobTask 同步标 FAIL(避免永久 IN_EXECUTION 孤儿),
        //    再 rethrow 让 consumer 释放一级缓存占位。
        RunProcessVo<AccountInfoVo> runProcess;
        try {
            runProcess = executeRpaWithBoardFallback(msg.getRunJobBody(), device);
            if (runProcess != null && Boolean.FALSE.equals(runProcess.getSuccess())) {
                String reason = runProcess.getMsg();
                throw new IllegalStateException("RPA 未受理任务：" + (reason == null || reason.isBlank() ? "未知原因" : reason));
            }
        } catch (Exception rpaEx) {
            log.error("RPA 执行异常, 同步落 FAIL 状态, deviceId={}, projectId={}",
                    device.getId(), msg.getSystemTask().getProjectId(), rpaEx);
            try {
                markDispatchFailedOnRpaError(msg, device, rpaEx);
            } catch (Exception markEx) {
                // 兜底失败不能吞掉主异常,仅记录
                log.error("RPA 失败兜底落 FAIL 状态异常, deviceId={}", device.getId(), markEx);
            }
            // RPA 未成功下发就不会再有回调来释放槽位：当场释放板卡预占并唤醒排队任务，
            // 否则该占槽记录会一直残留（累计到容量上限后整块板卡无法准入）
            releaseBoardSlotOnDispatchFailure(device);
            throw rpaEx;
        }

        // 1.5) 任务在 RPA 受理期间可能已被用户取消（或回调/兜底已写终态）：不能再回写 IN_EXECUTION 复活终态任务
        Long logIdForTerminal = null;
        try {
            if (msg.getSystemTaskLog() != null && msg.getSystemTaskLog().getId() != null) {
                logIdForTerminal = Long.valueOf(msg.getSystemTaskLog().getId());
            }
        } catch (Exception ignored) { }
        if (isLogTerminal(logIdForTerminal)) {
            log.warn("任务在 RPA 受理期间已进入终态, 跳过 IN_EXECUTION 回写, logId={}, deviceId={}",
                    logIdForTerminal, device.getId());
            releaseOccupy(device.getDeviceIp());
            return;
        }

        // 2) 回填 systemTask
        SystemTask st = msg.getSystemTask();
        fillSystemTaskForExecution(st, msg, device, runProcess);

        // 3) 保存 systemTask
        taskService.saveOrUpdate(st);

        // 4) 更新 systemTaskLog
        updateTaskLog(msg.getSystemTaskLog(), st, device, TaskStatusEnum.IN_EXECUTION);

        // 任务开始执行通知（去重：同一任务只发一次 TASK_STARTED）
        sendTaskNotifyOnce(msg, NotifyScene.TASK_STARTED, "任务开始执行",
                "任务已获得板卡槽位，开始执行", "STARTED");

        // 5) 回写 DispatchJobTask.rpaJobId（若 msg 中携带了 dispatchJobTask 直接用，否则按 projectId+deviceId 兜底查询）
        updateDispatchJobTaskRpaJobId(msg.getDispatchJobTask(), st);

        // 6) 更新设备池状态为活动中
        updateDevicePoolStatus(device.getId().toString(), st.getProjectId(), ProjectAccountStatusEnum.ACTIVE);

        // 7) 推送设备池变更事件（任务发起后立即推送，避免等待RPA异步回调才看到状态变更）
        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(st.getProjectId()), null));

        // 8) ★ 方案 D：注册超时兜底探测（20min 首次探测，中间态续期，最多 15 次≈5h 强制 FAIL）
        //   终态推进完全由以下两条链路保障，不再发布 callbackState=null 的主动轮询事件
        //   （旧 synchronizeTask 会让每个任务一派发就 while+sleep 占用 listenEventThreadPool 线程）：
        //   ① RPA 回调 → MobileController 发带终态 state 的事件（<1s，正常路径）
        //   ② TimeoutGuardJob 每 60s 扫描 task:timeout:guard 到期探测，中间态续期，15 次无终态强制 FAIL
        if (msg.getSystemTaskLog() != null && msg.getSystemTaskLog().getId() != null) {
            long firstProbeDelay = StrUtil.isBlank(msg.getSystemTaskLog().getRpaJobId())
                    ? TimeUnit.MINUTES.toMillis(5)
                    : TaskTimeoutGuardService.PROBE_INTERVAL_MS;
            taskTimeoutGuardService.register(msg.getSystemTaskLog().getId(), firstProbeDelay);
        }

        log.debug("任务执行完成, deviceId={}, rpaJobId={}", device.getId(), runProcess.getJob_id());
    }

    /**
     * 对 AIBOX_L02 设备尝试抢占槽位（真实开机 / 换机）。
     * <p>
     * 本方法只做"真实开机"，快速准入（容量判断）由 {@link SlotAdmissionService} 完成。
     * 抢占失败时释放一级占位 + 释放预占槽位 + 入板卡 FIFO 队列，由 {@link SlotDispatchListener}
     * 在槽位释放事件中唤醒，不再使用 10 分钟硬超时（60 分钟兜底由 {@link TaskQueueDeadlineJob} 处理）。
     *
     * @return true = 可以执行；false = 抢占失败，已释放占位并入队
     */
    private boolean tryAcquireAiboxSlotOrEnqueue(SystemTaskMessageDTO msg, MobileDevice device) {
        if (device.getArmId() == null) {
            return true;
        }
        ArmServer armServer = armServerService.getById(device.getArmId());
        if (armServer == null || !ArmChipEnum.AIBOX_L02.equals(armServer.getChipCode())) {
            return true;
        }
        DeviceSlotAcquireResultEnum slotResult =
                mobileDeviceService.acquireDeviceSlot(device.getId().toString());
        if (slotResult == DeviceSlotAcquireResultEnum.READY) {
            refreshEndpointAfterPowerOn(msg, device);
            return true;
        }
        // 抢占失败：释放一级占位 + 释放预占槽位，入板卡 FIFO 队列
        releaseOccupy(device.getDeviceIp());
        boardQueueService.clearInflight(device.getNodeIp(), device.getDeviceIp());
        // 盒子原始拒因里带 reason=xxx（见 mobile 侧 recordSlotErrorQuietly），据此区分
        // "真没槽位 / 正在换机" 与 "盒子忙 / 有空槽但本次开机没成功"，不再一律报"槽位已满"
        String slotError = readSlotError(device);
        TaskQueueReasonEnum reason = slotResult == DeviceSlotAcquireResultEnum.NEED_QUEUE
                ? resolveNeedQueueReason(slotError)
                : TaskQueueReasonEnum.BOARD_UNREACHABLE;
        log.warn("[tryAcquire] 槽位抢占失败, 入板卡队列, deviceId={}, nodeIp={}, deviceIp={}, slotResult={}, reason={}, queueSize={}, 占槽明细={}, 盒子报错={}",
                device.getId(), device.getNodeIp(), device.getDeviceIp(), slotResult, reason.getCode(),
                boardQueueService.queueSize(device.getNodeIp()),
                boardQueueService.describeInflight(device.getNodeIp()), slotError);
        enqueue(msg, device, ProjectAccountStatusEnum.QUEUE, reason, slotError);
        return false;
    }

    /**
     * 把 {@code acquireDeviceSlot} 的 NEED_QUEUE 细分出可读原因。
     * <p>
     * 盒子是单任务模型：{@code boxTaskBlocking}（正在跑别的开机）与 {@code boxLockWaitTimeout}
     * （同类操作互斥等待超时）都跟板卡槽位容量无关；{@code freeSlotButStartFailed} /
     * {@code slotProbeTimeout} / {@code configPinnedStartFailed} / {@code zombieContainer}
     * 都发生在"板卡还有空闲槽位"的前提下，属于开机失败重试。只有其余情况才是真的占满。
     *
     * @param slotError mobile 侧写入的原始拒因，格式 {@code time=.. | reason=.. | boxMsg=..}，可空
     */
    private static TaskQueueReasonEnum resolveNeedQueueReason(String slotError) {
        if (StrUtil.isBlank(slotError)) {
            return TaskQueueReasonEnum.BOARD_SLOT_FULL;
        }
        if (slotError.contains("reason=boxTaskBlocking") || slotError.contains("reason=boxLockWaitTimeout")) {
            return TaskQueueReasonEnum.BOX_BUSY;
        }
        if (slotError.contains("reason=freeSlotButStartFailed")
                || slotError.contains("reason=startRetriesExhausted")
                || slotError.contains("reason=slotProbeTimeout")
                || slotError.contains("reason=configPinnedStartFailed")
                || slotError.contains("reason=zombieContainer")) {
            return TaskQueueReasonEnum.SLOT_START_FAILED;
        }
        return TaskQueueReasonEnum.BOARD_SLOT_FULL;
    }

    /**
     * 读取 mobile 侧写入的最近一次槽位抢占失败原因（盒子原始报文）。
     * <p>只用于排队提示，Redis 异常一律降级为空，不影响入队。</p>
     */
    private String readSlotError(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return null;
        }
        try {
            Object value = redisTemplate.opsForValue().get(SLOT_ERROR_KEY_PREFIX + device.getId());
            return value == null ? null : value.toString();
        } catch (Exception e) {
            log.warn("读取槽位抢占失败原因失败(不影响入队), deviceId={}", device.getId(), e);
            return null;
        }
    }

    /**
     * 开机后刷新设备接入信息，并把本次任务的 RPA 执行地址重写成新 IP。
     * <p>
     * 背景：{@code createRunJobBody} 派单时就把 {@code phones_run} 固化成 {@code deviceIp:5555}；
     * AIBOX 设备真正开机后容器 IP 可能变化（新录入设备首次开机更是一定变化），
     * 若仍用旧 IP 执行，RPA 会连到一台不存在 / 已换主的设备上。
     * <p>
     * 处理：重新读库拿开机后的 IP；IP 有变化时把一级缓存占位 key 平移到新 IP（否则回调按新 IP
     * 释放不到旧 key，设备会被占满 1 小时）；只重写 {@code phones_run}，不重跑
     * createRunJobBody（避开磁盘检查 / 重启设备等副作用）；同步修正 SystemTaskLog.deviceIp。
     */
    private void refreshEndpointAfterPowerOn(SystemTaskMessageDTO msg, MobileDevice device) {
        if (msg == null || device == null || device.getId() == null) {
            return;
        }
        if (device.isRealPhoneFlag()) {
            return; // 真机按序列号执行，与 IP 无关
        }
        String oldIp = device.getDeviceIp();
        MobileDevice latest = mobileDeviceService.getById(device.getId());
        if (latest == null || StrUtil.isBlank(latest.getDeviceIp())) {
            return;
        }
        String newIp = latest.getDeviceIp();
        if (newIp.equals(oldIp)) {
            return;
        }
        log.info("开机后设备 IP 已变化, 本次任务改用新 IP 执行, deviceId={}, oldIp={}, newIp={}",
                device.getId(), oldIp, newIp);
        device.setDeviceIp(newIp);
        device.setWsPort(latest.getWsPort());
        if (StrUtil.isNotBlank(latest.getDeviceCode())) {
            device.setDeviceCode(latest.getDeviceCode());
        }
        // 一级缓存占位随 IP 平移（仅在旧 key 确实存在时做，避免凭空造出占位）
        if (StrUtil.isNotBlank(oldIp)) {
            try {
                if (Boolean.TRUE.equals(redisTemplate.hasKey(TASK_KEY_PREFIX + oldIp))) {
                    redisTemplate.opsForValue().set(TASK_KEY_PREFIX + newIp, true, 1, TimeUnit.HOURS);
                    redisTemplate.delete(TASK_KEY_PREFIX + oldIp);
                }
            } catch (Exception e) {
                log.warn("平移一级缓存占位失败(不影响执行), deviceId={}, oldIp={}, newIp={}",
                        device.getId(), oldIp, newIp, e);
            }
            // 板卡占槽记录随 IP 平移：准入预占写的是开机前 IP，回调/释放用的是开机后 IP，
            // 不平移会留下永远清不掉的旧字段，累计到容量上限后整块板卡都无法准入
            try {
                boardQueueService.migrateInflight(device.getNodeIp(), oldIp, newIp);
            } catch (Exception e) {
                log.warn("平移板卡占槽记录失败(不影响执行), deviceId={}, oldIp={}, newIp={}",
                        device.getId(), oldIp, newIp, e);
            }
        }
        String newAddr = newIp + StrUtil.COLON + ADB_PORT;
        RunJobBody body = msg.getRunJobBody();
        if (body != null) {
            body.setPhones_run(Collections.singletonList(newAddr));
        }
        if (msg.getSystemTaskLog() != null
                && StrUtil.isNotBlank(msg.getSystemTaskLog().getDeviceIp())
                && StrUtil.isNotBlank(oldIp)) {
            msg.getSystemTaskLog().setDeviceIp(msg.getSystemTaskLog().getDeviceIp().replace(oldIp, newIp));
        }
        // 新地址补一次 ADB 连接：派单时连的是旧 IP，换 IP 后不重连 RPA 会连不上
        try {
            ExecLocal.execCommand(new ConnectCmd(newAddr));
        } catch (Exception e) {
            log.warn("新 IP 建立 ADB 连接失败(不影响 RPA 下发), deviceId={}, addr={}", device.getId(), newAddr, e);
        }
    }

    /**
     * 仅执行 RPA 调用并返回结果，供 accountInfo 路径（systemTask 为空）复用。
     */
    public RunProcessVo<AccountInfoVo> executeRpa(
            cn.callfans.social.api.config.api.dto.forest.body.RunJobBody runJobBody) {
        return rpaClient.runProcess(runJobBody);
    }

    /**
     * 调 RPA 启动任务，并对「设备未绑定板卡」做一次补注册重试。
     * <p>
     * 适用根因：RPA 侧板卡 {@code phones} 映射缺失（AIBOX 开机换 IP、新录入设备、
     * RPA 重启丢失 board 等），{@code /jobs/run} 直接返回 HTTP 400：
     * 「以下设备未绑定板卡，无法执行: x.x.x.x:5555；请先通过板卡注册接口(/robots/boards)绑定设备」。
     * <p>
     * <b>只对这一种错误重试</b>：超时 / 5xx / 反序列化失败等无法确认 RPA 是否已受理，
     * 重试可能重复起任务；且补注册后只重试一次，避免死循环。
     *
     * @param runJobBody RPA 任务体
     * @param device     执行设备（用 nodeId 定位板卡）
     * @return RPA 启动结果
     */
    public RunProcessVo<AccountInfoVo> executeRpaWithBoardFallback(
            cn.callfans.social.api.config.api.dto.forest.body.RunJobBody runJobBody, MobileDevice device) {
        try {
            return executeRpa(runJobBody);
        } catch (Exception rpaEx) {
            if (device == null || device.getNodeId() == null || !isBoardUnboundError(rpaEx)) {
                throw rpaEx;
            }
            log.warn("[rpa-board] RPA 报设备未绑定板卡, 补注册后重试一次, deviceId={}, nodeId={}, deviceIp={}",
                    device.getId(), device.getNodeId(), device.getDeviceIp());
            if (!rpaBoardRegistrationService.forceSyncNode(device.getNodeId())) {
                log.error("[rpa-board] 兜底补注册失败, 不再重试, deviceId={}, nodeId={}",
                        device.getId(), device.getNodeId());
                throw rpaEx;
            }
            return executeRpa(runJobBody);
        }
    }

    /**
     * 判断 RPA 异常是否为「设备未绑定板卡」。
     * <p>
     * Forest 的 HTTP 400 响应体只保留在异常 message / ErrorContent 里，没有结构化字段，
     * 只能按错误文案识别；文案来自 RPA 服务端固定提示。
     */
    private static boolean isBoardUnboundError(Throwable cause) {
        Throwable cur = cause;
        while (cur != null) {
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("未绑定板卡") || msg.contains("/robots/boards"))) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    /**
     * 把任务放回二级缓存（toDoTask/{deviceIp}）排队等待下次执行。
     * 同时把 systemTask.taskStatus 更新为 IN_QUEUE，并把设备池状态置为指定值（通常是 QUEUE）。
     *
     * @param msg        任务消息（其 systemTaskLog.systemTaskId 会回填为 systemTask.id）
     * @param device     设备（用于 deviceIp 拼 key 与更新设备池）
     * @param poolStatus 设备池新状态（通常是 {@link ProjectAccountStatusEnum#QUEUE}）
     */
    /**
     * 入队（兼容旧调用，默认排队原因为 BOARD_SLOT_FULL）。
     */
    public void enqueue(SystemTaskMessageDTO msg, MobileDevice device, ProjectAccountStatusEnum poolStatus) {
        enqueue(msg, device, poolStatus, TaskQueueReasonEnum.BOARD_SLOT_FULL);
    }

    /**
     * 入队到板卡 FIFO 队列（替代旧的 toDoTask/{deviceIp} 二级缓存）。
     *
     * @param reason 排队原因，写入 {@code taskQueueMeta:{logId}} 供前端展示
     */
    public void enqueue(SystemTaskMessageDTO msg, MobileDevice device, ProjectAccountStatusEnum poolStatus,
                        TaskQueueReasonEnum reason) {
        enqueue(msg, device, poolStatus, reason, null);
    }

    /**
     * 入队到板卡 FIFO 队列（替代旧的 toDoTask/{deviceIp} 二级缓存）。
     *
     * @param reason    排队原因，写入 {@code taskQueueMeta:{logId}} 供前端展示
     * @param lastError 盒子上次拒绝的原始报文（可为空），同样写入 meta，供用户/排障查看
     */
    public void enqueue(SystemTaskMessageDTO msg, MobileDevice device, ProjectAccountStatusEnum poolStatus,
                        TaskQueueReasonEnum reason, String lastError) {
        SystemTask st = msg.getSystemTask();
        if (st == null || st.getId() == null) {
            log.warn("enqueue: SystemTask 为空, 跳过入队, deviceIp={}", device != null ? device.getDeviceIp() : null);
            return;
        }
        if (device == null || StrUtil.isBlank(device.getNodeIp())) {
            // 共享设备/无板卡节点设备没有板卡队列可入，不能静默置 IN_QUEUE，否则任务会永远卡住或随后被判失败
            markSlotAcquireFailed(msg, device, "设备未归属板卡节点，无法进入排队队列");
            return;
        }
        // 防御：SQLite 批量保存任务日志时曾出现实体 id 为空，导致 BoardQueueService 因 logId 为空跳过入队，
        // 任务却已被置成 IN_QUEUE 永不执行。入队前再按 systemTaskId 回查补齐一次。
        ensureTaskLogId(msg, device);
        if (msg.getSystemTaskLog() != null && StrUtil.isBlank(msg.getSystemTaskLog().getId())) {
            log.error("enqueue: SystemTaskLog 缺少 id, 拒绝入队并置 FAIL, systemTaskId={}, deviceId={}",
                    st.getId(), msg.getDeviceId());
            markSlotAcquireFailed(msg, device, "任务日志ID缺失，无法进入执行队列");
            return;
        }
        // ★ 修复（取消后再入队的竞态）：
        //   TaskScheduled.scanToDoTask 在 cancelTask 之前已经 leftPop 出 L2 缓存，
        //   cancel 的 evictCaches 找不到（被弹走了）→ no-op；
        //   cancelTaskInTx 把 SystemTask.taskStatus / SystemTaskLog.taskStatus 标 CANCEL；
        //   但 worker 线程上的 execute → tryAcquireAiboxSlotOrEnqueue 抢占 AIBOX 槽位失败后
        //   仍会进到这里，不检查就把 CANCEL 覆盖回 IN_QUEUE + 重新 rightPush 到 L2，
        //   表现"盒子不可用时取消任务，任务又进了 L2 缓存"。
        //   防御（双重）：
        //     1) 重新从 DB 读最新状态做前置检查（命中 CANCEL 直接放弃入队）
        //     2) 入队的 UPDATE 用条件 WHERE —— 只更新非终态的行
        //        即使上面 (1) 检查通过，到这里 UPDATE 执行前 pauseEventForRiskControl / cancelTasksForRiskControl
        //        步骤 1 把 SystemTask 刷成 CANCEL，本 UPDATE 也不会覆盖（CANCEL 在终态白名单内）
        //   用户反馈根因："队列任务触发了风控暂停，设备还在队列中"——
        //   没有条件 WHERE 时，UPDATE 会无条件覆盖 CANCEL，把设备池重新置回 QUEUE，
        //   即使 PAUSED 已经写过也救不回来（因为 enqueue 是异步消费线程）。
        SystemTask latest = st.getId() != null ? taskService.getById(st.getId()) : null;
        if (latest != null && TaskStatusEnum.CANCEL.equals(latest.getTaskStatus())) {
            log.warn("enqueue: 任务已取消, 跳过入队, systemTaskId={}, deviceIp={}",
                    st.getId(), device.getDeviceIp());
            return;
        }
        if (latest != null && isTerminalStatus(latest.getTaskStatus())) {
            log.warn("enqueue: 任务已终态({}), 跳过入队, systemTaskId={}, deviceIp={}",
                    latest.getTaskStatus(), st.getId(), device.getDeviceIp());
            return;
        }
        st.setTaskStatus(TaskStatusEnum.IN_QUEUE);
        st.setDeviceNum(device.getDeviceIdx());
        // ★ 条件 UPDATE：仅当 taskStatus 不在终态白名单内才更新；
        //   updateById 不带 WHERE 条件，可能在并发场景下覆盖刚被步骤3置为CANCEL的状态。
        boolean stUpdated = taskService.update(new LambdaUpdateWrapper<SystemTask>()
                .eq(SystemTask::getId, st.getId())
                .notIn(SystemTask::getTaskStatus,
                        TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL,
                        TaskStatusEnum.CANCEL, TaskStatusEnum.TIMEOUT)
                .set(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)
                .set(SystemTask::getDeviceNum, device.getDeviceIdx()));
        if (!stUpdated) {
            log.warn("enqueue: SystemTask 已被并发置为终态, 放弃入队, systemTaskId={}, deviceIp={}",
                    st.getId(), device.getDeviceIp());
            return;
        }

        SystemTaskLog systemTaskLog = msg.getSystemTaskLog();
        if (systemTaskLog != null && systemTaskLog.getId() != null) {
            systemTaskLog.setSystemTaskId(st.getId());
            systemTaskLog.setTaskStatus(TaskStatusEnum.IN_QUEUE);
            // SystemTaskLog 同样条件 UPDATE，避免覆盖 CANCEL
            systemTaskLogService.update(new LambdaUpdateWrapper<SystemTaskLog>()
                    .eq(SystemTaskLog::getId, systemTaskLog.getId())
                    .notIn(SystemTaskLog::getTaskStatus,
                            TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL,
                            TaskStatusEnum.CANCEL, TaskStatusEnum.TIMEOUT)
                    .set(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_QUEUE));
        }

        // ★ DispatchJobTask 同步翻 IN_QUEUE：让 UI 看到"排队中"，assignWithRhythm 看到非终态也不会误重派
        //   （原本只有 SystemTask / SystemTaskLog 翻，导致 DispatchJobTask 卡在 IN_EXECUTION，
        //    assignWithRhythm 的 alreadyAssignedCount 看似已分配 → 但 eventStatus 收敛判断漏判）。
        //   条件 WHERE 与 SystemTask/SystemTaskLog 同口径（CANCEL/FAIL 等终态不覆盖）。
        //   msg.getDispatchJobTask() 可能为 null（accountInfo 路径），判空保护。
        DispatchJobTask dispatchJobTask = msg.getDispatchJobTask();
        if (dispatchJobTask != null && dispatchJobTask.getId() != null) {
            try {
                dispatchJobTaskRepository.getService().update(new LambdaUpdateWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getId, dispatchJobTask.getId())
                        .notIn(DispatchJobTask::getTaskStatus,
                                TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL,
                                TaskStatusEnum.CANCEL, TaskStatusEnum.TIMEOUT)
                        .set(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_QUEUE));
                // 同步内存对象状态，便于后续 push 进队列的是最新版本
                dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_QUEUE);
            } catch (Exception jobEx) {
                // DispatchJobTask 翻状态失败不影响主流程：任务已在 L2 Redis 排队，下次 scanToDoTask
                // pop 时 TaskExecutorService.execute 仍会按真实状态走（dispatchJobTask 在 msg 里）
                log.warn("enqueue: DispatchJobTask → IN_QUEUE 失败, 任务继续入 L2, jobTaskId={}, deviceIp={}",
                        dispatchJobTask.getId(), device.getDeviceIp(), jobEx);
            }
        }

        // 把最新的 st/log 写回 msg，以便后续 push 进队列的也是最新版本
        msg.setSystemTask(st);
        msg.setSystemTaskLog(systemTaskLog);
        msg.setDispatchJobTask(dispatchJobTask);

        // ★ 任务回队即不再持有板卡槽位：准入预占（markInflight 的 logId 恒为空）与异常兜底路径
        //   都可能留下清不掉的占槽记录，累计到容量上限后整块板卡都会判"槽位已满"而永远不唤醒。
        //   入队时统一释放；若该设备确实有任务在跑（一级占位仍在），保留占槽避免超发开机。
        releaseInflightBeforeQueue(device);

        // 入板卡 FIFO 队列（替代旧的 toDoTask/{deviceIp}）
        boardQueueService.enqueue(device.getNodeIp(), msg, reason, lastError);
        // 派发窗口只是几百毫秒的"凑批"等待，不算真正排队：不写排队诊断、不发"排队中"通知，
        // 否则每条任务都会多一条无意义的 ai_log 与推送；真正排队（其它原因）照常记录。
        if (TaskQueueReasonEnum.PRIORITY_WINDOW != reason) {
            // 排队诊断：把"本次为什么没起来 / 卡槽被哪个设备 IP 占用 / 下次何时重试"
            // 写进任务 AI 诊断日志，用户在任务列表就能直接看到排队原因
            queueDiagnosisService.diagnoseQueued(device.getNodeIp(), msg, reason, lastError);
        }
        updateDevicePoolStatus(device.getId().toString(), st.getProjectId(), poolStatus);

        // 推送设备池变更事件（入队后池状态变化，立即同步给前端）
        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(st.getProjectId()), null));

        if (TaskQueueReasonEnum.PRIORITY_WINDOW != reason) {
            // 排队通知（去重：同一任务只发一次 TASK_QUEUED）
            sendTaskNotifyOnce(msg, NotifyScene.TASK_QUEUED, "任务排队中",
                    "任务已进入板卡排队队列，等待空闲槽位", "QUEUED");
        }

        log.info("任务入板卡队列, nodeIp={}, deviceIp={}, systemTaskId={}, reason={}",
                device.getNodeIp(), device.getDeviceIp(), st.getId(), reason.getCode());
    }

    /**
     * 任务回队前释放板卡槽位。
     * <p>
     * 只对 AIBOX 设备生效（非 AIBOX 不走槽位抢占）。若该设备的一级占位 {@code task/{deviceIp}}
     * 仍在，说明本设备确有任务在跑，此时占槽是真实占用，不能清；反之就是准入预占留下的幽灵记录。
     */
    private void releaseInflightBeforeQueue(MobileDevice device) {
        if (device == null || device.getArmId() == null
                || StrUtil.isBlank(device.getNodeIp()) || StrUtil.isBlank(device.getDeviceIp())) {
            return;
        }
        try {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(TASK_KEY_PREFIX + device.getDeviceIp()))) {
                return;
            }
            boardQueueService.clearInflightIfPresent(device.getNodeIp(), device.getDeviceIp());
        } catch (Exception e) {
            log.warn("入队前释放板卡槽位失败(不影响排队), deviceId={}, nodeIp={}",
                    device.getId(), device.getNodeIp(), e);
        }
    }

    private static boolean isTerminalStatus(TaskStatusEnum s) {
        if (s == null) return false;
        return s == TaskStatusEnum.SUCCESS
                || s == TaskStatusEnum.FAIL
                || s == TaskStatusEnum.CANCEL
                || s == TaskStatusEnum.TIMEOUT;
    }

    /** 通知去重 key 前缀：notify:task:{logId}:{state}，TTL 24h */
    private static final String NOTIFY_DEDUP_KEY_PREFIX = "notify:task:";

    /**
     * 发送任务通知（去重）。
     * <p>
     * 用 Redis SETNX 保证同一任务同一状态只发一次通知，避免 enqueue 被重试或
     * execute 被重复调用时重复推送。去重 key TTL 24h，足够覆盖任务生命周期。
     *
     * @param msg    任务消息（用于取 logId 和 creatorId）
     * @param scene  通知场景
     * @param title  通知标题
     * @param desc   通知简介
     * @param state  去重状态后缀（QUEUED / STARTED）
     */
    private void sendTaskNotifyOnce(SystemTaskMessageDTO msg, NotifyScene scene,
                                    String title, String desc, String state) {
        try {
            SystemTaskLog log = msg.getSystemTaskLog();
            if (log == null || StrUtil.isBlank(log.getId())) {
                return;
            }
            String dedupKey = NOTIFY_DEDUP_KEY_PREFIX + log.getId() + ":" + state;
            Boolean firstTime = redisTemplate.opsForValue()
                    .setIfAbsent(dedupKey, "1", 24, TimeUnit.HOURS);
            if (!Boolean.TRUE.equals(firstTime)) {
                return; // 已发过，跳过
            }
            String userId = log.getCreatorId();
            if (StrUtil.isBlank(userId)) {
                return;
            }
            notifyFacade.notify(scene, userId, title, desc);
        } catch (Exception e) {
            // 通知失败不影响主流程
            log.warn("任务通知发送失败(不影响主流程), scene={}, err={}", scene, e.getMessage());
        }
    }

    /**
     * 确保消息里的 SystemTaskLog 带有数据库主键 id。
     * <p>
     * SQLite 下 MyBatis-Plus 的批量插入不会把自增主键回填到实体，logId 为空会让
     * {@link BoardQueueService#enqueue} 直接跳过入队，任务永久停在“队列中”。
     * 这里按 systemTaskId + deviceId 从数据库回查并补全。
     */
    private void ensureTaskLogId(SystemTaskMessageDTO msg, MobileDevice device) {
        if (msg == null) return;
        SystemTaskLog taskLog = msg.getSystemTaskLog();
        if (taskLog == null || StrUtil.isNotBlank(taskLog.getId())) return;
        SystemTask st = msg.getSystemTask();
        if (st == null || StrUtil.isBlank(st.getId())) return;
        try {
            String deviceId = StrUtil.isNotBlank(taskLog.getDeviceId()) ? taskLog.getDeviceId()
                    : (device != null && device.getId() != null ? String.valueOf(device.getId()) : msg.getDeviceId());
            LambdaQueryWrapper<SystemTaskLog> wrapper = new LambdaQueryWrapper<SystemTaskLog>()
                    .eq(SystemTaskLog::getSystemTaskId, st.getId());
            if (StrUtil.isNotBlank(deviceId)) {
                wrapper.eq(SystemTaskLog::getDeviceId, deviceId);
            }
            wrapper.orderByDesc(SystemTaskLog::getId).last("LIMIT 1");
            List<SystemTaskLog> logs = systemTaskLogService.list(wrapper);
            if (logs != null && !logs.isEmpty() && logs.get(0) != null && StrUtil.isNotBlank(logs.get(0).getId())) {
                taskLog.setId(logs.get(0).getId());
                msg.setSystemTaskLog(taskLog);
                log.info("回填缺失的任务日志ID, systemTaskId={}, logId={}, deviceId={}",
                        st.getId(), taskLog.getId(), deviceId);
            }
        } catch (Exception e) {
            log.warn("回填缺失的任务日志ID失败, systemTaskId={}, err={}", st.getId(), e.getMessage());
        }
    }

    /**
     * 尝试用一级缓存占位（key = task/{deviceIp}），避免同一设备并发执行多个任务。
     *
     * @return true=占位成功，false=已被占用
     */
    public boolean tryOccupy(String deviceIp) {
        Boolean result = redisTemplate.opsForValue()
                .setIfAbsent(TASK_KEY_PREFIX + deviceIp, true, 1, TimeUnit.HOURS);
        return Boolean.TRUE.equals(result);
    }

    /**
     * 释放一级缓存占位（异常/跳过场景下调用）
     */
    public void releaseOccupy(String deviceIp) {
        redisTemplate.delete(TASK_KEY_PREFIX + deviceIp);
    }

    /**
     * 设备维度的 DB 忙检查：同 deviceId 下是否还有别的 {@code IN_EXECUTION} 任务日志。
     * <p>
     * 一级缓存 {@code task/{deviceIp}} 只是"快速判定"，会因 TTL 到期（1h）、Redis 重启/清空、
     * 回调 IP 与占位 key 不一致等原因丢失；此时仅凭 L1 会把同一台设备放行成并行执行。
     * {@code SystemTaskLog.taskStatus = IN_EXECUTION} 由执行侧写入、终态回调/超时兜底更新，
     * 是"这台设备确实还在跑"的持久事实。
     * <p>
     * 与 {@code DispatchJobTask} 检查的区别：后者必须带 {@code projectId}，而"立即执行 / 重跑"
     * 生成的任务既无 {@code projectId} 也无 {@code DispatchJobTask}，只能按 deviceId 查日志。
     * <p>
     * 时间窗取 6h：{@code TaskTimeoutGuardService} 最长 5h 会把无终态的任务强制置 FAIL，
     * 超过 6h 仍为 IN_EXECUTION 的只剩历史脏数据，不应再永久挡住该设备。
     * <p>
     * 查询异常按"不忙"放行，避免把任务吞进队列再也出不来。
     *
     * @param deviceId      设备 id（String）
     * @param excludeLogId  本次要派发的任务日志 id（排除自身，避免把自己判成忙）
     * @return true = 该设备还有别的任务在执行
     */
    public boolean isDeviceBusyInDb(String deviceId, String excludeLogId) {
        if (StrUtil.isBlank(deviceId)) {
            return false;
        }
        try {
            LambdaQueryWrapper<SystemTaskLog> wrapper = new LambdaQueryWrapper<SystemTaskLog>()
                    .eq(SystemTaskLog::getDeviceId, deviceId)
                    .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                    .ge(SystemTaskLog::getCreateTime, LocalDateTime.now().minusHours(6));
            if (StrUtil.isNotBlank(excludeLogId)) {
                wrapper.ne(SystemTaskLog::getId, excludeLogId);
            }
            List<SystemTaskLog> logs = systemTaskLogService.list(wrapper);
            if (logs == null || logs.isEmpty()) return false;
            for (SystemTaskLog l : logs) {
                // 父任务已经终态但子日志残留 IN_EXECUTION（历史版本异步失败只改了父任务）：
                // 它是脏数据，不能一直挡住同一设备的新任务；顺手收口为 FAIL。
                try {
                    SystemTask parent = l.getSystemTaskId() == null || taskService == null ? null : taskService.getById(l.getSystemTaskId());
                    if (parent != null && isTerminalStatus(parent.getTaskStatus())) {
                        l.setTaskStatus(TaskStatusEnum.FAIL);
                        if (l.getFailReason() == null || l.getFailReason().isBlank()) l.setFailReason("父任务已结束，清理遗留执行中状态");
                        systemTaskLogService.updateById(l);
                        continue;
                    }
                } catch (Exception ignored) { }
                return true;
            }
            return false;
        } catch (Exception e) {
            log.warn("isDeviceBusyInDb 查询异常, 按不忙放行, deviceId={}, excludeLogId={}",
                    deviceId, excludeLogId, e);
            return false;
        }
    }

    /**
     * 统计当前运行中任务数（扫描 task/* 的 key 数量）
     */
    public long countRunningTasks() {
        ScanOptions scanOptions = ScanOptions.scanOptions().match(TASK_KEY_PREFIX + "*").build();
        try (Cursor<String> cursor = redisTemplate.scan(scanOptions)) {
            long n = 0;
            while (cursor.hasNext()) {
                cursor.next();
                n++;
            }
            return n;
        }
    }

    /** 任务日志是否已落终态（SUCCESS/FAIL/CANCEL/TIMEOUT）。 */
    public boolean isLogTerminal(Long logId) {
        if (logId == null) return false;
        try {
            SystemTaskLog cur = systemTaskLogService.getById(logId);
            if (cur == null) return false;
            TaskStatusEnum st = cur.getTaskStatus();
            return st != null && !isStillActiveStatus(st);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * RPA 同步失败兜底 —— 把 {@code SystemTask / SystemTaskLog / DispatchJobTask} 同步标 FAIL。
     * <p>
     * 适用场景：{@link #executeRpa} 抛任何异常(RPA 端 HTTP 5xx / foreign key 失败 / 连接超时 /
     * 反序列化失败 / 未受检异常),任务不会有 RPA 异步回调 —— 必须本地立刻落 FAIL,否则:
     * <ul>
     *     <li>{@code DispatchJobTask.taskStatus = IN_EXECUTION} 卡永久 → 下次水位/事件派单反复挑同设备</li>
     *     <li>{@code SystemTask / SystemTaskLog.taskStatus = BE_EXECUTED} 卡永久 → 前端一直显示执行中</li>
     *     <li>设备池状态停留在 IDLE/EXCEPTION,无法按失败次数触发 EXCEPTION 风控</li>
     * </ul>
     * <p>
     * 与 {@link cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen} 的差异:
     * 那个 listener 处理"RPA 端有响应(state=FAILED)时的回调路径" —— 有 RPA job_id 可匹配;
     * 本方法处理"RPA 端连接失败/5xx 时本地兜底" —— 没有 rpaJobId,只能按 SystemTask.id / DispatchJobTask.id 精确更新。
     * <p>
     * <b>幂等:</b> 已处于 FAIL / SUCCESS / CANCEL 的任务会被识别为"已终态",跳过更新(避免覆盖真正终态)。
     * <p>
     * <b>设备池状态:</b> 失败次数 ≥5 → EXCEPTION,否则 IDLE(与 SyncTaskStatusListen#evaluateDeviceRisk 同口径)。
     *
     * @param msg    任务消息(其 SystemTask / SystemTaskLog / DispatchJobTask 可能为 null,需分别判空)
     * @param device 执行设备(用于设备池状态更新)
     * @param cause  RPA 异常(写入 SystemTaskLog.aiLog 便于排查)
     */
    public void markDispatchFailedOnRpaError(SystemTaskMessageDTO msg, MobileDevice device, Throwable cause) {
        markDispatchFailed(msg, device, buildRpaErrorReason(cause),
                "[RPA execute error]", "RPA 同步失败兜底", true);
    }

    /**
     * AIBOX 槽位连续抢占失败超时：直接把任务置 FAIL，避免任务永远停在"队列中"且设备从不开机。
     * <p>
     * 与 {@link #markDispatchFailedOnRpaError} 的差异：抢占失败是"盒子满/开机失败"这类调度侧原因，
     * 不代表设备本身有风险，因此 <b>不参与失败次数风控</b>（不置 EXCEPTION），只把设备池从 QUEUE 拉回 IDLE。
     */
    public void markSlotAcquireFailed(SystemTaskMessageDTO msg, MobileDevice device, String reason) {
        markDispatchFailed(msg, device, reason,
                "[AIBOX slot acquire error]", "AIBOX 抢占超时", false);
    }

    /**
     * RPA 未成功下发（同步异常）时释放板卡预占槽位并唤醒排队任务。
     * <p>
     * 该场景不会有 RPA 回调来释放槽位，不主动释放会让 {@code boardInflight} 记录一直残留，
     * 累计到容量上限后整块板卡都无法准入。
     */
    private void releaseBoardSlotOnDispatchFailure(MobileDevice device) {
        if (device == null || device.getArmId() == null || StrUtil.isBlank(device.getNodeIp())) {
            return;
        }
        try {
            boardQueueService.clearInflight(device.getNodeIp(), device.getDeviceIp());
            eventPublisher.publishEvent(new AiboxSlotReleasedEvent(
                    this, device.getNodeIp(), device.getDeviceIp(), "RPA_START_FAILED"));
        } catch (Exception e) {
            log.warn("释放板卡预占槽位失败(不影响失败兜底), deviceId={}, nodeIp={}",
                    device.getId(), device.getNodeIp(), e);
        }
    }

    /**
     * 排队兜底超时：根据 logId 从 DB 重建任务消息，置 FAIL 并清理板卡队列。
     * <p>
     * 由 {@link TaskQueueDeadlineJob} 在任务超过 60 分钟仍未获得槽位时调用。
     */
    public void markQueueTimeoutFailed(Long logId) {
        if (logId == null) return;
        SystemTaskLog systemTaskLog = systemTaskLogService.getById(logId);
        if (systemTaskLog == null) {
            boardQueueService.clearMeta(logId);
            return;
        }
        // 非活跃状态跳过（已终态）
        if (!isStillActiveStatus(systemTaskLog.getTaskStatus())) {
            boardQueueService.clearMeta(logId);
            return;
        }
        SystemTask st = systemTaskLog.getSystemTaskId() != null
                ? taskService.getById(systemTaskLog.getSystemTaskId()) : null;
        if (st == null) {
            boardQueueService.clearMeta(logId);
            return;
        }
        // 设备优先取主任务上的 deviceId；离线排队等旧链路上主任务可能没写，回落到明细上的 deviceId，
        // 否则既清不掉板卡队列/占位，也无法把设备池状态拉回 IDLE
        String deviceId = StrUtil.isNotBlank(st.getDeviceId())
                ? st.getDeviceId() : systemTaskLog.getDeviceId();
        MobileDevice device = StrUtil.isNotBlank(deviceId)
                ? mobileDeviceService.getById(deviceId) : null;
        DispatchJobTask dispatchJobTask = null;
        if (st.getProjectId() != null && StrUtil.isNotBlank(deviceId)) {
            try {
                dispatchJobTask = dispatchJobTaskRepository.getService().getOne(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, st.getProjectId())
                                .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                                .in(DispatchJobTask::getTaskStatus,
                                        TaskStatusEnum.IN_QUEUE, TaskStatusEnum.BE_EXECUTED)
                                .last("LIMIT 1"));
            } catch (Exception e) {
                log.warn("[queue-deadline] 查询 DispatchJobTask 失败, logId={}", logId, e);
            }
        }
        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setSystemTask(st);
        msg.setSystemTaskLog(systemTaskLog);
        msg.setDispatchJobTask(dispatchJobTask);
        msg.setDeviceId(deviceId);

        // 超时现场：队列位置 + 占槽明细，用于区分「板卡真没槽」与「占槽记录泄漏」
        if (device != null) {
            BoardQueueService.QueueMeta meta = boardQueueService.getMeta(logId);
            log.warn("[queue-deadline] 超时现场, logId={}, systemTaskId={}, nodeIp={}, deviceIp={}, 队列位置={}, 队列长度={}, 占槽={}, 入队原因={}, 入队时间={}, 最晚启动={}, 占槽明细={}",
                    logId, st.getId(), device.getNodeIp(), device.getDeviceIp(),
                    boardQueueService.positionOf(device.getNodeIp(), logId),
                    boardQueueService.queueSize(device.getNodeIp()),
                    boardQueueService.inflightCount(device.getNodeIp()),
                    meta == null ? "-" : meta.getReason(),
                    meta == null ? "-" : formatEpoch(meta.getSince()),
                    meta == null ? "-" : formatEpoch(meta.getLatestStart()),
                    boardQueueService.describeInflight(device.getNodeIp()));
        }

        String reason = "等待板卡空闲超过 60 分钟，任务未执行";
        markSlotAcquireFailed(msg, device, reason);

        // 清理板卡队列与占位
        if (device != null) {
            boardQueueService.remove(device.getNodeIp(), logId);
            boardQueueService.clearInflight(device.getNodeIp(), device.getDeviceIp());
        } else {
            boardQueueService.clearMeta(logId);
        }
        log.warn("[queue-deadline] 排队超时置 FAIL, logId={}, systemTaskId={}, deviceId={}",
                logId, st.getId(), deviceId);
    }

    /** 毫秒时间戳转可读时间，仅用于日志 */
    private static String formatEpoch(Long millis) {
        if (millis == null) return "-";
        return java.time.Instant.ofEpochMilli(millis)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString();
    }

    /**
     * 统一的"任务失败兜底"实现：SystemTask / SystemTaskLog / DispatchJobTask 同步落 FAIL，
     * 再按需更新设备池状态并推送变更事件。
     *
     * @param errorReason      失败原因（写入 SystemTaskLog.aiLog）
     * @param logTag           写入 aiLog 的前缀标签
     * @param scene            日志场景名（仅用于日志可读性）
     * @param updateDeviceRisk true = 按失败次数判定 EXCEPTION/IDLE；false = 直接回置 IDLE，不计入风控
     */
    private void markDispatchFailed(SystemTaskMessageDTO msg, MobileDevice device, String errorReason,
                                    String logTag, String scene, boolean updateDeviceRisk) {
        if (msg == null) {
            return;
        }

        // 0) 以 DB 最新状态为准刷新内存快照：避免并发回调/取消已把任务写进终态后又被这里的兜底覆盖回 FAIL
        try {
            if (msg.getSystemTask() != null && msg.getSystemTask().getId() != null) {
                SystemTask dbTask = taskService.getById(msg.getSystemTask().getId());
                if (dbTask != null && dbTask.getTaskStatus() != null) {
                    msg.getSystemTask().setTaskStatus(dbTask.getTaskStatus());
                }
            }
            if (msg.getSystemTaskLog() != null && msg.getSystemTaskLog().getId() != null) {
                SystemTaskLog dbLog = systemTaskLogService.getById(msg.getSystemTaskLog().getId());
                if (dbLog != null && dbLog.getTaskStatus() != null) {
                    msg.getSystemTaskLog().setTaskStatus(dbLog.getTaskStatus());
                }
            }
        } catch (Exception refreshEx) {
            log.debug("{}: 刷新任务最新状态失败（按内存状态继续兜底）: {}", scene, refreshEx.toString());
        }

        // 1) SystemTask → FAIL
        SystemTask st = msg.getSystemTask();
        if (st != null && st.getId() != null && isStillActiveStatus(st.getTaskStatus())) {
            TaskStatusEnum before = st.getTaskStatus();
            st.setTaskStatus(TaskStatusEnum.FAIL);
            taskService.updateById(st);
            log.warn("{}: SystemTask → FAIL, systemTaskId={}, before={}",
                    scene, st.getId(), before);
        }

        // 2) SystemTaskLog → FAIL + 记录原因(aiLog 字段保留错误描述)
        SystemTaskLog systemTaskLog = msg.getSystemTaskLog();
        if (systemTaskLog != null && systemTaskLog.getId() != null && isStillActiveStatus(systemTaskLog.getTaskStatus())) {
            systemTaskLog.setTaskStatus(TaskStatusEnum.FAIL);
            systemTaskLog.setEndTime(LocalDateTime.now());
            // ai_log 在 MySQL 里是 JSON 数组列：不能再把「[标签] 原因」这种纯文本直接写进去（会被 MySQL 拒绝，SQLite 不挑所以以前没暴露）。
            // 状态更新这里不带 aiLog，错误原因用与 RPA 上送同一结构的 JSON 追加。
            String reasonText = logTag + " " + errorReason;
            if (reasonText.length() > 2000) {
                reasonText = reasonText.substring(reasonText.length() - 2000);
            }
            systemTaskLog.setAiLog(null);
            // 异常原文可能含地址、账号等，列表只使用稳定的错误标识。
            String code = cn.callfans.social.api.config.server.service.task.TaskFailure.extract(errorReason);
            systemTaskLog.setFailReason(code != null ? code
                    : (updateDeviceRisk ? "RpaDispatchError" : "DeviceSlotAcquireError"));
            systemTaskLogService.updateById(systemTaskLog);
            try {
                systemTaskLogRepository.appendAiLog(Long.valueOf(systemTaskLog.getId()), reasonText);
            } catch (NumberFormatException e) {
                log.warn("{}: 任务日志编号不是数字，未追加失败原因, logId={}", scene, systemTaskLog.getId());
            }
            log.warn("{}: SystemTaskLog → FAIL, logId={}", scene, systemTaskLog.getId());
            publishTaskFailed(st, systemTaskLog);
        }

        // 3) DispatchJobTask → FAIL (走 jobTaskWriter 写门面,带 before 状态做乐观锁防护)
        DispatchJobTask dispatchJobTask = msg.getDispatchJobTask();
        if (dispatchJobTask != null && dispatchJobTask.getId() != null
                && isStillActiveStatus(dispatchJobTask.getTaskStatus())) {
            TaskStatusEnum beforeJob = dispatchJobTask.getTaskStatus();
            dispatchJobTask.setTaskStatus(TaskStatusEnum.FAIL);
            dispatchJobTask.setFinishTime(LocalDateTime.now());
            jobTaskWriter.updateById(dispatchJobTask, beforeJob);
            log.warn("{}: DispatchJobTask → FAIL, taskId={}, projectId={}, deviceId={}, before={}",
                    scene, dispatchJobTask.getId(), dispatchJobTask.getProjectId(),
                    dispatchJobTask.getDeviceId(), beforeJob);
        } else if (dispatchJobTask == null && st != null && st.getProjectId() != null
                && StrUtil.isNotBlank(st.getDeviceId())) {
            // 兜底:msg 未携带 dispatchJobTask 引用时,按 projectId + deviceId 找正在执行中的 jobTask 同步落 FAIL
            try {
                LambdaQueryWrapper<DispatchJobTask> jobTaskQuery = new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, st.getProjectId())
                        .eq(DispatchJobTask::getDeviceId, Long.valueOf(st.getDeviceId()))
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION);
                if (st.getEventId() != null) {
                    jobTaskQuery.eq(DispatchJobTask::getEventId, st.getEventId());
                }
                List<DispatchJobTask> jobTasks = dispatchJobTaskRepository.getService().list(
                        jobTaskQuery.orderByDesc(DispatchJobTask::getTriggerTime));
                if (CollUtil.isNotEmpty(jobTasks)) {
                    DispatchJobTask hit = jobTasks.get(0);
                    TaskStatusEnum before = hit.getTaskStatus();
                    hit.setTaskStatus(TaskStatusEnum.FAIL);
                    hit.setFinishTime(LocalDateTime.now());
                    jobTaskWriter.updateById(hit, before);
                    log.warn("{}: DispatchJobTask → FAIL(兜底查询), taskId={}, projectId={}, deviceId={}",
                            scene, hit.getId(), hit.getProjectId(), hit.getDeviceId());
                }
            } catch (Exception queryEx) {
                log.warn("{}: DispatchJobTask 兜底查询异常, projectId={}, deviceId={}",
                        scene, st.getProjectId(), st.getDeviceId(), queryEx);
            }
        }

        // 4) 设备池状态
        if (st != null && st.getProjectId() != null && device != null) {
            if (updateDeviceRisk) {
                // 4a) 失败次数 ≥5 → EXCEPTION,否则 IDLE(与 SyncTaskStatusListen#evaluateDeviceRisk 同口径)
                applyFailureRiskDeviceStatus(st.getProjectId(), device.getId().toString());
            } else {
                // 4b) 调度侧失败:只把设备池从 QUEUE 拉回 IDLE,不计入失败风控
                try {
                    deviceStatusService.releaseToIdle(st.getProjectId(), java.util.List.of(device.getId().toString()));
                    log.info("{}: 设备池状态已回置 IDLE, projectId={}, deviceId={}",
                            scene, st.getProjectId(), device.getId());
                } catch (Exception ex) {
                    log.warn("{}: 设备池状态回置 IDLE 异常, projectId={}, deviceId={}",
                            scene, st.getProjectId(), device.getId(), ex);
                }
            }
        }

        // 5) 推送设备池变更事件(状态变更立即同步给前端)
        if (st != null && st.getProjectId() != null) {
            try {
                eventPublisher.publishEvent(
                        new DispatchEventChangedEvent(String.valueOf(st.getProjectId()), null));
            } catch (Exception ignore) {
                // best-effort,失败不能阻塞主流程
            }
        }
    }

    /**
     * 日志已落 FAIL 时补发终态事件，让立即执行/RPA 同步失败也走 N3。
     */
    private void publishTaskFailed(SystemTask systemTask, SystemTaskLog systemTaskLog) {
        if (systemTask == null || systemTaskLog == null) return;
        try {
            Long userId = null;
            String creatorId = StrUtil.isNotBlank(systemTaskLog.getCreatorId())
                    ? systemTaskLog.getCreatorId() : systemTask.getCreatorId();
            if (StrUtil.isNotBlank(creatorId)) {
                userId = Long.valueOf(creatorId);
            }
            Long endTime = systemTaskLog.getEndTime() == null ? null
                    : systemTaskLog.getEndTime()
                        .atZone(java.time.ZoneId.systemDefault()).toEpochSecond();
            LoopTaskStatusEvent event = new LoopTaskStatusEvent(new TaskStatusEventSource(
                    systemTask, systemTaskLog, userId, endTime,
                    RunProcessVo.State.FAILED));
            // 同步失败没有后续 RPA 回调，直接走监听器，避免事件总线再次丢失
            syncTaskStatusListenProvider.getObject().listenSyncPostTaskStatusEvent(event);
        } catch (Exception e) {
            log.warn("补发任务失败终态事件异常, logId={}", systemTaskLog.getId(), e);
        }
    }

    /**
     * 判断任务是否仍处于可被"兜底标 FAIL"的活跃态 —— 终态(SUCCESS/FAIL/CANCEL/TIMEOUT)跳过更新,
     * 避免覆盖真正终态、避免与 RPA 异步回调时序竞争。
     */
    private boolean isStillActiveStatus(TaskStatusEnum status) {
        if (status == null) {
            return false;
        }
        return TaskStatusEnum.BE_EXECUTED.equals(status)
                || TaskStatusEnum.IN_EXECUTION.equals(status)
                || TaskStatusEnum.IN_QUEUE.equals(status);
    }

    /**
     * 失败风险设备状态判定:统计项目下该设备的 FAIL + TIMEOUT 任务数,≥5 → EXCEPTION,否则 IDLE。
     * 复用 {@link cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen#evaluateDeviceRisk} 同口径。
     */
    private void applyFailureRiskDeviceStatus(Long projectId, String deviceId) {
        if (projectId == null || StrUtil.isBlank(deviceId)) {
            return;
        }
        try {
            long fail = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                            .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                    .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
            ProjectAccountStatusEnum targetStatus = deviceStatusService.settleAfterTask(
                    projectId, deviceId, fail, false, null);
            log.info("RPA 同步失败兜底: 设备池状态已更新, projectId={}, deviceId={}, failCount={}, status={}",
                    projectId, deviceId, fail, targetStatus);
        } catch (Exception ex) {
            log.warn("RPA 同步失败兜底: 设备池状态更新异常, projectId={}, deviceId={}", projectId, deviceId, ex);
        }
    }

    /**
     * 提取 RPA 异常的关键描述 —— 用于 SystemTaskLog.aiLog 落库,便于排查。
     */
    private String buildRpaErrorReason(Throwable cause) {
        if (cause == null) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(cause.getClass().getSimpleName());
        if (cause.getMessage() != null) {
            sb.append(": ").append(cause.getMessage());
        }
        return sb.length() > 1000 ? sb.substring(0, 1000) : sb.toString();
    }

    // ---------- 私有 helper ----------

    private void fillSystemTaskForExecution(SystemTask st, SystemTaskMessageDTO msg,
                                            MobileDevice device, RunProcessVo<AccountInfoVo> runProcess) {
        st.setRpaJobId(runProcess.getJob_id());
        // 优先用消息里携带的 deviceId；为空时回退到 mobileDevice
        st.setDeviceId(EmptyUtil.isNotNullOrEmpty(msg.getDeviceId())
                ? msg.getDeviceId()
                : device.getId().toString());
        // 设备 IP 落库不再拼 ADB 端口,需要时由调用方(RPA / adb 命令)按需拼接
        st.setDeviceIp(device.getDeviceIp());
        st.setDeviceNum(device.getDeviceIdx());
        DynamicForm form = msg.getDynamicForm();
        if (form != null && form.getProgramName() != null) {
            st.setTaskType(form.getProgramName());
            st.setTaskTypeId(form.getId());
        }
        st.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
    }

    private void updateTaskLog(SystemTaskLog log, SystemTask st, MobileDevice device, TaskStatusEnum status) {
        GetTasksVo rpaTasks = null;
        if (StrUtil.isNotBlank(st.getRpaJobId())) {
            try {
                rpaTasks = rpaClient.getTasks(st.getRpaJobId());
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger(TaskExecutorService.class)
                        .warn("回填 RPA 子任务信息失败（不影响已受理任务）, rpaJobId={}, err={}", st.getRpaJobId(), e.toString());
            }
        }
        if (!Objects.isNull(rpaTasks) && rpaTasks.getResults() != null && !rpaTasks.getResults().isEmpty()) {
            Map<String, GetTasksVo.RpaTask> collect = rpaTasks.getResults().stream().collect(Collectors.toMap(GetTasksVo.RpaTask::getPhoneIp, Function.identity(), (o1, o2) -> o1));
            if (StrUtil.isNotBlank(log.getDeviceIp()) && log.getDeviceIp().contains(":5555")) {
                log.setDeviceIp(log.getDeviceIp().replace(":5555", ""));
            }
            GetTasksVo.RpaTask task = collect.get(log.getDeviceIp());
            if (Objects.nonNull(task)) {
                log.setRpaTaskId(task.getId());
            }
        }
        log.setSystemTaskId(st.getId());
        log.setRpaJobId(st.getRpaJobId());
        log.setTaskStatus(status);
        log.setStartTime(LocalDateTime.now());
        log.setDeviceAliases(device.getDeviceAliases());
        systemTaskLogService.updateById(log);
    }

    /**
     * 把 rpaJobId 回写到 DispatchJobTask，并顺便把 taskStatus 从入队态推到 IN_EXECUTION。
     * <p>
     * 旧实现只 setRpaJobId、不翻 taskStatus → 经过 toDoTask 队列回灌的派单
     * （enqueue 把 DB 行置 IN_QUEUE）被弹出执行后，taskStatus 一直停在 IN_QUEUE，
     * 设备池 WS 端会持续把设备标"队列中"，直到 RPA 异步回调走到终态才纠正。
     * <ul>
     *     <li>若 msg 里携带了 dispatchJobTask（强引用），优先直接更新；</li>
     *     <li>否则按 projectId + deviceId 兜底查询 {@code IN_EXECUTION / IN_QUEUE}
     *         状态的 DispatchJobTask 并回写（旧版本只查 IN_EXECUTION，会漏命中从队列恢复的派单）。</li>
     * </ul>
     * 终态（{@code SUCCESS / FAIL / CANCEL / TIMEOUT}）一律跳过 taskStatus 翻转，
     * 只回填 rpaJobId，避免覆盖 RPA 异步回调已经写下的终态结果。
     */
    private void updateDispatchJobTaskRpaJobId(DispatchJobTask dispatchJobTask, SystemTask systemTask) {
        if (systemTask.getRpaJobId() == null) {
            return;
        }
        if (dispatchJobTask != null) {
            TaskStatusEnum beforeStatus = dispatchJobTask.getTaskStatus();
            dispatchJobTask.setRpaJobId(systemTask.getRpaJobId());
            if (isStillActiveStatus(beforeStatus)) {
                // 入队态（IN_QUEUE）/待执行态（BE_EXECUTED）→ 推进到 IN_EXECUTION
                dispatchJobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
                jobTaskWriter.updateById(dispatchJobTask, beforeStatus);
                log.info("DispatchJobTask 状态推进: taskId={}, projectId={}, deviceId={}, {} → IN_EXECUTION, rpaJobId={}",
                        dispatchJobTask.getId(), dispatchJobTask.getProjectId(),
                        dispatchJobTask.getDeviceId(), beforeStatus, systemTask.getRpaJobId());
            } else {
                // 已经是终态 / 不可改的状态 —— 只回写 rpaJobId，不动 taskStatus
                jobTaskWriter.updateById(dispatchJobTask);
                log.info("DispatchJobTask.rpaJobId 回写成功(终态不翻 taskStatus), taskId={}, beforeStatus={}, rpaJobId={}",
                        dispatchJobTask.getId(), beforeStatus, systemTask.getRpaJobId());
            }
            return;
        }
        if (systemTask.getProjectId() == null || StrUtil.isBlank(systemTask.getDeviceId())) {
            return;
        }
        try {
            // ★ 修复：查询条件从 eq(IN_EXECUTION) 改为 in(IN_EXECUTION, IN_QUEUE)
            //   经过 enqueue 后 taskStatus=IN_QUEUE 的派单也能命中。
            LambdaQueryWrapper<DispatchJobTask> jobTaskQuery = new LambdaQueryWrapper<DispatchJobTask>()
                    .eq(DispatchJobTask::getProjectId, systemTask.getProjectId())
                    .eq(DispatchJobTask::getDeviceId, Long.valueOf(systemTask.getDeviceId()))
                    .in(DispatchJobTask::getTaskStatus,
                            TaskStatusEnum.IN_EXECUTION, TaskStatusEnum.IN_QUEUE);
            // 防止跨事件误匹配：SystemTask 携带 eventId 时按 eventId 精确锁定，避免覆盖同设备其他事件的 jobTask
            if (systemTask.getEventId() != null) {
                jobTaskQuery.eq(DispatchJobTask::getEventId, systemTask.getEventId());
            }
            List<DispatchJobTask> jobTasks = dispatchJobTaskRepository.getService().list(
                    jobTaskQuery.orderByDesc(DispatchJobTask::getTriggerTime));
            if (CollUtil.isNotEmpty(jobTasks)) {
                DispatchJobTask jobTask = jobTasks.get(0);
                TaskStatusEnum beforeStatus = jobTask.getTaskStatus();
                jobTask.setRpaJobId(systemTask.getRpaJobId());
                if (isStillActiveStatus(beforeStatus)) {
                    jobTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
                    jobTaskWriter.updateById(jobTask, beforeStatus);
                    log.info("DispatchJobTask 状态推进(兜底查询): projectId={}, deviceId={}, eventId={}, {} → IN_EXECUTION, rpaJobId={}",
                            systemTask.getProjectId(), systemTask.getDeviceId(),
                            systemTask.getEventId(), beforeStatus, systemTask.getRpaJobId());
                } else {
                    jobTaskWriter.updateById(jobTask);
                    log.info("DispatchJobTask.rpaJobId 回写成功(兜底查询,终态不翻 taskStatus), projectId={}, deviceId={}, eventId={}, beforeStatus={}, rpaJobId={}",
                            systemTask.getProjectId(), systemTask.getDeviceId(),
                            systemTask.getEventId(), beforeStatus, systemTask.getRpaJobId());
                }
            }
        } catch (Exception e) {
            log.warn("DispatchJobTask.rpaJobId 回写失败, projectId={}, deviceId={}",
                    systemTask.getProjectId(), systemTask.getDeviceId(), e);
        }
    }

    /**
     * 更新设备池状态。projectId 为空时直接跳过；
     * 已有 EXCEPTION / DISABLED 状态的池不会被覆盖（保留异常/禁用语义）。
     */
    public void updateDevicePoolStatus(String deviceId, Long projectId, ProjectAccountStatusEnum status) {
        if (projectId == null || deviceId == null) {
            return;
        }
        // 统一入口：EXCEPTION / DISABLED 行不被覆盖（由 SQL 的「旧状态 in (...)」乐观条件保证）
        switch (status) {
            case ACTIVE -> deviceStatusService.markActive(projectId, java.util.List.of(deviceId));
            case QUEUE -> deviceStatusService.markQueued(projectId, java.util.List.of(deviceId));
            case IDLE -> deviceStatusService.releaseToIdleFromActiveOrQueue(projectId, java.util.List.of(deviceId), null);
            default -> log.warn("updateDevicePoolStatus 不支持的目标状态: deviceId={}, status={}", deviceId, status);
        }
    }
}
