package cn.callfans.admin.lite.team;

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
 * 主机端团队端口：真实内嵌 Tomcat 上开 HTTPS 连接器（自签证书 + 指纹）。
 * 成员端用指纹匹配的客户端能完成握手取到 Tomcat 响应；指纹不对则握手失败。
 * （只起一个最小 Web 容器，不加载整个应用上下文。）
 */
class LiteTeamServerTest {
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
        LiteTeamServer teamServer(ServletWebServerApplicationContext ctx,
                                  @Value("${callfans.lite.team.port}") int port,
                                  @Value("${callfans.home}") String home) {
            return new LiteTeamServer(ctx, port, home);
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
            LiteTeamServer server = ctx.getBean(LiteTeamServer.class);
            // 主端口起来之前 enable() 需要 webServer，run() 返回时主端口已就绪
            server.enable();
            assertTrue(server.isEnabled());
            String fp = server.fingerprint();
            assertNotNull(fp);
            assertTrue(fp.matches("[0-9a-f]{64}"), "证书指纹为 64 位十六进制");
            assertTrue(server.urls().stream().anyMatch(u -> u.equals("https://127.0.0.1:" + teamPort)), server.urls().toString());

            // 指纹正确：能连上团队端口的 HTTPS（证书 SAN 含 127.0.0.1，主机名校验通过）
            HttpClient client = LiteTeamHostService.buildPinnedClient(fp);
            HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + teamPort + "/team/ping"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            // 这个最小测试上下文没有业务控制器（404 也算握手成功拿到 HTTP 响应）
            assertTrue(r.statusCode() == 200 || r.statusCode() == 404, "TLS 握手成功，收到 HTTP " + r.statusCode());

            // 指纹不对：握手失败
            HttpClient wrong = LiteTeamHostService.buildPinnedClient("0".repeat(64));
            assertThrows(Exception.class, () -> wrong.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:" + teamPort + "/team/ping"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.discarding()));

            // 证书文件在 home/config 下
            assertTrue(Files.isRegularFile(home.resolve("config").resolve("team-tls.p12")));

            server.disable();
            assertFalse(server.isEnabled());
        } finally {
            ctx.close();
        }
    }

    @Test
    void teamPortFilterOnlyAllowsTeamPaths() throws Exception {
        LiteTeamServer.TeamPortFilter filter = new LiteTeamServer.TeamPortFilter(13202);
        HttpServletRequest req = mock(HttpServletRequest.class);
        HttpServletResponse resp = mock(HttpServletResponse.class);
        FilterChain chain = mock(FilterChain.class);
        when(req.getLocalPort()).thenReturn(13202);
        when(req.getRequestURI()).thenReturn("/social/account/list");
        // 团队端口的非 /team/** 路径直接 404，不进业务链路
        filter.doFilter(req, resp, chain);
        verify(resp).setStatus(404);
        verifyNoInteractions(chain);
        when(req.getRequestURI()).thenReturn("/team/ping");
        filter.doFilter(req, resp, chain);
        verify(chain).doFilter(req, resp);
    }
}
