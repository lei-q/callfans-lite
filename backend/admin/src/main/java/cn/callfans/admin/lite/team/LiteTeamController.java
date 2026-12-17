package cn.callfans.admin.lite.team;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 团队共享（主机模式）接口。分三类：
 * <ol>
 *   <li><b>主机管理</b> {@code /social/team/**}（本机、需登录、仅管理员）：建团队、生成邀请串、看/移除成员、停止共享；</li>
 *   <li><b>成员端</b> {@code /social/team/host/**}（本机、需登录）：用邀请串加入主机、切换 / 退出主机模式；</li>
 *   <li><b>主机对外</b> {@code /team/**}（只在团队端口、HTTPS）：加入、退出、探活，以及 {@code /team/api/**}
 *       把成员的数据请求以主机用户身份转发给本机业务接口。</li>
 * </ol>
 */
@RestController
public class LiteTeamController {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamController.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final LiteTeamService service;
    private final LiteTeamHostService hosts;
    private final LiteTeamServer server;
    private final JdbcTemplate jdbc;
    private final ISysUserService userService;
    private final UserDetailsServiceImpl userDetails;
    private final TokenService tokenService;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .version(HttpClient.Version.HTTP_1_1).build();
    private final int serverPort;

    /** 主机用户（team.owner_user_id）的本机会话令牌，用于回环转发；401 时丢弃重建 */
    private volatile String ownerToken;
    private volatile long ownerTokenUserId = -1;

    public LiteTeamController(LiteTeamService service, LiteTeamHostService hosts, LiteTeamServer server, JdbcTemplate jdbc,
                              ISysUserService userService, UserDetailsServiceImpl userDetails, TokenService tokenService,
                              @Value("${server.port:13200}") int serverPort) {
        this.service = service;
        this.hosts = hosts;
        this.server = server;
        this.jdbc = jdbc;
        this.userService = userService;
        this.userDetails = userDetails;
        this.tokenService = tokenService;
        this.serverPort = serverPort;
    }

    // ───────────────────────── 主机管理（本机管理员） ─────────────────────────

    private static Long currentUserId() {
        try { return SecurityUtils.getUserId(); } catch (Exception e) { return null; }
    }

    private static boolean isAdmin(Long userId) {
        return userId != null && SecurityUtils.isAdmin(userId);
    }

    @GetMapping("/social/team/status")
    public AjaxResult<?> status() {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        boolean admin = isAdmin(uid);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("canManage", admin);
        LiteTeamService.Team t = service.team();
        if (t != null) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("id", t.id());
            tm.put("name", t.name());
            tm.put("permission", t.permission());
            tm.put("createdAt", t.createdAt());
            out.put("team", tm);
        } else {
            out.put("team", null);
        }
        if (admin) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("enabled", server.isEnabled());
            s.put("port", server.port());
            s.put("urls", server.urls());
            s.put("fingerprint", server.fingerprint());
            out.put("server", s);
        }
        return AjaxResult.success(out);
    }

    @PostMapping("/social/team")
    public AjaxResult<?> save(@RequestBody Map<String, Object> body) {
        Long uid = currentUserId();
        if (!isAdmin(uid)) return AjaxResult.error(403, "只有主机管理员可以管理团队共享");
        try {
            String name = body.get("name") == null ? null : String.valueOf(body.get("name"));
            String permission = body.get("permission") == null ? null : String.valueOf(body.get("permission"));
            return AjaxResult.success(service.save(name, permission, uid));
        } catch (Exception e) {
            log.warn("保存团队失败：{}", e.toString());
            return AjaxResult.error("保存团队失败：" + e.getMessage());
        }
    }

    @PostMapping("/social/team/invite")
    public AjaxResult<?> invite(@RequestBody(required = false) Map<String, Object> body) {
        Long uid = currentUserId();
        if (!isAdmin(uid)) return AjaxResult.error(403, "只有主机管理员可以生成邀请码");
        try {
            String permission = body == null || body.get("permission") == null ? null : String.valueOf(body.get("permission"));
            Long hours = null;
            if (body != null && body.get("hours") instanceof Number n) hours = n.longValue();
            LiteTeamService.InviteResult r = service.createInvite(uid, permission, hours);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", r.code());
            out.put("invite", r.invite());
            out.put("expiresAt", r.expiresAt());
            out.put("permission", r.permission());
            out.put("urls", r.urls());
            return AjaxResult.success(out);
        } catch (IllegalStateException e) {
            return AjaxResult.error(e.getMessage());
        } catch (Exception e) {
            log.warn("生成团队邀请失败：{}", e.toString());
            return AjaxResult.error("生成邀请失败：" + e.getMessage());
        }
    }

    @GetMapping("/social/team/members")
    public AjaxResult<?> members() {
        Long uid = currentUserId();
        if (!isAdmin(uid)) return AjaxResult.error(403, "只有主机管理员可以查看团队成员");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> m : service.members()) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", m.get("id"));
            v.put("name", m.get("name"));
            v.put("username", m.get("username"));
            v.put("realm", m.get("realm"));
            v.put("permission", m.get("permission"));
            v.put("status", m.get("status"));
            v.put("clientIp", m.get("client_ip"));
            v.put("joinedAt", m.get("joined_at"));
            v.put("lastSeenAt", m.get("last_seen_at"));
            out.add(v);
        }
        return AjaxResult.success(out);
    }

    @PostMapping("/social/team/members/{id}/revoke")
    public AjaxResult<?> revoke(@PathVariable long id) {
        Long uid = currentUserId();
        if (!isAdmin(uid)) return AjaxResult.error(403, "只有主机管理员可以移除团队成员");
        boolean ok = service.revoke(id);
        return ok ? AjaxResult.success(Map.of("revoked", true)) : AjaxResult.error("成员不存在或已被移除");
    }

    @PostMapping("/social/team/off")
    public AjaxResult<?> off() {
        Long uid = currentUserId();
        if (!isAdmin(uid)) return AjaxResult.error(403, "只有主机管理员可以停止团队共享");
        service.disableServer();
        return AjaxResult.success(Map.of("enabled", false));
    }

    // ───────────────────────── 成员端（本机用户） ─────────────────────────

    @GetMapping("/social/team/host/list")
    public AjaxResult<?> hostList() {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        List<Map<String, Object>> list = hosts.list(uid);
        Map<String, Object> out = new LinkedHashMap<>();
        Long activeId = null;
        for (Map<String, Object> m : list) {
            if (Boolean.TRUE.equals(m.get("active"))) activeId = ((Number) m.get("id")).longValue();
        }
        // 给每台主机补一个在线状态（短超时探活）
        for (Map<String, Object> m : list) {
            long id = ((Number) m.get("id")).longValue();
            LiteTeamHostService.Host h = hosts.byId(uid, id);
            m.put("online", h != null && hosts.ping(h));
        }
        out.put("hosts", list);
        out.put("activeId", activeId);
        return AjaxResult.success(out);
    }

    @PostMapping("/social/team/host/join")
    public AjaxResult<?> hostJoin(@RequestBody Map<String, Object> body) {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        try {
            String invite = body.get("invite") == null ? null : String.valueOf(body.get("invite"));
            // 成员身份取自本机当前登录的平台账号（没有绑定过平台账号时用本机用户资料）
            String username = null, display = null, realm = null;
            List<Map<String, Object>> idn = jdbc.queryForList(
                    "SELECT username, display_name, realm FROM cloud_identity WHERE local_user_id = ? ORDER BY last_login_at DESC LIMIT 1", uid);
            if (!idn.isEmpty()) {
                Map<String, Object> r = idn.get(0);
                username = r.get("username") == null ? null : String.valueOf(r.get("username"));
                display = r.get("display_name") == null ? null : String.valueOf(r.get("display_name"));
                realm = r.get("realm") == null ? null : String.valueOf(r.get("realm"));
            }
            SysUser u = userService.selectUserById(uid);
            if (display == null || display.isBlank()) display = u == null ? "成员" : (u.getNickName() != null ? u.getNickName() : u.getUserName());
            if (username == null || username.isBlank()) username = u == null ? null : u.getUserName();
            Map<String, Object> joined = hosts.join(uid, invite, display, username, realm);
            return AjaxResult.success(joined);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return AjaxResult.error(e.getMessage());
        } catch (Exception e) {
            log.warn("加入主机失败：{}", e.toString());
            return AjaxResult.error("加入主机失败：" + e.getMessage());
        }
    }

    @PostMapping("/social/team/host/{id}/activate")
    public AjaxResult<?> hostActivate(@PathVariable long id) {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        try {
            hosts.activate(uid, id);
            return AjaxResult.success(Map.of("activeId", id));
        } catch (Exception e) {
            return AjaxResult.error(e.getMessage());
        }
    }

    @PostMapping("/social/team/host/deactivate")
    public AjaxResult<?> hostDeactivate() {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        hosts.deactivate(uid);
        return AjaxResult.success(Map.of("activeId", ""));
    }

    @DeleteMapping("/social/team/host/{id}")
    public AjaxResult<?> hostRemove(@PathVariable long id) {
        Long uid = currentUserId();
        if (uid == null) return AjaxResult.error(401, "请先登录");
        hosts.remove(uid, id);
        return AjaxResult.success(Map.of("removed", true));
    }

    // ───────────────────────── 主机对外（团队端口，HTTPS） ─────────────────────────

    @GetMapping("/team/ping")
    public Map<String, Object> ping() {
        return Map.of("ok", true);
    }

    @PostMapping("/team/join")
    public ResponseEntity<Map<String, Object>> join(@RequestBody(required = false) Map<String, Object> body, HttpServletRequest req) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            if (!server.isEnabled()) return ResponseEntity.status(404).body(Map.of("code", 404, "msg", "主机没有开启团队共享"));
            String code = body == null || body.get("code") == null ? null : String.valueOf(body.get("code"));
            String name = body == null || body.get("name") == null ? null : String.valueOf(body.get("name"));
            String username = body == null || body.get("username") == null ? null : String.valueOf(body.get("username"));
            String realm = body == null || body.get("realm") == null ? null : String.valueOf(body.get("realm"));
            LiteTeamService.JoinResult r = service.join(code, name, username, realm, req.getRemoteAddr());
            out.put("code", 200);
            out.put("memberId", r.memberId());
            out.put("teamId", r.teamId());
            out.put("teamName", r.teamName());
            out.put("token", r.token());
            out.put("permission", r.permission());
            return ResponseEntity.ok(out);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(409).body(Map.of("code", 409, "msg", e.getMessage()));
        } catch (Exception e) {
            log.warn("团队成员加入失败：{}", e.toString());
            return ResponseEntity.status(500).body(Map.of("code", 500, "msg", "主机处理加入请求失败"));
        }
    }

    @PostMapping("/team/leave")
    public Map<String, Object> leave(@RequestHeader(value = "X-Team-Token", required = false) String token) {
        service.leave(token);
        return Map.of("code", 200);
    }

    /** 成员端「把主机资源拉到本机」：列出主机上可拉取的账号 / 代理 / 设备（分页 + 关键字）。 */
    @PostMapping("/team/pull/list")
    public ResponseEntity<Map<String, Object>> pullList(@RequestHeader(value = "X-Team-Token", required = false) String token,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        LiteTeamService.Member member = service.authenticate(token);
        if (member == null) return ResponseEntity.status(401).body(Map.of("code", 401, "msg", "成员身份已失效或已被移除，请让主机重新邀请"));
        if (!server.isEnabled()) return ResponseEntity.status(404).body(Map.of("code", 404, "msg", "主机没有开启团队共享"));
        try {
            String type = body == null || body.get("type") == null ? null : String.valueOf(body.get("type"));
            String keyword = body == null || body.get("keyword") == null ? null : String.valueOf(body.get("keyword"));
            int page = intOf(body == null ? null : body.get("current"), intOf(body == null ? null : body.get("page"), 1));
            int size = intOf(body == null ? null : body.get("size"), 20);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.putAll(service.listExportable(type, keyword, page, size));
            return ResponseEntity.ok(out);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("code", 400, "msg", e.getMessage()));
        } catch (Exception e) {
            log.warn("团队资源列表失败：{}", e.toString());
            return ResponseEntity.status(500).body(Map.of("code", 500, "msg", "主机读取资源列表失败"));
        }
    }

    /** 成员端「把主机资源拉到本机」：按 id 导出资源的完整行（设备额外带 ARM 服务器 / 节点引用）。 */
    @PostMapping("/team/export")
    public ResponseEntity<Map<String, Object>> exportRows(@RequestHeader(value = "X-Team-Token", required = false) String token,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        LiteTeamService.Member member = service.authenticate(token);
        if (member == null) return ResponseEntity.status(401).body(Map.of("code", 401, "msg", "成员身份已失效或已被移除，请让主机重新邀请"));
        if (!server.isEnabled()) return ResponseEntity.status(404).body(Map.of("code", 404, "msg", "主机没有开启团队共享"));
        try {
            String type = body == null || body.get("type") == null ? null : String.valueOf(body.get("type"));
            List<Long> ids = parseIds(body == null ? null : body.get("ids"));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.putAll(service.exportRows(type, ids));
            return ResponseEntity.ok(out);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(Map.of("code", 400, "msg", e.getMessage()));
        } catch (Exception e) {
            log.warn("团队资源导出失败：{}", e.toString());
            return ResponseEntity.status(500).body(Map.of("code", 500, "msg", "主机导出资源失败"));
        }
    }

    private static int intOf(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s && !s.isBlank()) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) { }
        }
        return def;
    }

    private static List<Long> parseIds(Object raw) {
        List<Long> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object x : list) {
                Long id = null;
                if (x instanceof Number n) id = n.longValue();
                else if (x instanceof String s && s.trim().matches("\\d{1,18}")) id = Long.parseLong(s.trim());
                if (id == null || id <= 0) throw new IllegalArgumentException("资源 id 不合法");
                out.add(id);
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("请选择要拉到本机的资源");
        return out;
    }

    /**
     * 成员的数据请求入口：校验成员令牌与权限 → 以主机用户身份转发给本机业务后端 → 原样流式返回。
     * 支持 GET/POST/PUT/DELETE/PATCH，响应按流拷贝（SSE 事件流也能用）。
     */
    @RequestMapping("/team/api/**")
    public void api(HttpServletRequest req, HttpServletResponse resp,
                    @RequestHeader(value = "X-Team-Token", required = false) String token) throws java.io.IOException {
        if (!server.isEnabled()) { writeJson(resp, 404, "主机没有开启团队共享"); return; }
        LiteTeamService.Member member = service.authenticate(token);
        if (member == null) { writeJson(resp, 401, "成员身份已失效或已被移除，请让主机重新邀请"); return; }
        String uri = req.getRequestURI();
        String path = uri.substring("/team/api".length());
        String decoded;
        try { decoded = URLDecoder.decode(path, StandardCharsets.UTF_8); } catch (Exception e) { decoded = path; }
        if (!LiteTeamRules.hostAllows(path) || !LiteTeamRules.hostAllows(decoded)) {
            writeJson(resp, 403, "主机没有开放这个接口");
            return;
        }
        if (!LiteTeamRules.methodAllowed(member.permission(), req.getMethod())) {
            writeJson(resp, 403, "你在团队里是只读权限，不能执行修改操作");
            return;
        }
        LiteTeamService.Team team = service.team();
        if (team == null) { writeJson(resp, 404, "主机团队不存在"); return; }
        try {
            forwardToHost(team.ownerUserId(), req, resp, path);
        } catch (Exception e) {
            log.warn("转发成员请求失败 {} {}：{}", req.getMethod(), path, e.toString());
            if (!resp.isCommitted()) writeJson(resp, 502, "主机处理请求失败：" + e.getClass().getSimpleName());
        }
    }

    private void forwardToHost(long ownerUserId, HttpServletRequest req, HttpServletResponse resp, String path) throws Exception {
        String query = req.getQueryString();
        String target = "http://127.0.0.1:" + serverPort + path + (query == null || query.isEmpty() ? "" : "?" + query);
        byte[] body = req.getInputStream().readAllBytes();
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target));
            String ct = req.getContentType();
            if (ct != null && !ct.isBlank()) b.header("Content-Type", ct);
            String accept = req.getHeader("Accept");
            if (accept != null && !accept.isBlank()) b.header("Accept", accept);
            String lang = req.getHeader("Accept-Language");
            if (lang != null && !lang.isBlank()) b.header("Accept-Language", lang);
            String range = req.getHeader("Range");
            if (range != null && !range.isBlank()) b.header("Range", range);
            b.header("Authorization", "Bearer " + ownerToken(ownerUserId));
            b.method(req.getMethod(), body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
            HttpResponse<InputStream> r = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() == 401 && attempt == 0) {
                try (InputStream ignored = r.body()) { /* drain */ }
                clearOwnerToken();
                continue;
            }
            resp.setStatus(r.statusCode());
            String respCt = r.headers().firstValue("Content-Type").orElse(null);
            if (respCt != null) resp.setContentType(respCt);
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
            return;
        }
    }

    private synchronized String ownerToken(long ownerUserId) {
        if (ownerToken != null && ownerTokenUserId == ownerUserId) return ownerToken;
        SysUser u = userService.selectUserById(ownerUserId);
        if (u == null) throw new IllegalStateException("主机用户不存在");
        LoginUser lu = (LoginUser) userDetails.createLoginUser(u);
        String t = tokenService.createToken(lu);
        ownerToken = t;
        ownerTokenUserId = ownerUserId;
        return t;
    }

    private synchronized void clearOwnerToken() {
        ownerToken = null;
        ownerTokenUserId = -1;
    }

    private static void writeJson(HttpServletResponse resp, int status, String msg) throws java.io.IOException {
        if (resp.isCommitted()) return;
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getWriter().write(JSON.writeValueAsString(Map.of("code", status, "msg", msg)));
    }
}
