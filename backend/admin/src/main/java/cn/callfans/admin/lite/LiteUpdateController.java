package cn.callfans.admin.lite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 桌面外壳的「应用更新」要在没有任务执行时才安装：外壳定时问这里是否空闲。
 * 免登录（外壳没有登录态），所以只接受本机回环、且不能带 Origin 头（浏览器页面发不了），只返回数量。
 */
@RestController
@RequestMapping("/lite/update")
public class LiteUpdateController {
    private final ObjectProvider<LiteScriptRunner> runner;

    @Autowired
    public LiteUpdateController(ObjectProvider<LiteScriptRunner> runner) { this.runner = runner; }

    @GetMapping("/idle")
    public ResponseEntity<?> idle(HttpServletRequest req) {
        if (!LiteRuntimeSwitchController.isLoopback(req) || req.getHeader("Origin") != null)
            return ResponseEntity.status(403).body(Map.of("code", 403, "msg", "只允许本机访问"));
        LiteScriptRunner r = runner.getIfAvailable();
        int active = r == null ? 0 : r.activeCount();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("idle", active == 0);
        m.put("active", active);
        return ResponseEntity.ok(m);
    }
}
