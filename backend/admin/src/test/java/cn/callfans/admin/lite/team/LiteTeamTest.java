package cn.callfans.admin.lite.team;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 团队共享（主机模式）：邀请串编解码、访问规则、主机侧邀请 / 加入 / 吊销、成员端启用 / 停用主机。
 */
class LiteTeamTest {
    private JdbcTemplate jdbc;
    private LiteTeamServer server;
    private LiteTeamService service;

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE lite_team (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, owner_user_id BIGINT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', status TEXT NOT NULL DEFAULT 'active', created_at BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE lite_team_invite (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT NOT NULL, code_hash TEXT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', expires_at BIGINT NOT NULL, used_at BIGINT, used_by BIGINT, created_by BIGINT, created_at BIGINT NOT NULL)");
        jdbc.execute("CREATE TABLE lite_team_member (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT NOT NULL, name TEXT, username TEXT, realm TEXT, permission TEXT NOT NULL DEFAULT 'operate', token_hash TEXT NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'active', client_ip TEXT, joined_at BIGINT NOT NULL, last_seen_at BIGINT)");
        jdbc.execute("CREATE TABLE lite_team_host (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT, team_name TEXT, host_url TEXT NOT NULL, host_fingerprint TEXT, member_token TEXT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', local_user_id BIGINT, active INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'active', created_at BIGINT NOT NULL, last_seen_at BIGINT)");
        server = mock(LiteTeamServer.class);
        when(server.urls()).thenReturn(List.of("https://192.168.1.5:13202", "https://127.0.0.1:13202"));
        when(server.fingerprint()).thenReturn("a".repeat(64));
        service = new LiteTeamService(jdbc, server);
    }

    // ───────── 邀请串 ─────────

    @Test
    void inviteStringRoundTrip() {
        String s = LiteTeamCodec.encode(new LiteTeamCodec.Invite("运营一组", "ABCD2345",
                List.of("https://192.168.1.5:13202", "https://127.0.0.1:13202"), "b".repeat(64)));
        assertTrue(s.startsWith("CFT1."));
        LiteTeamCodec.Invite inv = LiteTeamCodec.decode("  " + s + "\n");
        assertEquals("运营一组", inv.teamName());
        assertEquals("ABCD2345", inv.code());
        assertEquals(List.of("https://192.168.1.5:13202", "https://127.0.0.1:13202"), inv.urls());
        assertEquals("b".repeat(64), inv.fingerprint());
    }

    @Test
    void invalidInviteStringsRejected() {
        assertThrows(IllegalArgumentException.class, () -> LiteTeamCodec.decode(null));
        assertThrows(IllegalArgumentException.class, () -> LiteTeamCodec.decode("hello"));
        assertThrows(IllegalArgumentException.class, () -> LiteTeamCodec.decode("CFT1.!!!notbase64"));
    }

    @Test
    void randomCodesAndTokensAreUnpredictable() {
        String a = LiteTeamCodec.randomCode(8), b = LiteTeamCodec.randomCode(8);
        assertEquals(8, a.length());
        assertNotEquals(a, b);
        String t = LiteTeamCodec.randomToken();
        assertTrue(t.length() >= 40);
        assertEquals(64, LiteTeamCodec.sha256Hex("x").length());
    }

    // ───────── 访问规则 ─────────

    @Test
    void proxyAndHostRules() {
        assertTrue(LiteTeamRules.shouldProxy("/social/account/list"));
        assertTrue(LiteTeamRules.shouldProxy("/platform/accounts/users/page"));
        assertTrue(LiteTeamRules.shouldProxy("/social/lite/device/1/screen"));
        assertFalse(LiteTeamRules.shouldProxy("/auth/getInfo"));
        assertFalse(LiteTeamRules.shouldProxy("/social/team/status"));
        assertFalse(LiteTeamRules.shouldProxy("/social/team"));
        assertFalse(LiteTeamRules.shouldProxy("/lite/update/check"));
        assertFalse(LiteTeamRules.shouldProxy("/social/account/../../etc"));

        assertTrue(LiteTeamRules.hostAllows("/social/account/list"));
        assertTrue(LiteTeamRules.hostAllows("/platform/accounts/page"));
        assertTrue(LiteTeamRules.hostAllows("/social/lite/device/1/screen"));
        assertFalse(LiteTeamRules.hostAllows("/social/lite/ai/chat"), "主机本机 AI 设置不开放");
        assertFalse(LiteTeamRules.hostAllows("/social/lite/lan/stop"));
        assertFalse(LiteTeamRules.hostAllows("/social/team/members"));
        assertFalse(LiteTeamRules.hostAllows("/auth/getInfo"));
        assertFalse(LiteTeamRules.hostAllows("/team/join"));
        assertFalse(LiteTeamRules.hostAllows("/lite/update/apply"));

        assertTrue(LiteTeamRules.methodAllowed("operate", "POST"));
        assertTrue(LiteTeamRules.methodAllowed("view", "GET"));
        assertFalse(LiteTeamRules.methodAllowed("view", "POST"));
        assertFalse(LiteTeamRules.methodAllowed("view", "DELETE"));
    }

    // ───────── 主机侧：团队 / 邀请 / 加入 / 吊销 ─────────

    @Test
    void inviteIsSingleUseAndTokenAuthenticates() throws Exception {
        assertNull(service.team());
        LiteTeamService.Team team = service.save("运营一组", "operate", 1L);
        assertEquals("运营一组", team.name());
        LiteTeamService.InviteResult inv = service.createInvite(1L, null, 24L);
        verify(server).enable();
        assertNotNull(inv.invite());
        assertTrue(inv.invite().startsWith("CFT1."));
        LiteTeamCodec.Invite decoded = LiteTeamCodec.decode(inv.invite());
        assertEquals(inv.code(), decoded.code());
        assertEquals(List.of("https://192.168.1.5:13202", "https://127.0.0.1:13202"), decoded.urls());

        LiteTeamService.JoinResult joined = service.join(decoded.code(), "张三", "zhangsan", "consumer", "192.168.1.9");
        // 邀请串里的邀请码不落库明文，库里只有哈希
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM lite_team_invite WHERE code_hash = ?", Integer.class, inv.code()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lite_team_invite WHERE code_hash = ? AND used_at IS NOT NULL", Integer.class, LiteTeamCodec.sha256Hex(inv.code())));
        assertEquals("operate", joined.permission());

        LiteTeamService.Member m = service.authenticate(joined.token());
        assertNotNull(m);
        assertEquals("张三", m.name());
        assertEquals("zhangsan", m.username());
        assertNull(service.authenticate("wrong-token-wrong-token-wrong-token"));

        // 同一个邀请码不能再用
        IllegalArgumentException again = assertThrows(IllegalArgumentException.class,
                () -> service.join(decoded.code(), "李四", "lisi", "consumer", "192.168.1.10"));
        assertTrue(again.getMessage().contains("已被使用"));

        // 吊销后令牌立即失效，成员列表里有记录
        assertEquals(1, service.members().size());
        assertTrue(service.revoke(m.id()));
        assertNull(service.authenticate(joined.token()));
        assertEquals("revoked", service.members().get(0).get("status"));
    }

    @Test
    void expiredOrUnknownInviteRejected() {
        service.save("团队", "view", 1L);
        long past = System.currentTimeMillis() - 1000;
        jdbc.update("INSERT INTO lite_team_invite (team_id, code_hash, permission, expires_at, created_by, created_at) VALUES (1, ?, 'view', ?, 1, ?)",
                LiteTeamCodec.sha256Hex("EXPIRED1"), past, past);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.join("EXPIRED1", "a", "a", null, "127.0.0.1"));
        assertTrue(e.getMessage().contains("过期"));
        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> service.join("NOSUCH99", "a", "a", null, "127.0.0.1"));
        assertTrue(e2.getMessage().contains("无效"));
    }

    @Test
    void changingTeamPermissionUpdatesActiveMembers() throws Exception {
        LiteTeamService.Team t = service.save("团队", "operate", 1L);
        LiteTeamService.InviteResult inv = service.createInvite(1L, null, 1L);
        LiteTeamService.JoinResult j = service.join(inv.code(), "a", "a", null, "127.0.0.1");
        assertEquals("operate", service.authenticate(j.token()).permission());
        service.save("团队改名", "view", 1L);
        assertEquals("团队改名", service.team().name());
        assertEquals("view", service.authenticate(j.token()).permission());
        assertEquals(t.id(), service.team().id());
    }

    @Test
    void memberLeaveRevokesToken() throws Exception {
        service.save("团队", "operate", 1L);
        LiteTeamService.InviteResult inv = service.createInvite(1L, null, 1L);
        LiteTeamService.JoinResult j = service.join(inv.code(), "a", "a", null, "127.0.0.1");
        assertTrue(service.leave(j.token()));
        assertNull(service.authenticate(j.token()));
        assertEquals("left", service.members().get(0).get("status"));
    }

    // ───────── 成员端：启用 / 停用主机 ─────────

    @Test
    void hostActivateDeactivateAndRemove() {
        LiteTeamHostService hosts = new LiteTeamHostService(jdbc);
        long now = System.currentTimeMillis();
        jdbc.update("INSERT INTO lite_team_host (team_id, team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at) VALUES (1, '主机A', 'https://192.168.1.5:13202', ?, 'tok-a', 'operate', 7, 0, 'active', ?)",
                "a".repeat(64), now);
        jdbc.update("INSERT INTO lite_team_host (team_id, team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at) VALUES (2, '主机B', 'https://192.168.1.6:13202', ?, 'tok-b', 'view', 7, 0, 'active', ?)",
                "b".repeat(64), now);
        hosts.load();
        List<Map<String, Object>> list = hosts.list(7L);
        assertEquals(2, list.size());
        assertFalse(list.get(0).containsKey("token"), "接口不回显成员令牌");
        assertNull(hosts.activeFor(7L));

        long idA = hosts.mine(7L).stream().filter(h -> "主机A".equals(h.teamName())).findFirst().orElseThrow().id();
        long idB = hosts.mine(7L).stream().filter(h -> "主机B".equals(h.teamName())).findFirst().orElseThrow().id();
        hosts.activate(7L, idA);
        assertEquals("主机A", hosts.activeFor(7L).teamName());
        hosts.activate(7L, idB);
        assertEquals("主机B", hosts.activeFor(7L).teamName());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM lite_team_host WHERE active = 1", Integer.class));
        hosts.deactivate(7L);
        assertNull(hosts.activeFor(7L));
        // 别的本机用户看不到、也启用不了这些记录
        assertTrue(hosts.list(99L).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> hosts.activate(99L, idA));

        // 非法邀请串直接在解析阶段被拒绝（不发起网络请求）
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> hosts.join(7L, "not-an-invite", "a", "a", null));
        assertTrue(e.getMessage().contains("格式"));
    }
}
