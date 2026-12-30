package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteScriptRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
    /** 代执行任务映射：subJobId → 发起节点 + 发起节点的父 jobId（用于把脚本上传/回传代理回发起节点）。 */
    public record OriginTask(String nodeId, String parentJobId, long at) { }

    private final LiteClusterPeerService peers;
    private final LiteScriptRunner runner;
    private final Map<String, CachedJob> idempotency = new ConcurrentHashMap<>();
    private final Map<String, OriginTask> originTasks = new ConcurrentHashMap<>();
    @org.springframework.beans.factory.annotation.Value("${server.port:13200}")
    private int serverPort;
    private final HttpClient localHttp = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterNotify clusterNotify;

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
            List<String> execPhones = new ArrayList<>();
            List<String> localKeys = new ArrayList<>();
            if (devices != null) {
                for (String ph : phones) {
                    // 对端可能传 arm key、device_ip:5555 或设备 id：先解析成本机规范 key
                    String localKey = devices.resolveLocalKeyForPhone(ph);
                    if (localKey == null) {
                        out.put("success", false);
                        out.put("msg", "设备 " + ph + " 不在本节点或未开启集群共享");
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：设备不存在");
                        return ResponseEntity.ok(out);
                    }
                    if (!devices.peerCanAccess(peer.nodeId(), localKey)) {
                        out.put("success", false);
                        out.put("msg", "节点未被授权访问设备 " + ph);
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：未授权设备");
                        return ResponseEntity.ok(out);
                    }
                    if (!devices.isShared(localKey)) {
                        out.put("success", false);
                        out.put("msg", "设备 " + ph + " 未开启集群共享");
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：未共享");
                        return ResponseEntity.ok(out);
                    }
                    if (devices.isDeviceReadOnly(localKey)) {
                        out.put("success", false);
                        out.put("msg", "设备 " + ph + " 为只读共享，不能执行任务");
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：设备只读");
                        return ResponseEntity.ok(out);
                    }
                    if (devices.isBusy(localKey)) {
                        out.put("success", false);
                        out.put("msg", "设备 " + ph + " 正被本机任务或投屏占用，请稍后重试");
                        if (audit != null) audit.recordPeer(peer, "rpa.run", LiteScriptRunner.text(body, "job_name") + " " + phones, "拒绝：设备占用中");
                        return ResponseEntity.ok(out);
                    }
                    // ARM/盒机共享 key（arm-xxx）在归属节点翻译成实际执行地址（device_ip:port）；真机 key 原样使用
                    execPhones.add(devices.executionAddress(localKey));
                    localKeys.add(localKey);
                }
            } else {
                execPhones.addAll(phones);
            }
            List<String[]> vars = new ArrayList<>();
            if (body != null && body.has("variables")) {
                for (JsonNode v : body.get("variables")) {
                    vars.add(new String[]{LiteScriptRunner.text(v, "name"), LiteScriptRunner.text(v, "value")});
                }
            }
            // 发起节点没有归属节点的账号绑定：脚本缺少 accountId 时，按脚本所属应用 + 设备反查归属节点本机账号补齐
            injectOwnerAccountId(vars, localKeys, LiteScriptRunner.text(body, "process_id"));
            String originName = LiteScriptRunner.text(body, "clusterOriginName");
            String notice = null;
            if (originName != null && !originName.isBlank()) {
                String selfName = peers.identity() == null ? "本机" : peers.identity().name();
                notice = "集群任务：由节点「" + originName + "」发起，在设备归属节点「" + selfName
                        + "」执行；脚本内请勿依赖本节点的账号/任务数据回调（B 路径限制）";
            }
            var job = runner.run(LiteScriptRunner.text(body, "job_name"), LiteScriptRunner.text(body, "process_id"), execPhones, vars, notice);
            String parentJobId = body == null ? "" : body.path("clusterParentJobId").asText("").trim();
            if (!parentJobId.isEmpty()) {
                long now = System.currentTimeMillis();
                originTasks.entrySet().removeIf(e -> now - e.getValue().at() > 48L * 3600_000L);
                originTasks.put(job.id, new OriginTask(peer.nodeId(), parentJobId, now));
                startCompletionCallback(peer, job.id, parentJobId);
            }
            if (clusterNotify != null) clusterNotify.notify(cn.callfans.mobile.api.enums.NotifyScene.CLUSTER_DEVICE_USED,
                    "共享设备任务已开始",
                    "节点「" + peer.name() + "」正在使用设备 " + String.join("、", execPhones) + " 执行任务「" + LiteScriptRunner.text(body, "job_name") + "」",
                    Map.of("nodeId", peer.nodeId(), "nodeName", peer.name(), "jobId", job.id, "phones", execPhones));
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

    private void injectOwnerAccountId(List<String[]> vars, List<String> localKeys, String processId) {
        if (jdbc == null || devices == null || localKeys == null || localKeys.isEmpty()) return;
        boolean hasAccountId = vars.stream().anyMatch(v -> "accountId".equals(v[0]));
        if (hasAccountId || processId == null || processId.isBlank()) return;
        try {
            String norm = processId.replace("-", "").toLowerCase();
            List<String> apps = jdbc.query("SELECT application_management_id FROM social_app_form WHERE REPLACE(LOWER(script_id),'-','') = ? LIMIT 1",
                    (rs, i) -> rs.getString(1), norm);
            if (apps.isEmpty() || apps.get(0) == null) return;
            Long localId = devices.findLocalDeviceId(localKeys.get(0));
            if (localId == null) return;
            List<Long> accs = jdbc.query("SELECT id FROM social_account WHERE device_id = ? AND app_id = ? AND deleted = 0 ORDER BY id LIMIT 1",
                    (rs, i) -> rs.getLong(1), String.valueOf(localId), apps.get(0));
            if (!accs.isEmpty()) {
                vars.add(new String[]{"accountId", String.valueOf(accs.get(0))});
            }
        } catch (Exception e) {
            log.debug("集群任务自动补齐 accountId 失败（不阻断）：{}", e.toString());
        }
    }

    /** 集群代执行完成后，用调用方令牌回调发起节点，让发起节点上的任务/日志进入终态（成功或失败）。 */
    private void startCompletionCallback(LiteClusterPeerService.Peer peer, String subJobId, String parentJobId) {
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < 24 * 3600; i++) {
                    LiteScriptRunner.Job j = runner.job(subJobId);
                    if (j == null) return;
                    String state = j.state();
                    if (!"Running".equals(state) && !"Waiting".equals(state)) {
                        long endMs = j.tasks.stream().mapToLong(x -> x.finishTime).max().orElse(System.currentTimeMillis());
                        String callbackState = switch (state) {
                            case "Successful" -> "Successful";
                            case "Timeout" -> "Timeout";
                            case "Canceled" -> "Canceled";
                            default -> "Failed";
                        };
                        Map<String, Object> payload = new LinkedHashMap<>();
                        payload.put("rpaJobId", parentJobId);
                        payload.put("state", callbackState);
                        payload.put("endTime", endMs / 1000);
                        String json = JSON.writeValueAsString(payload);
                        for (int attempt = 0; attempt < 3; attempt++) {
                            LiteClusterPeerService.HttpResult r = peers.call(peer, "POST", "/team/cluster/rpa/callback", json, 6);
                            if (r.ok()) break;
                            try { Thread.sleep(1000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
                        }
                        return;
                    }
                    try { Thread.sleep(1000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); return; }
                }
            } catch (Exception e) {
                log.debug("集群任务完成回调失败（{} → {}）：{}", subJobId, parentJobId, e.toString());
            }
        }, "lite-cluster-job-callback");
        t.setDaemon(true);
        t.start();
    }

    /** 查找代执行任务对应的发起节点（兼容脚本传 jobId 或 jobId-1 任务号）。 */
    public OriginTask originTask(String jobId) {
        if (jobId == null || jobId.isBlank()) return null;
        OriginTask t = originTasks.get(jobId);
        if (t == null) {
            int i = jobId.lastIndexOf('-');
            if (i > 0 && jobId.substring(i + 1).matches("\\d{1,4}")) t = originTasks.get(jobId.substring(0, i));
        }
        if (t == null || System.currentTimeMillis() - t.at() > 48L * 3600_000L) return null;
        return t;
    }

    /**
     * 脚本在归属节点执行时，截图/文档/JSON 上传请求（路径带 jobId）如果属于集群任务，
     * 代理回发起节点的同名接口（路径里的 jobId 换成发起节点的父 jobId），保证任务详情/上报落回发起节点。
     */
    public boolean proxyOriginUploadIfNeeded(String typePath, String jobId, HttpServletRequest req, HttpServletResponse resp) {
        OriginTask task = originTask(jobId);
        if (task == null) return false;
        LiteClusterPeerService.Peer owner = peers.byNodeId(task.nodeId());
        if (owner == null) {
            try { resp.sendError(502, "发起节点不存在，无法回传任务产物"); } catch (Exception ignored) { }
            return true;
        }
        try {
            String query = req.getQueryString();
            String target = owner.baseUrl() + "/team/cluster/rpa/origin/" + typePath + "/" + task.parentJobId()
                    + (query == null || query.isEmpty() ? "" : "?" + query);
            byte[] body = req.getInputStream().readAllBytes();
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(60))
                    .header("X-Cluster-Token", owner.tokenOut());
            String ct = req.getContentType();
            if (ct != null && !ct.isBlank()) b.header("Content-Type", ct);
            String accept = req.getHeader("Accept");
            if (accept != null && !accept.isBlank()) b.header("Accept", accept);
            b.method(req.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<InputStream> r = peers.client(owner.fingerprint()).send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            resp.setStatus(r.statusCode());
            r.headers().firstValue("Content-Type").ifPresent(resp::setContentType);
            try (InputStream in = r.body(); OutputStream out = resp.getOutputStream()) {
                in.transferTo(out);
                out.flush();
            }
        } catch (Exception e) {
            log.warn("回传任务产物到发起节点失败 {} {}：{}", typePath, jobId, e.toString());
            try { if (!resp.isCommitted()) resp.sendError(502, "回传任务产物到发起节点失败"); } catch (Exception ignored) { }
        }
        return true;
    }

    /** 发起节点侧：接收归属节点代理回来的脚本产物上传（upload / doc/upload / json/upload），回环转给本机同名接口。 */
    @RequestMapping("/team/cluster/rpa/origin/**")
    public void receiveOriginUpload(HttpServletRequest req, HttpServletResponse resp,
                                    @RequestHeader(value = "X-Cluster-Token", required = false) String token) throws IOException {
        LiteClusterPeerService.Peer peer = auth(token);
        if (peer == null) { resp.sendError(401, "节点身份无效"); return; }
        if (!LiteClusterPeerService.PERM_OPERATE.equalsIgnoreCase(peer.permission())) {
            resp.sendError(403, "该节点是只读权限，不能回传任务产物");
            return;
        }
        String uri = req.getRequestURI();
        String prefix = "/team/cluster/rpa/origin/";
        if (!uri.startsWith(prefix)) { resp.sendError(404); return; }
        String suffix = uri.substring(prefix.length());
        if (suffix.contains("..") || suffix.contains("\\") || suffix.contains("//")
                || !suffix.matches("(upload|doc/upload|json/upload)/[A-Za-z0-9-]{8,64}")) {
            resp.sendError(400, "路径不合法");
            return;
        }
        String query = req.getQueryString();
        String target = "http://127.0.0.1:" + serverPort + "/social/device/task/" + suffix
                + (query == null || query.isEmpty() ? "" : "?" + query);
        try {
            byte[] body = req.getInputStream().readAllBytes();
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(60));
            String ct = req.getContentType();
            if (ct != null && !ct.isBlank()) b.header("Content-Type", ct);
            String accept = req.getHeader("Accept");
            if (accept != null && !accept.isBlank()) b.header("Accept", accept);
            b.method(req.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<InputStream> r = localHttp.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            resp.setStatus(r.statusCode());
            r.headers().firstValue("Content-Type").ifPresent(resp::setContentType);
            try (InputStream in = r.body(); OutputStream out = resp.getOutputStream()) {
                in.transferTo(out);
                out.flush();
            }
        } catch (Exception e) {
            log.warn("发起节点接收代理任务产物失败 {}：{}", suffix, e.toString());
            if (!resp.isCommitted()) resp.sendError(502, "接收任务产物失败");
        }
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
