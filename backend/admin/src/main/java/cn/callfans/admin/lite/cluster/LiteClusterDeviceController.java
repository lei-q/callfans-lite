package cn.callfans.admin.lite.cluster;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

/**
 * 归属于本节点的设备操作代理：对端节点请求 {@code /team/cluster/api/device/{deviceKey}/**}
 * （key 为序列号或 ip:port，URL 编码）→ 校验对端令牌与权限 → 找到本机 deviceId → 以本机 owner 身份回环调用
 * 现有 {@code /social/lite/device/{id}/**} 并原样流式返回（截图 / 输入 / 剪贴板 / 工具 / 文件 / stream-ticket）。
 */
@RestController
public class LiteClusterDeviceController {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterDeviceController.class);
    private static final String PREFIX = "/team/cluster/api/device/";
    private static final Set<String> ALLOWED_HEADS = Set.of("screen", "input", "stream-ticket", "clipboard", "action", "apps", "apk", "files", "share");
    private static final int BODY_LIMIT = 512 * 1024 * 1024;

    private final LiteClusterPeerService peers;
    private final LiteClusterDeviceService devices;
    private final ISysUserService userService;
    private final UserDetailsServiceImpl userDetails;
    private final TokenService tokenService;
    private final int serverPort;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterAuditService audit;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private volatile String ownerToken;
    private volatile long ownerTokenUserId = -1;

    public LiteClusterDeviceController(LiteClusterPeerService peers, LiteClusterDeviceService devices,
                                       ISysUserService userService, UserDetailsServiceImpl userDetails,
                                       TokenService tokenService, @Value("${server.port:13200}") int serverPort) {
        this.peers = peers;
        this.devices = devices;
        this.userService = userService;
        this.userDetails = userDetails;
        this.tokenService = tokenService;
        this.serverPort = serverPort;
    }

    @RequestMapping("/team/cluster/api/device/**")
    public void device(HttpServletRequest req, HttpServletResponse resp,
                       @RequestHeader(value = "X-Cluster-Token", required = false) String token) throws IOException {
        LiteClusterPeerService.Peer peer = peers.authenticate(token);
        if (peer == null) { writeJson(resp, 401, "节点身份无效"); return; }
        String uri = req.getRequestURI();
        if (!uri.startsWith(PREFIX)) { writeJson(resp, 404, "接口不存在"); return; }
        String restPath = uri.substring(PREFIX.length());
        int slash = restPath.indexOf('/');
        if (slash <= 0) { writeJson(resp, 404, "缺少设备操作路径"); return; }
        String key = decode(restPath.substring(0, slash));
        String suffix = restPath.substring(slash);
        if (suffix.contains("..") || suffix.contains("\\") || suffix.contains("//")) { writeJson(resp, 400, "路径不合法"); return; }
        int seg = suffix.indexOf('/', 1);
        String head = seg < 0 ? suffix.substring(1) : suffix.substring(1, seg);
        if (!ALLOWED_HEADS.contains(head)) { writeJson(resp, 403, "不支持的设备操作"); return; }
        if (!devices.peerCanAccess(peer.nodeId(), key)) {
            if (!isRead(req.getMethod()) && audit != null) audit.recordPeer(peer, "device." + req.getMethod(), key + suffix, "拒绝：未授权设备");
            writeJson(resp, 403, "该节点未被授权访问此设备");
            return;
        }
        if (!LiteClusterPeerService.methodAllowed(peer.permission(), req.getMethod(), suffix)) {
            if (!isRead(req.getMethod()) && audit != null) audit.recordPeer(peer, "device." + req.getMethod(), key + suffix, "拒绝：只读");
            writeJson(resp, 403, "该节点是只读权限，不能执行这个操作");
            return;
        }
        boolean readOnlyDevice = devices.isDeviceReadOnly(key);
        boolean mutatingCall = !isRead(req.getMethod());
        boolean viewTicket = "POST".equalsIgnoreCase(req.getMethod()) && "/stream-ticket".equals(suffix);
        if (readOnlyDevice && mutatingCall && !viewTicket) {
            if (audit != null) audit.recordPeer(peer, "device." + req.getMethod(), key + suffix, "拒绝：设备只读");
            writeJson(resp, 403, "该共享设备为只读，只能查看投屏，不能执行控制或任务");
            return;
        }
        Long localId = devices.findSharedLocalDeviceId(key);
        if (localId == null) { writeJson(resp, 404, "设备不在本节点或未开启集群共享"); return; }
        boolean mutating = !isRead(req.getMethod());
        try {
            forward(localId, suffix, req, resp);
            if (mutating && audit != null) audit.recordPeer(peer, "device." + req.getMethod(), key + suffix, "HTTP " + resp.getStatus());
        } catch (Exception e) {
            log.warn("代执行设备操作失败 {} {}：{}", req.getMethod(), suffix, e.toString());
            if (mutating && audit != null) audit.recordPeer(peer, "device." + req.getMethod(), key + suffix, "失败：" + e.getClass().getSimpleName());
            if (!resp.isCommitted()) writeJson(resp, 502, "本节点处理设备请求失败：" + e.getClass().getSimpleName());
        }
    }

    private static boolean isRead(String method) {
        String m = method == null ? "" : method.toUpperCase();
        return "GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m);
    }

    private void forward(long localId, String suffix, HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String query = req.getQueryString();
        String target = "http://127.0.0.1:" + serverPort + "/social/lite/device/" + localId + suffix
                + (query == null || query.isEmpty() ? "" : "?" + query);
        String method = req.getMethod();
        byte[] body = ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method))
                ? new byte[0] : req.getInputStream().readNBytes(BODY_LIMIT);
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(180));
            copyHeader(req, b, "Content-Type");
            copyHeader(req, b, "Accept");
            copyHeader(req, b, "Accept-Language");
            copyHeader(req, b, "Range");
            b.header("Authorization", "Bearer " + ownerToken());
            b.method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<InputStream> r = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() == 401 && attempt == 0) {
                try (InputStream ignored = r.body()) { }
                clearOwnerToken();
                continue;
            }
            resp.setStatus(r.statusCode());
            r.headers().firstValue("Content-Type").ifPresent(v -> resp.setContentType(v));
            r.headers().firstValue("Content-Disposition").ifPresent(v -> resp.setHeader("Content-Disposition", v));
            r.headers().firstValue("Cache-Control").ifPresent(v -> resp.setHeader("Cache-Control", v));
            r.headers().firstValue("X-Screen-Width").ifPresent(v -> resp.setHeader("X-Screen-Width", v));
            r.headers().firstValue("X-Screen-Height").ifPresent(v -> resp.setHeader("X-Screen-Height", v));
            r.headers().firstValue("Access-Control-Expose-Headers").ifPresent(v -> resp.setHeader("Access-Control-Expose-Headers", v));
            try (InputStream in = r.body(); OutputStream out = resp.getOutputStream()) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                    out.flush();
                }
            }
            return;
        }
    }

    private static void copyHeader(HttpServletRequest req, HttpRequest.Builder b, String name) {
        String v = req.getHeader(name);
        if (v != null && !v.isBlank()) b.header(name, v);
    }

    private synchronized String ownerToken() {
        if (ownerToken != null && ownerTokenUserId == 1L) return ownerToken;
        SysUser u = userService.selectUserById(1L);
        if (u == null) throw new IllegalStateException("本机管理员用户不存在");
        LoginUser lu = (LoginUser) userDetails.createLoginUser(u);
        ownerToken = tokenService.createToken(lu);
        ownerTokenUserId = 1L;
        return ownerToken;
    }

    private synchronized void clearOwnerToken() {
        ownerToken = null;
        ownerTokenUserId = -1;
    }

    private static void writeJson(HttpServletResponse resp, int status, String msg) throws IOException {
        if (resp.isCommitted()) return;
        resp.reset();
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getWriter().write(new ObjectMapper().writeValueAsString(Map.of("code", status, "msg", msg)));
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return s; }
    }
}
