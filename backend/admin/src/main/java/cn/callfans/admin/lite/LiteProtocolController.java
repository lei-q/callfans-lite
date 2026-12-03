package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 与 standard 的「协议服务」同形的本机接口（社媒模块里的 {@code ProtocolClient} 把 {@code callfans.protocol.host/port} 指到这里）：
 * <ul>
 *   <li>{@code GET /api/v1/outbounds/parse?proxy=vmess://…} 解析链接；</li>
 *   <li>{@code POST /api/v1/proxies {outboundAddr}} 起一个本地 SOCKS5 入口，返回 inboundAddr/inboundPort/inboundTag/proxyAddr；</li>
 *   <li>{@code DELETE /api/v1/proxies {inboundTag,outboundTag}} 停掉。</li>
 * </ul>
 * 只接受本机回环地址且没有 Origin 头的请求（浏览器页面一律拒绝）；局域网 13201 端口上这个路径被 LanPortFilter 挡掉。
 * 响应里不回显 UUID。
 */
@RestController
@RequestMapping("/api/v1")
@ConditionalOnProperty(name = "callfans.lite.protocol.enabled", havingValue = "true", matchIfMissing = true)
public class LiteProtocolController {
    private final LiteXrayManager xray;

    public LiteProtocolController(LiteXrayManager xray) { this.xray = xray; }

    private static boolean allowed(HttpServletRequest r) {
        String a = r.getRemoteAddr();
        return r.getHeader("Origin") == null && ("127.0.0.1".equals(a) || "::1".equals(a) || "0:0:0:0:0:0:0:1".equals(a));
    }

    private static ResponseEntity<Object> deny() { return ResponseEntity.status(HttpStatus.FORBIDDEN).build(); }

    private static Map<String, Object> vnext(LiteXrayManager.Vmess v) {
        // 不回显 UUID：standard 的前端/库不需要它
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("alterId", v.alterId()); u.put("security", v.security());
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("address", v.address()); n.put("port", v.port()); n.put("users", List.of(u));
        return n;
    }

    @GetMapping("/outbounds/parse")
    public ResponseEntity<Object> parse(@RequestParam String proxy, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        try {
            LiteXrayManager.Vmess v = LiteXrayManager.parse(proxy);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("protocol", "vmess");
            out.put("settings", Map.of("vnext", List.of(vnext(v))));
            out.put("streamSettings", Map.of("network", v.net(), "security", "tls".equalsIgnoreCase(v.tls()) ? "tls" : "none"));
            return ResponseEntity.ok(out);
        } catch (LiteXrayManager.BadLink e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("state", "failed", "msg", e.getMessage()));
        }
    }

    @PostMapping("/proxies")
    public ResponseEntity<Object> add(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        String link = body.hasNonNull("outboundAddr") ? body.get("outboundAddr").asText() : "";
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            LiteXrayManager.Added a = xray.add(link);
            out.put("state", "success");
            out.put("inboundTag", a.inboundTag());
            out.put("inboundPort", a.port());
            out.put("inboundAddr", a.bindAddr());
            out.put("proxyAddr", "socks5://" + a.bindAddr() + ":" + a.port());
            Map<String, Object> od = new LinkedHashMap<>();
            od.put("tag", a.outboundTag()); od.put("protocol", "vmess");
            od.put("settings", Map.of("vnext", List.of(vnext(a.vmess()))));
            out.put("outboundDetail", od);
            out.put("msg", "");
            return ResponseEntity.ok(out);
        } catch (LiteXrayManager.BadLink | IllegalStateException e) {
            out.put("state", "failed"); out.put("msg", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(out);
        } catch (Exception e) {
            out.put("state", "failed"); out.put("msg", "启动失败：" + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(out);
        }
    }

    @DeleteMapping("/proxies")
    public ResponseEntity<Object> remove(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        boolean ok = xray.remove(body.hasNonNull("inboundTag") ? body.get("inboundTag").asText() : null,
                body.hasNonNull("outboundTag") ? body.get("outboundTag").asText() : null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("state", ok ? "success" : "failed");
        out.put("message", ok ? "removed" : "not found");
        out.put("errors", new String[0]);
        return ResponseEntity.ok(out);
    }
}
