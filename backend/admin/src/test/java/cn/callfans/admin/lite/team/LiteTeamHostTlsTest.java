package cn.callfans.admin.lite.team;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.sql.DriverManager;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 成员端连主机：用带自签证书的本地 HTTPS 服务模拟主机，验证
 * ① 邀请串里的证书指纹匹配才连得上（不匹配拒绝）；② 用邀请串加入主机后保存令牌并启用；③ 探活与移除（通知主机退出）。
 */
class LiteTeamHostTlsTest {
    @TempDir
    Path tmp;
    private HttpsServer https;
    private String fingerprint;
    private String hostUrl;
    private JdbcTemplate jdbc;
    private final AtomicInteger leaveCalls = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        Path p12 = tmp.resolve("host.p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process pr = new ProcessBuilder(keytool, "-genkeypair", "-alias", "callfans-team", "-keyalg", "RSA", "-keysize", "2048",
                "-sigalg", "SHA256withRSA", "-validity", "10", "-dname", "CN=CallFans Lite (Team)",
                "-ext", "san=ip:127.0.0.1,dns:localhost", "-keystore", p12.toString(), "-storetype", "PKCS12",
                "-storepass", "changeit", "-keypass", "changeit").redirectErrorStream(true).start();
        String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(pr.waitFor(30, TimeUnit.SECONDS) && pr.exitValue() == 0, "keytool 生成测试证书失败：" + out);

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12)) { ks.load(in, "changeit".toCharArray()); }
        X509Certificate cert = (X509Certificate) ks.getCertificate("callfans-team");
        fingerprint = LiteTeamCodec.sha256Hex(cert.getEncoded());
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "changeit".toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);

        https = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        https.setHttpsConfigurator(new HttpsConfigurator(ctx));
        https.createContext("/team/join", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] resp = (body.contains("\"CODE2345\"")
                    ? "{\"code\":200,\"memberId\":3,\"teamId\":5,\"teamName\":\"团队A\",\"token\":\"member-token-123456789012345678901234567890\",\"permission\":\"view\"}"
                    : "{\"code\":409,\"msg\":\"邀请码无效，请让主机重新生成\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            ex.sendResponseHeaders(body.contains("\"CODE2345\"") ? 200 : 409, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });
        https.createContext("/team/ping", ex -> {
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });
        https.createContext("/team/leave", ex -> {
            leaveCalls.incrementAndGet();
            byte[] resp = "{\"code\":200}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, resp.length);
            ex.getResponseBody().write(resp);
            ex.close();
        });
        https.start();
        hostUrl = "https://127.0.0.1:" + https.getAddress().getPort();

        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE lite_team_host (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT, team_name TEXT, host_url TEXT NOT NULL, host_fingerprint TEXT, member_token TEXT NOT NULL, permission TEXT NOT NULL DEFAULT 'operate', local_user_id BIGINT, active INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'active', created_at BIGINT NOT NULL, last_seen_at BIGINT)");
    }

    @AfterEach
    void tearDown() {
        if (https != null) https.stop(0);
    }

    private String invite(String fp, String code) {
        return LiteTeamCodec.encode(new LiteTeamCodec.Invite("团队A", code, List.of(hostUrl), fp));
    }

    @Test
    void joinViaPinnedHttpsAndActivate() {
        LiteTeamHostService hosts = new LiteTeamHostService(jdbc);
        hosts.join(7L, invite(fingerprint, "CODE2345"), "张三", "zhangsan", "consumer");
        LiteTeamHostService.Host active = hosts.activeFor(7L);
        assertNotNull(active, "加入成功后立即启用");
        assertEquals("团队A", active.teamName());
        assertEquals(hostUrl, active.hostUrl());
        assertEquals("view", active.permission());
        assertEquals("member-token-123456789012345678901234567890", active.memberToken());
        assertTrue(hosts.ping(active), "证书指纹匹配 → 探活成功");

        // 移除：通知主机退出并删除本机记录
        hosts.remove(7L, active.id());
        assertEquals(1, leaveCalls.get());
        assertNull(hosts.activeFor(7L));
        assertTrue(hosts.list(7L).isEmpty());
    }

    @Test
    void wrongFingerprintRejected() {
        LiteTeamHostService hosts = new LiteTeamHostService(jdbc);
        String wrong = "0".repeat(64);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> hosts.join(7L, invite(wrong, "CODE2345"), "张三", "zhangsan", "consumer"));
        assertTrue(e.getMessage().contains("连不上主机"), "证书指纹不匹配时拒绝连接：" + e.getMessage());
        assertTrue(hosts.list(7L).isEmpty());
    }

    @Test
    void hostRejectedInviteSurfacesMessage() {
        LiteTeamHostService hosts = new LiteTeamHostService(jdbc);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> hosts.join(7L, invite(fingerprint, "WRONG999"), "张三", "zhangsan", "consumer"));
        assertTrue(e.getMessage().contains("邀请码无效"), e.getMessage());
    }
}
