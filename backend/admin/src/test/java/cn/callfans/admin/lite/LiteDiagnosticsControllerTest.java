package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteDiagnosticsControllerTest {
    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T v) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(v);
        return p;
    }

    private static MockHttpServletRequest local() {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr("127.0.0.1");
        return r;
    }

    @Test
    void redactsSecretsInLogsAndGuardsLoopback(@TempDir Path home) throws Exception {
        Path logs = home.resolve("logs");
        Files.createDirectories(logs);
        Files.writeString(logs.resolve("backend-console.log"),
                "line1 Authorization: Bearer SECRET_TOKEN_123456\nline2 password=MY_PASS secret=abc\nline3 proxy socks5://user:PW@1.2.3.4:1080\n");
        LiteDiagnosticsController ctl = new LiteDiagnosticsController(provider(null), home.toString(), 13200, "1.0.0");

        RemoteCall: {
            MockHttpServletRequest remote = new MockHttpServletRequest();
            remote.setRemoteAddr("10.0.0.8");
            assertEquals(403, ctl.logs(50, remote).getStatusCode().value());
            assertEquals(403, ctl.system(remote).getStatusCode().value());
        }
        ResponseEntity<?> resp = ctl.logs(50, local());
        assertEquals(200, resp.getStatusCode().value());
        String body = String.valueOf(resp.getBody());
        assertTrue(body.contains("line1"));
        assertFalse(body.contains("SECRET_TOKEN_123456"));
        assertFalse(body.contains("MY_PASS"));
        assertFalse(body.contains("PW@"), body);
        assertTrue(body.contains("***"));
        assertTrue(LiteDiagnosticsController.redact("token=abc123").contains("***"));

        Files.writeString(logs.resolve("backend-console.log"),
                "line1 INFO ok\nline2 ERROR upstream connect refused\nline3 INFO next\n"
                        + "line4 INFO unrelated\nline5 INFO unrelated2\nline6 INFO unrelated3\nline7 INFO unrelated4\n");
        MockHttpServletRequest kwReq = local();
        kwReq.setParameter("keyword", "connect refused");
        ResponseEntity<?> kwResp = ctl.logs(50, kwReq);
        String kwBody = String.valueOf(kwResp.getBody());
        assertTrue(kwBody.contains("upstream connect refused"), kwBody);
        assertTrue(kwBody.contains("line1 INFO ok"), "关键字命中时带上下文行：" + kwBody);
        assertFalse(kwBody.contains("line7 INFO unrelated4"), kwBody);

        ResponseEntity<?> sys = ctl.system(local());
        assertEquals(200, sys.getStatusCode().value());
        @SuppressWarnings("unchecked") Map<String, Object> data = (Map<String, Object>) ((Map<String, Object>) sys.getBody()).get("data");
        assertEquals(13200, data.get("backendPort"));
        assertTrue(data.containsKey("diskFreeMb"));

        assertEquals(200, ctl.adbStatus(local()).getStatusCode().value());
        assertEquals(400, ctl.restartAdb(local()).getStatusCode().value(), "本机没有 adb 时重启应返回明确错误");
    }
}
