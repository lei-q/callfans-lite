package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 与旧 RPA 服务（Django）同形的本机接口：Java 里的 {@code RpaClient}（Forest）把 baseUrl 指到 {@code /rpa-local}，
 * 排队/准入/终态等现有链路原样复用，只是执行换成 {@link LiteScriptRunner}。
 * <p>安全：只接受本机回环地址、且没有 Origin 头（浏览器页面发来的请求一律拒绝）；局域网 13201 端口上这个路径本来就被 LanPortFilter 挡掉。
 */
@RestController
@RequestMapping("/rpa-local")
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteScriptController {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    private final LiteScriptRunner runner;
    /** 跨节点任务转发（集群模块存在时注入；单测环境可为空）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterJobRouter clusterRouter;

    public LiteScriptController(LiteScriptRunner runner) { this.runner = runner; }

    private static Object parse(String raw) {
        try { return JSON.readValue(raw, Object.class); } catch (Exception e) { return Map.of("code", 200, "msg", raw); }
    }

    private static boolean allowed(HttpServletRequest r) {
        String a = r.getRemoteAddr();
        return r.getHeader("Origin") == null && ("127.0.0.1".equals(a) || "::1".equals(a) || "0:0:0:0:0:0:0:1".equals(a));
    }

    private static ResponseEntity<Object> deny() { return ResponseEntity.status(HttpStatus.FORBIDDEN).build(); }

    @PostMapping("/jobs/run")
    public ResponseEntity<Object> run(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        List<String> phones = new ArrayList<>();
        if (body.has("phones_run")) body.get("phones_run").forEach(n -> phones.add(n.asText()));
        List<String[]> vars = new ArrayList<>();
        if (body.has("variables")) body.get("variables").forEach(v -> vars.add(new String[]{LiteScriptRunner.text(v, "name"), LiteScriptRunner.text(v, "value")}));
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            if (clusterRouter != null) {
                Map<String, Object> forwarded = clusterRouter.tryRun(body);
                if (forwarded != null) return ResponseEntity.ok(forwarded);
            }
            var job = runner.run(LiteScriptRunner.text(body, "job_name"), LiteScriptRunner.text(body, "process_id"), phones, vars);
            out.put("success", true); out.put("job_id", job.id); out.put("data", Map.of("job_id", job.id)); out.put("msg", "");
        } catch (IllegalArgumentException e) {
            out.put("success", false); out.put("msg", e.getMessage());
        }
        return ResponseEntity.ok(out);
    }

    @PostMapping("/jobs/stop")
    public ResponseEntity<Object> stop(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        String id = LiteScriptRunner.text(body, "job_id");
        boolean ok = id != null && runner.cancel(id);
        if (!ok && id != null && clusterRouter != null) {
            String raw = clusterRouter.proxyStop(id);
            if (raw != null) return ResponseEntity.ok(parse(raw));
        }
        return ResponseEntity.ok(Map.of("success", ok, "job_id", id == null ? "" : id, "msg", ok ? "" : "作业不存在"));
    }

    private static Map<String, Object> taskView(LiteScriptRunner.Job j, LiteScriptRunner.Task t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.id); m.put("job", j.id); m.put("job_name", j.name);
        // 旧 RPA 的时间戳是「秒」（TaskServiceJob 用 Instant.ofEpochSecond 解析）
        m.put("start_time", t.startTime == 0 ? null : t.startTime / 1000); m.put("finish_time", t.finishTime == 0 ? null : t.finishTime / 1000);
        m.put("phone", t.device); String[] hp = t.device.split(":"); m.put("phone_ip", hp[0]);
        m.put("phone_port", hp.length > 1 && hp[1].matches("\\d{1,5}") ? Integer.parseInt(hp[1]) : 0);
        m.put("state", "Timeout".equals(t.state) ? "Failed" : t.state); // 旧扫描任务不认 Timeout，按失败回填
        m.put("create_time", j.createTime / 1000); m.put("remark", t.remark);
        return m;
    }

    @GetMapping("/jobs/tasks/")
    public ResponseEntity<Object> tasks(@RequestParam String job, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        var j = runner.job(job);
        if (j == null && clusterRouter != null) {
            String raw = clusterRouter.proxyTasks(job);
            if (raw != null) return ResponseEntity.ok(parse(raw));
        }
        List<Object> rs = new ArrayList<>();
        if (j != null) j.tasks.forEach(t -> rs.add(taskView(j, t)));
        return ResponseEntity.ok(Map.of("results", rs));
    }

    @GetMapping("/jobs/")
    public ResponseEntity<Object> byName(@RequestParam String name, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        var j = runner.jobByName(name);
        if (j.isEmpty() && clusterRouter != null) {
            String raw = clusterRouter.proxyByName(name);
            if (raw != null) return ResponseEntity.ok(parse(raw));
        }
        List<Object> rs = new ArrayList<>();
        j.ifPresent(job -> job.tasks.forEach(t -> rs.add(taskView(job, t))));
        return ResponseEntity.ok(Map.of("results", rs));
    }

    @PostMapping("/socials/execute/state")
    public ResponseEntity<Object> state(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        String jobId = LiteScriptRunner.text(body, "job_id");
        var j = runner.job(jobId);
        if (j == null && clusterRouter != null) {
            String raw = clusterRouter.proxyState(jobId);
            if (raw != null) return ResponseEntity.ok(parse(raw));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("job_id", j == null ? "" : j.id); out.put("state", j == null ? "Failed" : j.state());
        out.put("msg", j == null ? "作业不存在" : j.tasks.isEmpty() ? "" : j.tasks.get(0).remark);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/socials/publish/link/")
    public ResponseEntity<Object> link(@RequestParam String job_id, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        var j = runner.job(job_id);
        if (j == null && clusterRouter != null) {
            String raw = clusterRouter.proxyLink(job_id);
            if (raw != null) return ResponseEntity.ok(parse(raw));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        String lk = runner.link(job_id);
        out.put("job_id", job_id); out.put("state", j == null ? "Failed" : j.state()); out.put("data", lk == null ? "" : lk); out.put("msg", lk == null ? "" : lk);
        return ResponseEntity.ok(out);
    }

    /** 旧 RPA 的「板卡注册」：Lite 不分板卡，接受并忽略 */
    @PostMapping({"/robots/board", "/robots/board/"})
    public ResponseEntity<Object> board(HttpServletRequest req) {
        if (!allowed(req)) return deny();
        return ResponseEntity.ok(Map.of("success", true, "code", 200, "msg", "ok"));
    }

    @GetMapping("/processes/")
    public ResponseEntity<Object> processes(HttpServletRequest req) {
        if (!allowed(req)) return deny();
        // 与旧 RPA 服务同形：顶层 count/next/previous/results（ResultResponse）；code/data 保留给可能的旧读法
        List<Map<String, String>> rs = runner.processes();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", rs.size()); out.put("next", null); out.put("previous", null); out.put("results", rs);
        out.put("code", 200); out.put("data", Map.of("results", rs));
        return ResponseEntity.ok(out);
    }
}
