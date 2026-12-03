package cn.callfans.framework.job;

import cn.callfans.commons.exception.BusinessException;
import com.dtflys.forest.http.ForestResponse;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 用本机假的 XXL-JOB 调度中心验证自动登录、cookie 缓存与失效后重新登录。不连接任何真实服务。 */
class XxlCookieProviderTest {
    HttpServer server;
    final AtomicInteger logins = new AtomicInteger();
    volatile String lastForm = "";
    String base;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/job-admin/login", ex -> {
            lastForm = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean ok = lastForm.contains("userName=admin") && lastForm.contains("password=pw%26test");
            byte[] body = (ok ? "{\"code\":200,\"msg\":null,\"content\":null}" : "{\"code\":500,\"msg\":\"bad\"}").getBytes(StandardCharsets.UTF_8);
            if (ok) ex.getResponseHeaders().add("Set-Cookie", "XXL_JOB_LOGIN_IDENTITY=token" + logins.incrementAndGet() + "; Path=/job-admin; HttpOnly");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/job-admin/";
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void loginParsesCookie() throws Exception {
        assertEquals("XXL_JOB_LOGIN_IDENTITY=token1", XxlLogin.login(base, "admin", "pw&test", Duration.ofSeconds(3)));
        assertTrue(lastForm.contains("password=pw%26test"), "密码需要做表单编码");
    }

    @Test void wrongPasswordIsAuthFailure() {
        var e = assertThrows(XxlLogin.LoginException.class, () -> XxlLogin.login(base, "admin", "nope", Duration.ofSeconds(3)));
        assertTrue(e.authFailed);
        assertFalse(e.getMessage().contains("nope"));
    }

    @Test void unreachableIsNotAuthFailure() {
        var e = assertThrows(XxlLogin.LoginException.class, () -> XxlLogin.login("http://127.0.0.1:1/x/", "a", "b", Duration.ofSeconds(2)));
        assertFalse(e.authFailed);
    }

    @Test void providerCachesAndRelogsInAfterInvalidate() {
        XxlCookieProvider p = new XxlCookieProvider();
        p.configure(base, "admin", "pw&test", "STATIC=1");
        assertTrue(p.autoLogin());
        assertEquals("XXL_JOB_LOGIN_IDENTITY=token1", p.cookie());
        assertEquals("XXL_JOB_LOGIN_IDENTITY=token1", p.cookie());
        assertEquals(1, logins.get(), "第二次应命中缓存");
        p.invalidate();
        assertEquals("XXL_JOB_LOGIN_IDENTITY=token2", p.cookie());
        assertEquals(2, logins.get());
    }

    @Test void providerWithoutAccountKeepsStaticCookie() {
        XxlCookieProvider p = new XxlCookieProvider();
        p.configure(base, "", "", "XXL_JOB_LOGIN_IDENTITY=fixed");
        assertFalse(p.autoLogin());
        assertEquals("XXL_JOB_LOGIN_IDENTITY=fixed", p.cookie());
        assertEquals(0, logins.get());
    }

    @Test void providerLoginFailureIsBusinessErrorWithoutSecrets() {
        XxlCookieProvider p = new XxlCookieProvider();
        p.configure(base, "admin", "wrong-pass", "");
        var e = assertThrows(BusinessException.class, p::cookie);
        assertFalse(e.getMessage().contains("wrong-pass"));
    }

    @Test void unauthenticatedDetection() {
        ForestResponse r302 = mock(ForestResponse.class); when(r302.getStatusCode()).thenReturn(302);
        ForestResponse html = mock(ForestResponse.class); when(html.getStatusCode()).thenReturn(200); when(html.getContent()).thenReturn("<!DOCTYPE html><html>login</html>");
        ForestResponse ok = mock(ForestResponse.class); when(ok.getStatusCode()).thenReturn(200); when(ok.getContent()).thenReturn("{\"code\":200}");
        assertTrue(CallfansJobService.unauthenticated(r302));
        assertTrue(CallfansJobService.unauthenticated(html));
        assertFalse(CallfansJobService.unauthenticated(ok));
        assertFalse(CallfansJobService.unauthenticated(null));
    }

    @Test void jobModeConditionsAreMutuallyExclusive() {
        var local = cn.callfans.framework.job.local.LocalJobScheduler.class.getAnnotation(ConditionalOnProperty.class);
        var xxl = cn.callfans.framework.config.XxlJobConfig.class.getAnnotation(ConditionalOnProperty.class);
        assertEquals("callfans.job.mode", local.name()[0]);
        assertEquals("local", local.havingValue());
        assertEquals("callfans.job.mode", xxl.name()[0]);
        assertEquals("xxl", xxl.havingValue());
    }
}
