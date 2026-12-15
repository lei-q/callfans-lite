package cn.callfans.admin.lite;

import com.gy.oss.OssUtil;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * 任务执行自动录屏：脚本在设备上跑的时候，用 {@code adb shell screenrecord} 分段录制，结束后拉回本机、
 * 传到 Lite 本地存储（{@code task-recordings} 桶），任务管理里按任务查看（签名地址播放，见 {@link LiteStorageController}）。
 * <ul>
 *   <li>按任务（{@code rpaTaskId}，即 {@code 作业号-序号}）区分，同一任务多设备各录各的；</li>
 *   <li>screenrecord 单段最长 180 秒，超过时分段（默认最多 {@value #DEFAULT_MAX_PARTS} 段），结束任务时给设备发 SIGINT 收尾；</li>
 *   <li>设备不支持 screenrecord / 拉取失败时只记日志，不影响任务本身；</li>
 *   <li>元数据在 {@code lite_task_recording} 表（运行时按需建表，SQLite / MySQL 都可用），录像文件按保留天数定期清理。</li>
 * </ul>
 */
@Service
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteTaskRecordingService {
    private static final Log log = LogFactory.getLog(LiteTaskRecordingService.class);
    private static final Pattern SAFE_TASK = Pattern.compile("^[A-Za-z0-9_.:-]{1,80}$");
    private static final Pattern SAFE_DEVICE = Pattern.compile("^[A-Za-z0-9_.:@-]{1,128}$");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static final String BUCKET = "task-recordings";

    private final LiteAdbDeviceService adbService;
    private final OssUtil oss;
    private final JdbcTemplate jdbc;
    private final Path home;
    /** 录屏设置（高性能设置页可调，立即生效） */
    private final LiteRecordingSettings settings;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "lite-recording");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    public LiteTaskRecordingService(LiteAdbDeviceService adbService, OssUtil oss, JdbcTemplate jdbc,
                                    @Value("${callfans.home}") String home,
                                    LiteRecordingSettings settings) {
        this.adbService = adbService;
        this.oss = oss;
        this.jdbc = jdbc;
        this.home = Path.of(home);
        this.settings = settings;
    }

    @PostConstruct
    void init() {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS lite_task_recording ("
                    + "id VARCHAR(40) PRIMARY KEY,"
                    + "rpa_task_id VARCHAR(80) NOT NULL,"
                    + "device VARCHAR(128) NOT NULL,"
                    + "part_no INT NOT NULL,"
                    + "object_name VARCHAR(255) NOT NULL,"
                    + "bytes BIGINT NOT NULL,"
                    + "started_at VARCHAR(32),"
                    + "duration_ms BIGINT,"
                    + "create_time VARCHAR(32) NOT NULL)");
            // 老库补列（录屏与日志联动需要知道每段从什么时候开始录、录了多久）
            addColumnIfMissing("started_at", "VARCHAR(32)");
            addColumnIfMissing("duration_ms", "BIGINT");
        } catch (Exception e) {
            log.warn("创建录屏表失败（录屏功能不可用）：" + e.getMessage());
        }
    }

    private void addColumnIfMissing(String column, String type) {
        try {
            jdbc.execute("ALTER TABLE lite_task_recording ADD COLUMN " + column + " " + type);
        } catch (Exception ignored) {
            // 列已存在
        }
    }

    /** 一条录像（part）：url 是带签名的本机播放地址，expireAt 是按当前保留天数算出的清理时间。 */
    public record Item(String id, String rpaTaskId, String device, int partNo, long bytes, String createTime,
                       String startedAt, Long durationMs, String expireAt, String url) { }

    // ------------------------------------------------------------------ 录制

    /** 任务开始执行时调用（幂等：同一任务只录一次）。 */
    public void start(String rpaTaskId, String device) {
        if (!settings.get().enabled) return;
        if (rpaTaskId == null || !SAFE_TASK.matcher(rpaTaskId).matches()
                || device == null || !SAFE_DEVICE.matcher(device).matches()) return;
        sessions.computeIfAbsent(rpaTaskId, k -> new Session(rpaTaskId, device)).start();
    }

    /** 任务结束（成功/失败/取消/超时）时调用。 */
    public void stop(String rpaTaskId) {
        Session s = sessions.get(rpaTaskId);
        if (s != null) s.stop();
    }

    private final class Session {
        final String taskId;
        final String device;
        final boolean dedicated;
        volatile boolean stopping;
        volatile Process current;

        Session(String taskId, String device) {
            this.taskId = taskId;
            this.device = device;
            this.dedicated = device.contains(":");
        }

        void start() { pool.submit(this::run); }

        void stop() {
            stopping = true;
            Process p = current;
            if (p != null) {
                // 先让设备端收尾（SIGINT 才会写完 mp4 的 moov），再把 adb 客户端结束掉
                String adb = adbService.locateAdb();
                if (adb != null) adbService.run(5, dedicated, adb, "-s", device, "shell", "pkill", "-INT", "screenrecord");
                try { p.waitFor(8, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                if (p.isAlive()) p.destroyForcibly();
            }
        }

        void run() {
            Path dir = home.resolve("runtime/task-recordings").resolve(taskId);
            try {
                Files.createDirectories(dir);
                String adb = adbService.locateAdb();
                if (adb == null) { log.warn("录屏跳过（找不到 adb）：task=" + taskId); return; }
                // 开始录制时读一次设置（之后改了设置从下一个任务生效）
                LiteRecordingSettings.Config cfg = settings.get();
                for (int part = 1; part <= cfg.maxParts && !stopping; part++) {
                    String remote = "/sdcard/lite-rec-" + taskId + "-" + part + ".mp4";
                    List<String> cmd = List.of(adb, "-s", device, "shell", "screenrecord",
                            "--bit-rate", String.valueOf(cfg.bitrate), "--time-limit", String.valueOf(cfg.segmentSeconds), remote);
                    ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
                    if (dedicated) pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbService.dedicatedPort()));
                    // 这一段开始录的绝对时间：日志行 → 录屏进度就是靠它换算
                    LocalDateTime startedAt = LocalDateTime.now();
                    long startedMs = System.currentTimeMillis();
                    Process p;
                    try {
                        p = pb.start();
                    } catch (IOException e) {
                        log.info("录屏不可用（无法启动 adb）：task=" + taskId + "，" + e.getMessage());
                        return;
                    }
                    current = p;
                    String out;
                    try {
                        out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                        p.waitFor();
                    } finally {
                        current = null;
                    }
                    Path local = dir.resolve("part-" + part + ".mp4");
                    adbService.run(120, dedicated, adb, "-s", device, "pull", remote, local.toString());
                    adbService.run(10, dedicated, adb, "-s", device, "shell", "rm", "-f", remote);
                    long size;
                    try {
                        size = Files.isRegularFile(local) ? Files.size(local) : 0;
                    } catch (IOException e) {
                        size = 0;
                    }
                    if (size <= 0) {
                        if (part == 1) log.info("设备不支持录屏或拉取失败：task=" + taskId + "，"
                                + (out == null || out.isBlank() ? "无输出" : out.strip().replace('\n', ' ').substring(0, Math.min(160, out.strip().length()))));
                        return;
                    }
                    String object = taskId + "/part-" + part + ".mp4";
                    long durationMs = Math.max(0, System.currentTimeMillis() - startedMs);
                    try {
                        oss.uploadFile(BUCKET, object, local.toString());
                        insert(taskId, device, part, object, size, startedAt.format(TS), durationMs);
                        log.info("任务录屏已保存：task=" + taskId + " part=" + part + " size=" + (size / 1024) + "KB");
                    } catch (Exception e) {
                        log.warn("保存任务录屏失败：task=" + taskId + " part=" + part + "，" + e.getMessage());
                    } finally {
                        try { Files.deleteIfExists(local); } catch (IOException ignored) { }
                    }
                }
            } catch (Exception e) {
                log.warn("任务录屏异常：task=" + taskId + "，" + e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                sessions.remove(taskId);
                try (var walk = Files.walk(dir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) { } });
                } catch (IOException | RuntimeException ignored) { }
            }
        }
    }

    private void insert(String taskId, String device, int part, String object, long size, String startedAt, long durationMs) {
        jdbc.update("INSERT INTO lite_task_recording (id, rpa_task_id, device, part_no, object_name, bytes, started_at, duration_ms, create_time) VALUES (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(), taskId, device, part, object, size, startedAt, durationMs, LocalDateTime.now().format(TS));
    }

    // ------------------------------------------------------------------ 查询 / 清理

    /** 按任务（systemTaskId）查录像：关联子任务日志的 rpa_task_id，按设备、分段排序。 */
    public List<Item> listBySystemTask(long systemTaskId) {
        List<String> rpaIds = jdbc.queryForList(
                "SELECT DISTINCT rpa_task_id FROM social_system_task_log WHERE system_task_id=? AND deleted=0 AND rpa_task_id IS NOT NULL",
                String.class, systemTaskId);
        return listByRpaTaskIds(rpaIds);
    }

    public List<Item> listByRpaTask(String rpaTaskId) {
        return listByRpaTaskIds(rpaTaskId == null || rpaTaskId.isBlank() ? List.of() : List.of(rpaTaskId));
    }

    /** 任务 → 录像条数（只返回有录像的任务），用于任务列表的「有录屏」标记。 */
    public Map<Long, Integer> countBySystemTasks(Collection<Long> ids) {
        Map<Long, Integer> out = new LinkedHashMap<>();
        if (ids == null || ids.isEmpty()) return out;
        List<Object> args = new ArrayList<>(ids);
        String in = String.join(",", Collections.nCopies(ids.size(), "?"));
        try {
            jdbc.query("SELECT l.system_task_id AS sid, COUNT(*) AS c FROM social_system_task_log l"
                            + " JOIN lite_task_recording r ON r.rpa_task_id = l.rpa_task_id"
                            + " WHERE l.deleted=0 AND l.system_task_id IN (" + in + ") GROUP BY l.system_task_id",
                    rs -> { out.put(rs.getLong("sid"), rs.getInt("c")); }, args.toArray());
        } catch (Exception e) {
            log.warn("统计任务录屏失败：" + e.getMessage());
        }
        return out;
    }

    private List<Item> listByRpaTaskIds(Collection<String> rpaIds) {
        List<Item> out = new ArrayList<>();
        if (rpaIds == null || rpaIds.isEmpty()) return out;
        List<Object> args = new ArrayList<>(rpaIds);
        String in = String.join(",", Collections.nCopies(rpaIds.size(), "?"));
        try {
            jdbc.query("SELECT id, rpa_task_id, device, part_no, object_name, bytes, started_at, duration_ms, create_time FROM lite_task_recording"
                            + " WHERE rpa_task_id IN (" + in + ") ORDER BY create_time, device, part_no",
                    rs -> {
                        String object = rs.getString("object_name");
                        String url = null;
                        try {
                            url = oss.getPresignedObjectUrl(BUCKET, object, 3600);
                        } catch (Exception e) {
                            log.debug("生成录屏地址失败：" + e.getMessage());
                        }
                        String createTime = rs.getString("create_time");
                        String expireAt = null;
                        try {
                            expireAt = LocalDateTime.parse(createTime, TS).plusDays(settings.get().retentionDays).format(TS);
                        } catch (Exception ignored) { /* 时间格式不认识就不提示 */ }
                        long duration = rs.getLong("duration_ms");
                        Long durationMs = rs.wasNull() ? null : duration;
                        out.add(new Item(rs.getString("id"), rs.getString("rpa_task_id"), rs.getString("device"),
                                rs.getInt("part_no"), rs.getLong("bytes"), createTime, rs.getString("started_at"),
                                durationMs, expireAt, url));
                    }, args.toArray());
        } catch (Exception e) {
            log.warn("查询任务录屏失败：" + e.getMessage());
        }
        return out;
    }

    /**
     * 启动时先清一次：桌面应用不一定在凌晨 4:20 开着，只靠 cron 会一直清不到。
     * 清理自身有 try/catch，失败不影响启动。
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void cleanupOnStartup() {
        cleanup();
    }

    /** 每天清理过期录像（文件 + 记录）。 */
    @Scheduled(cron = "0 20 4 * * ?")
    public void cleanup() {
        int retentionDays = settings.get().retentionDays;
        String cutoff = LocalDateTime.now().minusDays(retentionDays).format(TS);
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, object_name FROM lite_task_recording WHERE create_time < ?", cutoff);
            for (Map<String, Object> row : rows) {
                try { oss.removeFile(BUCKET, String.valueOf(row.get("object_name"))); } catch (Exception ignored) { }
                jdbc.update("DELETE FROM lite_task_recording WHERE id=?", row.get("id"));
            }
            if (!rows.isEmpty()) log.info("已清理过期任务录屏 " + rows.size() + " 个（保留 " + retentionDays + " 天）");
        } catch (Exception e) {
            log.warn("清理过期录屏失败：" + e.getMessage());
        }
    }
}
