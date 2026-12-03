package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 更新 SQLite 的统计信息。新建/大批量导入后的索引没有统计信息时，查询优化器会选错索引
 * （数据中心的帖子、账号快照查询实测会慢 4～6 倍），所以启动时和之后每 6 小时跑一次 PRAGMA optimize
 * （只分析有必要的表，开销很小）。
 */
@Component
public class LiteDbOptimize implements ApplicationRunner {
    private static final Log log = LogFactory.getLog(LiteDbOptimize.class);
    private final JdbcTemplate jdbc;

    public LiteDbOptimize(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) { optimize(); }

    @Scheduled(fixedDelay = 6 * 3600_000L, initialDelay = 6 * 3600_000L)
    public void optimize() {
        try {
            long t = System.currentTimeMillis();
            jdbc.execute("PRAGMA optimize");
            log.info("PRAGMA optimize 完成，用时 " + (System.currentTimeMillis() - t) + " ms");
        } catch (Exception e) {
            log.warn("PRAGMA optimize 失败: " + e.getClass().getSimpleName());
        }
    }
}
