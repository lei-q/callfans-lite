package cn.callfans.admin.lite.team;

import cn.callfans.commons.utils.SecurityUtils;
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

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 成员端（被邀请的一方）的主机模式转发：当前登录用户启用了某台主机后，
 * 业务数据接口（{@code /social/**、/platform/**、/mcc/**、/cloud/**、/rpa-local/**}，团队管理接口除外）
 * 由本机后端带着成员令牌转发到主机的 {@code /team/api/**}，前端页面不用改就能看到主机的数据。
 * <p>
 * 登录、菜单、本机设置（{@code /auth/**、/lite/**}）和团队管理（{@code /social/team/**}）始终走本机；
 * 没有启用主机时完全直通。
 */
@Component
@Order(0)
public class LiteTeamProxyFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamProxyFilter.class);
    private static final int STREAM_LIMIT = 64 * 1024 * 1024;

    private final LiteTeamHostService hosts;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterTicketRegistry clusterTickets;

    public LiteTeamProxyFilter(LiteTeamHostService hosts) {
        this.hosts = hosts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
        String uri = req.getRequestURI();
        if (!LiteTeamRules.shouldProxy(uri)) {
            chain.doFilter(req, resp);
            return;
        }
        Long uid;
        try { uid = SecurityUtils.getUserId(); } catch (Exception e) { uid = null; }
        LiteTeamHostService.Host host = hosts.activeFor(uid);
        if (host == null && uid == null) host = hosts.activeAny();   // 图片 / 下载等不带令牌的 GET
        if (host == null) {
            chain.doFilter(req, resp);
            return;
        }
        try {
            forward(host, req, resp, uri);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.debug("转发到主机 {} 失败 {} {}：{}", host.hostUrl(), req.getMethod(), uri, e.toString());
            if (!resp.isCommitted()) {
                resp.reset();
                resp.setStatus(502);
                resp.setContentType("application/json;charset=UTF-8");
                String msg = sslProblem(e)
                        ? "主机证书校验失败：主机地址或证书已变化，请让主机重新提供邀请串"
                        : "主机不可达或连接已断开，请确认主机 Lite 正在运行且在同一局域网";
                resp.getWriter().write("{\"code\":502,\"msg\":\"" + msg + "\"}");
            }
        }
    }

    private void forward(LiteTeamHostService.Host host, HttpServletRequest req, HttpServletResponse resp, String uri) throws Exception {
        HttpClient client = hosts.client(host.fingerprint());
        String query = req.getQueryString();
        String target = host.hostUrl() + "/team/api" + uri + (query == null || query.isEmpty() ? "" : "?" + query);
        byte[] body = readBody(req);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(180));
        String ct = req.getContentType();
        if (ct != null && !ct.isBlank()) b.header("Content-Type", ct);
        String accept = req.getHeader("Accept");
        if (accept != null && !accept.isBlank()) b.header("Accept", accept);
        String lang = req.getHeader("Accept-Language");
        if (lang != null && !lang.isBlank()) b.header("Accept-Language", lang);
        String range = req.getHeader("Range");
        if (range != null && !range.isBlank()) b.header("Range", range);
        b.header("X-Team-Token", host.memberToken());
        b.method(req.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        HttpResponse<InputStream> r = client.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        if (clusterTickets != null && "POST".equalsIgnoreCase(req.getMethod()) && uri.endsWith("/stream-ticket") && r.statusCode() == 200) {
            // 主节点签发的投屏票据登记到本机，浏览器连本机 /lite-ws/device/{id} 时桥接到主节点
            String raw;
            try (InputStream in = r.body()) { raw = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
            try {
                var j = (com.fasterxml.jackson.databind.node.ObjectNode) new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
                String ticket = j.path("ticket").asText("");
                long hostDeviceId = hostDeviceId(uri);
                if (!ticket.isEmpty() && hostDeviceId > 0) {
                    int size = 720, fps = 30;
                    if (query != null) for (String kv : query.split("&")) {
                        int i = kv.indexOf('=');
                        if (i <= 0) continue;
                        try {
                            if ("size".equals(kv.substring(0, i))) size = Integer.parseInt(kv.substring(i + 1));
                            if ("fps".equals(kv.substring(0, i))) fps = Integer.parseInt(kv.substring(i + 1));
                        } catch (NumberFormatException ignored) { }
                    }
                    clusterTickets.putTeam(ticket, hostDeviceId, host.hostUrl(), host.fingerprint(), host.memberToken(), hostDeviceId, size, fps);
                    j.put("path", "/lite-ws/device/" + hostDeviceId);
                }
                byte[] out = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(j);
                resp.setStatus(200);
                resp.setContentType("application/json;charset=UTF-8");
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
        try (InputStream in = r.body(); OutputStream out = resp.getOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        }
    }

    private static byte[] readBody(HttpServletRequest req) throws IOException {
        String method = req.getMethod();
        if ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method) || "OPTIONS".equalsIgnoreCase(method)) return new byte[0];
        InputStream in = req.getInputStream();
        byte[] buf = in.readNBytes(STREAM_LIMIT);
        return buf;
    }

    private static long hostDeviceId(String uri) {
        try {
            String[] seg = uri.split("/");
            for (int i = 0; i + 1 < seg.length; i++) if ("device".equals(seg[i])) return Long.parseLong(seg[i + 1]);
        } catch (Exception ignored) { }
        return -1;
    }

    private static boolean sslProblem(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof SSLException) return true;
            if (c.getCause() == c) break;
        }
        return false;
    }
}
