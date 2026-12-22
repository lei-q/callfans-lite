package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** AI 异常处理接口（仅本机回环 + 已登录）：提交异常 → CallFans AI 诊断/修复 → 报告、记录与统计。 */
@RestController
@RequestMapping("/lite/ai/incidents")
public class AiIncidentController {
    private static final Logger log = LoggerFactory.getLogger(AiIncidentController.class);
    private final AiIncidentService incidents;

    @Autowired
    public AiIncidentController(AiIncidentService incidents) { this.incidents = incidents; }

    @PostMapping
    public ResponseEntity<?> submit(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理", () -> incidents.submit(auth(req), body));
    }

    @PostMapping("/{id}/confirm")
    public ResponseEntity<?> confirm(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理确认", () -> incidents.confirm(auth(req), id,
                body.path("actionId").asText(""), body.path("approve").asBoolean(false)));
    }

    /** 直接解决：授权 AI 直接执行修复所需的平台操作（含自动确认），失败时返回失败原因。 */
    @PostMapping("/{id}/fix")
    public ResponseEntity<?> directFix(@PathVariable long id, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 直接解决异常", () -> incidents.directFix(auth(req), id));
    }

    /** 切换模型后，用当前模型重新分析这条异常并更新报告。 */
    @PostMapping("/{id}/reanalyze")
    public ResponseEntity<?> reanalyze(@PathVariable long id, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 重新分析异常", () -> incidents.reanalyze(auth(req), id));
    }

    @PostMapping("/{id}/feedback")
    public ResponseEntity<?> feedback(@PathVariable long id, @RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理反馈", () -> incidents.feedback(id, body));
    }

    @GetMapping
    public ResponseEntity<?> page(@RequestParam(required = false, defaultValue = "1") int current,
                                  @RequestParam(required = false, defaultValue = "20") int size,
                                  @RequestParam(required = false, defaultValue = "") String status,
                                  @RequestParam(required = false, defaultValue = "") String reasonCategory,
                                  @RequestParam(required = false, defaultValue = "") String keyword,
                                  @RequestParam(required = false, defaultValue = "") String from,
                                  @RequestParam(required = false, defaultValue = "") String to,
                                  HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理列表", () -> incidents.page(current, size, status, reasonCategory, keyword, from, to));
    }

    @GetMapping("/stats")
    public ResponseEntity<?> stats(@RequestParam(required = false, defaultValue = "7") int days, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理统计", () -> incidents.stats(days));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable long id, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 异常处理详情", () -> incidents.detail(id));
    }

    private static String auth(HttpServletRequest req) {
        String a = req.getHeader("Authorization");
        if (a == null || a.isBlank()) throw AiGuard.bad("未登录");
        return a;
    }
}
