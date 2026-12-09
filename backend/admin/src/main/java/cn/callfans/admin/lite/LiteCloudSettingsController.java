package cn.callfans.admin.lite;

import cn.callfans.framework.cloud.CloudConfigStore;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「云机平台」设置：开放平台地址、AK/SK、是否开启 ADB 通道。
 * 保存到 {@code <callfans.home>/config/cloud.json}（0600），重启后端后生效；SK 永远不回显（只返回是否已配置）。
 * 仅本机回环访问 + 已登录。响应沿用前端约定：成功 {code:200,msg,data}；业务错误 HTTP 400 {code:400,msg}。
 */
@RestController
@RequestMapping("/lite/cloud")
public class LiteCloudSettingsController {
    private static final Logger log = LoggerFactory.getLogger(LiteCloudSettingsController.class);
    static final String DEFAULT_BASE_URL = "https://openapi.vmaos.com";

    private final Environment env;
    private final CloudConfigStore store;

    @Autowired
    public LiteCloudSettingsController(Environment env) {
        this(env, new CloudConfigStore(Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"))));
    }

    LiteCloudSettingsController(Environment env, CloudConfigStore store) { this.env = env; this.store = store; }

    @GetMapping("/settings")
    public ResponseEntity<?> get(HttpServletRequest req) { return guard(req, this::view); }

    /** 保存。accessKey / secretKey 留空表示不修改（SK 不回显，页面里只会看到「已配置」）。 */
    @PutMapping("/settings")
    public ResponseEntity<?> save(@RequestBody JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            CloudConfigStore.Loaded loaded = store.load();
            CloudConfigStore.Config c = loaded.state() == CloudConfigStore.State.OK ? loaded.config() : new CloudConfigStore.Config();
            if (body.has("baseUrl")) c.baseUrl = checkedBaseUrl(text(body, "baseUrl"));
            String ak = text(body, "accessKey"), sk = text(body, "secretKey");
            if (!ak.isEmpty()) c.accessKey = checkedKey(ak, "AK");
            if (!sk.isEmpty() && !CloudConfigStore.SECRET_MASK.equals(sk)) c.secretKey = checkedKey(sk, "SK");
            if (body.has("adbEnabled")) c.adbEnabled = body.get("adbEnabled").asBoolean(false);
            if (c.adbEnabled && !c.hasCredentials()) throw bad("开启 ADB 通道前要先填好 AK 和 SK");
            try {
                store.save(c);
            } catch (java.io.IOException e) {
                throw bad("保存失败：" + e.getClass().getSimpleName());
            }
            log.info("云机平台配置已保存（凭据{}，ADB 通道{}）", c.hasCredentials() ? "已配置" : "未配置", c.adbEnabled ? "开启" : "关闭");
            return view();
        });
    }

    /**
     * 测试凭据：用填写的（或已保存的）AK/SK 签名调一次「查询板卡」，只读。
     * 401/403 = 凭据或权限不对；2xx 或 422（参数校验）= 签名通过。
     */
    @PostMapping("/test")
    public ResponseEntity<?> test(@RequestBody JsonNode body, HttpServletRequest req) {
        return guard(req, () -> {
            CloudConfigStore.Config saved = store.load().config();
            String base = body.has("baseUrl") && !text(body, "baseUrl").isEmpty() ? checkedBaseUrl(text(body, "baseUrl"))
                    : (saved.baseUrl == null || saved.baseUrl.isBlank() ? DEFAULT_BASE_URL : saved.baseUrl);
            String ak = text(body, "accessKey").isEmpty() ? saved.accessKey : checkedKey(text(body, "accessKey"), "AK");
            String skIn = text(body, "secretKey");
            String sk = skIn.isEmpty() || CloudConfigStore.SECRET_MASK.equals(skIn) ? saved.secretKey : checkedKey(skIn, "SK");
            if (ak == null || ak.isBlank() || sk == null || sk.isBlank()) throw bad("请先填写 AK 和 SK");
            long t0 = System.currentTimeMillis();
            int status = probe(base, ak.trim(), sk.trim());
            long ms = System.currentTimeMillis() - t0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", status == 200 || status == 202 || status == 422 || status == 400);
            m.put("httpStatus", status);
            m.put("elapsedMs", ms);
            m.put("message", switch (status) {
                case 200, 202, 422, 400 -> "连接成功，签名校验通过（" + ms + " ms）";
                case 401 -> "签名认证失败：请检查 AK、SK 是否填对（SK 是 Base64URL 的 43 位字符串），以及本机时间是否准确（误差需在 2 分钟内）";
                case 403 -> "凭据有效，但这个租户没有权限调用该接口";
                case 429 -> "请求太频繁，请稍后再试";
                default -> "平台返回 HTTP " + status;
            });
            return m;
        });
    }

    // ------------------------------------------------------------------

