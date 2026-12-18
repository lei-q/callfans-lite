package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteScriptRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 归属节点侧的任务代执行接口（集群对端调用，X-Cluster-Token 鉴权）：
 * 共用本地 {@link LiteScriptRunner}（本机 adb/Appium/脚本目录/日志/设备互斥），并返回与 /rpa-local 同形的响应。
 */
@RestController
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteClusterRpaController {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterRpaController.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    private record CachedJob(String jobId, long at) { }

    private final LiteClusterPeerService peers;
    private final LiteScriptRunner runner;
    private final Map<String, CachedJob> idempotency = new ConcurrentHashMap<>();
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterDeviceService devices;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterAuditService audit;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.gy.oss.OssUtil oss;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.LiteRecordingSettings recordingSettings;

    public LiteClusterRpaController(LiteClusterPeerService peers, LiteScriptRunner runner) {
        this.peers = peers;
        this.runner = runner;
    }

    private LiteClusterPeerService.Peer auth(String token) {
        try { return peers.authenticate(token); } catch (Exception e) { return null; }
    }

    private static boolean operate(LiteClusterPeerService.Peer p) {
        return "operate".equalsIgnoreCase(p.permission());
    }

    private static ResponseEntity<Object> deny(int status, String msg) {
        return ResponseEntity.status(status).body(Map.of("code", status, "msg", msg));
    }

    private static Map<String, Object> taskView(LiteScriptRunner.Job j, LiteScriptRunner.Task t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.id);
        m.put("job", j.id);
        m.put("job_name", j.name);
        m.put("start_time", t.startTime == 0 ? null : t.startTime / 1000);
        m.put("finish_time", t.finishTime == 0 ? null : t.finishTime / 1000);
        m.put("phone", t.device);
        String[] hp = t.device.split(":");
        m.put("phone_ip", hp[0]);
        m.put("phone_port", hp.length > 1 && hp[1].matches("\\d{1,5}") ? Integer.parseInt(hp[1]) : 0);
        m.put("state", "Timeout".equals(t.state) ? "Failed" : t.state);
        m.put("create_time", j.createTime / 1000);
        m.put("remark", t.remark);
        return m;
    }

    @PostMapping("/team/cluster/rpa/jobs/run")
    public ResponseEntity<Object> run(@RequestBody(required = false) JsonNode body,
                                      @RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                      @RequestHeader(value = "X-Cluster-Job-Key", required = false) String jobKey) {
        LiteClusterPeerService.Peer peer = auth(token);
        if (peer == null) return deny(401, "节点身份无效");
        if (!operate(peer)) return deny(403, "该节点是只读权限，不能下发任务");
        Map<String, Object> out = new LinkedHashMap<>();
        if (jobKey != null && !jobKey.isBlank()) {
            CachedJob c = idempotency.get(jobKey);
            if (c != null && System.currentTimeMillis() - c.at() < 10 * 60_000L) {
                out.put("success", true);
                out.put("job_id", c.jobId());
                out.put("msg", "");
                return ResponseEntity.ok(out);
            }
        }
        try {
            List<String> phones = new ArrayList<>();
            if (body != null && body.has("phones_run")) body.get("phones_run").forEach(n -> phones.add(n.asText()));
            if (devices != null) {
                for (String ph : phones) {
                    if (devices.hasRealDeviceRow(ph) && !devices.isShared(ph)) {
                        out.put("success", false);
                        out.put("msg", "设备 " + ph + " 未开启集群共享");
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：未共享");
                        return ResponseEntity.ok(out);
                    }
                }
            }
            List<String[]> vars = new ArrayList<>();
            if (body != null && body.has("variables")) {
                for (JsonNode v : body.get("variables")) {
                    vars.add(new String[]{LiteScriptRunner.text(v, "name"), LiteScriptRunner.text(v, "value")});
                }
            }
            String originName = LiteScriptRunner.text(body, "clusterOriginName");
            String notice = null;
            if (originName != null && !originName.isBlank()) {
                String selfName = peers.identity() == null ? "本机" : peers.identity().name();
                notice = "集群任务：由节点「" + originName + "」发起，在设备归属节点「" + selfName
                        + "」执行；脚本内请勿依赖本节点的账号/任务数据回调（B 路径限制）";
            }
            var job = runner.run(LiteScriptRunner.text(body, "job_name"), LiteScriptRunner.text(body, "process_id"), phones, vars, notice);
            if (jobKey != null && !jobKey.isBlank()) {
                if (idempotency.size() > 1000) idempotency.entrySet().removeIf(e -> System.currentTimeMillis() - e.getValue().at() > 10 * 60_000L);
                idempotency.put(jobKey, new CachedJob(job.id, System.currentTimeMillis()));
            }
            out.put("success", true);
            out.put("job_id", job.id);
            out.put("data", Map.of("job_id", job.id));
            out.put("msg", "");
            if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "OK job=" + job.id);
        } catch (IllegalArgumentException e) {
            out.put("success", false);
            out.put("msg", e.getMessage());
            if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name"), "失败：" + e.getMessage());
        } catch (Exception e) {
            log.warn("节点 {} 代执行任务失败：{}", peer.name(), e.toString());
            out.put("success", false);
            out.put("msg", "任务启动失败：" + e.getClass().getSimpleName());
            if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name"), "失败：" + e.getClass().getSimpleName());
        }
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/rpa/jobs/tasks")
    public ResponseEntity<Object> tasks(@RequestParam String job,
                                        @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        var j = runner.job(job);
        List<Object> rs = new ArrayList<>();
        if (j != null) j.tasks.forEach(t -> rs.add(taskView(j, t)));
        return ResponseEntity.ok(Map.of("results", rs));
    }

    @GetMapping("/team/cluster/rpa/jobs/by-name")
    public ResponseEntity<Object> byName(@RequestParam String name,
                                         @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        List<Object> rs = new ArrayList<>();
        runner.jobByName(name).ifPresent(j -> j.tasks.forEach(t -> rs.add(taskView(j, t))));
        return ResponseEntity.ok(Map.of("results", rs));
    }

    @PostMapping("/team/cluster/rpa/jobs/state")
    public ResponseEntity<Object> state(@RequestBody(required = false) JsonNode body,
                                        @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        String jobId = LiteScriptRunner.text(body, "job_id");
        var j = runner.job(jobId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("job_id", j == null ? "" : j.id);
        out.put("state", j == null ? "Failed" : j.state());
        out.put("msg", j == null ? "作业不存在" : j.tasks.isEmpty() ? "" : j.tasks.get(0).remark);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/rpa/link")
    public ResponseEntity<Object> link(@RequestParam("job_id") String jobId,
                                       @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        var j = runner.job(jobId);
        Map<String, Object> out = new LinkedHashMap<>();
        String lk = runner.link(jobId);
        out.put("job_id", jobId);
        out.put("state", j == null ? "Failed" : j.state());
        out.put("data", lk == null ? "" : lk);
        out.put("msg", lk == null ? "" : lk);
        return ResponseEntity.ok(out);
    }

    @PostMapping("/team/cluster/rpa/jobs/stop")
    public ResponseEntity<Object> stop(@RequestBody(required = false) JsonNode body,
                                       @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer peer = auth(token);
        if (peer == null) return deny(401, "节点身份无效");
        if (!operate(peer)) return deny(403, "该节点是只读权限，不能停止任务");
        String id = LiteScriptRunner.text(body, "job_id");
        boolean ok = id != null && runner.cancel(id);
        if (audit != null) audit.recordPeer(peer, "rpa.stop", String.valueOf(id), ok ? "OK" : "作业不存在");
        return ResponseEntity.ok(Map.of("success", ok, "job_id", id == null ? "" : id, "msg", ok ? "" : "作业不存在"));
    }

    @GetMapping("/team/cluster/rpa/logs")
    public ResponseEntity<Object> logs(@RequestParam("task_id") String taskId,
                                       @RequestParam(value = "offset", defaultValue = "0") long offset,
                                       @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        var c = runner.readLog(taskId, offset);
        Map<String, Object> m = new LinkedHashMap<>();
        if (c == null) { m.put("log", ""); m.put("offset", offset); m.put("finished", true); m.put("found", false); }
        else { m.put("log", c.text()); m.put("offset", c.offset()); m.put("finished", c.finished()); m.put("found", true); }
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.put("code", 200);
        out.put("data", m);
        return ResponseEntity.ok(out);
    }

    // ------------------------------------------------------------------ 跨节点任务录屏（列表 + 流式读取）

    @GetMapping("/team/cluster/rpa/recordings")
    public ResponseEntity<Object> recordings(@RequestParam("rpa_task_id") String rpaTaskId,
                                             @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return deny(401, "节点身份无效");
        List<Map<String, Object>> items = new ArrayList<>();
        if (jdbc != null && rpaTaskId != null && !rpaTaskId.isBlank()) {
            int retention = 7;
            try { if (recordingSettings != null) retention = recordingSettings.get().retentionDays; } catch (Exception ignored) { }
            final int retentionDays = retention;
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            try {
                jdbc.query("SELECT id, rpa_task_id, device, part_no, object_name, bytes, create_time FROM lite_task_recording WHERE rpa_task_id = ? ORDER BY create_time, device, part_no",
                        rs -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            String createTime = rs.getString("create_time");
                            String expireAt = null;
                            try { expireAt = java.time.LocalDateTime.parse(createTime, fmt).plusDays(retentionDays).format(fmt); } catch (Exception ignored) { }
                            m.put("id", rs.getString("id"));
                            m.put("rpaTaskId", rs.getString("rpa_task_id"));
                            m.put("device", rs.getString("device"));
                            m.put("partNo", rs.getInt("part_no"));
                            m.put("bytes", rs.getLong("bytes"));
                            m.put("createTime", createTime);
                            m.put("expireAt", expireAt);
                            m.put("objectName", rs.getString("object_name"));
                            items.add(m);
                        }, rpaTaskId);
            } catch (Exception e) { log.debug("查询远端录屏列表失败：{}", e.toString()); }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("items", items);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/rpa/recording-file")
    public void recordingFile(@RequestParam("object") String object,
                              @RequestHeader(value = "X-Cluster-Token", required = false) String token,
                              @RequestHeader(value = "Range", required = false) String range,
                              jakarta.servlet.http.HttpServletResponse resp) throws java.io.IOException {
        LiteClusterPeerService.Peer peer = auth(token);
        if (peer == null) { resp.setStatus(401); return; }
        if (object == null || !object.matches("[0-9a-fA-F-]{36}-\\d{1,4}/part-\\d{1,3}\\.mp4")) { resp.setStatus(400); return; }
        if (oss == null || oss.isMinio()) { resp.setStatus(404); return; }
        try {
            if (!oss.isObjectExist("task-recordings", object)) { resp.setStatus(404); return; }
            java.nio.file.Path file = oss.resolve("task-recordings", object);
            long total = java.nio.file.Files.size(file);
            resp.setContentType("video/mp4");
            resp.setHeader("Accept-Ranges", "bytes");
            if (range != null && range.startsWith("bytes=")) {
                long start = -1, end = -1;
                try {
                    String[] parts = range.substring("bytes=".length()).split("-", -1);
                    start = Long.parseLong(parts[0].trim());
                    end = parts.length > 1 && !parts[1].isBlank() ? Long.parseLong(parts[1].trim()) : total - 1;
                } catch (NumberFormatException ignored) { }
                if (start < 0 || start >= total || end < start) {
                    resp.setStatus(416);
                    resp.setHeader("Content-Range", "bytes */" + total);
                    return;
                }
                if (end > total - 1) end = total - 1;
                long len = Math.min(8L * 1024 * 1024, end - start + 1);
                resp.setStatus(206);
                resp.setHeader("Content-Range", "bytes " + start + "-" + (start + len - 1) + "/" + total);
                resp.setContentLengthLong(len);
                try (java.io.InputStream in = oss.getObject("task-recordings", object, start, len)) {
                    in.transferTo(resp.getOutputStream());
                }
                return;
            }
            resp.setContentLengthLong(total);
            try (java.io.InputStream in = oss.getObject("task-recordings", object)) { in.transferTo(resp.getOutputStream()); }
        } catch (Exception e) {
            log.debug("读取录屏文件失败：{}", e.toString());
            if (!resp.isCommitted()) resp.setStatus(404);
        }
    }
}
