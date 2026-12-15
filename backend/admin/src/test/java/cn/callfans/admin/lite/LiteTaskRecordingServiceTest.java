package cn.callfans.admin.lite;

import com.gy.oss.OssUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.sqlite.SQLiteDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务录屏：按任务查录像（关联子任务日志的 rpa_task_id、生成签名地址）与过期清理。
 * 真实的 adb 录制只能在真机/云机上验证，这里覆盖元数据与文件生命周期。
 */
class LiteTaskRecordingServiceTest {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private Path home;
    private JdbcTemplate jdbc;
    private LiteTaskRecordingService service;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        home = dir;
        SQLiteDataSource ds = new SQLiteDataSource();
        ds.setUrl("jdbc:sqlite:" + dir.resolve("rec.sqlite"));
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE social_system_task_log (id INTEGER PRIMARY KEY, system_task_id BIGINT, rpa_task_id VARCHAR(64), deleted INT DEFAULT 0)");
        jdbc.update("INSERT INTO social_system_task_log (id, system_task_id, rpa_task_id, deleted) VALUES (1, 9001, 'job-1', 0)");
        OssUtil oss = new OssUtil(home.toString());
        service = new LiteTaskRecordingService(null, oss, jdbc, home.toString(),
                new LiteRecordingSettings(home.toString(), true, 7, 2_000_000, 180, 40));
        service.init();
    }

    private void insert(String taskId, int part, String time) throws Exception {
        String object = taskId + "/part-" + part + ".mp4";
        Path file = home.resolve("storage").resolve("task-recordings").resolve(object);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "FAKE-MP4-" + part, StandardCharsets.UTF_8);
        jdbc.update("INSERT INTO lite_task_recording (id, rpa_task_id, device, part_no, object_name, bytes, create_time) VALUES (?,?,?,?,?,?,?)",
                taskId + "-" + part, taskId, "172.25.1.21:5555", part, object, Files.size(file), time);
    }

    @Test
    void listBySystemTaskJoinsLogAndSignsUrl() throws Exception {
        insert("job-1", 1, LocalDateTime.now().format(TS));
        insert("job-1", 2, LocalDateTime.now().format(TS));
        List<LiteTaskRecordingService.Item> items = service.listBySystemTask(9001);
        assertEquals(2, items.size());
        assertEquals(1, items.get(0).partNo());
        assertEquals("172.25.1.21:5555", items.get(0).device());
        assertNotNull(items.get(0).url());
        assertTrue(items.get(0).url().contains("/lite/storage/task-recordings/"));
    }

    @Test
    void listByUnknownTaskIsEmpty() {
        assertTrue(service.listBySystemTask(123456).isEmpty());
        assertTrue(service.listByRpaTask(null).isEmpty());
    }

    @Test
    void cleanupRemovesExpiredRowsAndFiles() throws Exception {
        String old = LocalDateTime.now().minusDays(30).format(TS);
        insert("job-1", 1, old);
        insert("job-1", 2, LocalDateTime.now().format(TS));
        service.cleanup();
        assertEquals(1, service.listBySystemTask(9001).size(), "只删过期的那条");
        assertFalse(Files.exists(home.resolve("storage").resolve("task-recordings").resolve("job-1/part-1.mp4")));
        assertTrue(Files.exists(home.resolve("storage").resolve("task-recordings").resolve("job-1/part-2.mp4")));
    }

    @Test
    void startIgnoresIllegalIds() {
        service.start("../etc/passwd", "172.25.1.21:5555");
        service.start("job-1", "../../serial");
        // 没有合法任务，停止也应无副作用
        service.stop("job-1");
    }

    /** 录制循环：启动 adb → 拉取 → 上传 → 落库；结束后能按任务查到。 */
    @Test
    void recordsSegmentThroughAdbAndListsIt() throws Exception {
        LiteAdbDeviceService adb = org.mockito.Mockito.mock(LiteAdbDeviceService.class);
        org.mockito.Mockito.when(adb.locateAdb()).thenReturn("/usr/bin/true");
        org.mockito.Mockito.when(adb.dedicatedPort()).thenReturn(15037);
        org.mockito.Mockito.when(adb.run(org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.any(String[].class))).thenAnswer(inv -> {
            // Mockito 会把可变参数摊平，getArguments() 里是 [timeout, dedicated, adb, -s, device, pull, remote, local]
            Object[] all = inv.getArguments();
            if (all.length >= 8 && "pull".equals(String.valueOf(all[5]))) {
                Files.writeString(Path.of(String.valueOf(all[7])), "FAKE-MP4", StandardCharsets.UTF_8);
            }
            return "";
        });
        OssUtil oss = new OssUtil(home.toString());
        LiteTaskRecordingService svc = new LiteTaskRecordingService(adb, oss, jdbc, home.toString(),
                new LiteRecordingSettings(home.toString(), true, 7, 1_000_000, 30, 5));
        svc.init();

        svc.start("job-1", "172.25.1.21:5555");
        List<LiteTaskRecordingService.Item> items = List.of();
        for (int i = 0; i < 50 && items.isEmpty(); i++) {
            Thread.sleep(100);
            items = svc.listByRpaTask("job-1");
        }
        svc.stop("job-1");

        assertFalse(items.isEmpty(), "录制完成后应能按任务查到录像");
        assertEquals(1, items.get(0).partNo());
        assertEquals("172.25.1.21:5555", items.get(0).device());
        assertNotNull(items.get(0).url());
        assertNotNull(items.get(0).startedAt(), "录制开始时间要落库（日志联动靠它）");
        assertNotNull(items.get(0).durationMs(), "录制时长要落库（日志联动靠它）");
    }
}