    Map<String, Object> view() {
        CloudConfigStore.Loaded loaded = store.load();
        CloudConfigStore.Config c = loaded.config();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fileState", loaded.state().name());
        m.put("baseUrl", c.baseUrl == null || c.baseUrl.isBlank() ? DEFAULT_BASE_URL : c.baseUrl);
        m.put("accessKey", maskAk(c.accessKey));
        m.put("secretConfigured", c.secretKey != null && !c.secretKey.isBlank());
        m.put("adbEnabled", c.adbEnabled);
        // 当前运行中的进程实际采用了什么（和保存的不一致说明还没重启）
        boolean runningAdb = Boolean.parseBoolean(env.getProperty("callfans.cloud.adb.enabled", "false"));
        boolean runningKeys = !env.getProperty("callfans.cloud.access-key", "").isBlank() && !env.getProperty("callfans.cloud.secret-key", "").isBlank();
        m.put("runningAdb", runningAdb);
        m.put("runningConfigured", runningKeys);
        m.put("pendingRestart", runningAdb != (c.adbEnabled && c.hasCredentials()) || runningKeys != c.hasCredentials()
                || !sameValue(env.getProperty("callfans.cloud.access-key", ""), c.accessKey));
        return m;
    }

    private static boolean sameValue(String a, String b) { return (a == null ? "" : a.trim()).equals(b == null ? "" : b.trim()); }

    /** AK 只露出头尾，其余打码。 */
    static String maskAk(String ak) {
        if (ak == null || ak.isBlank()) return "";
        String s = ak.trim();
        return s.length() <= 8 ? CloudConfigStore.SECRET_MASK : s.substring(0, 4) + "…" + s.substring(s.length() - 4);
    }

    private static String text(JsonNode n, String f) { return n.hasNonNull(f) ? n.get(f).asText("").trim() : ""; }

    static String checkedKey(String v, String what) {
        if (v.length() > 200 || v.chars().anyMatch(ch -> ch < 0x21 || ch > 0x7e)) throw bad(what + " 含有不允许的字符（只能是可见 ASCII，不含空格）");
        return v;
    }

    /** 只允许 https（本机调试可用 http://127.0.0.1 / localhost）；不带路径以外的奇怪内容。 */
    static String checkedBaseUrl(String v) {
        if (v.isEmpty()) return null;
        URI u;
        try { u = URI.create(v); } catch (Exception e) { throw bad("平台地址格式不对"); }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
        boolean local = host.equals("localhost") || host.equals("127.0.0.1");
        if (!(scheme.equals("https") || (scheme.equals("http") && local))) throw bad("平台地址必须是 https:// 开头（本机调试可用 http://127.0.0.1）");
        if (host.isEmpty() || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null) throw bad("平台地址只能是 https://域名 的形式，不要带账号或参数");
        return v.endsWith("/") ? v.substring(0, v.length() - 1) : v;
    }

    /** 用 AK/SK 签名发一次只读请求，返回 HTTP 状态；网络不通抛业务错误。 */
    int probe(String base, String ak, String sk) {
        try {
            byte[] raw = "{\"scroller\":{\"size\":1}}".getBytes(StandardCharsets.UTF_8);
            URI uri = URI.create(base + "/open-api/board/query");
            String ts = String.valueOf(System.currentTimeMillis());
            String host = uri.getHost().toLowerCase() + (uri.getPort() > 0 && !((uri.getScheme().equals("https") && uri.getPort() == 443) || (uri.getScheme().equals("http") && uri.getPort() == 80)) ? ":" + uri.getPort() : "");
            String canonical = String.join("\n", "HMAC-SHA-256", ak, ts, "POST", uri.getPath(), "", host, "application/json", sha256Hex(raw));
            byte[] key = java.util.Base64.getUrlDecoder().decode(sk);
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"));
            String sig = hex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
            HttpRequest r = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json").header("X-API-Algorithm", "HMAC-SHA-256")
                    .header("X-API-Access-Key", ak).header("X-API-Timestamp", ts).header("X-API-Signature", sig)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(raw)).build();
            return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build().send(r, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IllegalArgumentException e) {
            throw bad("SK 格式不对：应是 43 位的 Base64URL 字符串");
        } catch (java.io.IOException e) {
            throw bad("连不上云机平台（" + e.getClass().getSimpleName() + "），请检查地址和网络");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw bad("测试被中断");
        } catch (java.security.GeneralSecurityException e) {
            throw bad("签名失败");
        }
    }

    private static String sha256Hex(byte[] b) throws java.security.NoSuchAlgorithmException { return hex(java.security.MessageDigest.getInstance("SHA-256").digest(b)); }
    private static String hex(byte[] b) { StringBuilder sb = new StringBuilder(); for (byte x : b) sb.append(String.format("%02x", x)); return sb.toString(); }

    private static cn.callfans.commons.exception.BusinessException bad(String m) { return new cn.callfans.commons.exception.BusinessException(m); }

    private ResponseEntity<?> guard(HttpServletRequest req, java.util.function.Supplier<Object> body) {
        if (!LiteRuntimeSwitchController.isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200); m.put("msg", "ok"); m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (cn.callfans.commons.exception.BusinessException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            log.warn("云机平台设置接口失败：{}", e.getClass().getSimpleName());
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("msg", msg);
        return ResponseEntity.status(code == 403 ? 403 : code == 500 ? 500 : 400).body(m);
    }
}
