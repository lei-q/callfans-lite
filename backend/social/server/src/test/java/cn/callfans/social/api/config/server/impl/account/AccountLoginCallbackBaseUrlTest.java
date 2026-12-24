package cn.callfans.social.api.config.server.impl.account;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 登录回调基地址的默认推导：不配置任何东西时也要能给出 RPA 可达的回调地址。
 * <p>
 * 优先级：显式配置 → 当前登录请求（Origin / X-Forwarded-hot / Host / serverName）→ rpa.logUrl 的协议+主机。
 */
class AccountLoginCallbackBaseUrlTest {

    private static String resolve(String configured, HttpServletRequest request, String rpaLogUrl) {
        return AccountAdminServiceImpl.resolveCallbackBaseUrl(configured, request, rpaLogUrl);
    }

    @Test
    @DisplayName("显式配置优先，末尾斜杠被去掉")
    void configuredWins() {
        HttpServletRequest request = request("https://ignored.example.cn", null, null, null, 0);
        assertEquals("https://nginx-web", resolve("  https://nginx-web/  ", request, null));
    }

    @Test
    @DisplayName("未配置时取请求的 Origin")
    void usesOrigin() {
        HttpServletRequest request = request("https://web.example.cn", null, null, null, 0);
        assertEquals("https://web.example.cn", resolve("", request, "https://nginx-web/x?y=1"));
    }

    @Test
    @DisplayName("Origin 为 null（部分同源请求不带）或非法时继续看后续来源")
    void ignoresNullOrigin() {
        HttpServletRequest request = request("null", "https", null, "172.25.1.214:13200", 0);

        assertEquals("https://172.25.1.214:13200", resolve(null, request, null));
    }

    @Test
    @DisplayName("X-Forwarded-Proto + X-Forwarded-Host 优先于 Host")
    void usesForwarded() {
        HttpServletRequest request = request(null, "https", "public.example.cn, 10.0.0.1", "172.17.0.2:13200", 0);

        assertEquals("https://public.example.cn", resolve(null, request, null));
    }

    @Test
    @DisplayName("只有 Host 头时按请求 scheme 拼 Host")
    void usesHostHeader() {
        HttpServletRequest request = request(null, null, null, "172.25.1.214:13200", 0);

        assertEquals("http://172.25.1.214:13200", resolve(null, request, null));
    }

    @Test
    @DisplayName("Host 也没有时用 serverName，非标准端口才拼端口")
    void usesServerName() {
        assertEquals("http://localhost", resolve(null, request(null, null, null, null, 80), null));
        assertEquals("http://localhost:13200", resolve(null, request(null, null, null, null, 13200), null));
    }

    @Test
    @DisplayName("无请求上下文时取 rpa.logUrl 的协议+主机兜底")
    void fallsBackToRpaLogUrlOrigin() {
        assertEquals("https://nginx-web",
                resolve(null, null, "https://nginx-web/mobile_web/tasklog?task_id="));
        assertEquals("http://172.25.1.214:8001",
                resolve("", null, "http://172.25.1.214:8001/some/path"));
    }

    @Test
    @DisplayName("什么都没有时返回 null（不下发 callback_url 变量）")
    void returnsNullWhenNothing() {
        assertNull(resolve(null, null, null));
        assertNull(resolve("  ", null, ""));
        assertNull(resolve(null, null, "not-a-url"));
    }

    @Test
    @DisplayName("请求推导的 origin 末尾不带斜杠")
    void requestOriginHasNoTrailingSlash() {
        HttpServletRequest request = request("https://web.example.cn/", null, null, null, 0);
        assertEquals("https://web.example.cn", resolve(null, request, null));
    }

    private static HttpServletRequest request(String origin, String forwardedProto,
                                              String forwardedHost, String host, int serverPort) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("Origin")).thenReturn(origin);
        when(request.getHeader("X-Forwarded-Proto")).thenReturn(forwardedProto);
        when(request.getHeader("X-Forwarded-Host")).thenReturn(forwardedHost);
        when(request.getHeader("Host")).thenReturn(host);
        when(request.getScheme()).thenReturn("http");
        when(request.getServerName()).thenReturn("localhost");
        when(request.getServerPort()).thenReturn(serverPort);
        return request;
    }
}
