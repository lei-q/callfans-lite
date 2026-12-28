package cn.callfans.admin.lite;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.local.ISysUserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 平台账号登录 / 注册 / 找回密码（设计见 design/登录注册对接方案.md）。
 * <ul>
 *   <li>登录：授权码 + PKCE（S256），走 Keycloak {@code consumer} Realm 的公开客户端 {@code callfans-lite-desktop}
 *       （平台禁止密码模式，Lite 不接触密码）。回调就是本机后端 {@code http://127.0.0.1:<端口>/auth/cloud/callback}；
 *       校验 id_token（RS256 签名、iss、aud/azp、nonce、exp）后映射成本机用户并签发本机会话。</li>
 *   <li>注册 / 找回密码：转发到平台 {@code /api/v1/public/consumer/**}，原样透传状态码与错误体（前端按 {@code code} 分支）。</li>
 *   <li>本机数据（设备、任务）挂在 user_id=1 名下，平台账号<b>可以随时切换</b>：个人、企业账号都能登录，
 *       换账号时把 cloud_identity 那一行改绑到新账号，菜单权限换成新账号的（新账号权限读不到就拒绝登录，不会换绑）。</li>
 * </ul>
 * 只接受来自本机回环地址的请求；令牌、验证码、密码不进日志；不保存平台的 refresh token（本机会话独立于平台令牌）。
 */
@RestController
@RequestMapping("/auth/cloud")
public class LiteCloudAuthController {
    private static final Logger log = LoggerFactory.getLogger(LiteCloudAuthController.class);
    private static final SecureRandom RNG = new SecureRandom();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final ISysUserService userService;
    private final UserDetailsServiceImpl userDetails;
    private final TokenService tokenService;
    private final cn.callfans.framework.local.LocalMenuService menus;
    private final LiteMenuAccess menuAccess;
    private final LiteRoleRegistry roleRegistry;
    private final LiteCloudTokens tokens;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Value("${callfans.lite.cloud.issuer:https://sso.callfansai.com/realms/consumer}") private String issuer;
    @Value("${callfans.lite.cloud.client-id:callfans-lite-desktop}") private String clientId;
    @Value("${callfans.lite.cloud.api-base:https://account.callfansai.com/api/v1}") private String apiBase;
    @Value("${callfans.lite.cloud.business.issuer:https://sso.callfansai.com/realms/business}") private String bizIssuer;
    @Value("${callfans.lite.cloud.business.client-id:callfans-lite-business}") private String bizClientId;
    @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}") private String bizApiBase;

    /** 一个 Realm 的接入参数：个人（consumer）与企业租户（business）各用一个客户端。 */
    record R(String id, String issuer, String clientId, String apiBase) { }

    private R realm(String id) {
        return "business".equals(id) ? new R("business", bizIssuer, bizClientId, bizApiBase) : new R("consumer", issuer, clientId, apiBase);
    }

    /** mode = app：回调直接 302 回本应用的页面（登录窗口在应用里）；browser：回调写一张「请回到应用」的页面，票据留给应用轮询领取。 */
    private record Pending(String realm, String verifier, String nonce, String redirectUri, String mode, long exp) { }
    private record Ticket(long userId, long exp) { }
    /** 浏览器登录完成后留给应用的领取箱（应用轮询 /pending 取走一次）。 */
    private record AppResult(String ticket, String error, long exp) { }
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicReference<AppResult> appResult = new java.util.concurrent.atomic.AtomicReference<>();
    private final Map<String, JsonNode> jwksByIssuer = new ConcurrentHashMap<>();
    private final Map<String, Long> jwksAtByIssuer = new ConcurrentHashMap<>();

    public LiteCloudAuthController(JdbcTemplate jdbc, PasswordEncoder encoder, ISysUserService userService,
                                   UserDetailsServiceImpl userDetails, TokenService tokenService,
                                   cn.callfans.framework.local.LocalMenuService menus, LiteMenuAccess menuAccess,
                                   LiteRoleRegistry roleRegistry, LiteCloudTokens tokens) {
        this.menus = menus;
        this.menuAccess = menuAccess;
        this.roleRegistry = roleRegistry;
        this.tokens = tokens;
        this.jdbc = jdbc; this.encoder = encoder; this.userService = userService;
        this.userDetails = userDetails; this.tokenService = tokenService;
    }

    // ───────────────────────── 登录 ─────────────────────────

    private String authorizeUrl(R rm, String state, String nonce, String verifier, String redirect, String hint) {
        StringBuilder url = new StringBuilder(rm.issuer()).append("/protocol/openid-connect/auth")
                .append("?client_id=").append(enc(rm.clientId()))
                .append("&response_type=code&scope=").append(enc("openid profile email"))
                .append("&redirect_uri=").append(enc(redirect))
                .append("&state=").append(state).append("&nonce=").append(nonce)
                .append("&code_challenge=").append(s256(verifier)).append("&code_challenge_method=S256")
                .append("&prompt=login");
        if (hint != null && !hint.isBlank() && hint.length() <= 100) url.append("&login_hint=").append(enc(hint));
        return url.toString();
    }

    /**
     * 生成授权地址（「用浏览器登录」）。mode=browser 时回调不跳应用页面，而是把票据留在 /pending 等应用来取
     * （桌面外壳会把非本机地址的跳转交给系统浏览器，回调落在浏览器里，应用自己是收不到的）。
     */
    @GetMapping("/start")
    public ResponseEntity<Map<String, Object>> start(@RequestParam(value = "hint", required = false) String hint,
                                                     @RequestParam(value = "realm", required = false) String realmId,
                                                     @RequestParam(value = "mode", required = false) String modeId,
                                                     HttpServletRequest req) {
        if (!allowed(req)) return deny();
        purge();
        appResult.set(null);   // 新开一次浏览器登录：上一次没被取走的错误/票据作废，免得刚点就被旧结果打断
        R rm = realm(realmId);
        String mode = "browser".equals(modeId) ? "browser" : "app";
        String state = rand(24), nonce = rand(24), verifier = rand(48);
        String redirect = "http://127.0.0.1:" + req.getLocalPort() + "/auth/cloud/callback";
        pending.put(state, new Pending(rm.id(), verifier, nonce, redirect, mode, now() + 5 * 60_000L));
        String url = authorizeUrl(rm, state, nonce, verifier, redirect, hint);
        // 先替用户探一眼：平台把客户端禁用了、回调地址没登记时，拿到的是一张错误页，
        // 与其让浏览器停在那儿，不如现在就告诉用户找谁开通
        try {
            HttpResponse<String> probe = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (probe.statusCode() != 200) {
                String sso = ssoErrorText(rm, redirect, probe.body());
                if (sso != null) { pending.remove(state); return fail(HttpStatus.CONFLICT, sso); }
            }
        } catch (Exception ignored) { /* 探不通就照常返回，浏览器打开时再说 */ }
        return ok(Map.of("url", url));
    }

    /**
     * 授权回调：换令牌、校验、映射本机用户，然后带一次性票据回到前端。
     * mode=app 时 302 回应用内页面；mode=browser 时（登录发生在系统浏览器里）写一张「请回到应用」的页面，
     * 票据留给应用轮询 /pending 领取——浏览器里的页面和应用窗口不是同一个页面，跳转回去也通知不到应用。
     */
    @GetMapping("/callback")
    public void callback(@RequestParam(required = false) String code, @RequestParam(required = false) String state,
                         @RequestParam(required = false) String error, HttpServletRequest req, HttpServletResponse resp) throws IOException {
        if (!allowed(req)) { resp.setStatus(403); return; }
        purge();
        Pending p = state == null ? null : pending.remove(state);
        boolean browser = p != null && "browser".equals(p.mode());
        if (p == null) { back(resp, browser, null, "登录已超时或链接无效，请重新登录"); return; }
        if (error != null || code == null) { back(resp, browser, null, "已取消登录"); return; }
        try {
            long userId = completeLogin(p, code);
            String ticket = rand(32);
            tickets.put(ticket, new Ticket(userId, now() + (browser ? 5 * 60_000L : 60_000L)));
            back(resp, browser, ticket, null);
        } catch (Rejected e) {
            back(resp, browser, null, e.getMessage());
        } catch (Exception e) {
            log.warn("平台登录失败：{}", e.toString().replaceAll("(?i)(code|token)=[^&\\s]+", "$1=***"));
            back(resp, browser, null, "登录失败，请稍后重试（需要能访问平台）");
        }
    }

    /** 应用轮询领取浏览器登录的结果（票据或错误），只取走一次。 */
    @GetMapping("/pending")
    public ResponseEntity<Map<String, Object>> pendingLogin(HttpServletRequest req) {
        if (!allowed(req)) return deny();
        purge();
        AppResult r = appResult.getAndSet(null);
        Map<String, Object> out = new LinkedHashMap<>();
        if (r != null && r.exp() >= now()) {
            if (r.ticket() != null) out.put("ticket", r.ticket());
            if (r.error() != null) out.put("error", r.error());
        }
        return ok(out);
    }

    /** 授权码 → 令牌 → 校验 id_token → 检查账号状态 → 映射本机用户，返回本机 user_id。 */
    private long completeLogin(Pending p, String code) throws Exception {
        R rm = realm(p.realm());
        JsonNode tok = tokenRequest(rm, Map.of("grant_type", "authorization_code", "client_id", rm.clientId(), "code", code,
                "redirect_uri", p.redirectUri(), "code_verifier", p.verifier()));
        tokens.store(rm.id(), tok);   // 个人/企业都保存：AI 等平台能力用它（refresh 落 0600 文件）
        JsonNode claims = verifyIdToken(rm, tok.path("id_token").asText(""), p.nonce());
        String access = tok.path("access_token").asText("");
        String sub = claims.path("sub").asText("");
        // 账号状态 / 资料：停用的账号拒绝登录；取不到资料不阻断（以 id_token 为准）
        JsonNode me = null;
        try {
            boolean biz = "business".equals(rm.id());
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.apiBase() + (biz ? "/me" : "/consumer/me")))
                    .header("Authorization", "Bearer " + access).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 403 && r.body().contains("account_disabled")) throw new Rejected("该账号已被停用，请联系平台");
            if (r.statusCode() == 200) me = JSON.readTree(r.body());
        } catch (Rejected e) { throw e; } catch (Exception e) { log.warn("读取平台账号资料失败：{}", e.getClass().getSimpleName()); }
        // 企业账号的租户 ID 在 /workspace/me 的 member.tenantId 里（/me 与 /access/me 都不一定带）
        JsonNode workspaceMe = null;
        if ("business".equals(rm.id())) {
            try {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.apiBase() + "/workspace/me"))
                                .header("Authorization", "Bearer " + access).header("Accept-Language", "zh-CN").timeout(Duration.ofSeconds(10)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 200) workspaceMe = JSON.readTree(r.body());
            } catch (Exception e) {
                log.debug("读取平台工作区资料失败：{}", e.getClass().getSimpleName());
            }
        }
        Identity cur = currentIdentity();
        boolean same = cur != null && sub.equals(cur.sub()) && rm.id().equals(cur.realm());
        Perms perms = fetchPerms(rm, access, same, claims, me, workspaceMe);   // 可能抛 Rejected：读不到新账号的权限就不换绑
        long userId = writeIdentity(rm.id(), claims, me, perms);
        return userId;
    }

    /** 本机当前登录/绑定过的平台账号（同一时间只有一行：本机是单用户数据，账号可以随时切换）。 */
    private record Identity(String sub, String realm) { }

    /**
     * 菜单权限快照；menuIds/permVersion/roles 全为 null 表示「沿用库里已有的快照」（同账号、这次没读到时）。
     * tenantId/platformAdmin/platformRoles 是企业账号的租户与平台角色信息（未知为 null，不覆盖已有值）。
     */
    record Perms(String menuIds, String permVersion, String roles,
                 String tenantId, Boolean platformAdmin, String platformRoles) {
        Perms(String menuIds, String permVersion, String roles) {
            this(menuIds, permVersion, roles, null, null, null);
        }
    }

    /**
     * 从权限码里取菜单号。平台在「callfans-lite」应用下把菜单权限建成 lite.menu.&lt;菜单号&gt;，
     * 也兼容 callfans-lite.menu.&lt;号&gt;、social.menu.&lt;号&gt;、platform.menu.&lt;号&gt;、带后缀（.read/.view）和纯数字。
     * 认不出来返回 null，调用方会连同示例一起记 WARN，方便平台侧核对权限码长什么样。
     */
    static Long menuIdFromPermission(String code) {
        if (code == null) return null;
        String c = code.trim();
        if (c.isEmpty() || c.length() > 120) return null;
        if (c.matches("\\d{1,9}")) return Long.parseLong(c);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:^|\\.)menu\\.(\\d{1,9})(?:$|\\.)").matcher(c);
        return m.find() ? Long.parseLong(m.group(1)) : null;
    }

    private Identity currentIdentity() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT sub, realm FROM cloud_identity ORDER BY local_user_id LIMIT 1");
        if (rows.isEmpty()) return null;
        return new Identity(String.valueOf(rows.get(0).get("sub")), String.valueOf(rows.get(0).get("realm")));
    }

    /**
     * 菜单权限由 OneCloud 统一配置：企业账号用自己的令牌读 /access/me，取出 lite.menu.<id>（兼容 social.menu./platform.menu.）；
     * 个人账号的令牌平台不允许读权限快照，改读 /app/me 的角色与应用准入，由 LiteMenuAccess 换算菜单。
     * 读取失败时：同一个账号沿用上次的快照；换账号或从没读到过就拒绝登录，避免把上一个账号的菜单带过去。
     */
    private Perms fetchPerms(R rm, String accessToken, boolean sameAccount, JsonNode idClaims, JsonNode me, JsonNode workspaceMe) throws Rejected {
        boolean consumer = !"business".equals(rm.id());
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.apiBase() + "/access/me"))
                    .header("Authorization", "Bearer " + accessToken).header("Accept-Language", "zh-CN").timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 200) {
                JsonNode j = JSON.readTree(r.body());
                LiteEnterpriseAccess.Meta meta = consumer ? null
                        : LiteEnterpriseAccess.metaFrom(idClaims, LiteEnterpriseAccess.decodeJwtClaims(accessToken), me, workspaceMe, j);
                // 企业普通成员：平台角色下发的 lite.menu.* 是全量角色菜单，忽略它们，只保留管理员直绑/其他权限
                boolean ignoreRoleMenus = !consumer && meta != null && Boolean.FALSE.equals(meta.platformAdmin());
                List<Long> ids = new ArrayList<>();
                List<String> unknown = new ArrayList<>();
                int skippedRoleMenus = 0;
                for (JsonNode p : j.path("permissions")) {
                    // 权限码可能是纯字符串，也可能是 {code:...}/{permission:...}/{name:...} 对象
                    String code = p.isTextual() ? p.asText("")
                            : firstNonBlank(p.path("code").asText(null), p.path("permission").asText(null), p.path("name").asText(null));
                    if (ignoreRoleMenus && LiteEnterpriseAccess.isLegacyRoleMenuCode(code)) { skippedRoleMenus++; continue; }
                    Long id = menuIdFromPermission(code);
                    if (id != null) ids.add(id);
                    else if (!code.isBlank() && unknown.size() < 10) unknown.add(code.length() > 80 ? code.substring(0, 80) : code);
                }
                log.info("已同步平台菜单权限：{} 项（快照 {}）{}", ids.size(), j.path("version").asText(""),
                        skippedRoleMenus > 0 ? "，已忽略角色全量菜单权限 " + skippedRoleMenus + " 项" : "");
                if (ids.isEmpty()) {
                    // 企业账号登录后没有菜单时，靠这条看清平台到底回了什么（权限码不是敏感信息，不含令牌）
                    List<String> fields = new ArrayList<>();
                    j.fieldNames().forEachRemaining(fields::add);
                    log.warn("平台权限快照里没有可识别的菜单权限码：realm={} 字段={} 权限码数={} 示例={}",
                            rm.id(), fields, j.path("permissions").size(), unknown);
                }
                return new Perms(JSON.writeValueAsString(ids), j.path("version").asText(""), null,
                        meta == null ? null : meta.tenantId(),
                        meta == null ? null : meta.platformAdmin(),
                        meta == null ? null : meta.platformRoles());
            }
            log.warn("读取平台权限快照失败：realm={} HTTP {}", rm.id(), r.statusCode());
        } catch (Exception e) {
            log.warn("读取平台权限快照失败：{}", e.getClass().getSimpleName());
        }
        if (consumer) {
            // 个人账号：平台不允许个人令牌读权限快照（access/me 返回 403），改读 /app/me 里的角色 id，
            // 由 LiteMenuAccess 按角色 id 决定「云手机」「Platform」入口；菜单本身不按权限过滤（menu_ids 置空 = 全部）。
            String roles = "[]";
            try {   // 诊断：access_token 里有哪些声明（只记名字，不记值）
                String[] seg = accessToken.split("\\.");
                if (seg.length == 3) {
                    JsonNode cl = JSON.readTree(Base64.getUrlDecoder().decode(seg[1]));
                    java.util.List<String> names = new ArrayList<>(); cl.fieldNames().forEachRemaining(names::add);
                    log.info("个人账号 access_token 声明：{} azp={}", names, cl.path("azp").asText(""));
                }
            } catch (Exception ignored) { }
            try {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.apiBase() + "/app/me"))
                        .header("Authorization", "Bearer " + accessToken).header("X-Client-Id", rm.clientId()).timeout(Duration.ofSeconds(10)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 200) {
                    List<String> ids = new ArrayList<>();
                    JsonNode appMe = JSON.readTree(r.body());
                    for (JsonNode n : appMe.path("roles")) ids.add(n.isTextual() ? n.asText() : n.path("id").asText(n.path("name").asText("")));
                    // 角色读不到时（平台对个人账号返回空），用「应用准入」表达：OneCloud 里的开关应用 lite-cloud-phone / lite-platform
                    for (JsonNode n : appMe.path("apps")) ids.add(n.isTextual() ? n.asText() : n.path("id").asText(""));
                    roles = JSON.writeValueAsString(ids);
                    log.info("个人账号角色/应用准入：{}；app/me 字段={} appId={} mode={}", roles, appMe.fieldNames().hasNext() ? String.join(",", (Iterable<String>) () -> appMe.fieldNames()) : "(空)", appMe.path("appId").asText(""), appMe.path("mode").asText(""));
                } else {
                    log.warn("读取个人账号角色失败：HTTP {}", r.statusCode());
                }
            } catch (Exception e) {
                log.warn("读取个人账号角色失败：{}", e.getClass().getSimpleName());
            }
            // 菜单 = 角色对应的菜单（没分配角色 = 没有菜单，不默认给全部）
            List<Long> menuIds = new ArrayList<>();
            try {
                menuIds.addAll(menuAccess.personalMenuIds(Arrays.asList(JSON.readValue(roles, String[].class))));
            } catch (Exception ignored) { }
            String idsJson;
            try { idsJson = JSON.writeValueAsString(menuIds); } catch (Exception e) { idsJson = "[]"; }
            return new Perms(idsJson, null, roles);
        }
        // 企业账号这次没读到权限：同一个账号可以沿用上次的快照；换账号（或从没读到过）就拒绝，
        // 否则新账号会带着上一个账号的菜单进来
        if (sameAccount) {
            Integer have = jdbc.queryForObject("SELECT count(*) FROM cloud_identity WHERE perm_at IS NOT NULL", Integer.class);
            if (have != null && have > 0) return null;
        }
        throw new Rejected("暂时无法读取这个账号在平台上的菜单权限，请稍后重试（想先用回原来的账号，直接重新登录即可）");
    }

    /**
     * 应用内账号密码登录：后端代替浏览器走完授权码 + PKCE 流程（平台关闭了密码模式，所以不是 password grant）——
     * 逐页解析平台登录页表单（个人域一页填账号+密码；企业域先填账号、再填密码；开了 MFA 的账号还有一页验证码），
     * 填上对应字段提交，直到重定向到本机回调地址，截获授权码，再走和浏览器登录相同的校验。
     * 需要验证码时返回 202 + 会话号，前端收到验证码后带着会话号再调一次本接口。
     * 密码只在本机内存里经手，不落盘、不进日志；遇到其他需要额外操作的页面（强制改密等）提示改用浏览器登录。
     */
    public record PasswordLogin(String realm, String username, String password, Boolean consent, String session, String otp) { }

    private static final class LoginSession {
        final HttpClient client; final Pending p; final R realm; final String state; final long exp;
        String username, password; HttpResponse<String> page; URI at; int submitted;
        LoginSession(HttpClient c, Pending p, R realm, String state, long exp) { this.client = c; this.p = p; this.realm = realm; this.state = state; this.exp = exp; }
    }

    private final Map<String, LoginSession> loginSessions = new ConcurrentHashMap<>();

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> passwordLogin(@RequestBody PasswordLogin body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        purge();
        try {
            if (body.session() != null && !body.session().isBlank()) {
                LoginSession ls = loginSessions.get(body.session());
                if (ls == null) return fail(HttpStatus.GONE, "验证已超时，请重新登录");
                String otp = body.otp() == null ? "" : body.otp().replaceAll("\\s", "");
                if (!otp.matches("\\d{6,8}")) return fail(HttpStatus.BAD_REQUEST, "请输入验证码（6 位数字）");
                return drive(ls, otp, body.session());
            }
            String u = body.username() == null ? "" : body.username().trim();
            String pw = body.password() == null ? "" : body.password();
            if (u.isEmpty() || pw.isEmpty() || u.length() > 200 || pw.length() > 256) return fail(HttpStatus.BAD_REQUEST, "请输入账号和密码");
            if (!Boolean.TRUE.equals(body.consent())) return fail(HttpStatus.BAD_REQUEST, "请先勾选并同意服务条款与隐私政策");
            R rm = realm(body.realm());
            String state = rand(24), nonce = rand(24), verifier = rand(48);
            String redirect = "http://127.0.0.1:" + req.getLocalPort() + "/auth/cloud/callback";
            Pending p = new Pending(rm.id(), verifier, nonce, redirect, "app", now() + 5 * 60_000L);
            HttpClient c = HttpClient.newBuilder().cookieHandler(new java.net.CookieManager()).followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(10)).build();
            LoginSession ls = new LoginSession(c, p, rm, state, now() + 5 * 60_000L);
            ls.username = u; ls.password = pw;
            ls.at = URI.create(authorizeUrl(rm, state, nonce, verifier, redirect, null));
            ls.page = c.send(HttpRequest.newBuilder(ls.at).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofString());
            return drive(ls, null, null);
        } catch (Rejected e) {
            return fail(HttpStatus.FORBIDDEN, e.getMessage());
        } catch (Exception e) {
            // 只记异常类型、消息里去掉可能的查询串，再带前几帧调用栈，便于定位；不记表单内容
            StackTraceElement[] st = e.getStackTrace();
            StringBuilder where = new StringBuilder();
            for (int i = 0; i < Math.min(5, st.length); i++) where.append("\n    at ").append(st[i]);
            log.warn("应用内登录失败：{}: {}{}", e.getClass().getSimpleName(), String.valueOf(e.getMessage()).replaceAll("[?&](code|state|session_code)=[^&\\s]*", "?…"), where);
            return fail(HttpStatus.BAD_GATEWAY, "登录过程出错，请点「用浏览器登录」，或稍后重试");
        }
    }

    private static final java.util.regex.Pattern FORM = java.util.regex.Pattern.compile("<form[^>]*\\baction=\"([^\"]+)\"[^>]*>(.*?)</form>", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern INPUT = java.util.regex.Pattern.compile("<input\\b[^>]*>", java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern NOTE = java.util.regex.Pattern.compile("id=\"form-note\"[^>]*>\\s*([^<]{1,160}?)\\s*<");

    private static String attr(String tag, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? htmlDecode(m.group(1)) : null;
    }

    private ResponseEntity<Map<String, Object>> drive(LoginSession ls, String otp, String sessionId) throws Exception {
        for (int step = 0; step < 12; step++) {
            HttpResponse<String> r = ls.page;
            if (r.statusCode() >= 300 && r.statusCode() < 400) {
                String loc = r.headers().firstValue("Location").orElse("");
                if (loc.startsWith(ls.p.redirectUri())) {
                    loginSessions.values().remove(ls);
                    Map<String, String> q = parseQuery(URI.create(loc).getRawQuery());
                    if (!ls.state.equals(q.get("state"))) return fail(HttpStatus.BAD_GATEWAY, "登录响应不匹配，请重试");
                    if (q.get("code") == null) return fail(HttpStatus.UNAUTHORIZED, "登录被平台拒绝");
                    long userId = completeLogin(ls.p, q.get("code"));
                    SysUser user = userService.selectUserById(userId);
                    if (user == null || !"0".equals(user.getStatus()) || !"0".equals(user.getDelFlag())) return fail(HttpStatus.FORBIDDEN, "本机账号不可用");
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("code", 200); out.put("msg", "操作成功");
                    out.put("token", tokenService.createToken((LoginUser) userDetails.createLoginUser(user)));
                    return ResponseEntity.ok(out);
                }
                URI next = ls.at.resolve(loc);
                if (!ls.realm.issuer().startsWith("https://" + next.getHost())) { loginSessions.values().remove(ls); return fail(HttpStatus.CONFLICT, "该账号需要额外验证，请点「用浏览器登录」"); }
                ls.at = next;
                ls.page = ls.client.send(HttpRequest.newBuilder(next).timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofString());
                continue;
            }
            String html = r.body() == null ? "" : r.body();
            java.util.regex.Matcher note = NOTE.matcher(html);
            java.util.regex.Matcher fm = FORM.matcher(html);
            boolean hasForm = fm.find();
            boolean hasOtp = hasForm && fm.group(2).matches("(?s).*name=\"otp\".*");
            if (ls.submitted > 0 && note.find()) {
                String msg = htmlDecode(note.group(1)).trim();
                if (msg.contains("无效的用户名或密码") || msg.contains("Invalid username or password")) msg = "账号或密码错误";
                if (hasOtp) {   // 验证码输错：保留会话，允许重试
                    String sid = sessionId != null ? sessionId : rand(18);
                    loginSessions.put(sid, ls);
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("code", 202); out.put("step", "otp"); out.put("session", sid); out.put("msg", msg);
                    return ResponseEntity.ok(out);
                }
                loginSessions.values().remove(ls);
                return fail(HttpStatus.UNAUTHORIZED, msg);
            }
            if (r.statusCode() != 200 || !hasForm) {
                // 平台那边把客户端禁用了 / 回调没登记时，给的是一张错误页，直接说明原因，别让用户一直重试
                String sso = ssoErrorText(ls.realm, ls.p.redirectUri(), html);
                loginSessions.values().remove(ls);
                return fail(sso == null ? HttpStatus.BAD_GATEWAY : HttpStatus.CONFLICT,
                        sso == null ? "平台登录页暂时无法使用，请改用「浏览器登录」" : sso);
            }
            String action = ls.at.resolve(htmlDecode(fm.group(1))).toString();   // 表单 action 可能是相对地址
            String formHtml = fm.group(2);
            Map<String, String> fields = new LinkedHashMap<>();
            java.util.Set<String> visible = new java.util.LinkedHashSet<>();
            java.util.regex.Matcher im = INPUT.matcher(formHtml);
            while (im.find()) {
                String tag = im.group();
                String name = attr(tag, "name"), type = String.valueOf(attr(tag, "type")).toLowerCase();
                if (name == null || name.isEmpty()) continue;
                if ("hidden".equals(type)) fields.put(name, attr(tag, "value") == null ? "" : attr(tag, "value"));
                else if (!"checkbox".equals(type) && !"submit".equals(type) && !"button".equals(type) && !"radio".equals(type)) visible.add(name);
            }
            java.util.regex.Matcher tt = java.util.regex.Pattern.compile("<title>([^<]{0,80})</title>").matcher(html);
            log.info("平台登录页 第{}步：title={} 可见字段={} 隐藏字段={}", ls.submitted + 1, tt.find() ? htmlDecode(tt.group(1)).trim() : "", visible, fields.keySet());
            for (String v : visible) {
                switch (v) {
                    case "username" -> fields.put("username", ls.username);
                    case "password" -> fields.put("password", ls.password);
                    case "otp" -> {
                        if (otp == null) {   // 需要验证码：暂停，等前端带着会话号回来
                            String sid = sessionId != null ? sessionId : rand(18);
                            loginSessions.put(sid, ls);
                            Map<String, Object> out = new LinkedHashMap<>();
                            out.put("code", 202); out.put("step", "otp"); out.put("session", sid); out.put("msg", "该账号已开启二次验证，请输入验证码");
                            return ResponseEntity.ok(out);
                        }
                        fields.put("otp", otp);
                        otp = null;
                    }
                    default -> { loginSessions.values().remove(ls); return fail(HttpStatus.CONFLICT, "该账号需要额外验证，请点「用浏览器登录」"); }
                }
            }
            if (formHtml.contains("name=\"oc_consent\"")) fields.put("oc_consent", "on");
            fields.put("login", "");
            StringBuilder sb = new StringBuilder();
            fields.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : "&").append(enc(k)).append('=').append(enc(v)));
            ls.page = ls.client.send(HttpRequest.newBuilder(URI.create(action)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(sb.toString())).build(),
                    HttpResponse.BodyHandlers.ofString());
            ls.at = URI.create(action);
            ls.submitted++;
        }
        loginSessions.values().remove(ls);
        return fail(HttpStatus.CONFLICT, "登录步骤过多，请点「用浏览器登录」");
    }

    private static String acceptLanguage(HttpServletRequest req) {
        String h = req.getHeader("Accept-Language");
        return (h == null || h.isBlank() || h.length() > 100) ? "zh-CN,zh;q=0.9" : h;
    }

    private static String htmlDecode(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x3D;", "=").replace("&#x2F;", "/");
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null) return m;
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(java.net.URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8), java.net.URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }

    /** 用一次性票据换本机会话令牌（与 /auth/login 的返回同形）。 */
    @PostMapping("/exchange")
    public ResponseEntity<Map<String, Object>> exchange(@RequestBody Map<String, String> body, HttpServletRequest req) {
        if (!allowed(req)) return deny();
        purge();
        Ticket t = tickets.remove(body.getOrDefault("ticket", ""));
        if (t == null) return fail(HttpStatus.UNAUTHORIZED, "登录凭证已失效，请重新登录");
        SysUser user = userService.selectUserById(t.userId());
        if (user == null || !"0".equals(user.getStatus()) || !"0".equals(user.getDelFlag())) return fail(HttpStatus.FORBIDDEN, "本机账号不可用");
        LoginUser lu = (LoginUser) userDetails.createLoginUser(user);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200); out.put("msg", "操作成功"); out.put("token", tokenService.createToken(lu));
        return ResponseEntity.ok(out);
    }

    /** 当前绑定的平台账号（脱敏），登录页和账号菜单用。 */
    @GetMapping("/identity")
    public ResponseEntity<Map<String, Object>> identity(HttpServletRequest req) {
        if (!allowed(req)) return deny();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT username, display_name, realm FROM cloud_identity LIMIT 1");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bound", !rows.isEmpty());
        if (!rows.isEmpty()) { out.put("account", mask(String.valueOf(rows.get(0).get("username")))); out.put("realm", rows.get(0).get("realm")); }
        return ok(out);
    }

    // ───────────────────────── 注册 / 找回（转发平台） ─────────────────────────

    @GetMapping("/register/documents")
    public ResponseEntity<String> documents(HttpServletRequest req) { return forward(req, "GET", "/public/consumer/documents", null); }

    @PostMapping("/register/start")
    public ResponseEntity<String> registerStart(@RequestBody JsonNode body, HttpServletRequest req) { return forward(req, "POST", "/public/consumer/registrations", body); }

    @PostMapping("/register/complete")
    public ResponseEntity<String> registerComplete(@RequestBody JsonNode body, HttpServletRequest req) { return forward(req, "POST", "/public/consumer/registrations/complete", body); }

    @PostMapping("/password/forgot")
    public ResponseEntity<String> forgot(@RequestBody JsonNode body, HttpServletRequest req) { return forward(req, "POST", "/public/consumer/passwords/forgot", body); }

    @PostMapping("/password/reset")
    public ResponseEntity<String> reset(@RequestBody JsonNode body, HttpServletRequest req) { return forward(req, "POST", "/public/consumer/passwords/reset", body); }

    /** 已登录时「修改密码」：对本机绑定的平台账号发起找回流程（平台没有「凭旧密码改密」的 C 端接口，需验证码）。 */
    @PostMapping("/password/forgot-self")
    public ResponseEntity<String> forgotSelf(HttpServletRequest req) {
        if (!allowed(req)) return denyText();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT username FROM cloud_identity WHERE realm = 'consumer' LIMIT 1");
        if (rows.isEmpty()) return text(HttpStatus.CONFLICT, "{\"code\":\"conflict\",\"message\":\"当前不是个人账号：企业账号的密码请在企业控制台修改，或联系租户管理员重置\"}");
        com.fasterxml.jackson.databind.node.ObjectNode b = JSON.createObjectNode();
        b.put("identifier", String.valueOf(rows.get(0).get("username")));
        return forward(req, "POST", "/public/consumer/passwords/forgot", b);
    }

    /** 已登录时「修改密码」的第二步：验证码 + 新密码；标识符由后端用本机绑定的账号补上（前端只有脱敏值）。 */
    @PostMapping("/password/reset-self")
    public ResponseEntity<String> resetSelf(@RequestBody JsonNode body, HttpServletRequest req) {
        if (!allowed(req)) return denyText();
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT username FROM cloud_identity WHERE realm = 'consumer' LIMIT 1");
        if (rows.isEmpty()) return text(HttpStatus.CONFLICT, "{\"code\":\"conflict\",\"message\":\"当前不是个人账号：企业账号的密码请在企业控制台修改，或联系租户管理员重置\"}");
        com.fasterxml.jackson.databind.node.ObjectNode b = JSON.createObjectNode();
        b.put("identifier", String.valueOf(rows.get(0).get("username")));
        b.put("challengeId", body.path("challengeId").asText(""));
        b.put("code", body.path("code").asText(""));
        b.put("newPassword", body.path("newPassword").asText(""));
        return forward(req, "POST", "/public/consumer/passwords/reset", b);
    }

    private ResponseEntity<String> forward(HttpServletRequest req, String method, String path, JsonNode body) {
        if (!allowed(req)) return denyText();
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(apiBase + path)).timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json").header("X-Client-Id", clientId)
                    // 验证码邮件/短信的语言、错误提示的语言由平台按 Accept-Language 决定；不带的话会落到英文/未翻译的默认文案
                    .header("Accept-Language", acceptLanguage(req))
                    .header("X-Device-Fingerprint", fingerprint());
            if ("POST".equals(method)) b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body.toString()));
            else b.GET();
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return ResponseEntity.status(r.statusCode()).contentType(MediaType.APPLICATION_JSON).body(r.body() == null ? "" : r.body());
        } catch (Exception e) {
            log.warn("调用平台接口失败 {}：{}", path, e.getClass().getSimpleName());
            return text(HttpStatus.BAD_GATEWAY, "{\"code\":\"platform_unreachable\",\"message\":\"无法连接平台，请检查网络后重试\"}");
        }
    }

    // ───────────────────────── 令牌 / 身份校验 ─────────────────────────

    private JsonNode tokenRequest(R rm, Map<String, String> form) throws Exception {
        StringBuilder sb = new StringBuilder();
        form.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : "&").append(enc(k)).append('=').append(enc(v)));
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.issuer() + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded").timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(sb.toString())).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new Rejected("平台拒绝了登录请求，请重新登录");
        return JSON.readTree(r.body());
    }

    private JsonNode verifyIdToken(R rm, String jwt, String nonce) throws Exception {
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) throw new Rejected("登录凭证格式不正确");
        JsonNode header = JSON.readTree(Base64.getUrlDecoder().decode(parts[0]));
        JsonNode claims = JSON.readTree(Base64.getUrlDecoder().decode(parts[1]));
        if (!"RS256".equals(header.path("alg").asText())) throw new Rejected("不支持的签名算法");
        JsonNode key = findKey(rm, header.path("kid").asText(""));
        if (key == null) throw new Rejected("无法校验登录凭证（找不到平台公钥）");
        var pub = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(
                new BigInteger(1, Base64.getUrlDecoder().decode(key.path("n").asText())),
                new BigInteger(1, Base64.getUrlDecoder().decode(key.path("e").asText()))));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initVerify(pub);
        sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        if (!sig.verify(Base64.getUrlDecoder().decode(parts[2]))) throw new Rejected("登录凭证签名无效");
        if (!rm.issuer().equals(claims.path("iss").asText())) throw new Rejected("登录凭证来源不受信任");
        boolean aud = rm.clientId().equals(claims.path("azp").asText()) || claims.path("aud").toString().contains("\"" + rm.clientId() + "\"")
                || rm.clientId().equals(claims.path("aud").asText());
        if (!aud) throw new Rejected("登录凭证不属于本应用");
        if (!nonce.equals(claims.path("nonce").asText())) throw new Rejected("登录请求不匹配，请重新登录");
        if (claims.path("exp").asLong(0) * 1000L < now() - 60_000L) throw new Rejected("登录凭证已过期");
        if (claims.path("sub").asText("").isBlank()) throw new Rejected("登录凭证缺少用户标识");
        return claims;
    }

    private JsonNode findKey(R rm, String kid) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            JsonNode cur = jwksByIssuer.get(rm.issuer());
            long at = jwksAtByIssuer.getOrDefault(rm.issuer(), 0L);
            if (cur == null || (attempt == 1 && now() - at > 60_000L) || now() - at > 3_600_000L) {
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(rm.issuer() + "/protocol/openid-connect/certs"))
                        .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 200) { cur = JSON.readTree(r.body()); jwksByIssuer.put(rm.issuer(), cur); jwksAtByIssuer.put(rm.issuer(), now()); }
            }
            if (cur != null) for (JsonNode k : cur.path("keys")) if (kid.equals(k.path("kid").asText()) && "RSA".equals(k.path("kty").asText())) return k;
        }
        return null;
    }

    // ───────────────────────── 本机用户映射 ─────────────────────────

    private static final class Rejected extends RuntimeException { Rejected(String m) { super(m); } }

    /**
     * 把平台账号写进本机。本机数据（设备、任务）都挂在 user_id=1 名下，账号可以随时切换：
     * 换账号时同一行改绑，菜单权限整行换成新账号的（新账号的权限读不到时已经在 fetchPerms 里拒绝登录，不会换绑）。
     */
    long writeIdentity(String realmId, JsonNode claims, JsonNode me, Perms perms) {
        String sub = claims.path("sub").asText();
        String username = firstNonBlank(me == null ? null : me.path("username").asText(null), claims.path("preferred_username").asText(null),
                claims.path("email").asText(null), sub);
        String display = firstNonBlank(me == null ? null : me.path("displayName").asText(null), me == null ? null : me.path("name").asText(null),
                claims.path("name").asText(null), username);
        boolean consumer = "consumer".equals(realmId);

        // 1) 这个平台账号之前登录过：直接用它对应的本机用户，只刷新资料和权限快照
        List<Map<String, Object>> mine = jdbc.queryForList(
                "SELECT local_user_id FROM cloud_identity WHERE sub = ? AND realm = ?", sub, realmId);
        if (!mine.isEmpty()) {
            long userId = ((Number) mine.get(0).get("local_user_id")).longValue();
            if (perms != null) {
                jdbc.update("UPDATE cloud_identity SET username = ?, display_name = ?, menu_ids = ?, perm_version = ?, roles = ?, tenant_id = COALESCE(?, tenant_id), platform_admin = COALESCE(?, platform_admin), platform_roles = COALESCE(?, platform_roles), perm_at = now(), last_login_at = now() WHERE sub = ? AND realm = ?",
                        username, display, perms.menuIds(), perms.permVersion(), perms.roles(),
                        perms.tenantId(), platformAdminFlag(perms), perms.platformRoles(), sub, realmId);
            } else {
                jdbc.update("UPDATE cloud_identity SET username = ?, display_name = ?, last_login_at = now() WHERE sub = ? AND realm = ?",
                        username, display, sub, realmId);
            }
            return userId;
        }

        Integer identities = jdbc.queryForObject("SELECT count(*) FROM cloud_identity", Integer.class);
        boolean firstOnMachine = identities == null || identities == 0;

        if (firstOnMachine) {
            // 本机第一次绑定平台账号：接管 user_id=1（历史数据都在这台机器的 1 名下），成为主机用户
            ensureLocalUser(1L, username, display);
            insertIdentity(sub, realmId, username, display, 1L, "owner", perms);
            log.info("已把平台账号绑定到本机用户 user_id=1（主机用户）");
            return 1L;
        }

        if (consumer) {
            // 个人账号：一台机器只一个，换账号时改绑到主机用户 1（数据仍在原处）
            int n = jdbc.update("UPDATE cloud_identity SET sub = ?, username = ?, display_name = ?, menu_ids = ?, perm_version = ?, roles = ?, tenant_id = COALESCE(?, tenant_id), platform_admin = COALESCE(?, platform_admin), platform_roles = COALESCE(?, platform_roles), perm_at = now(), last_login_at = now() WHERE realm = 'consumer' AND local_user_id = 1",
                    sub, username, display, perms == null ? "[]" : perms.menuIds(),
                    perms == null ? null : perms.permVersion(), perms == null ? null : perms.roles(),
                    perms == null ? null : perms.tenantId(), platformAdminFlag(perms), perms == null ? null : perms.platformRoles());
            if (n == 0) insertIdentity(sub, realmId, username, display, 1L, "owner", perms);
            log.info("个人账号已绑定到主机用户 user_id=1");
            return 1L;
        }

        // 企业账号：按用户名 / 邮箱 / 手机号匹配本机用户；匹配不到就建一个成员用户。
        // user_id=1 不参与匹配，避免同名的企业账号凭空拿到主机权限。
        Long matched = matchLocalUser(username, claims);
        long userId;
        String role = "member";
        if (matched != null) {
            userId = matched;
            jdbc.update("UPDATE sys_user SET update_time = now() WHERE user_id = ?", userId);
            log.info("企业账号 {} 匹配到本机用户 user_id={}", mask(username), userId);
        } else {
            // 本机还没有企业管理员时，第一个企业账号（通常是部署这套系统的人）接管管理员；
            // 之后登录的企业账号都是成员，只能看到分配给自己的数据。
            Integer admins = jdbc.queryForObject("SELECT count(*) FROM cloud_identity WHERE member_role = 'admin'", Integer.class);
            boolean hasEnterpriseAdmin = admins != null && admins > 0;
            userId = createLocalUser(username, display);
            role = hasEnterpriseAdmin ? "member" : "admin";
            log.info("企业账号 {} 新建本机用户 user_id={}（{}）", mask(username), userId, role);
        }
        insertIdentity(sub, realmId, username, display, userId, role, perms);
        roleRegistry.refresh();
        return userId;
    }

    /** 首次绑定：本机还没有 sys_user 时用平台资料建 user_id=1（本机密码登录已关闭，口令随机、无人知晓） */
    private void ensureLocalUser(long userId, String username, String display) {
        Integer have = jdbc.queryForObject("SELECT count(*) FROM sys_user WHERE user_id = ?", Integer.class, userId);
        if (have != null && have > 0) return;
        String name = safeUserName(username);
        String nick = display == null || display.isBlank() ? name : display;
        if (nick.length() > 30) nick = nick.substring(0, 30);
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_by, create_time) "
                + "VALUES (?, 100, ?, ?, '00', ?, '0', '0', 'cloud', now())", userId, name, nick, encoder.encode(rand(32)));
        jdbc.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, 1)", userId);
    }

    /** 用平台资料（用户名 / 邮箱 / 手机号）在本机用户里找人；找不到返回 null */
    private Long matchLocalUser(String username, JsonNode claims) {
        List<String> candidates = new ArrayList<>();
        if (username != null && !username.isBlank()) candidates.add(username.trim());
        for (String k : new String[]{"preferred_username", "email", "phone_number"}) {
            String v = claims.path(k).asText("");
            if (!v.isBlank()) candidates.add(v.trim());
        }
        for (String c : candidates) {
            for (String col : new String[]{"user_name", "email", "phonenumber"}) {
                List<Long> ids = jdbc.query("SELECT user_id FROM sys_user WHERE del_flag = '0' AND user_id <> 1 AND lower(" + col + ") = lower(?) ORDER BY user_id LIMIT 1",
                        (rs, i) -> rs.getLong(1), c);
                if (!ids.isEmpty()) return ids.get(0);
            }
        }
        return null;
    }

    /** 新建本机成员用户：user_id 自增（sys_user 没有 AUTOINCREMENT，取 MAX+1） */
    private long createLocalUser(String username, String display) {
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(user_id), 0) FROM sys_user", Long.class);
        long id = (max == null ? 0 : max) + 1;
        String name = safeUserName(username);
        String nick = display == null || display.isBlank() ? name : display;
        if (nick.length() > 30) nick = nick.substring(0, 30);
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_by, create_time) "
                + "VALUES (?, 100, ?, ?, '00', '', '0', '0', 'cloud', now())", id, name, nick);
        // 没有角色行的话，上游 DataScopeAspect 会 NPE（见 V32 迁移）
        jdbc.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, 1)", id);
        return id;
    }

    private static String safeUserName(String username) {
        String name = String.valueOf(username == null ? "" : username).replaceAll("[^A-Za-z0-9_.@+-]", "_");
        if (name.length() > 30) name = name.substring(0, 30);
        return name.isEmpty() ? "user" : name;
    }

    private void insertIdentity(String sub, String realmId, String username, String display, long userId, String role, Perms perms) {
        jdbc.update("INSERT INTO cloud_identity (sub, realm, username, display_name, local_user_id, member_role, menu_ids, perm_version, roles, tenant_id, platform_admin, platform_roles, perm_at, created_at, last_login_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now(), now())",
                sub, realmId, username, display, userId, role,
                perms == null ? "[]" : perms.menuIds(),
                perms == null ? null : perms.permVersion(),
                perms == null ? null : perms.roles(),
                perms == null ? null : perms.tenantId(),
                platformAdminFlag(perms),
                perms == null ? null : perms.platformRoles());
    }

    private static Integer platformAdminFlag(Perms perms) {
        if (perms == null || perms.platformAdmin() == null) return null;
        return perms.platformAdmin() ? 1 : 0;
    }

    // ───────────────────────── 工具 ─────────────────────────

    private void back(HttpServletResponse resp, boolean browser, String ticket, String err) throws IOException {
        if (browser) {   // 登录在系统浏览器里完成：结果交给应用轮询领取，这里只显示一张提示页（票据不进地址栏）
            appResult.set(new AppResult(ticket, err, now() + 5 * 60_000L));
            page(resp, ticket != null, err);
            return;
        }
        String loc = ticket != null ? "/#/auth/cloud-callback?ticket=" + enc(ticket) : "/#/login?cloudError=" + enc(err == null ? "登录失败" : err);
        resp.setStatus(302);
        resp.setHeader("Location", loc);
        resp.setHeader("Cache-Control", "no-store");
    }

    /** 浏览器回调页：只有「登录成功/失败 + 请回到应用」一句话，不带任何脚本和外部资源。 */
    private static void page(HttpServletResponse resp, boolean ok, String err) throws IOException {
        String title = ok ? "登录成功" : "登录失败";
        String detail = ok ? "请返回 CallFans Lite 应用，它会自动完成登录（这个页面可以关闭）。"
                : "原因：<b>" + html(err == null ? "登录失败" : err) + "</b><br>请回到 CallFans Lite 应用重试。";
        String body = "<!doctype html><meta charset=\"utf-8\"><title>" + title + " · CallFans Lite</title>"
                + "<style>html,body{height:100%;margin:0}body{display:grid;place-items:center;"
                + "font-family:-apple-system,\"PingFang SC\",\"Microsoft YaHei\",sans-serif;background:#f5f7fb;color:#222}"
                + ".c{max-width:420px;padding:28px 32px;background:#fff;border-radius:14px;box-shadow:0 8px 30px rgba(31,51,102,.1);text-align:center}"
                + ".i{width:44px;height:44px;margin:0 auto 12px;border-radius:50%;display:grid;place-items:center;color:#fff;font-size:22px}"
                + ".ok{background:#22a06b}.bad{background:#d64545}h2{margin:0 0 8px;font-size:18px}p{margin:6px 0;color:#5b6577;font-size:13px;line-height:1.7}"
                + "</style><div class=\"c\"><div class=\"i " + (ok ? "ok\">✓" : "bad\">!") + "</div><h2>" + title + "</h2><p>" + detail + "</p></div>";
        resp.setStatus(200);
        resp.setContentType("text/html;charset=UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.getWriter().write(body);
    }

    private static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * Keycloak 的授权页如果是错误页（不是登录表单），把原因翻成人话；正常登录页返回 null。
     * 常见：「客户端已禁用」（平台把 Lite 的客户端关掉了）、「无效的参数：redirect_uri」（回调地址没登记）。
     */
    static String ssoErrorText(R rm, String redirect, String body) {
        if (body == null || body.isEmpty()) return null;
        String t = body.length() > 300_000 ? body.substring(0, 300_000) : body;
        if (t.contains("客户端已禁用") || t.contains("Client is disabled"))
            return "平台上的「" + rm.clientId() + "」客户端已被禁用，这类账号暂时登录不了，请联系平台管理员开通";
        if (t.contains("客户端未找到") || t.contains("找不到客户端") || t.contains("Client not found"))
            return "平台没有配置客户端「" + rm.clientId() + "」，请联系平台管理员开通";
        if (t.contains("无效的参数") || t.contains("Invalid parameter"))
            return "平台拒绝了回调地址 " + redirect + "，需要平台把它加入客户端「" + rm.clientId() + "」的回调白名单";
        return null;
    }

    private static boolean allowed(HttpServletRequest r) {
        String a = r.getRemoteAddr();
        if (!("127.0.0.1".equals(a) || "::1".equals(a) || "0:0:0:0:0:0:0:1".equals(a))) return false;
        String origin = r.getHeader("Origin");   // 浏览器页面来自本机同源；其他网站的页面不行
        if (origin == null) return true;
        return origin.equals("http://127.0.0.1:" + r.getLocalPort()) || origin.equals("http://localhost:" + r.getLocalPort());
    }

    private static ResponseEntity<Map<String, Object>> deny() { return ResponseEntity.status(HttpStatus.FORBIDDEN).build(); }
    private static ResponseEntity<String> denyText() { return ResponseEntity.status(HttpStatus.FORBIDDEN).build(); }
    private static ResponseEntity<Map<String, Object>> ok(Map<String, Object> m) { Map<String, Object> o = new LinkedHashMap<>(); o.put("code", 200); o.putAll(m); return ResponseEntity.ok(o); }
    private static ResponseEntity<Map<String, Object>> fail(HttpStatus s, String msg) { Map<String, Object> o = new LinkedHashMap<>(); o.put("code", s.value()); o.put("msg", msg); return ResponseEntity.status(s).body(o); }
    private static ResponseEntity<String> text(HttpStatus s, String body) { return ResponseEntity.status(s).contentType(MediaType.APPLICATION_JSON).body(body); }

    private void purge() {
        long n = now();
        pending.values().removeIf(p -> p.exp() < n);
        loginSessions.values().removeIf(l -> l.exp < n);
        tickets.values().removeIf(t -> t.exp() < n);
        appResult.updateAndGet(r -> r != null && r.exp() < n ? null : r);
    }

    private static long now() { return System.currentTimeMillis(); }
    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
    private static String rand(int bytes) { byte[] b = new byte[bytes]; RNG.nextBytes(b); return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    private static String s256(String v) {
        try { return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.US_ASCII))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static String firstNonBlank(String... v) { for (String s : v) if (s != null && !s.isBlank() && !"null".equals(s)) return s; return ""; }

    /** 设备信号：本机名 + 用户名的哈希，不含可识别个人的明文。 */
    private static String fingerprint() {
        try {
            String host = java.net.InetAddress.getLocalHost().getHostName();
            byte[] d = MessageDigest.getInstance("SHA-256").digest((host + "|" + System.getProperty("user.name")).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d).substring(0, 32);
        } catch (Exception e) { return "unknown"; }
    }

    private static String mask(String s) {
        if (s == null || s.length() < 4) return "***";
        int at = s.indexOf('@');
        if (at > 1) return s.charAt(0) + "***" + s.substring(at);
        return s.substring(0, Math.min(3, s.length() / 3)) + "****" + s.substring(s.length() - 3);
    }
}
