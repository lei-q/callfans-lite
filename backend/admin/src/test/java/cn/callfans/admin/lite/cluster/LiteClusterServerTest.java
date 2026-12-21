package cn.callfans.admin.lite.cluster;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.web.servlet.server.ServletWebServerFactory;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 主机端集群端口：真实内嵌 Tomcat 上开 HTTPS 连接器（自签证书 + 指纹）。
 * 成员端用指纹匹配的客户端能完成握手取到 Tomcat 响应；指纹不对则握手失败。
 * （只起一个最小 Web 容器，不加载整个应用上下文。）
 */
class LiteClusterServerTest {
    @TempDir
    Path home;

    @Configuration
    static class App {
        @Bean
        ServletWebServerFactory webServerFactory() {
            TomcatServletWebServerFactory f = new TomcatServletWebServerFactory();
            f.setPort(0);
            return f;
        }

        @Bean
        LiteClusterServer teamServer(ServletWebServerApplicationContext ctx,
                                  @Value("${callfans.lite.team.port}") int port,
                                  @Value("${callfans.home}") String home) {
            return new LiteClusterServer(ctx, port, home);
        }
    }

    @Test
    void enablesHttpsPortWithPinnedCertificate() throws Exception {
        int teamPort;
        try (ServerSocket s = new ServerSocket(0)) { teamPort = s.getLocalPort(); }
        var ctx = new SpringApplicationBuilder(App.class).web(WebApplicationType.SERVLET)
                .properties("server.port=0", "callfans.home=" + home, "callfans.lite.team.port=" + teamPort,
                        "spring.main.banner-mode=off", "spring.jmx.enabled=false")
                .run();
        try {
            LiteClusterServer server = ctx.getBean(LiteClusterServer.class);
            // 主端口起来之前 enable() 需要 webServer，run() 返回时主端口已就绪
            server.enable();
            assertTrue(server.isEnabled());
            String fp = server.fingerprint();
            assertNotNull(fp);
            assertTrue(fp.matches("[0-9a-f]{64}"), "证书指纹为 64 位十六进制");
            assertTrue(server.urls().stream().anyMatch(u -> u.equals("https://127.0.0.1:" + teamPort)), server.urls().toString());

            // 指纹正确：能连上集群端口的 HTTPS（证书 SAN 含 127.0.0.1，主机名校验通过）
            HttpClient client = LiteClusterPeerService.buildPinnedClient(fp);
            HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + teamPort + "/team/ping"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            // 这个最小测试上下文没有业务控制器（404 也算握手成功拿到 HTTP 响应）
            assertTrue(r.statusCode() == 200 || r.statusCode() == 404, "TLS 握手成功，收到 HTTP " + r.statusCode());

            // 指纹不对：握手失败
            HttpClient wrong = LiteClusterPeerService.buildPinnedClient("0".repeat(64));
            assertThrows(Exception.class, () -> wrong.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + teamPort + "/team/ping"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.discarding()));

            // 证书文件在 home/config 下
            assertTrue(Files.isRegularFile(home.resolve("config").resolve("team-tls.p12")));
            String pass = Files.readString(home.resolve("config").resolve("team-tls.pass")).trim();
            java.util.Set<String> sans = LiteClusterServer.certSanIps(home.resolve("config").resolve("team-tls.p12"), pass);
            assertTrue(sans.contains("127.0.0.1"), "生成的证书 SAN 含回环地址：" + sans);

            server.disable();
            assertFalse(server.isEnabled());
            // 再次开启沿用已有证书（指纹不变，已加入的成员不会因为重复开启而掉线）
            server.enable();
            assertEquals(fp, server.fingerprint(), "重复开启集群共享不更换证书指纹");
            server.disable();
        } finally {
            ctx.close();
        }
    }

    @Test
    void oldCertificateReusedWhenCurrentLanIpStillCovered() {
        java.util.Set<String> san = java.util.Set.of("127.0.0.1", "192.168.9.50");
        assertEquals(java.util.List.of("192.168.9.50"),
                LiteClusterServer.usableLanIps(san, java.util.List.of("192.168.9.50", "10.0.0.5")),
                "多出一块网卡/其他接口地址变化时沿用旧证书，只通告证书覆盖的地址");
        assertTrue(LiteClusterServer.usableLanIps(san, java.util.List.of("192.168.9.51")).isEmpty(),
                "主机主 IP 真正变化、旧证书不覆盖任何当前地址时才需要重新签发");
        assertTrue(LiteClusterServer.usableLanIps(java.util.Set.of("127.0.0.1"), java.util.List.of("192.168.9.50")).isEmpty(),
                "旧证书只有回环、当前有局域网地址时需要重新签发补齐 SAN");
    }

    @Test
    void teamPortFilterOnlyAllowsTeamPaths() throws Exception {
        LiteClusterServer.ClusterPortFilter filter = new LiteClusterServer.ClusterPortFilter(13202);
        HttpServletRequest req = mock(HttpServletRequest.class);
        HttpServletResponse resp = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(req.getLocalPort()).thenReturn(13202);
        when(req.getRequestURI()).thenReturn("/social/account/list");
        // 集群端口的非 /team/** 路径直接 404，不进业务链路
        filter.doFilter(req, resp, chain);
        verify(resp).setStatus(404);
        verifyNoInteractions(chain);
        when(req.getRequestURI()).thenReturn("/team/ping");
        filter.doFilter(req, resp, chain);
        verify(chain).doFilter(req, resp);
    }
}
