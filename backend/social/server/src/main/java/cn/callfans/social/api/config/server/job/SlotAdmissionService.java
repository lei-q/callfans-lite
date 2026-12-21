package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 槽位准入服务：决定任务"立即执行"还是"入队等待"。
 * <p>
 * 本服务只做<b>快速决策</b>，不实际开机。决策依据是 Redis {@code boardInflight:{nodeIp}} 计数
 * （当前已预占槽位数），而非实时查询盒子。真实开机由 {@link TaskExecutorService#execute} 内的
 * {@code acquireDeviceSlot} 完成。
 * <p>
 * 决策表：
 * <ul>
 *   <li>非 AIBOX_L02 设备 → 立即执行</li>
 *   <li>全局运行中占位 ≥ 上限 → 入队 {@link TaskQueueReasonEnum#GLOBAL_LIMIT}</li>
 *   <li>板卡预占槽位数 < 容量 → 预占一个槽位并立即执行</li>
 *   <li>板卡预占槽位数 ≥ 容量 → 入队 {@link TaskQueueReasonEnum#BOARD_SLOT_FULL}</li>
 * </ul>
 *
 * @author everyBody
 */
@Slf4j
@Service
public class SlotAdmissionService {

    @Value("${callfans.task.global-max-running:20}")
    private int globalMaxRunning;

    /** AIBOX 默认槽位容量，兜底 5 */
    private static final int DEFAULT_SLOT_CAPACITY = 5;

    @Resource
    private IArmServerService armServerService;
    @Resource
    private BoardQueueService boardQueueService;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    @Lazy
    private TaskExecutorService taskExecutorService;

    /** 实况复核限频 key：同一板卡 10 秒内最多查一次盒子，避免扫描线程把盒子打爆 */
    private static final String ADMISSION_PROBE_KEY_PREFIX = "aibox:admissionProbe:";
    private static final long ADMISSION_PROBE_INTERVAL_SECONDS = 10;

    /**
     * 占槽记录的最小存活时长：刚预占的记录要留给开机用（start 到盒子 info 追平有延迟），
     * 只清真正的僵尸，避免误清正在启动的任务。
     */
    private static final long ADMISSION_INFLIGHT_MIN_AGE_MILLIS = 120_000L;

    /**
     * 准入判断。runNow 时会预占一个板卡槽位（markInflight）。
     */
    public AdmissionResult admit(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return AdmissionResult.queue(TaskQueueReasonEnum.DEVICE_BUSY);
        }
        // 非 AIBOX_L02 设备不走槽位抢占
        if (device.getArmId() == null) {
            return AdmissionResult.runNow();
        }
        ArmServer armServer = armServerService.getById(device.getArmId());
        if (armServer == null || !ArmChipEnum.AIBOX_L02.equals(armServer.getChipCode())) {
            return AdmissionResult.runNow();
        }
        // 全局并发上限
        long running = taskExecutorService.countRunningTasks();
        if (running >= globalMaxRunning) {
            log.info("[slot-admit] 全局并发已满, running={}, max={}, deviceId={}",
                    running, globalMaxRunning, device.getId());
            return AdmissionResult.queue(TaskQueueReasonEnum.GLOBAL_LIMIT);
        }
        // 板卡槽位容量
        int capacity = armServer.getMaxConcurrency() != null && armServer.getMaxConcurrency() > 0
                ? armServer.getMaxConcurrency() : DEFAULT_SLOT_CAPACITY;
        String nodeIp = device.getNodeIp();
        long inflight = boardQueueService.inflightCount(nodeIp);
        if (inflight >= capacity) {
            // 计数是缓存：开机换 IP 未平移 / 终态未释放都会让计数虚高。
            // 这时用盒子实况复核一次，实况里 RUNNING 数没满就清掉虚占放行，
            // 否则整块板卡会被一条幽灵记录堵到僵尸阈值（默认 180 分钟）。
            inflight = releaseStaleInflight(nodeIp, capacity, inflight).getInflight();
        }
        if (inflight >= capacity) {
            log.info("[slot-admit] 板卡槽位已满, nodeIp={}, inflight={}, capacity={}, deviceId={}, deviceIp={}, 占槽明细={}",
                    nodeIp, inflight, capacity, device.getId(), device.getDeviceIp(),
                    boardQueueService.describeInflight(nodeIp));
            return AdmissionResult.queue(TaskQueueReasonEnum.BOARD_SLOT_FULL);
        }
        // 预占一个槽位，防止并发超额
        boardQueueService.markInflight(nodeIp, device.getDeviceIp(), null);
        log.info("[slot-admit] 预占槽位, nodeIp={}, deviceIp={}, deviceId={}, inflight={}, capacity={}, 占槽明细={}",
                nodeIp, device.getDeviceIp(), device.getId(), inflight + 1, capacity,
                boardQueueService.describeInflight(nodeIp));
        return AdmissionResult.runNow();
    }

    /**
     * 是否走板卡槽位/优先级队列的 AIBOX 设备，口径与 {@link #admit} 完全一致。
     * <p>
     * 非 AIBOX 设备没有板卡槽位概念，也就没有排队顺序可言，入口侧据此决定
     * "先入队等窗口" 还是 "立即执行"。
     */
    public boolean isAiboxDevice(MobileDevice device) {
        if (device == null || device.getArmId() == null) {
            return false;
        }
        ArmServer armServer = armServerService.getById(device.getArmId());
        return armServer != null && ArmChipEnum.AIBOX_L02.equals(armServer.getChipCode());
    }

    /**
     * 队列对账/唤醒入口：判断该板卡当前是否还有可放行的空闲槽位，并给出真实阻塞原因。
     * <p>
     * 定时对账（{@code TaskScheduled#reconcileBoardQueue}）与扫描唤醒（{@code TaskScheduled#wakeBoardQueues}）
     * 都只能看到 Redis 占槽计数，计数虚高时会一直认为"占槽已满"而不唤醒队列，任务在队列里躺满兜底时长后被置失败。
     * 这里在计数达到容量时用盒子实况复核一次并清理虚占；容量口径与 {@link #admit} 完全一致
     * （{@code ArmServer.maxConcurrency}，缺省 5），避免"唤醒侧按 5 放行、准入侧按真实容量拒绝"的空转。
     *
     * @param nodeIp 板卡节点 IP
     * @return 唤醒决策（是否可放行 + 真实阻塞原因 + 当前占槽/容量）
     */
    public WakeDecision evaluateWake(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) {
            return new WakeDecision(false, 0, 0, TaskQueueReasonEnum.BOARD_UNREACHABLE);
        }
        long inflight = boardQueueService.inflightCount(nodeIp);
        int capacity = resolveCapacity(nodeIp);
        if (inflight < capacity) {
            return new WakeDecision(true, inflight, capacity, null);
        }
        ReconcileResult reconciled = releaseStaleInflight(nodeIp, capacity, inflight);
        if (reconciled.getInflight() < capacity) {
            return new WakeDecision(true, reconciled.getInflight(), capacity, null);
        }
        // 实况不可达 = 板卡连不上；实况可达但确实占满 = 真没槽位
        TaskQueueReasonEnum reason = reconciled.isBoxReachable()
                ? TaskQueueReasonEnum.BOARD_SLOT_FULL : TaskQueueReasonEnum.BOARD_UNREACHABLE;
        return new WakeDecision(false, reconciled.getInflight(), capacity, reason);
    }

    /**
     * 解析板卡槽位容量：取该节点下设备的 {@code armServer.maxConcurrency}，兜底默认 5。
     * <p>
     * 每轮唤醒/对账判定调用一次（同一板卡分别有 30s / 2min 的探测节流，频次很低），不做缓存，
     * 保证容量配置调整后无需重启即可生效。
     */
    private int resolveCapacity(String nodeIp) {
        try {
            MobileDevice sample = mobileDeviceService.getOne(new LambdaQueryWrapper<MobileDevice>()
                    .eq(MobileDevice::getNodeIp, nodeIp)
                    .isNotNull(MobileDevice::getArmId)
                    .last("LIMIT 1"), false);
            if (sample != null && sample.getArmId() != null) {
                ArmServer armServer = armServerService.getById(sample.getArmId());
                if (armServer != null && armServer.getMaxConcurrency() != null && armServer.getMaxConcurrency() > 0) {
                    return armServer.getMaxConcurrency();
                }
            }
        } catch (Exception e) {
            log.warn("[slot-admit] 解析板卡容量失败, 按默认容量 {} 处理, nodeIp={}", DEFAULT_SLOT_CAPACITY, nodeIp, e);
        }
        return DEFAULT_SLOT_CAPACITY;
    }

    /**
     * 占槽计数达到容量时，用盒子实况复核一次并清理虚占记录。
     * <p>
     * 只在"计数已满"时触发，且同一板卡 10 秒内最多查一次盒子；盒子不可达时保持原计数
     * （宁可排队也不超发），下一轮扫描或槽位释放事件会再试。
     *
     * @param nodeIp   板卡节点 IP
     * @param capacity 该板卡槽位容量
     * @param inflight 复核前的占槽数
     * @return 复核后的占槽数 + 盒子实况是否可达
     */
    private ReconcileResult releaseStaleInflight(String nodeIp, int capacity, long inflight) {
        if (StrUtil.isBlank(nodeIp)) {
            return new ReconcileResult(inflight, false);
        }
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(ADMISSION_PROBE_KEY_PREFIX + nodeIp,
                    "1", ADMISSION_PROBE_INTERVAL_SECONDS, TimeUnit.SECONDS);
            if (!Boolean.TRUE.equals(acquired)) {
                // 10 秒内已复核过：直接按当前计数排队，避免每次扫描都打盒子
                return new ReconcileResult(inflight, true);
            }
            Set<String> runningDeviceIps = mobileDeviceService.listRunningDeviceIpsOnBox(nodeIp);
            if (runningDeviceIps == null) {
                log.warn("[slot-admit] 盒子实况不可达, 本次仍按占槽数排队, nodeIp={}, inflight={}, capacity={}",
                        nodeIp, inflight, capacity);
                return new ReconcileResult(inflight, false);
            }
            if (runningDeviceIps.size() >= capacity) {
                log.info("[slot-admit] 盒子实况已占满, nodeIp={}, 实况运行数={}, capacity={}, inflight={}, 占槽明细={}",
                        nodeIp, runningDeviceIps.size(), capacity, inflight, boardQueueService.describeInflight(nodeIp));
                return new ReconcileResult(inflight, true);
            }
            int cleared = boardQueueService.clearInflightNotRunning(nodeIp, runningDeviceIps,
                    ADMISSION_INFLIGHT_MIN_AGE_MILLIS);
            long after = boardQueueService.inflightCount(nodeIp);
            log.warn("[slot-admit] 占槽数({}) 超过盒子实况运行数({}), 已清理虚占 {} 个, nodeIp={}, 复核后占槽数={}, 剩余明细={}",
                    inflight, runningDeviceIps.size(), cleared, nodeIp, after,
                    boardQueueService.describeInflight(nodeIp));
            return new ReconcileResult(after, true);
        } catch (Exception e) {
            log.warn("[slot-admit] 盒子实况复核异常, 本次仍按占槽数排队, nodeIp={}, inflight={}, capacity={}",
                    nodeIp, inflight, capacity, e);
            return new ReconcileResult(inflight, false);
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AdmissionResult {
        private boolean runNow;
        private TaskQueueReasonEnum reason;

        public static AdmissionResult runNow() {
            return new AdmissionResult(true, null);
        }

        public static AdmissionResult queue(TaskQueueReasonEnum reason) {
            return new AdmissionResult(false, reason);
        }
    }

    /**
     * 唤醒/对账决策结果：是否可放行、当前占槽数、板卡容量、阻塞原因。
     * <p>把容量与原因一并返回，调度侧才能写出"占槽 1/5、原因=板卡连接异常"这种自洽的诊断。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WakeDecision {
        /** true = 有空闲槽位，可以发布唤醒事件（精确准入仍由 {@link #admit} 判定） */
        private boolean freeSlot;
        private long inflight;
        private int capacity;
        /** freeSlot=true 时为 null */
        private TaskQueueReasonEnum reason;
    }

    /** 占槽实况复核结果：复核后的占槽数 + 盒子实况是否可达（不可达时排除"真没槽位"判断） */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    private static class ReconcileResult {
        private long inflight;
        private boolean boxReachable;
    }
}
