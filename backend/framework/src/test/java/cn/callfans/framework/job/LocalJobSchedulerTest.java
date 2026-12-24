package cn.callfans.framework.job;

import cn.callfans.framework.job.local.LocalJobProperties;
import cn.callfans.framework.job.local.LocalJobScheduler;
import com.xxl.job.core.handler.annotation.XxlJob;
import com.xxl.job.core.context.XxlJobHelper;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LocalJobSchedulerTest {
    static final List<String> params = new CopyOnWriteArrayList<>();
    static final AtomicInteger slowRuns = new AtomicInteger();
    static final AtomicInteger staticRuns = new AtomicInteger();

    public static class Handlers {
        @XxlJob("echo") public void echo() { params.add(String.valueOf(XxlJobHelper.getJobParam())); }
        @XxlJob("boom") public void boom() { throw new IllegalStateException("预期内的失败"); }
        @XxlJob("slow") public void slow() throws Exception { slowRuns.incrementAndGet(); Thread.sleep(2500); }
        @XxlJob("tick") public void tick() { staticRuns.incrementAndGet(); }
    }

    @Configuration
    static class Cfg {
        static Path db;
        @Bean DataSource ds() { return new DriverManagerDataSource("jdbc:sqlite:" + db); }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean Handlers handlers() { return new Handlers(); }
        @Bean LocalJobProperties props() {
            LocalJobProperties p = new LocalJobProperties();
            LocalJobProperties.StaticJob s = new LocalJobProperties.StaticJob(); s.setHandler("tick"); s.setCron("* * * * * ?");
            LocalJobProperties.StaticJob off = new LocalJobProperties.StaticJob(); off.setHandler("echo"); off.setCron("* * * * * ?"); off.setEnabled(false);
            p.setStaticJobs(List.of(s, off));
            return p;
        }
        @Bean LocalJobScheduler sched(org.springframework.context.ApplicationContext c, JdbcTemplate j, LocalJobProperties p) { return new LocalJobScheduler(c, j, p); }
    }

    static AnnotationConfigApplicationContext start(Path db) {
        Cfg.db = db;
        AnnotationConfigApplicationContext c = new AnnotationConfigApplicationContext();
        c.register(Cfg.class);
        c.refresh();
        return c;
    }

    static void createTable(Path db) throws Exception {
        try (var con = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db); var st = con.createStatement()) {
            st.execute(Files.readString(Path.of("src/main/resources/db/sqlite/V5__lite_job.sql").toAbsolutePath()).split("-- @@")[0]);
        }
    }

    @Test void lifecycleAndRestore(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path db = dir.resolve("t.sqlite"); createTable(db);
        int id;
        try (var c = start(db)) {
            LocalJobScheduler s = c.getBean(LocalJobScheduler.class);
            assertTrue(s.handlerNames().containsAll(List.of("echo", "boom", "slow", "tick")));
            id = s.add("echo", "p1", "* * * * * ?", "demo");
            assertTrue(id > 0);
            Thread.sleep(1500);
            assertTrue(params.isEmpty(), "add 之后任务应是停止状态");
            s.start(id);
            Thread.sleep(2500);
            assertTrue(params.size() >= 2 && params.stream().allMatch("p1"::equals), params.toString());
            assertTrue(staticRuns.get() >= 3, "静态任务应在跑：" + staticRuns);
            s.update(id, null, "p2", null, null);                 // 只改参数，运行中的任务自动重新调度
            params.clear(); Thread.sleep(2200);
            assertTrue(params.contains("p2"), params.toString());
            s.stop(id);
            Thread.sleep(1200); params.clear(); Thread.sleep(2200);
            assertTrue(params.isEmpty(), "stop 之后不应再触发");
            s.start(id);                                          // 留着运行状态，测重启恢复
            assertThrows(IllegalArgumentException.class, () -> s.add("nope", null, "* * * * * ?", "x"));
            assertThrows(IllegalArgumentException.class, () -> s.add("echo", null, "not a cron", "x"));
            assertThrows(IllegalArgumentException.class, () -> s.start(99999));
        }
        params.clear();
        try (var c = start(db)) {                                 // 模拟应用重启
            Thread.sleep(2500);
            assertFalse(params.isEmpty(), "重启后应恢复 trigger_status=1 的任务");
            LocalJobScheduler s = c.getBean(LocalJobScheduler.class);
            s.remove(id);
            Thread.sleep(1200); params.clear(); Thread.sleep(2200);
            assertTrue(params.isEmpty());
            assertEquals(0, c.getBean(JdbcTemplate.class).queryForObject("SELECT count(*) FROM lite_job", Integer.class));
            int next = s.add("echo", null, "* * * * * ?", "after-remove");
            assertTrue(next > id, "自增 id 不能复用，否则业务表里的旧 job_id 会指到新任务：" + id + " -> " + next);
        }
    }

    @Test void failingHandlerDoesNotKillSchedulerAndSlowIsNotOverlapped(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path db = dir.resolve("t2.sqlite"); createTable(db);
        slowRuns.set(0);
        try (var c = start(db)) {
            LocalJobScheduler s = c.getBean(LocalJobScheduler.class);
            int boom = s.add("boom", null, "* * * * * ?", "boom"); s.start(boom);
            int slow = s.add("slow", null, "* * * * * ?", "slow"); s.start(slow);
            int before = staticRuns.get();
            Thread.sleep(3000);
            assertTrue(staticRuns.get() > before, "boom 抛异常不应影响其它任务");
            assertEquals(1, slowRuns.get(), "slow 每次要 2.5 秒，3 秒内只能跑 1 次（不重叠）");
            String res = c.getBean(JdbcTemplate.class).queryForObject("SELECT last_result FROM lite_job WHERE id=?", String.class, boom);
            assertTrue(res.startsWith("error"), res);
        }
    }

    @Test void acceptsQuartzFullWeekdayAndNormalizesWeeklyCron(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        assertEquals("0 0 0 ? * MON", LocalJobScheduler.normalizeCron("0 0 0 ? * MONDAY"));
        assertEquals("0 0 12 * * TUE", LocalJobScheduler.normalizeCron("0 0 12 * * tuesday"));
        assertEquals("0 0 0 ? * SUN", LocalJobScheduler.normalizeCron("0 0 0 ? * SUNDAY *"));
        Path db = dir.resolve("t3.sqlite"); createTable(db);
        try (var c = start(db)) {
            LocalJobScheduler s = c.getBean(LocalJobScheduler.class);
            int id = s.add("echo", null, "0 0 0 ? * MONDAY", "weekly");
            String stored = c.getBean(JdbcTemplate.class).queryForObject("SELECT cron FROM lite_job WHERE id=?", String.class, id);
            assertEquals("0 0 0 ? * MON", stored);
            assertDoesNotThrow(() -> s.start(id));
            s.stop(id);
            s.remove(id);
        }
        var monday = java.time.LocalDateTime.of(2026, 12, 28, 0, 0, 0); // 2026-12-28 是周一
        assertEquals("0 0 0 ? * MON", cn.callfans.commons.utils.CronUtils.toCronExpression(monday, cn.callfans.commons.utils.CronUtils.TimeCycle.WEEK));
    }
}
