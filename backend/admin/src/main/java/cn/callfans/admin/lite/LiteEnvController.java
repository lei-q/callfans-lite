package cn.callfans.admin.lite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** 「运行环境」：检测 adb / Node / Appium / Python 是否就绪，并一键安装 adb、Appium、Python 脚本环境。仅本机回环 + 已登录。 */
@RestController
@RequestMapping("/lite/env")
public class LiteEnvController {
    private final LiteEnvService env;

    @Autowired
    public LiteEnvController(LiteEnvService env) { this.env = env; }

    @GetMapping("/check")
    public ResponseEntity<?> check(HttpServletRequest req) {
        return guard(req, () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            var items = env.check();
            m.put("items", items);
            m.put("missingRequired", items.stream().filter(i -> i.required() && !i.installed()).map(LiteEnvService.Item::key).toList());
            return m;
        });
    }

    /** key = adb / appium / python / node；source 对 python/node 生效：auto（默认）/ mirror（国内镜像）/ official（官方源） */
    @PostMapping("/install/{key}")
    public ResponseEntity<?> install(@PathVariable String key, @RequestParam(value = "source", required = false) String source,
                                     HttpServletRequest req) {
        return guard(req, () -> view(env.install(key, source)));
    }

    @GetMapping("/install/{key}")
    public ResponseEntity<?> status(@PathVariable String key, HttpServletRequest req) {
        return guard(req, () -> view(env.job(key)));
    }

    /** 重新生成环境变量配置（已安装运行时但终端/子进程里环境变量未生效时使用）。 */
    @PostMapping("/configure")
    public ResponseEntity<?> configure(HttpServletRequest req) {
        return guard(req, env::configureEnv);
    }

    private static Map<String, Object> view(LiteEnvService.Job j) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("state", j.state); m.put("message", j.message); m.put("log", j.tail());
        m.put("restartRequired", j.restartRequired);
        return m;
    }

    private ResponseEntity<?> guard(HttpServletRequest req, Supplier<Object> body) {
        if (!LiteRuntimeSwitchController.isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200); m.put("msg", "ok"); m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("msg", msg);
        return ResponseEntity.status(code).body(m);
    }
}
