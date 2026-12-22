package cn.callfans.admin.lite.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * AI 异常处理记录自动清理：保留 7 天，每周一凌晨 03:30 删除超过 7 天的记录。
 * 应用启动时也补跑一次（避免长期关机错过周清理）。
 */
@Component
public class AiIncidentRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(AiIncidentRetentionJob.class);
    public static final int RETENTION_DAYS = 7;

    private final JdbcTemplate jdbc;

    public AiIncidentRetentionJob(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 每周一 03:30 清理超过 7 天的 AI 异常处理记录。 */
    @Scheduled(cron = "0 30 3 ? * MON")
    public void weeklyCleanup() {
        cleanupOlderThan(RETENTION_DAYS);
    }

    /** 启动完成后补跑一次（只删除超过 7 天的旧记录，不影响最近记录）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanupOnStartup() {
        try { cleanupOlderThan(RETENTION_DAYS); }
        catch (Exception e) { log.debug("启动时清理 AI 异常处理记录失败：{}", e.getClass().getSimpleName()); }
    }

    /** 删除 create_time 早于 N 天前的记录，返回删除条数。 */
    public int cleanupOlderThan(int days) {
        int d = Math.max(1, days);
        int removed = jdbc.update("DELETE FROM ai_incident WHERE create_time < datetime('now', 'localtime', ?)", "-" + d + " day");
        if (removed > 0) log.info("已清理 {} 条超过 {} 天的 AI 异常处理记录", removed, d);
        return removed;
    }
}
