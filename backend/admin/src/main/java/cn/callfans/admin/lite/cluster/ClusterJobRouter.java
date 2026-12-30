package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteScriptRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * 跨节点任务路由（评审后版本）：
 * <ul>
 *   <li>多设备跨节点 job：D 生成逻辑父 job_id（UUID），按归属节点拆成子 job 并行下发；</li>
 *   <li>上游只看到父 job_id：tasks/state/by-name/link/stop 由 D 聚合各子 job；</li>
 *   <li>任一归属节点失败 → 原子失败并取消已启动的子 job；已启动子 job 映射保留供查询；</li>
 *   <li>日志/录屏/停止按子 job 前缀映射到归属节点；跨节点录屏流式代理、不落盘。</li>
 * </ul>
 */
@Service
public class ClusterJobRouter {
    private static final Logger log = LoggerFactory.getLogger(ClusterJobRouter.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();
    private static final long JOB_TTL_MS = 48L * 3600_000L;
    private static final long DISPATCH_TIMEOUT_MS = 12_000L;
    private static final String RECORDING_BUCKET = "task-recordings";

    public record JobRow(String jobId, String parentJobId, String jobName, String ownerNodeId, String ownerName, long createdAt) { }

    private record SubResult(JobRow row, boolean ok, String msg) { }

    private final JdbcTemplate jdbc;
    private final LiteClusterPeerService peers;
    private final LiteClusterRouteService routes;
    private final LiteClusterDeviceService devices;
    private LiteClusterIdentity identity;
    @Autowired(required = false)
    private ObjectProvider<LiteScriptRunner> runnerProvider;
    @Autowired(required = false)
    private ObjectProvider<com.gy.oss.OssUtil> ossProvider;
    private final ExecutorService dispatchPool = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "lite-cluster-job-dispatch"); t.setDaemon(true); return t;
    });

    public ClusterJobRouter(JdbcTemplate jdbc, LiteClusterPeerService peers, LiteClusterRouteService routes,
                            LiteClusterDeviceService devices) {
        this.jdbc = jdbc;
        this.peers = peers;
        this.routes = routes;
        this.devices = devices;
        this.identity = peers.identity();
    }

    private LiteScriptRunner runner() {
        return runnerProvider == null ? null : runnerProvider.getIfAvailable();
    }

    private LiteClusterIdentity identity() {
        if (identity == null) identity = peers.identity();
        return identity;
    }

    // ------------------------------------------------------------------ 下发

    /** 返回 null 表示不是远端任务（走本机原逻辑）；非 null 是直接返回给 RpaClient 的响应体。 */
    public Map<String, Object> tryRun(JsonNode body) {
        if (body == null) return null;
        identity().ensure();
        List<String> phones = new ArrayList<>();
        if (body.has("phones_run")) for (JsonNode n : body.path("phones_run")) {
            String p = n.asText("").trim();
            if (!p.isEmpty()) phones.add(p);
        }
        if (phones.isEmpty()) return null;
        List<String> localPhones = new ArrayList<>();
        Map<String, LiteClusterPeerService.Peer> remoteOwners = new LinkedHashMap<>();
        Map<String, List<String>> ownerPhones = new LinkedHashMap<>();
        for (String phone : phones) {
            if (devices.ownsLocal(phone)) { localPhones.add(phone); continue; }
            // 任务调度链路可能用 deviceIp:5555 / 影子设备 id 传共享设备，统一切换成共享引用的 arm-key 再路由
            String sharedKey = devices.resolveSharedKeyForPhone(phone);
            String routePhone = sharedKey != null ? sharedKey : phone;
            if (!considerRemote(routePhone)) { localPhones.add(phone); continue; }
            LiteClusterRouteService.Resolution res;
            try { res = routes.resolveOwner(routePhone); } catch (Exception e) { res = null; }
            if (res != null && !res.local() && res.peer() != null) {
                LiteClusterPeerService.Peer p = res.peer();
                remoteOwners.putIfAbsent(p.nodeId(), p);
                ownerPhones.computeIfAbsent(p.nodeId(), k -> new ArrayList<>()).add(routePhone);
            } else {
                localPhones.add(phone);
            }
        }
        if (remoteOwners.isEmpty()) return null;

        String jobName = body.path("job_name").asText("");
        String parentId = UUID.randomUUID().toString();
        String processId = LiteScriptRunner.text(body, "process_id");
        List<String[]> vars = new ArrayList<>();
        if (body.has("variables")) for (JsonNode v : body.path("variables")) {
            vars.add(new String[]{LiteScriptRunner.text(v, "name"), LiteScriptRunner.text(v, "value")});
        }
        List<Callable<SubResult>> tasks = new ArrayList<>();
        Map<String, LiteClusterPeerService.Peer> taskOwners = new LinkedHashMap<>();
        if (!localPhones.isEmpty()) {
            tasks.add(() -> runLocal(parentId, jobName, processId, localPhones, vars));
        }
        for (var e : remoteOwners.entrySet()) {
            String nodeId = e.getKey();
            LiteClusterPeerService.Peer p = e.getValue();
            List<String> group = ownerPhones.getOrDefault(nodeId, List.of());
            ObjectNode req = (ObjectNode) body.deepCopy();
            ArrayNode arr = req.putArray("phones_run");
            for (String ph : group) arr.add(ph);
            req.put("clusterOriginNode", identity().nodeId());
            req.put("clusterOriginName", identity().name());
            // 归属节点任务完成后凭这个 parentId 回调本节点 /team/cluster/rpa/callback，驱动任务终态
            req.put("clusterParentJobId", parentId);
            tasks.add(() -> runRemote(parentId, jobName, p, req));
        }

        List<Future<SubResult>> futures = new ArrayList<>();
        for (Callable<SubResult> t : tasks) futures.add(dispatchPool.submit(t));
        List<SubResult> results = new ArrayList<>();
        long deadline = System.currentTimeMillis() + DISPATCH_TIMEOUT_MS;
        for (Future<SubResult> f : futures) {
            try {
                long rem = Math.max(1, deadline - System.currentTimeMillis());
                results.add(f.get(rem, TimeUnit.MILLISECONDS));
            } catch (TimeoutException te) {
                f.cancel(true);
                results.add(new SubResult(null, false, "归属节点受理超时"));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                results.add(new SubResult(null, false, "下发被中断"));
                break;
            } catch (ExecutionException ee) {
                results.add(new SubResult(null, false, ee.getCause() == null ? ee.toString() : ee.getCause().getMessage()));
            }
        }
        SubResult failed = null;
        for (SubResult r : results) if (!r.ok()) { failed = r; break; }
        // 记录已启动的子 job 映射（失败回滚时也保留，便于查询取消结果）
        for (SubResult r : results) {
            if (r.row() != null) saveJobRow(r.row());
        }
        if (failed != null) {
            String rollback = rollback(results);
            boolean anyStarted = results.stream().anyMatch(r -> r.row() != null);
            String msg = "集群任务下发失败：" + (failed.msg() == null ? "归属节点未受理" : failed.msg())
                    + (anyStarted ? (rollback.isEmpty() ? "；已回滚（已取消已启动的子任务）" : "；已回滚，取消失败节点：" + rollback) : "");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", false);
            out.put("msg", msg);
            return out;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("job_id", parentId);
        out.put("data", Map.of("job_id", parentId));
        out.put("msg", "");
        return out;
    }

    private SubResult runLocal(String parentId, String jobName, String processId, List<String> phones, List<String[]> vars) {
        LiteScriptRunner runner = runner();
        if (runner == null) return new SubResult(null, false, "本机脚本执行器未启用");
        try {
            LiteScriptRunner.Job job = runner.run(jobName, processId, phones, vars, null);
            JobRow row = new JobRow(job.id, parentId, jobName, identity().nodeId(), identity().name(), System.currentTimeMillis());
            return new SubResult(row, true, "");
        } catch (Exception e) {
            return new SubResult(null, false, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private SubResult runRemote(String parentId, String jobName, LiteClusterPeerService.Peer owner, ObjectNode req) {
        try {
            String payload = JSON.writeValueAsString(req);
            LiteClusterPeerService.HttpResult r = peers.callWithHeader(owner, "POST", "/team/cluster/rpa/jobs/run", payload,
                    Map.of("X-Cluster-Job-Key", parentId + ":" + owner.nodeId()), 8);
            JsonNode j = r.body() == null || r.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(r.body());
            String subJobId = j.path("job_id").asText("");
            if (r.status() == 200 && j.path("success").asBoolean(false) && !subJobId.isEmpty()) {
                JobRow row = new JobRow(subJobId, parentId, jobName, owner.nodeId(), owner.name(), System.currentTimeMillis());
                return new SubResult(row, true, "");
            }
            String msg = j.path("msg").asText("");
            if (msg.isBlank()) msg = "节点「" + owner.name() + "」HTTP " + r.status();
            return new SubResult(null, false, msg);
        } catch (Exception e) {
            return new SubResult(null, false, "节点「" + owner.name() + "」" + e.getMessage());
        }
    }

    private String rollback(List<SubResult> results) {
        List<String> fails = new ArrayList<>();
        LiteScriptRunner runner = runner();
        for (SubResult r : results) {
            if (r.row() == null) continue;
            JobRow row = r.row();
            if (identity().nodeId().equals(row.ownerNodeId())) {
                try { if (runner != null) runner.cancel(row.jobId()); } catch (Exception e) { fails.add("本机"); }
            } else {
                try {
                    LiteClusterPeerService.Peer p = peers.byNodeId(row.ownerNodeId());
                    if (p == null) { fails.add(row.ownerName()); continue; }
                    LiteClusterPeerService.HttpResult cr = peers.call(p, "POST", "/team/cluster/rpa/jobs/stop", jobBody(row.jobId()), 4);
                    if (!cr.ok()) fails.add(row.ownerName());
                } catch (Exception e) { fails.add(row.ownerName()); }
            }
        }
        return fails.isEmpty() ? "" : ("取消失败节点：" + String.join("、", fails));
    }

    private void saveJobRow(JobRow row) {
        long now = System.currentTimeMillis();
        try {
            jdbc.update("DELETE FROM lite_cluster_job WHERE job_id = ?", row.jobId());
            jdbc.update("INSERT INTO lite_cluster_job (job_id, parent_job_id, job_name, owner_node_id, owner_name, created_at, expires_at) VALUES (?,?,?,?,?,?,?)",
                    row.jobId(), row.parentJobId(), trim(row.jobName(), 255), row.ownerNodeId(), row.ownerName(), row.createdAt(), now + JOB_TTL_MS);
        } catch (Exception e) { log.warn("保存集群子任务映射失败：{}", e.toString()); }
    }

    /** 定时清理过期的跨节点任务映射，避免 lite_cluster_job 无限增长。 */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 3600_000L, initialDelay = 300_000L)
    public void cleanupExpiredJobs() {
        try {
            jdbc.update("DELETE FROM lite_cluster_job WHERE expires_at < ?", System.currentTimeMillis());
        } catch (Exception ignored) { }
    }

    private boolean considerRemote(String phone) {
        try {
            Integer refs = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_device_ref WHERE device_key = ?", Integer.class, phone);
            if (refs != null && refs > 0) return true;
            if (devices.hasRealDeviceRow(phone)) return false;
            Integer cloud = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND device_code=? AND is_real_phone <> '1'", Integer.class, phone);
            if (cloud != null && cloud > 0) return false;
            return phone.matches("\\d{1,3}(\\.\\d{1,3}){3}:\\d{1,5}") || phone.matches("[A-Za-z0-9._-]{4,64}");
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 查询聚合

    private List<JobRow> rowsForParent(String jobId) {
        List<JobRow> out = new ArrayList<>();
        if (jobId == null || jobId.isBlank()) return out;
        long now = System.currentTimeMillis();
        try {
            List<JobRow> children = jdbc.query("SELECT job_id, parent_job_id, job_name, owner_node_id, owner_name, created_at FROM lite_cluster_job WHERE parent_job_id = ? AND expires_at > ? ORDER BY created_at, job_id",
                    (rs, i) -> new JobRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(6)), jobId, now);
            if (!children.isEmpty()) return children;
            // 兼容旧数据/直接以子 job id 查询
            List<JobRow> legacy = jdbc.query("SELECT job_id, parent_job_id, job_name, owner_node_id, owner_name, created_at FROM lite_cluster_job WHERE job_id = ? AND expires_at > ?",
                    (rs, i) -> new JobRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(6)), jobId, now);
            if (!legacy.isEmpty()) {
                JobRow r = legacy.get(0);
                JobRow parent = new JobRow(jobId, jobId, r.jobName(), r.ownerNodeId(), r.ownerName(), r.createdAt());
                return List.of(parent);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private JobRow rowByChildJobId(String childJobId) {
        if (childJobId == null) return null;
        try {
            List<JobRow> rows = jdbc.query("SELECT job_id, parent_job_id, job_name, owner_node_id, owner_name, created_at FROM lite_cluster_job WHERE job_id = ? AND expires_at > ?",
                    (rs, i) -> new JobRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getLong(6)), childJobId, System.currentTimeMillis());
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
    }

    private LiteClusterPeerService.Peer ownerPeer(JobRow row) {
        if (row == null || identity().nodeId().equals(row.ownerNodeId())) return null;
        LiteClusterPeerService.Peer p = peers.byNodeId(row.ownerNodeId());
        return p != null && "active".equals(p.status()) ? p : null;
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

    private List<Object> tasksForRow(JobRow row) {
        List<Object> out = new ArrayList<>();
        if (identity().nodeId().equals(row.ownerNodeId())) {
            LiteScriptRunner runner = runner();
            LiteScriptRunner.Job j = runner == null ? null : runner.job(row.jobId());
            if (j != null) for (LiteScriptRunner.Task t : j.tasks) out.add(taskView(j, t));
            return out;
        }
        LiteClusterPeerService.Peer p = ownerPeer(row);
        if (p == null) return out;
        LiteClusterPeerService.HttpResult r = peers.call(p, "GET", "/team/cluster/rpa/jobs/tasks?job=" + enc(row.jobId()), null, 6);
        if (!r.ok()) return out;
        try {
            JsonNode arr = JSON.readTree(r.body()).path("results");
            if (arr.isArray()) for (JsonNode n : arr) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = JSON.convertValue(n, LinkedHashMap.class);
                out.add(m);
            }
        } catch (Exception ignored) { }
        return out;
    }

    public String proxyTasks(String jobId) {
        List<JobRow> rows = rowsForParent(jobId);
        if (rows.isEmpty()) return null;
        List<Object> all = new ArrayList<>();
        for (JobRow row : rows) all.addAll(tasksForRow(row));
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("results", all);
            return JSON.writeValueAsString(out);
        } catch (Exception e) { return null; }
    }

    public String proxyByName(String jobName) {
        if (jobName == null) return null;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT job_id, parent_job_id FROM lite_cluster_job WHERE job_name = ? AND expires_at > ? ORDER BY created_at DESC, job_id DESC LIMIT 1",
                    jobName, System.currentTimeMillis());
            if (rows.isEmpty()) return null;
            Map<String, Object> r = rows.get(0);
            String parent = r.get("parent_job_id") == null ? String.valueOf(r.get("job_id")) : String.valueOf(r.get("parent_job_id"));
            return proxyTasks(parent);
        } catch (Exception e) { return null; }
    }

    private String jobState(JobRow row, List<String> msgs) {
        if (identity().nodeId().equals(row.ownerNodeId())) {
            LiteScriptRunner runner = runner();
            LiteScriptRunner.Job j = runner == null ? null : runner.job(row.jobId());
            if (j == null) { msgs.add("作业不存在"); return "Failed"; }
            if (!j.tasks.isEmpty() && j.tasks.get(0).remark != null && !j.tasks.get(0).remark.isBlank()) msgs.add(j.tasks.get(0).remark);
            return j.state();
        }
        LiteClusterPeerService.Peer p = ownerPeer(row);
        if (p == null) { msgs.add("归属节点「" + row.ownerName() + "」不可达"); return "Failed"; }
        LiteClusterPeerService.HttpResult r = peers.call(p, "POST", "/team/cluster/rpa/jobs/state", jobBody(row.jobId()), 6);
        if (!r.ok()) { msgs.add("归属节点「" + row.ownerName() + "」查询失败"); return "Failed"; }
        try {
            JsonNode j = JSON.readTree(r.body());
            String msg = j.path("msg").asText("");
            if (!msg.isBlank()) msgs.add(msg);
            String st = j.path("state").asText("Failed");
            return st.isBlank() ? "Failed" : st;
        } catch (Exception e) { return "Failed"; }
    }

    /** 聚合状态：Running/Waiting 优先（Running 优先），否则 Failed > Timeout > Canceled > Successful。 */
    static String aggregateState(Collection<String> states) {
        if (states == null || states.isEmpty()) return "Failed";
        boolean running = false, waiting = false, failed = false, timeout = false, canceled = false;
        for (String s : states) {
            switch (s == null ? "" : s) {
                case "Running" -> running = true;
                case "Waiting" -> waiting = true;
                case "Failed" -> failed = true;
                case "Timeout" -> timeout = true;
                case "Canceled" -> canceled = true;
                default -> { }
            }
        }
        if (running) return "Running";
        if (waiting) return "Waiting";
        if (failed) return "Failed";
        if (timeout) return "Timeout";
        if (canceled) return "Canceled";
        return "Successful";
    }

    public String proxyState(String jobId) {
        List<JobRow> rows = rowsForParent(jobId);
        if (rows.isEmpty()) return null;
        List<String> states = new ArrayList<>();
        List<String> msgs = new ArrayList<>();
        for (JobRow row : rows) states.add(jobState(row, msgs));
        String agg = aggregateState(states);
        String msg = msgs.isEmpty() ? "" : String.join("；", new LinkedHashSet<>(msgs));
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("job_id", jobId);
            out.put("state", agg);
            out.put("msg", msg);
            return JSON.writeValueAsString(out);
        } catch (Exception e) { return null; }
    }

    private String linkForRow(JobRow row, List<String> msgs) {
        if (identity().nodeId().equals(row.ownerNodeId())) {
            LiteScriptRunner runner = runner();
            return runner == null ? null : runner.link(row.jobId());
        }
        LiteClusterPeerService.Peer p = ownerPeer(row);
        if (p == null) return null;
        LiteClusterPeerService.HttpResult r = peers.call(p, "GET", "/team/cluster/rpa/link?job_id=" + enc(row.jobId()), null, 6);
        if (!r.ok()) return null;
        try {
            JsonNode j = JSON.readTree(r.body());
            String data = j.path("data").asText("");
            return data.isBlank() ? null : data;
        } catch (Exception e) { return null; }
    }

    public String proxyLink(String jobId) {
        List<JobRow> rows = rowsForParent(jobId);
        if (rows.isEmpty()) return null;
        String link = null;
        List<String> msgs = new ArrayList<>();
        List<String> states = new ArrayList<>();
        for (JobRow row : rows) {
            if (link == null) {
                String l = linkForRow(row, msgs);
                if (l != null && !l.isBlank()) link = l;
            }
            states.add(jobState(row, msgs));
        }
        String st = aggregateState(states);
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("job_id", jobId);
            out.put("state", st);
            out.put("data", link == null ? "" : link);
            out.put("msg", link == null ? "" : link);
            return JSON.writeValueAsString(out);
        } catch (Exception e) { return null; }
    }

    public String proxyStop(String jobId) {
        List<JobRow> rows = rowsForParent(jobId);
        if (rows.isEmpty()) return null;
        boolean allOk = true;
        List<String> msgs = new ArrayList<>();
        for (JobRow row : rows) {
            boolean ok = false;
            if (identity().nodeId().equals(row.ownerNodeId())) {
                LiteScriptRunner runner = runner();
                ok = runner != null && runner.cancel(row.jobId());
                if (!ok) msgs.add("本机作业不存在");
            } else {
                LiteClusterPeerService.Peer p = ownerPeer(row);
                if (p == null) { msgs.add("节点「" + row.ownerName() + "」不可达"); }
                else {
                    LiteClusterPeerService.HttpResult r = peers.call(p, "POST", "/team/cluster/rpa/jobs/stop", jobBody(row.jobId()), 6);
                    if (r.ok()) {
                        try { ok = JSON.readTree(r.body()).path("success").asBoolean(false); } catch (Exception ignored) { }
                    }
                    if (!ok) msgs.add("节点「" + row.ownerName() + "」取消失败");
                }
            }
            if (!ok) allOk = false;
        }
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("success", allOk);
            out.put("job_id", jobId);
            out.put("msg", msgs.isEmpty() ? "" : String.join("；", new LinkedHashSet<>(msgs)));
            return JSON.writeValueAsString(out);
        } catch (Exception e) { return null; }
    }

    public String proxyLog(String taskId, long offset) {
        if (taskId == null || taskId.isBlank()) return null;
        String childJobId = jobIdFromTask(taskId);
        JobRow row = rowByChildJobId(childJobId);
        if (row == null) row = rowByChildJobId(taskId);
        if (row == null) return null;
        if (identity().nodeId().equals(row.ownerNodeId())) {
            LiteScriptRunner runner = runner();
            var c = runner == null ? null : runner.readLog(taskId, offset);
            Map<String, Object> m = new LinkedHashMap<>();
            if (c == null) { m.put("log", ""); m.put("offset", offset); m.put("finished", true); m.put("found", false); }
            else { m.put("log", c.text()); m.put("offset", c.offset()); m.put("finished", c.finished()); m.put("found", true); }
            Map<String, Object> out = new LinkedHashMap<>(m);
            out.put("code", 200);
            out.put("data", m);
            try { return JSON.writeValueAsString(out); } catch (Exception e) { return null; }
        }
        LiteClusterPeerService.Peer p = ownerPeer(row);
        if (p == null) return null;
        LiteClusterPeerService.HttpResult r = peers.call(p, "GET", "/team/cluster/rpa/logs?task_id=" + enc(taskId) + "&offset=" + offset, null, 6);
        return r.ok() ? r.body() : null;
    }

    private static String jobIdFromTask(String taskId) {
        int i = taskId.lastIndexOf('-');
        if (i > 0 && taskId.substring(i + 1).matches("\\d{1,4}")) return taskId.substring(0, i);
        return taskId;
    }

    // ------------------------------------------------------------------ 录屏代理

    /** 汇总跨节点录屏元数据（本地录屏由调用方另行合并）；url 使用本机签名，播放时走本机 /lite/storage 代理。 */
    public List<Map<String, Object>> proxyRecordings(Long systemTaskId, String rpaTaskId) {
        List<String> rpaIds = new ArrayList<>();
        if (rpaTaskId != null && !rpaTaskId.isBlank()) rpaIds.add(rpaTaskId);
        else if (systemTaskId != null) {
            try {
                rpaIds.addAll(jdbc.queryForList("SELECT DISTINCT rpa_task_id FROM social_system_task_log WHERE system_task_id=? AND deleted=0 AND rpa_task_id IS NOT NULL", String.class, systemTaskId));
            } catch (Exception ignored) { }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        var oss = ossProvider == null ? null : ossProvider.getIfAvailable();
        for (String rpaId : rpaIds) {
            JobRow row = rowByChildJobId(jobIdFromTask(rpaId));
            if (row == null || identity().nodeId().equals(row.ownerNodeId())) continue;
            LiteClusterPeerService.Peer p = ownerPeer(row);
            if (p == null) continue;
            LiteClusterPeerService.HttpResult r = peers.call(p, "GET", "/team/cluster/rpa/recordings?rpa_task_id=" + enc(rpaId), null, 6);
            if (!r.ok()) continue;
            try {
                JsonNode items = JSON.readTree(r.body()).path("items");
                if (!items.isArray()) continue;
                for (JsonNode it : items) {
                    String object = it.path("objectName").asText("");
                    if (object.isBlank()) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", it.path("id").asText());
                    m.put("rpaTaskId", it.path("rpaTaskId").asText(rpaId));
                    m.put("device", it.path("device").asText(""));
                    m.put("partNo", it.path("partNo").asInt(0));
                    m.put("bytes", it.path("bytes").asLong(0));
                    m.put("createTime", it.path("createTime").asText(""));
                    m.put("expireAt", it.hasNonNull("expireAt") ? it.path("expireAt").asText() : null);
                    m.put("objectName", object);
                    String url = null;
                    try { if (oss != null) url = oss.getPresignedObjectUrl(RECORDING_BUCKET, object, 3600); } catch (Exception ignored) { }
                    m.put("url", url);
                    out.add(m);
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** object 是否属于远端子任务（供 LiteStorageController 代理播放）；本地/不存在返回 false。 */
    public boolean isRemoteRecordingObject(String object) {
        JobRow row = recordingRow(object);
        return row != null && !identity().nodeId().equals(row.ownerNodeId());
    }

    private JobRow recordingRow(String object) {
        if (object == null || !object.matches("[0-9a-fA-F-]{36}-\\d{1,4}/part-\\d{1,3}\\.mp4")) return null;
        String taskId = object.substring(0, object.indexOf('/'));
        return rowByChildJobId(jobIdFromTask(taskId));
    }

    /** 代理远端录屏文件流（支持 Range），直接把字节流写到 resp；失败返回 false。 */
    public boolean proxyRecordingFile(String object, String range, HttpServletResponse resp) {
        JobRow row = recordingRow(object);
        if (row == null || identity().nodeId().equals(row.ownerNodeId())) return false;
        LiteClusterPeerService.Peer p = ownerPeer(row);
        if (p == null) return false;
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(p.baseUrl() + "/team/cluster/rpa/recording-file?object=" + enc(object)))
                    .timeout(Duration.ofSeconds(60))
                    .header("X-Cluster-Token", p.tokenOut()).GET();
            if (range != null && !range.isBlank()) b.header("Range", range);
            HttpResponse<InputStream> r = peers.client(p.fingerprint()).send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() != 200 && r.statusCode() != 206) { try (InputStream in = r.body()) { } return false; }
            resp.setStatus(r.statusCode());
            r.headers().firstValue("Content-Type").ifPresent(v -> resp.setContentType(v));
            r.headers().firstValue("Content-Length").ifPresent(v -> resp.setHeader("Content-Length", v));
            r.headers().firstValue("Content-Range").ifPresent(v -> resp.setHeader("Content-Range", v));
            resp.setHeader("Accept-Ranges", "bytes");
            try (InputStream in = r.body(); OutputStream out = resp.getOutputStream()) {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) >= 0) { out.write(buf, 0, n); out.flush(); }
            }
            return true;
        } catch (Exception e) {
            log.debug("代理远端录屏失败 {}：{}", object, e.toString());
            return false;
        }
    }

    private static String jobBody(String jobId) {
        ObjectNode n = JSON.createObjectNode();
        n.put("job_id", jobId);
        try { return JSON.writeValueAsString(n); } catch (Exception e) { return "{}"; }
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
