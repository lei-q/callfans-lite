package cn.callfans.admin.lite.migration;

import cn.callfans.framework.runtime.RuntimeConfigException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据迁移向导接口（仅本机回环 + 已登录）：
 * POST /lite/migration/{precheck|backup|trial|cutover|rollback} 启动后台任务；GET /lite/migration/job 轮询进度与结果。
 * 不接收任何凭据——连接信息取自已保存的设置。响应约定同 /lite/switch：成功 {code:200,data}，业务错误 HTTP 400。
 */
@RestController
@RequestMapping("/lite/migration")
public class LiteMigrationController {
    private static final Logger log = LoggerFactory.getLogger(LiteMigrationController.class);
    private final LiteMigrationService service;
    private final Environment env;

    public LiteMigrationController(LiteMigrationService service, Environment env) {
        this.service = service;
        this.env = env;
    }

    @GetMapping("/job")
    public ResponseEntity<?> job(HttpServletRequest req) {
        return guard(req, () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("job", service.current());
            m.put("gateOn", service.gateOn());
            LiteMigrationService.State st = service.state();
            m.put("hasBackup", st.backupFile != null && new java.io.File(st.backupFile).isFile());
            m.put("cutoverAt", st.cutoverAt);
            m.put("effectiveDb", env.getProperty("callfans.db.mode", "sqlite"));
            m.put("effectiveStorage", env.getProperty("callfans.storage.mode", "local"));
            return m;
        });
    }

    @PostMapping("/{kind}")
    public ResponseEntity<?> start(@PathVariable String kind, HttpServletRequest req) {
        return guard(req, () -> {
            LiteMigrationService.Job j = service.start(kind);
            log.info("数据迁移：启动 {}（任务 {}）", kind, j.id);
            return j;
        });
    }

    private ResponseEntity<?> guard(HttpServletRequest req, java.util.function.Supplier<Object> body) {
        try {
            if (!java.net.InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress()) return error(403, "只允许本机访问");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("msg", "ok");
            m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (RuntimeConfigException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            log.warn("数据迁移接口失败：{}", e.getClass().getSimpleName());
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int status, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", status);
        m.put("msg", msg);
        return ResponseEntity.status(status).body(m);
    }
}
