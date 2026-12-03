package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 事件任务关闭/清理的共享助手。
 *
 * <p>统一在暂停 / 终止 / 霸屏取消等多处重复出现的 RPA 任务取消、XXL-Job 停止、事件状态批量更新逻辑，
 * 避免同一段 {@code StopJobBody + rpaClient.cancelJob} / {@code callfansJobService.stop} 模式
 * 散落在 {@link DispatchCoreServiceImpl} 的多个方法中。
 *
 * <p>提供两类 API：
 * <ul>
 *   <li>{@link #cancelRpaJob} —— 同步取消单个 RPA 任务（单事件场景：stopEvent / TerminationEvent / cancelScreenDominance）</li>
 *   <li>{@link #stopXxlJobsThrottled} / {@link #cancelRpaJobsThrottled} —— 限流并行批量取消（项目级场景：
 *       shutdownJobsAndCancelRpaAsync / pauseProjectAsync）。信号量由调用方传入，以保留各自策略
 *       （终止共享一个信号量、暂停用两个独立信号量），均为 fire-and-forget + 单条超时。</li>
 * </ul>
 */
@Component
@Slf4j
public class EventTaskShutdownHelper {

    /** 批量更新事件状态的分页大小，与 DispatchCoreServiceImpl 保持一致 */
    private static final int BATCH_SIZE = 500;

    /** 单条 RPC（XXL-Job.stop / RpaClient.cancelJob）超时，与 DispatchCoreServiceImpl 保持一致 */
    private static final long TERMINATE_RPC_TIMEOUT_MS = 3_000L;

    /** permit 信号量上限，与 DispatchCoreServiceImpl#TERMINATE_RPC_PERMITS 保持一致 */
    private static final int PERMIT_UPPER_BOUND = 16;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource(name = "eventExecutionExecutor")
    private ThreadPoolTaskExecutor eventExecutionExecutor;

    /**
     * 同步取消单个 RPA 任务；rpaJobId 为空则跳过。
     *
     * @param task  待取消的任务
     * @param scene 调用场景，用于日志辨识（如 "事件暂停"/"事件终止"/"取消霸屏"）
     */
    public void cancelRpaJob(DispatchJobTask task, String scene) {
        if (task == null || StrUtil.isBlank(task.getRpaJobId())) {
            return;
        }
        try {
            StopJobBody body = new StopJobBody();
            body.setJob_id(task.getRpaJobId());
            rpaClient.cancelJob(body);
            log.info("{}取消RPA: eventId={}, deviceId={}, rpaJobId={}",
                    scene, task.getEventId(), task.getDeviceId(), task.getRpaJobId());
        } catch (Exception e) {
            log.error("{}取消RPA失败: eventId={}, rpaJobId={}",
                    scene, task.getEventId(), task.getRpaJobId(), e);
        }
    }

    /**
     * 批量更新事件状态（按 {@link #BATCH_SIZE} 分页，避免单条 SQL 过长）。
     *
     * @param events 待更新事件
     * @param status 目标状态（CANCELLED / PAUSED 等）
     * @param label  调用场景，用于日志辨识（如 "紧急终止"/"暂停"）
     */
    public void batchUpdateEventStatus(List<DispatchEvent> events, ProjectEventStatusEnum status, String label) {
        if (CollUtil.isEmpty(events)) {
            return;
        }
        for (int i = 0; i < events.size(); i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, events.size());
            List<DispatchEvent> chunk = events.subList(i, end);
            for (DispatchEvent e : chunk) {
                e.setEventStatus(status);
            }
            try {
                dispatchEventRepository.getService().updateBatchById(chunk);
            } catch (Exception ex) {
                log.warn("{}: 批量更新事件状态{}异常, range=[{},{})", label, status, i, end, ex);
            }
        }
    }

    /**
     * 限流并行停止一批事件的 XXL-Job 调度（fire-and-forget，单条带 {@value #TERMINATE_RPC_TIMEOUT_MS}ms 超时）。
     *
     * <p>信号量由调用方传入，以支持"共享"或"独立"策略：
     * 终止场景传同一个信号量（与 RPA 共享），暂停场景传独立信号量。
     *
     * @param events  待停止的事件（jobId 为空的自动跳过）
     * @param permits 限流信号量
     * @param projectId 项目ID，用于日志
     * @param scene    调用场景，用于日志辨识（如 "紧急终止"/"暂停"）
     * @return 已提交的 future 列表（fire-and-forget，调用方仅用于计数/日志，不应 join）
     */
    public List<CompletableFuture<Void>> stopXxlJobsThrottled(List<DispatchEvent> events, Semaphore permits,
                                                              String projectId, String scene) {
        if (CollUtil.isEmpty(events)) {
            return List.of();
        }
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (DispatchEvent e : events) {
            if (e.getJobId() == null) {
                continue;
            }
            futures.add(CompletableFuture.runAsync(() -> {
                if (!permits.tryAcquire()) {
                    log.warn("{}: stop XXL-Job permit获取失败, projectId={}, eventId={}", scene, projectId, e.getId());
                    return;
                }
                try {
                    CompletableFuture<?> call = CompletableFuture.runAsync(
                            () -> callfansJobService.stop(e.getJobId()), eventExecutionExecutor);
                    try {
                        call.get(TERMINATE_RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException te) {
                        log.warn("{}: stop XXL-Job超时, projectId={}, eventId={}", scene, projectId, e.getId());
                    }
                } catch (Exception ex) {
                    log.error("{}: stop XXL-Job失败, projectId={}, eventId={}", scene, projectId, e.getId(), ex);
                } finally {
                    permits.release();
                }
            }, eventExecutionExecutor));
        }
        return futures;
    }

    /**
     * 限流并行取消一批 RPA 任务（fire-and-forget，单条带 {@value #TERMINATE_RPC_TIMEOUT_MS}ms 超时）。
     *
     * <p>信号量由调用方传入，以支持"共享"或"独立"策略。
     *
     * @param tasks   待取消的任务（rpaJobId 为空的自动跳过）
     * @param permits 限流信号量
     * @param projectId 项目ID，用于日志
     * @param scene    调用场景，用于日志辨识（如 "紧急终止"/"暂停"）
     * @return 已提交的 future 列表（fire-and-forget，调用方仅用于计数/日志，不应 join）
     */
    public List<CompletableFuture<Void>> cancelRpaJobsThrottled(List<DispatchJobTask> tasks, Semaphore permits,
                                                                String projectId, String scene) {
        if (CollUtil.isEmpty(tasks)) {
            return List.of();
        }
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (DispatchJobTask t : tasks) {
            if (StrUtil.isBlank(t.getRpaJobId())) {
                continue;
            }
            futures.add(CompletableFuture.runAsync(() -> {
                if (!permits.tryAcquire()) {
                    log.warn("{}: cancel RPA permit获取失败, projectId={}, rpaJobId={}", scene, projectId, t.getRpaJobId());
                    return;
                }
                try {
                    StopJobBody body = new StopJobBody();
                    body.setJob_id(t.getRpaJobId());
                    CompletableFuture<?> call = CompletableFuture.runAsync(
                            () -> rpaClient.cancelJob(body), eventExecutionExecutor);
                    try {
                        call.get(TERMINATE_RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException te) {
                        log.warn("{}: cancel RPA超时, projectId={}, eventId={}, rpaJobId={}",
                                scene, projectId, t.getEventId(), t.getRpaJobId());
                    }
                } catch (Exception e) {
                    log.error("{}: cancel RPA失败, projectId={}, eventId={}, rpaJobId={}",
                            scene, projectId, t.getEventId(), t.getRpaJobId(), e);
                } finally {
                    permits.release();
                }
            }, eventExecutionExecutor));
        }
        return futures;
    }

    /**
     * 限流并行取消一批 rpaJobId（fire-and-forget，单条带 {@value #TERMINATE_RPC_TIMEOUT_MS}ms 超时）。
     * <p>
     * 与 {@link #cancelRpaJobsThrottled} 区别：本方法直接按 {@code rpaJobId} 字符串列表调用，
     * 不需要构造 {@link DispatchJobTask} 占位对象。用于项目级/事件级收尾链路：
     * SystemTask 取消 → 拿到 rpaJobId 集合 → 本方法批量 cancelJob。
     *
     * @param rpaJobIds 待取消的 RPA 任务 ID 列表（空白的自动跳过）
     * @param permits   限流信号量
     * @param projectId 项目ID，用于日志
     * @param scene     调用场景，用于日志辨识（如 "紧急终止"/"暂停"/"5步收尾"）
     * @return 已提交的 future 列表（fire-and-forget，调用方仅用于计数/日志，不应 join）
     */
    public List<CompletableFuture<Void>> cancelRpaJobsByIdsThrottled(List<String> rpaJobIds, Semaphore permits,
                                                                      String projectId, String scene) {
        if (CollUtil.isEmpty(rpaJobIds)) {
            return List.of();
        }
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String rpaJobId : rpaJobIds) {
            if (StrUtil.isBlank(rpaJobId)) {
                continue;
            }
            futures.add(CompletableFuture.runAsync(() -> {
                if (!permits.tryAcquire()) {
                    log.warn("{}: cancel RPA permit获取失败, projectId={}, rpaJobId={}", scene, projectId, rpaJobId);
                    return;
                }
                try {
                    StopJobBody body = new StopJobBody();
                    body.setJob_id(rpaJobId);
                    CompletableFuture<?> call = CompletableFuture.runAsync(
                            () -> rpaClient.cancelJob(body), eventExecutionExecutor);
                    try {
                        call.get(TERMINATE_RPC_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException te) {
                        log.warn("{}: cancel RPA超时, projectId={}, rpaJobId={}",
                                scene, projectId, rpaJobId);
                    }
                } catch (Exception e) {
                    log.error("{}: cancel RPA失败, projectId={}, rpaJobId={}",
                            scene, projectId, rpaJobId, e);
                } finally {
                    permits.release();
                }
            }, eventExecutionExecutor));
        }
        return futures;
    }

    /**
     * permit 信号量上限，用于调用方构造 Semaphore 时取上限。
     */
    public int getPermitUpperBound() {
        return PERMIT_UPPER_BOUND;
    }
}
