package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.server.event.task.LoopTaskStatusEvent;
import cn.callfans.social.api.config.server.event.task.TaskStatusEventSource;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gy.event.ApplicationDelayEventPublisher;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 任务超时兜底服务（方案 D：回调驱动 + 探测续期）。
 * <p>
 * 核心思想：任务派发后不轮询 RPA，而是注册到 Redis ZSet 等待回调；
 * 回调丢失时按固定周期主动探测，RPA 仍在跑就续期继续等，直到拿到终态或达到总时长上限。
 * <ul>
 *   <li>RPA 回调正常到达 → MobileController 调 {@link #cancel} 取消兜底</li>
 *   <li>注册后 {@link #PROBE_INTERVAL_MS}（20min）首次探测 → {@code TimeoutGuardJob} 调 {@link #scanExpired}</li>
 *   <li>探测到终态 → 发布终态事件，移除兜底</li>
 *   <li>探测到 RUNNING/WAITING 或 RPA 不可达 → 续期一个探测周期，计数 +1</li>
 *   <li>探测次数达 {@link #MAX_PROBE_COUNT}（15 次 ≈ 5h）仍无终态 → 强制标 FAILED</li>
 * </ul>
 * <p>
 * Redis 结构：
 * <ul>
 *   <li>ZSet {@code task:timeout:guard}：member=systemTaskLogId，score=下次探测时间戳（毫秒）</li>
 *   <li>Hash {@code task:timeout:guard:probe}：field=systemTaskLogId，value=已探测次数（TTL 6h 兜底回收）</li>
 * </ul>
 *
 * @author lay
 * @since 2026-09-12 方案 D
 */
@Slf4j
@Service
public class TaskTimeoutGuardService {

    /** 探测间隔：20 分钟（回调丢失后的首次/后续探测周期） */
    public static final long PROBE_INTERVAL_MS = TimeUnit.MINUTES.toMillis(20);

    /** 最大探测次数：15 次 × 20min ≈ 5h 总时长上限，达到后强制 FAIL */
    public static final int MAX_PROBE_COUNT = 15;

    /** 探测计数 Hash 的 TTL：6 小时（略大于总上限，正常终态时主动 HDEL） */
    private static final long PROBE_COUNT_TTL_HOURS = 6L;

    /** 冷启动重建：单次最多从 DB 重建的中间态任务数（按 startTime 升序，最早启动的优先） */
    private static final int REBUILD_BATCH_LIMIT = 500;

    /** 冷启动重建：重建任务的探测错峰窗口（0~60s），避免重启后瞬时打爆 RPA */
    private static final long REBUILD_STAGGER_MS = 60_000L;

    /** 扫描分布式锁 TTL：3 分钟（持锁实例宕机时自动过期，防止死锁） */
    private static final long SCAN_LOCK_TTL_MS = TimeUnit.MINUTES.toMillis(3);

    /** 安全释放锁的 Lua 脚本：仅当 value 与持锁标识一致时才 DEL，防止误删他人锁 */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT;

    static {
        UNLOCK_SCRIPT = new DefaultRedisScript<>();
        UNLOCK_SCRIPT.setScriptText(
                "if redis.call('get', KEYS[1]) == ARGV[1] then "
                        + "return redis.call('del', KEYS[1]) else return 0 end");
        UNLOCK_SCRIPT.setResultType(Long.class);
    }

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private ISystemTaskService systemTaskService;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private ApplicationDelayEventPublisher applicationDelayEventPublisher;

    /**
     * 注册超时兜底（首次探测时间 = now + 20min）。
     * <p>
     * 在 TaskExecutorService.execute 调 RPA 成功后调用。重复注册时清除旧探测计数，避免脏数据。
     *
     * @param systemTaskLogId 任务日志 ID（ZSet member / Hash field，SystemTaskLog.id 为 String）
     */
    public void register(String systemTaskLogId) {
        register(systemTaskLogId, PROBE_INTERVAL_MS);
    }

    /**
     * 注册超时兜底，可指定首次探测延迟。
     * RPA 未返回 jobId 的任务用更短首次探测，避免立即执行长时间无反馈。
     */
    public void register(String systemTaskLogId, long firstProbeDelayMs) {
        if (systemTaskLogId == null || systemTaskLogId.isEmpty()) {
            return;
        }
        long nextProbeAt = System.currentTimeMillis() + Math.max(1000L, firstProbeDelayMs);
        redisTemplate.opsForZSet().add(
                RedisKeyUtils.TASK_TIMEOUT_GUARD,
                systemTaskLogId,
                nextProbeAt);
        // 新注册清掉历史探测计数（同一 logId 理论不会复用，防御性处理）
        redisTemplate.opsForHash().delete(RedisKeyUtils.TASK_TIMEOUT_GUARD_PROBE, systemTaskLogId);
        log.info("任务超时兜底已注册, logId={}, 首次探测时间={}, 探测间隔={}min, 最大探测次数={}",
                systemTaskLogId, nextProbeAt,
                TimeUnit.MILLISECONDS.toMinutes(PROBE_INTERVAL_MS), MAX_PROBE_COUNT);
    }

    /**
     * 取消超时兜底（RPA 回调到达时调用）：移除 ZSet 探测项 + 探测计数。
     *
     * @param systemTaskLogId 任务日志 ID
     */
    public void cancel(String systemTaskLogId) {
        if (systemTaskLogId == null || systemTaskLogId.isEmpty()) {
            return;
        }
        Long removed = redisTemplate.opsForZSet().remove(
                RedisKeyUtils.TASK_TIMEOUT_GUARD,
                systemTaskLogId);
        redisTemplate.opsForHash().delete(RedisKeyUtils.TASK_TIMEOUT_GUARD_PROBE, systemTaskLogId);
        if (removed != null && removed > 0) {
            log.info("任务超时兜底已取消, logId={}", systemTaskLogId);
        }
    }

    /**
     * 扫描到期任务并探测处理。
     * <p>
     * 由 TimeoutGuardJob 每分钟调用。对每个到期任务：
     * <ol>
     *   <li>查 SystemTaskLog + SystemTask（不存在/已终态 → 终态处理后移除）</li>
     *   <li>查 RPA getJobResult 确认真实状态：
     *     <ul>
     *       <li>终态（Successful/Failed/Canceled/Timeout）→ 发布终态事件，移除</li>
     *       <li>中间态（Running/Waiting/null）或 RPA 不可达 → 计数 +1：
     *         <ul>
     *           <li>未达上限 → ZADD 续期到 now+20min，保留等下次探测</li>
     *           <li>达到 {@link #MAX_PROBE_COUNT} → 强制 FAILED，移除</li>
     *         </ul>
     *       </li>
     *     </ul>
     *   </li>
     * </ol>
     *
     * @return 本次处理的到期任务数（含续期与终态）
     */
    public int scanExpired() {
        // 多实例互斥：同一时刻只允许一个实例扫描，避免重复探测 RPA / 重复发终态事件。
        // 拿不到锁说明其他实例正在处理，本轮直接跳过（任务在 ZSet 中不会丢）。
        String lockToken = UUID.randomUUID().toString();
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(
                RedisKeyUtils.TASK_TIMEOUT_GUARD_LOCK,
                lockToken,
                SCAN_LOCK_TTL_MS,
                TimeUnit.MILLISECONDS);
        if (!Boolean.TRUE.equals(locked)) {
            return 0;
        }
        try {
            return doScanExpired();
        } finally {
            // Lua 比对 token 后安全释放，避免锁超时后被他人持有又被本实例误删
            redisTemplate.execute(UNLOCK_SCRIPT,
                    Collections.singletonList(RedisKeyUtils.TASK_TIMEOUT_GUARD_LOCK),
                    lockToken);
        }
    }

    /**
     * 实际扫描逻辑（由 {@link #scanExpired()} 持分布式锁后调用）。
     */
    private int doScanExpired() {
        long now = System.currentTimeMillis();
        Set<ZSetOperations.TypedTuple<Object>> expired = redisTemplate.opsForZSet()
                .rangeByScoreWithScores(RedisKeyUtils.TASK_TIMEOUT_GUARD, 0, now);
        if (expired == null || expired.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (ZSetOperations.TypedTuple<Object> tuple : expired) {
            String member = tuple != null && tuple.getValue() != null ? tuple.getValue().toString() : null;
            if (member == null) {
                continue;
            }
            try {
                boolean renewed = probeOnce(member);
                if (!renewed) {
                    // 终态 / 强制 FAIL / 数据不存在：移除探测项与计数
                    redisTemplate.opsForZSet().remove(RedisKeyUtils.TASK_TIMEOUT_GUARD, member);
                    redisTemplate.opsForHash().delete(RedisKeyUtils.TASK_TIMEOUT_GUARD_PROBE, member);
                }
                // renewed=true 时 probeOnce 已 ZADD 续期，绝不能在此 ZREM
                processed++;
            } catch (Exception e) {
                // DB 查询等异常：保留 ZSet 项，下一分钟重试（不消耗探测次数）
                log.error("超时兜底扫描: 处理异常, member={}, 保留至下次扫描", member, e);
            }
        }
        if (processed > 0) {
            log.info("超时兜底扫描完成, 处理到期任务数={}", processed);
        }
        return processed;
    }

    /**
     * 冷启动重建：服务启动时从 DB 扫描已派发到 RPA 的中间态任务，把缺失的探测项补回 ZSet。
     * <p>
     * 解决 Redis 数据丢失（Redis 重启/未持久化/误 FLUSHDB）后兜底链路完全失效、
     * 任务永久卡 IN_EXECUTION 的问题。
     * <ul>
     *   <li>扫描条件：SystemTaskLog 状态 ∈ {BE_EXECUTED, IN_EXECUTION}（已调 RPA 有 rpaJobId；
     *       不含 IN_QUEUE——那是排队态，尚未派发，register 本就没注册过）
     *       且 rpaJobId 非空，按 startTime 升序（最早启动、最可能已完成的优先探测），LIMIT 500</li>
     *   <li>已在 ZSet 中的（Redis 存活场景）→ 跳过，保留原 score 与探测计数</li>
     *   <li>缺失的（Redis 丢失场景）→ ZADD score=now+随机(0~60s)，1 分钟内错峰探测；
     *       计数从 0 开始（RPA 已终态则立即推进，仍在跑则进入正常续期周期）</li>
     * </ul>
     *
     * @return 本次重建的任务数
     */
    public int rebuildGuardFromDb() {
        LambdaQueryWrapper<SystemTaskLog> wrapper = new LambdaQueryWrapper<SystemTaskLog>()
                .in(SystemTaskLog::getTaskStatus,
                        TaskStatusEnum.BE_EXECUTED,
                        TaskStatusEnum.IN_EXECUTION)
                .isNotNull(SystemTaskLog::getRpaJobId)
                .ne(SystemTaskLog::getRpaJobId, "")
                .orderByAsc(SystemTaskLog::getStartTime)
                .last("LIMIT " + REBUILD_BATCH_LIMIT);
        List<SystemTaskLog> activeLogs = systemTaskLogRepository.getService().list(wrapper);
        if (activeLogs == null || activeLogs.isEmpty()) {
            return 0;
        }

        // 批量拉取 ZSet 现有 member，避免逐条 ZSCORE
        Set<Object> existingMembers = redisTemplate.opsForZSet()
                .range(RedisKeyUtils.TASK_TIMEOUT_GUARD, 0, -1);
        Set<String> existingIds = existingMembers == null || existingMembers.isEmpty()
                ? Collections.emptySet()
                : existingMembers.stream().map(String::valueOf).collect(Collectors.toSet());

        long now = System.currentTimeMillis();
        int rebuilt = 0;
        for (SystemTaskLog logItem : activeLogs) {
            String logId = logItem.getId();
            if (existingIds.contains(logId)) {
                // Redis 存活：原 score/计数不动，避免把未到期的任务提前探测
                continue;
            }
            // 错峰 0~60s，配合 60s 扫描间隔，把 RPA 探测请求摊平到重启后 1~2 分钟内
            long score = now + ThreadLocalRandom.current().nextLong(0, REBUILD_STAGGER_MS);
            redisTemplate.opsForZSet().add(RedisKeyUtils.TASK_TIMEOUT_GUARD, logId, score);
            rebuilt++;
        }
        if (rebuilt > 0) {
            log.warn("冷启动重建: DB 中存在 {} 个中间态任务但 Redis 探测队列缺失, 已补建并将在 1 分钟内错峰探测, "
                    + "DB 中间态任务总数={}", rebuilt, activeLogs.size());
        } else {
            log.info("冷启动重建: DB 中 {} 个中间态任务均已在探测队列中, 无需重建", activeLogs.size());
        }
        return rebuilt;
    }

    /**
     * 对单个到期任务探测一次 RPA。
     *
     * @param logId 任务日志 ID
     * @return true=中间态已续期（保留 ZSet 项）；false=已终态/强制失败（调用方移除 ZSet 项）
     */
    private boolean probeOnce(String logId) {
        SystemTaskLog systemTaskLog = systemTaskLogRepository.getById(logId);
        if (systemTaskLog == null) {
            log.warn("超时兜底: SystemTaskLog 不存在, 移除探测项, logId={}", logId);
            return false;
        }
        SystemTask systemTask = systemTaskService.getById(systemTaskLog.getSystemTaskId());
        if (systemTask == null) {
            log.warn("超时兜底: SystemTask 不存在, 移除探测项, systemTaskId={}", systemTaskLog.getSystemTaskId());
            return false;
        }

        // 已终态的防御性处理：SystemTaskLog 已被其他路径直接落终态但 DispatchJobTask/设备池尚未推进时，
        // 把 DB 终态映射回 RPA state 补发事件，让 checkStatus 完成完整终态链路（对已终态 log 幂等）。
        if (isTerminalStatus(systemTaskLog.getTaskStatus())) {
            String mappedState = mapDbStatusToRpaState(systemTaskLog.getTaskStatus());
            if (mappedState == null) {
                log.warn("超时兜底: 任务已终态但无法映射 RPA state, 移除探测项, logId={}, status={}",
                        logId, systemTaskLog.getTaskStatus());
                return false;
            }
            log.info("超时兜底: SystemTaskLog 已为终态({}), 补发事件推进 DispatchJobTask/设备释放, logId={}",
                    systemTaskLog.getTaskStatus(), logId);
            publishTerminalEvent(systemTask, systemTaskLog, mappedState);
            return false;
        }

        String rpaJobId = systemTaskLog.getRpaJobId();
        // RPA 已注册兜底却没有 jobId：说明任务没有被正常受理，直接判失败并通知
        if (cn.hutool.core.util.StrUtil.isBlank(rpaJobId)) {
            log.warn("超时兜底: 任务无 rpaJobId, 判定 RPA 未受理, 强制 FAILED, logId={}", logId);
            publishTerminalEvent(systemTask, systemTaskLog, RunProcessVo.State.FAILED);
            return false;
        }
        String state = queryRpaState(rpaJobId, logId);

        // 终态 → 直接推进
        if (state != null && isFinalRpaState(state)) {
            log.info("超时兜底: 探测到 RPA 终态, logId={}, rpaJobId={}, state={}", logId, rpaJobId, state);
            publishTerminalEvent(systemTask, systemTaskLog, state);
            return false;
        }

        // 中间态（RUNNING/WAITING/null/异常）→ 计数 +1
        Long probeCount = redisTemplate.opsForHash().increment(
                RedisKeyUtils.TASK_TIMEOUT_GUARD_PROBE, logId, 1L);
        redisTemplate.expire(RedisKeyUtils.TASK_TIMEOUT_GUARD_PROBE,
                PROBE_COUNT_TTL_HOURS, TimeUnit.HOURS);

        if (probeCount != null && probeCount >= MAX_PROBE_COUNT) {
            log.warn("超时兜底: 已连续探测 {} 次(≈{}h)仍无终态, 强制标 FAILED, logId={}, rpaJobId={}, lastRpaState={}",
                    probeCount,
                    TimeUnit.MILLISECONDS.toHours(PROBE_INTERVAL_MS) * MAX_PROBE_COUNT,
                    logId, rpaJobId, state);
            publishTerminalEvent(systemTask, systemTaskLog, RunProcessVo.State.FAILED);
            return false;
        }

        // 续期一个探测周期
        long nextProbeAt = System.currentTimeMillis() + PROBE_INTERVAL_MS;
        redisTemplate.opsForZSet().add(RedisKeyUtils.TASK_TIMEOUT_GUARD, logId, nextProbeAt);
        log.info("超时兜底: RPA 仍为中间态({}), 续期等待, logId={}, rpaJobId={}, 探测次数={}/{}, 下次探测={}",
                state, logId, rpaJobId, probeCount, MAX_PROBE_COUNT, nextProbeAt);
        return true;
    }

    /**
     * 查询 RPA 主任务状态；任何异常（含 RPA 不可达）返回 null，按中间态处理（续期再等），
     * 避免网络抖动误判 FAIL 导致设备被释放后与 RPA 端仍在执行的任务冲突。
     */
    private String queryRpaState(String rpaJobId, String logId) {
        try {
            JobResultBody body = new JobResultBody();
            body.setExecute_type(JobResultBody.ExecuteType.SYNC.getValue());
            body.setJob_id(rpaJobId);
            JobResultVo<?> result = rpaClient.getJobResult(body);
            String state = result != null ? result.getState() : null;
            log.info("超时兜底: 查询 RPA 状态, logId={}, rpaJobId={}, state={}", logId, rpaJobId, state);
            return state;
        } catch (Exception e) {
            log.warn("超时兜底: 查询 RPA 异常, 按中间态续期等待, logId={}, rpaJobId={}", logId, rpaJobId, e);
            return null;
        }
    }

    /**
     * 发布终态事件，复用 SyncTaskStatusListen 完整终态链路（DispatchJobTask 推进、设备释放、通知）。
     * <p>
     * 通知 userId 取 systemTaskLog.creatorId（任务创建人），否则终态通知因 userId=null 被跳过。
     */
    private void publishTerminalEvent(SystemTask systemTask, SystemTaskLog systemTaskLog, String state) {
        applicationDelayEventPublisher.publishEvent(
                new LoopTaskStatusEvent(
                        new TaskStatusEventSource(systemTask, systemTaskLog,
                                parseCreatorId(systemTaskLog.getCreatorId()), null, state)));
    }

    /**
     * 把 SystemTaskLog.creatorId（String，MyBatis-Plus INSERT 自动填充）安全转换为 Long，
     * 作为任务终态通知的目标 userId。creatorId 为空或非数字时返回 null（通知链路会兜底跳过）。
     */
    private static Long parseCreatorId(String creatorId) {
        if (cn.hutool.core.util.StrUtil.isBlank(creatorId)) {
            return null;
        }
        try {
            return Long.valueOf(creatorId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** RPA state 是否为终态。 */
    private boolean isFinalRpaState(String state) {
        return RunProcessVo.State.SUCCESSFUL.equals(state)
                || RunProcessVo.State.FAILED.equals(state)
                || RunProcessVo.State.CANCELED.equals(state)
                || RunProcessVo.State.TIMEOUT.equals(state);
    }

    /**
     * DB 任务状态 → RPA state 映射（用于 SystemTaskLog 已直接落终态后的事件补发）。
     */
    private String mapDbStatusToRpaState(TaskStatusEnum status) {
        if (status == null) {
            return null;
        }
        switch (status) {
            case SUCCESS:
                return RunProcessVo.State.SUCCESSFUL;
            case FAIL:
                return RunProcessVo.State.FAILED;
            case CANCEL:
                return RunProcessVo.State.CANCELED;
            case TIMEOUT:
                return RunProcessVo.State.TIMEOUT;
            default:
                return null;
        }
    }

    private boolean isTerminalStatus(TaskStatusEnum status) {
        return status == TaskStatusEnum.SUCCESS
                || status == TaskStatusEnum.FAIL
                || status == TaskStatusEnum.CANCEL
                || status == TaskStatusEnum.TIMEOUT;
    }
}
