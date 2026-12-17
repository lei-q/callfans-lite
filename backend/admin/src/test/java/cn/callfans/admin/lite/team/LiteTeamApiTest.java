package cn.callfans.admin.lite.team;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 主机对外接口 {@code /team/join}、{@code /team/api/**}：成员令牌校验、权限（只读只能 GET）、
 * 路径白名单，以及以主机用户身份转发到本机业务后端（用 JDK HttpServer 充当业务后端）。
 */
class LiteTeamApiTest {
    private JdbcTemplate jdbc;
    private LiteTeamServer server;
    private LiteTeamService service;
    private LiteTeamHostService hosts;
    private HttpServer backend;
    private final AtomicReference<String> seenAuth = new AtomicReference<>();
    private final AtomicReference<String> seenMethod = new AtomicReference<>();
    private final AtomicReference<String> seenQuery = new AtomicReference<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE lite_team (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, owner_user_id BIGINT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', status TEXT NOT NULL DEFAULT 'active', created_at BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE lite_team_invite (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT NOT NULL, code_hash TEXT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', expires_at BIGINT NOT NULL, used_at BIGINT, used_by BIGINT, created_by BIGINT, created_at BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE lite_team_member (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT NOT NULL, name TEXT, username TEXT, realm TEXT, permission TEXT NOT NULL DEFAULT 'operate', token_hash TEXT NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'active', client_ip TEXT, joined_at BIGINT NOT NULL, last_seen_at BIGINT)");
        jdbc.execute("CREATE TABLE lite_team_host (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT, team_name TEXT, host_url TEXT NOT NULL, host_fingerprint TEXT, member_token TEXT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', local_user_id BIGINT, active INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'active', created_at BIGINT NOT NULL, last_seen_at BIGINT)");
        server = mock(LiteTeamServer.class);
        when(server.urls()).thenReturn(List.of("https://127.0.0.1:13202"));
        when(server.fingerprint()).thenReturn("a".repeat(64));
        when(server.isEnabled()).thenReturn(true);
        service = new LiteTeamService(jdbc, server);
        hosts = new LiteTeamHostService(jdbc);

        backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        backend.createContext("/", ex -> {
            seenAuth.set(ex.getRequestHeaders().getFirst("Authorization"));
            seenMethod.set(ex.getRequestMethod());
            seenQuery.set(ex.getRequestURI().getQuery());
            byte[] out = ("{\"code\":200,\"echo\":\"" + ex.getRequestURI().getPath() + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        backend.start();

        ISysUserService userService = mock(ISysUserService.class);
        SysUser owner = new SysUser();
        owner.setUserId(1L);
        owner.setUserName("admin");
        when(userService.selectUserById(1L)).thenReturn(owner);
        UserDetailsServiceImpl userDetails = mock(UserDetailsServiceImpl.class);
        when(userDetails.createLoginUser(any())).thenAnswer(inv -> {
            LoginUser lu = new LoginUser();
            lu.setUserId(1L);
            return lu;
        });
        TokenService tokenService = mock(TokenService.class);
        when(tokenService.createToken(any(LoginUser.class))).thenReturn("owner-session-token");

        LiteTeamController controller = new LiteTeamController(service, hosts, server, jdbc, userService, userDetails,
                tokenService, backend.getAddress().getPort());
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    void tearDown() {
        if (backend != null) backend.stop(0);
    }

    private String[] inviteAndJoin(String permission) throws Exception {
        service.save("测试团队", "operate", 1L);
        LiteTeamService.InviteResult inv = service.createInvite(1L, permission, 24L);
        var r = mvc.perform(post("/team/join").contentType("application/json")
                        .content("{\"code\":\"" + inv.code() + "\",\"name\":\"成员甲\",\"username\":\"m1\",\"realm\":\"consumer\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String token = new com.fasterxml.jackson.databind.ObjectMapper().readTree(r).path("token").asText();
        assertFalse(token.isBlank());
        return new String[]{inv.code(), token};
    }

    @Test
    void memberRequestForwardedAsOwnerDataStreamsBack() throws Exception {
        String[] joined = inviteAndJoin(null);
        mvc.perform(get("/team/api/social/account/list?current=1").header("X-Team-Token", joined[1]))
                .andExpect(status().isOk())
                .andExpect(content().string("{\"code\":200,\"echo\":\"/social/account/list\"}"));
        assertEquals("Bearer owner-session-token", seenAuth.get(), "主机以主机用户的身份调用本机业务接口");
        assertEquals("GET", seenMethod.get());
        assertEquals("current=1", seenQuery.get());
    }

    @Test
    void invalidTokenRejectedWith401() throws Exception {
        inviteAndJoin(null);
        mvc.perform(get("/team/api/social/account/list").header("X-Team-Token", "bad-token-bad-token-bad-token"))
                .andExpect(status().isUnauthorized());
        assertNull(seenAuth.get(), "未通过校验的请求不会到达业务后端");
    }

    @Test
    void viewPermissionCannotWrite() throws Exception {
        String[] joined = inviteAndJoin("view");
        mvc.perform(get("/team/api/social/account/list").header("X-Team-Token", joined[1]))
                .andExpect(status().isOk());
        seenAuth.set(null);
        mvc.perform(post("/team/api/social/account/edit").header("X-Team-Token", joined[1]).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/team/api/social/account/1").header("X-Team-Token", joined[1]))
                .andExpect(status().isForbidden());
        assertNull(seenAuth.get(), "只读成员的写请求不会转到业务后端");
    }

    @Test
    void localOnlyPathsBlockedOnHost() throws Exception {
        String[] joined = inviteAndJoin(null);
        mvc.perform(get("/team/api/social/lite/ai/models").header("X-Team-Token", joined[1]))
                .andExpect(status().isForbidden());
        mvc.perform(get("/team/api/social/team/members").header("X-Team-Token", joined[1]))
                .andExpect(status().isForbidden());
        mvc.perform(get("/team/api/auth/getInfo").header("X-Team-Token", joined[1]))
                .andExpect(status().isForbidden());
        mvc.perform(get("/team/api/social/lite/device/1/screen").header("X-Team-Token", joined[1]))
                .andExpect(status().isOk());
    }

    @Test
    void joinWithInvalidOrReusedCodeRejected() throws Exception {
        service.save("团队", "operate", 1L);
        mvc.perform(post("/team/join").contentType("application/json").content("{\"code\":\"NOPE1234\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("无效")));
        String[] joined = inviteAndJoin(null);
        mvc.perform(post("/team/join").contentType("application/json").content("{\"code\":\"" + joined[0] + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("已被使用")));
    }

    @Test
    void activeAnyOnlyWhenSingleHost() {
        long now = System.currentTimeMillis();
        jdbc.update("INSERT INTO lite_team_host (team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at) VALUES ('A', 'https://h1:13202', ?, 't1', 'operate', 7, 1, 'active', ?)", "a".repeat(64), now);
        jdbc.update("INSERT INTO lite_team_host (team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at) VALUES ('B', 'https://h2:13202', ?, 't2', 'operate', 8, 1, 'active', ?)", "b".repeat(64), now);
        hosts.load();
        assertNull(hosts.activeAny(), "多台启用时不猜");
        assertEquals("A", hosts.activeFor(7L).teamName());
        assertEquals("B", hosts.activeFor(8L).teamName());
        hosts.deactivate(8L);
        assertEquals("A", hosts.activeAny().teamName());
    }

    @Test
    void pullEndpointsRequireValidMemberAndType() throws Exception {
        String[] joined = inviteAndJoin(null);
        mvc.perform(post("/team/pull/list").contentType("application/json").header("X-Team-Token", "wrong-token-wrong-token-wrong-token")
                        .content("{\"type\":\"account\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/team/export").contentType("application/json").header("X-Team-Token", "wrong-token-wrong-token-wrong-token")
                        .content("{\"type\":\"account\",\"ids\":[1]}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/team/pull/list").contentType("application/json").header("X-Team-Token", joined[1]).content("{\"type\":\"bogus\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/team/export").contentType("application/json").header("X-Team-Token", joined[1]).content("{\"type\":\"account\",\"ids\":[]}"))
                .andExpect(status().isBadRequest());
    }

}
