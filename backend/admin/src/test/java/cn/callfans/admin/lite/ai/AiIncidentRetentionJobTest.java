package cn.callfans.admin.lite.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AiIncidentRetentionJobTest {
    @Test
    void deletesRecordsOlderThanSevenDaysAndKeepsRecent(@TempDir Path dir) {
        DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:sqlite:" + dir.resolve("retention.sqlite"), "", "");
        ds.setDriverClassName("org.sqlite.JDBC");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE ai_incident (id INTEGER PRIMARY KEY AUTOINCREMENT, create_time TEXT NOT NULL)");
        jdbc.update("INSERT INTO ai_incident(create_time) VALUES (datetime('now','localtime','-8 day'))");
        jdbc.update("INSERT INTO ai_incident(create_time) VALUES (datetime('now','localtime','-7 day','-1 hour'))");
        jdbc.update("INSERT INTO ai_incident(create_time) VALUES (datetime('now','localtime','-3 day'))");
        jdbc.update("INSERT INTO ai_incident(create_time) VALUES (datetime('now','localtime'))");
        AiIncidentRetentionJob job = new AiIncidentRetentionJob(jdbc);
        int removed = job.cleanupOlderThan(AiIncidentRetentionJob.RETENTION_DAYS);
        assertEquals(2, removed);
        assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM ai_incident", Long.class));
        // 再次执行幂等
        assertEquals(0, job.cleanupOlderThan(7));
    }
}
