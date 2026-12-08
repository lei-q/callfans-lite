package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** 本机接口的统一守卫：仅回环地址；成功 {code:200,msg,data}，业务错误 HTTP 400 {code:400,msg}。登录由全局 Spring Security 保证（/lite/** 不在放行名单）。 */
final class AiGuard {
    private AiGuard() { }

    static boolean isLoopback(HttpServletRequest req) {
        try {
            return java.net.InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    static ResponseEntity<?> run(HttpServletRequest req, Logger log, String what, Supplier<Object> body) {
        if (!isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200); m.put("msg", "ok"); m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (BusinessException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            log.warn("{}失败：{}", what, e.getClass().getSimpleName());
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("msg", msg);
        return ResponseEntity.status(code == 403 ? 403 : code == 500 ? 500 : code == 401 ? 401 : 400).body(m);
    }

    static BusinessException bad(String m) { return new BusinessException(m); }
}
