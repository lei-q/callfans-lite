package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.server.impl.task.TaskTimeoutGuardService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 任务超时兜底探测 Job（方案 D）。
 * <p>
 * 每分钟扫描 Redis ZSet {@code task:timeout:guard} 中 score ≤ now 的任务，
 * 交给 {@link TaskTimeoutGuardService#scanExpired} 探测处理：
 * <ul>
 *   <li>查 RPA 确认真实状态 → 已终态则发布终态事件，移除探测项</li>
 *   <li>仍 RUNNING/WAITING 或 RPA 不可达 → 续期一个探测周期（20min），计数 +1</li>
 *   <li>连续探测 15 次（≈5h）仍无终态 → 强制标 FAILED + 发布事件</li>
 * </ul>
 * <p>
 * 单线程即可（探测 + 发布事件，非长耗时操作）。
 *
 * @author lay
 * @since 2026-09-12 方案 D
 */
@Slf4j
@Configuration
@EnableScheduling
public class TimeoutGuardJob {

    @Resource
    private TaskTimeoutGuardService taskTimeoutGuardService;

    /** 防止 ApplicationReadyEvent 在多实例下重复触发（@Scheduled 已天然单线程） */
    private final AtomicBoolean started = new AtomicBoolean(false);

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (started.compareAndSet(false, true)) {
            log.info("TimeoutGuardJob 已就绪, 每分钟扫描超时兜底队列");
            // 启动时先做冷启动重建，再立即扫描：
            // 1. rebuild：Redis 数据丢失（Redis 重启/未持久化）后，从 DB 中间态任务补建探测项
            // 2. scan：处理 Redis 存活时重启期间已到期的任务 + 刚补建（score≈now 错峰）的任务
            try {
                int rebuilt = taskTimeoutGuardService.rebuildGuardFromDb();
                int processed = taskTimeoutGuardService.scanExpired();
                if (rebuilt > 0 || processed > 0) {
                    log.info("TimeoutGuardJob 启动处理完成, 冷启动重建数={}, 到期处理数={}", rebuilt, processed);
                }
            } catch (Exception e) {
                log.error("TimeoutGuardJob 启动重建/扫描异常", e);
            }
        }
    }

    /**
     * 每 60 秒扫描一次超时兜底队列。
     * <p>
     * fixedDelay：上次执行结束后等 60s 再跑，避免并发。
     */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 60_000L)
    public void scanExpiredTasks() {
        try {
            taskTimeoutGuardService.scanExpired();
        } catch (Exception e) {
            log.error("TimeoutGuardJob 定时扫描异常", e);
        }
    }
}
