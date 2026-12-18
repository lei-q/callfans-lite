package cn.callfans.admin.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 任务运行日志（取代旧 RPA 服务的 {@code /jobs/tasklog/}）：前端「查看日志」页面请求 {@code /cloud/rpa/v1/jobs/tasklog/?task_id=…}。
 * 走普通登录鉴权（不是 /rpa-local 那种回环专用接口）；支持 offset 增量拉取，页面据此做「实时日志」。
 * 返回：{@code {log, offset, finished}}；日志已脱敏。
 */
@RestController
@RequestMapping("/cloud/rpa/v1")
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteTaskLogController {
    private final LiteScriptRunner runner;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterJobRouter clusterRouter;

    public LiteTaskLogController(LiteScriptRunner runner) { this.runner = runner; }

    @GetMapping({"/jobs/tasklog", "/jobs/tasklog/"})
    public ResponseEntity<Map<String, Object>> taskLog(@RequestParam("task_id") String taskId,
                                                       @RequestParam(value = "offset", defaultValue = "0") long offset) {
        var c = runner.readLog(taskId, offset);
        if (c == null && clusterRouter != null) {
            String raw = clusterRouter.proxyLog(taskId, offset);
            if (raw != null) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw, Map.class);
                    return ResponseEntity.ok(parsed);
                } catch (Exception ignored) { }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (c == null) { m.put("log", ""); m.put("offset", offset); m.put("finished", true); m.put("found", false); }
        else { m.put("log", c.text()); m.put("offset", c.offset()); m.put("finished", c.finished()); m.put("found", true); }
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.put("code", 200); // 前端把 body.code=200 当作成功
        out.put("data", m);
        return ResponseEntity.ok(out);
    }
}
