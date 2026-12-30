package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 远端设备请求代理：{@code /social/lite/device/{id}/**} 若设备归属远端节点：
 * <ul>
 *   <li>WiFi（ip:port）设备且投屏/控制类接口：先尝试本机 adb 直连，成功则放行给本机现有控制器；</li>
 *   <li>否则（USB 或 WiFi 直连失败）代理到归属节点 {@code /team/cluster/api/device/{key}/**}；</li>
 *   <li>stream-ticket 响应里的票据记到本机映射并改写 path，使浏览器仍连本机 {@code /lite-ws/device/{id}}。</li>
 * </ul>
 */
@Component
@Order(1)
public class ClusterDeviceProxyFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(ClusterDeviceProxyFilter.class);
    private static final Pattern PATH = Pattern.compile("^/social/lite/device/(\\d+)(/.*)?$");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int BODY_LIMIT = 256 * 1024 * 1024;

    private final ClusterDeviceRouter router;
    private final ClusterAdbDirect adbDirect;
    private final ClusterTicketRegistry tickets;
    private final LiteClusterPeerService peers;

    public ClusterDeviceProxyFilter(ClusterDeviceRouter router, ClusterAdbDirect adbDirect, ClusterTicketRegistry tickets,
                                    LiteClusterPeerService peers) {
        this.router = router;
        this.adbDirect = adbDirect;
        this.tickets = tickets;
        this.peers = peers;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
        String uri = req.getRequestURI();
        Matcher m = PATH.matcher(uri);
        if (!m.matches()) { chain.doFilter(req, resp); return; }
        long deviceId;
        try { deviceId = Long.parseLong(m.group(1)); } catch (NumberFormatException e) { chain.doFilter(req, resp); return; }
        String suffix = m.group(2) == null ? "" : m.group(2);
        ClusterDeviceRouter.RemoteTarget target;
        try { target = router.resolve(deviceId); } catch (Exception e) { target = null; }
        if (target == null) { chain.doFilter(req, resp); return; }
        if (!target.resolvable()) {
            log.info("共享设备请求无法解析归属节点：deviceId={}（设备所属节点可能已被移除或未同步引用）", deviceId);
            writeJson(resp, 502, "设备归属节点当前不可达（节点可能离线，或设备已不存在）");
            return;
        }
        if (target.missing()) {
            writeJson(resp, 404, "设备已结束集群共享或不存在");
            return;
        }
        if ("wifi".equalsIgnoreCase(target.connectionType()) && !target.busy()
                && ClusterDeviceRouter.allowsWifiDirect(suffix) && adbDirect.ensure(target.deviceKey())) {
            chain.doFilter(req, resp);
            return;
        }
        try {
            proxy(target, deviceId, suffix, req, resp);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.debug("代理远端设备请求失败 {} {}：{}", req.getMethod(), uri, e.toString());
            if (!resp.isCommitted()) writeJson(resp, 502, "代理到设备归属节点失败：" + e.getClass().getSimpleName());
        }
    }

    private void proxy(ClusterDeviceRouter.RemoteTarget t, long deviceId, String suffix, HttpServletRequest req, HttpServletResponse resp) throws Exception {
        LiteClusterPeerService.Peer peer = t.peer();
        String query = req.getQueryString();
        String keyEnc = URLEncoder.encode(t.deviceKey(), StandardCharsets.UTF_8).replace("+", "%20");
        String targetUrl = peer.baseUrl() + "/team/cluster/api/device/" + keyEnc + suffix
                + (query == null || query.isEmpty() ? "" : "?" + query);
        String method = req.getMethod();
        byte[] body = ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method))
                ? new byte[0] : req.getInputStream().readNBytes(BODY_LIMIT);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(targetUrl)).timeout(Duration.ofSeconds(180));
        copy(req, b, "Content-Type");
        copy(req, b, "Accept");
        copy(req, b, "Accept-Language");
        copy(req, b, "Range");
        b.header("X-Cluster-Token", peer.tokenOut());
        b.method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        HttpClient client = peers.client(peer.fingerprint());
        HttpResponse<InputStream> r = client.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        boolean ticketCall = "/stream-ticket".equals(suffix) && "POST".equalsIgnoreCase(method) && r.statusCode() == 200;
        if (ticketCall) {
            String raw;
            try (InputStream in = r.body()) { raw = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
            try {
                ObjectNode j = (ObjectNode) JSON.readTree(raw);
                String ticket = j.path("ticket").asText("");
                if (!ticket.isEmpty()) {
                    int[] sf = parseSizeFps(query);
                    tickets.putCluster(ticket, deviceId, peer, t.deviceKey(), sf[0], sf[1]);
                    j.put("path", "/lite-ws/device/" + deviceId);
                }
                byte[] out = JSON.writeValueAsBytes(j);
                resp.setStatus(200);
                resp.setContentType("application/json;charset=UTF-8");
                resp.setContentLength(out.length);
                resp.getOutputStream().write(out);
                return;
            } catch (Exception e) {
                resp.setStatus(200);
                resp.setContentType("application/json;charset=UTF-8");
                resp.getWriter().write(raw);
                return;
            }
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
    }

    private static int[] parseSizeFps(String query) {
        int size = 720, fps = 30;
        if (query != null) {
            for (String kv : query.split("&")) {
                int i = kv.indexOf('=');
                if (i <= 0) continue;
                String k = kv.substring(0, i), v = kv.substring(i + 1);
                try {
                    if ("size".equals(k)) size = Integer.parseInt(v);
                    if ("fps".equals(k)) fps = Integer.parseInt(v);
                } catch (NumberFormatException ignored) { }
            }
        }
        return new int[]{size, fps};
    }

    private static void copy(HttpServletRequest req, HttpRequest.Builder b, String name) {
        String v = req.getHeader(name);
        if (v != null && !v.isBlank()) b.header(name, v);
    }

    private static void writeJson(HttpServletResponse resp, int status, String msg) throws IOException {
        if (resp.isCommitted()) return;
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getWriter().write(JSON.writeValueAsString(java.util.Map.of("code", status, "msg", msg)));
    }
}
