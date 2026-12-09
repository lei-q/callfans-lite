package cn.callfans.admin.lite;

import cn.callfans.framework.cache.lite.EmbeddedRedis;
import cn.callfans.framework.runtime.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「高性能模式」设置：连接信息保存、测试连接、应用（重启后生效）、还原。
 * 只有缓存（Redis）与定时（XXL-JOB）真正可切换；数据库、存储只保存连接信息，切换待实施（需迁移向导），接口拒绝把它们的 mode 设成非标准。
 * 仅本机回环访问 + 已登录（见 SecurityConfig：/lite/switch/** 不在放行名单里）。
 * 响应沿用前端约定：成功 {code:200,msg,data}；业务错误 HTTP 400 {code:400,msg}。凭据一律脱敏，日志不出现明文。
 */
@RestController
@RequestMapping("/lite/switch")
public class LiteRuntimeSwitchController {
    private static final Logger log = LoggerFactory.getLogger(LiteRuntimeSwitchController.class);

    private final Environment env;
    private final JdbcTemplate jdbc;
    private final RuntimeConfigService service;
    private final LiteConnectionTester tester;

    @Autowired
    public LiteRuntimeSwitchController(Environment env, JdbcTemplate jdbc) {
        this(env, jdbc, new RuntimeConfigService(new RuntimeConfigStore(
                Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans")))), new LiteConnectionTester());
    }

    LiteRuntimeSwitchController(Environment env, JdbcTemplate jdbc, RuntimeConfigService service, LiteConnectionTester tester) {
        this.env = env;
        this.jdbc = jdbc;
        this.service = service;
        this.tester = tester;
    }

    // ---------------- 状态 ----------------

    @GetMapping("/status")
    public ResponseEntity<?> status(HttpServletRequest req) {
        return guard(req, this::statusBody);
    }

    Map<String, Object> statusBody() {
        RuntimeConfigStore.Loaded loaded = service.loadState();
        RuntimeConfig saved = loaded.config();
        String effCache = env.getProperty("callfans.cache.mode", "local");
        String effJob = env.getProperty("callfans.job.mode", "local");
        String effDb = env.getProperty("callfans.db.mode", "sqlite");
        String appliedFp = env.getProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT, "");
        boolean pending = !RuntimeConfigService.fingerprint(saved).equals(appliedFp);

        Map<String, Object> effective = new LinkedHashMap<>();
        effective.put("cache", effCache);
        effective.put("job", effJob);
        effective.put("db", effDb);
        effective.put("storage", env.getProperty("callfans.storage.mode", "local"));
        effective.put("highPerformance", "redis".equals(effCache) || "xxl".equals(effJob) || "mysql".equals(effDb) || "minio".equals(env.getProperty("callfans.storage.mode", "local")));

        EmbeddedRedis er = EmbeddedRedis.current();
        Map<String, Object> caps = new LinkedHashMap<>();
        caps.put("cache", Map.of("switchable", true));
        caps.put("job", Map.of("switchable", true));
        caps.put("db", Map.of("switchable", true, "viaWizard", true));
        caps.put("storage", Map.of("switchable", true, "viaWizard", true));

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("effective", effective);
        m.put("saved", service.masked(saved));
        m.put("configState", loaded.state().name());
        m.put("pendingRestart", pending);
        m.put("localDynamicJobs", localDynamicJobs());
        m.put("embeddedRedisRunning", er != null && er.isAlive());
        m.put("capabilities", caps);
        m.put("desktopShell", env.getProperty("callfans.desktop.shell", Boolean.class, false));
        return m;
    }

    // ---------------- 保存 ----------------

    @PutMapping("/config/{section}")
    public ResponseEntity<?> save(@PathVariable String section, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest req) {
        return guard(req, () -> {
            if (!section.matches("cache|job|storage|db")) throw new RuntimeConfigException("未知的配置项：" + section);
            RuntimeConfigService.SaveResult r = service.save(section, body, localDynamicJobs());
            log.info("高性能模式：已保存「{}」配置", section);
            Map<String, Object> out = statusBody();
            if (r.warning() != null) out.put("warning", r.warning());
            return out;
        });
    }

    // ---------------- 测试连接 ----------------

    @PostMapping("/test/{kind}")
    public ResponseEntity<?> test(@PathVariable String kind, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest req) {
        return guard(req, () -> {
            RuntimeConfig cfg;
            LiteConnectionTester.Result r;
            switch (kind) {
                case "redis" -> {
                    cfg = service.merged("cache", body);
                    RuntimeConfigValidator.cache(cfg.cache);
                    if (RuntimeConfigValidator.isBlank(cfg.cache.host)) throw new RuntimeConfigException("请先填写 Redis 主机地址");
                    r = tester.redis(cfg.cache);
                }
                case "xxl" -> {
                    cfg = service.merged("job", body);
                    RuntimeConfigValidator.job(cfg.job);
                    if (RuntimeConfigValidator.isBlank(cfg.job.adminAddresses)) throw new RuntimeConfigException("请先填写调度中心地址");
                    r = tester.xxl(cfg.job);
                }
                case "mysql" -> {
                    cfg = service.merged("db", body);
                    RuntimeConfigValidator.db(cfg.db);
                    if (RuntimeConfigValidator.isBlank(cfg.db.host)) throw new RuntimeConfigException("请先填写数据库主机地址");
                    r = tester.mysql(cfg.db);
                }
                case "minio" -> {
                    cfg = service.merged("storage", body);
                    RuntimeConfigValidator.storage(cfg.storage);
                    if (RuntimeConfigValidator.isBlank(cfg.storage.endpoint)) throw new RuntimeConfigException("请先填写存储地址");
                    r = tester.minio(cfg.storage);
                }
                default -> throw new RuntimeConfigException("未知的测试类型：" + kind);
            }
            log.info("高性能模式：测试连接 {} -> {}", kind, r.ok() ? "成功" : "失败");
            return r.toMap();
        });
    }

    // ---------------- 应用 / 还原 ----------------

    @PostMapping("/apply")
    public ResponseEntity<?> apply(HttpServletRequest req) {
        return guard(req, () -> {
            RuntimeConfig cfg = service.apply(appliedFingerprint());
            log.info("高性能模式：已登记应用（缓存={}，定时={}），等待重启后端", cfg.cache.mode, cfg.job.mode);
            return restartBody(cfg);
        });
    }

    /** to=previous（默认，还原 previous 快照）| standard（缓存、定时切回标准，保留其余连接信息） */
    @PostMapping("/rollback")
    public ResponseEntity<?> rollback(@RequestParam(defaultValue = "previous") String to, HttpServletRequest req) {
        return guard(req, () -> {
            RuntimeConfig cfg = service.rollback(to, appliedFingerprint());
            log.info("高性能模式：已登记还原（to={}），等待重启后端", to);
            return restartBody(cfg);
        });
    }

    private Map<String, Object> restartBody(RuntimeConfig cfg) {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean shell = env.getProperty("callfans.desktop.shell", Boolean.class, false);
        out.put("restartRequired", true);
        out.put("desktopShell", shell);
        out.put("message", shell ? "配置已登记，正在由桌面应用重启后端" : "配置已登记，请手动重启 CallFans Lite 后生效");
        if ("xxl".equals(cfg.job.mode) && cfg.job.warning != null) out.put("warning", cfg.job.warning);
        out.put("switchedAt", cfg.switchedAt);
        return out;
    }

    private String appliedFingerprint() { return env.getProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT, ""); }

    int localDynamicJobs() {
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lite_job WHERE trigger_status = 1", Integer.class);
            return n == null ? 0 : n;
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- 公共 ----------------

    private ResponseEntity<?> guard(HttpServletRequest req, java.util.function.Supplier<Object> body) {
        if (!isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200);
            m.put("msg", "ok");
            m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (RuntimeConfigException e) {
            return error(400, e.getMessage());
        } catch (cn.callfans.commons.exception.BusinessException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            log.warn("高性能模式接口失败：{}", e.getClass().getSimpleName());
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    static boolean isLoopback(HttpServletRequest req) {
        try {
            return java.net.InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    private static ResponseEntity<?> error(int status, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", status);
        m.put("msg", msg);
        return ResponseEntity.status(status).body(m);
    }
}
