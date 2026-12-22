package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class LiteProjectionControllerTest {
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
    @SuppressWarnings("unchecked")
    void statusAndRecoverResetStreamAndVerifyDevice(@TempDir Path home) throws Exception {
        Path logs = home.resolve("logs");
        Files.createDirectories(logs);
        Files.writeString(logs.resolve("backend-console.log"),
                "2026-12-22 10:00:00 | ERROR | 实时投屏已启动：SER1\n2026-12-22 10:00:01 | INFO | unrelated line\n"
                        + "2026-12-22 10:00:02 | ERROR | 实时投屏已停止：SER1（视频流已结束 password=SECRET）\n");

        LiteStreamService streams = mock(LiteStreamService.class);
        when(streams.stats()).thenReturn(Map.of("maxStreams", 8, "activeSessions", 1,
                "sessions", List.of(Map.of("serial", "SER1", "viewers", 1, "closed", false, "serverAlive", false))));
        when(streams.resetSessions("SER1")).thenReturn(1);

        LiteDeviceScreenService screen = mock(LiteDeviceScreenService.class);
        when(screen.serialRecord(101L)).thenReturn("SER1");
        when(screen.serialOf(101L)).thenReturn(new LiteDeviceScreenService.Target("SER1", false));
        when(screen.screen(eq(101L), anyInt(), anyInt()))
                .thenReturn(new LiteDeviceScreenService.Frame(new byte[]{1, 2, 3}, 720, 1600, System.currentTimeMillis()));

        LiteProjectionController ctl = new LiteProjectionController(provider(streams), provider(screen), provider(null), home.toString());

        MockHttpServletRequest remote = new MockHttpServletRequest();
        remote.setRemoteAddr("10.0.0.8");
        assertEquals(403, ctl.status("101", null, remote).getStatusCode().value());
        assertEquals(403, ctl.recover(Map.of("deviceId", "101"), remote).getStatusCode().value());

        ResponseEntity<?> statusResp = ctl.status("101", null, local());
        assertEquals(200, statusResp.getStatusCode().value());
        Map<String, Object> data = (Map<String, Object>) ((Map<String, Object>) statusResp.getBody()).get("data");
        Map<String, Object> device = (Map<String, Object>) data.get("device");
        assertTrue((Boolean) device.get("available"));
        assertEquals("SER1", device.get("serial"));
        String logText = String.valueOf(data.get("recentProjectionLogs"));
        assertTrue(logText.contains("实时投屏已停止"), logText);
        assertFalse(logText.contains("unrelated line"), logText);
        assertFalse(logText.contains("SECRET"), logText);

        ResponseEntity<?> recoverResp = ctl.recover(Map.of("deviceId", "101", "restartAdb", false), local());
        assertEquals(200, recoverResp.getStatusCode().value());
        Map<String, Object> rec = (Map<String, Object>) ((Map<String, Object>) recoverResp.getBody()).get("data");
        assertEquals(Boolean.TRUE, rec.get("success"), rec.toString());
        assertEquals(1, rec.get("streamsClosed"));
        assertEquals(Boolean.TRUE, rec.get("screenshotOk"));
        verify(streams).resetSessions("SER1");
        verify(screen).resetRuntimeCache("SER1");
        verify(screen).screen(eq(101L), anyInt(), anyInt());
        Map<String, Object> recDevice = (Map<String, Object>) rec.get("device");
        assertEquals(Boolean.TRUE, recDevice.get("available"));
        assertTrue(String.valueOf(rec.get("message")).contains("重新打开投屏"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void recoverReportsFailureReasonWhenDeviceUnavailable(@TempDir Path home) {
        LiteStreamService streams = mock(LiteStreamService.class);
        when(streams.resetSessions("SER1")).thenReturn(0);
        LiteDeviceScreenService screen = mock(LiteDeviceScreenService.class);
        when(screen.serialRecord(101L)).thenReturn("SER1");
        when(screen.serialOf(101L)).thenThrow(new LiteDeviceScreenService.DeviceUnavailable("设备离线"));
        LiteProjectionController ctl = new LiteProjectionController(provider(streams), provider(screen), provider(null), home.toString());
        ResponseEntity<?> resp = ctl.recover(Map.of("deviceId", "101", "restartAdb", false), local());
        Map<String, Object> rec = (Map<String, Object>) ((Map<String, Object>) resp.getBody()).get("data");
        assertEquals(Boolean.FALSE, rec.get("success"), rec.toString());
        assertTrue(String.valueOf(rec.get("failureReason")).contains("设备离线"), rec.toString());
        assertTrue(String.valueOf(rec.get("message")).contains("投屏恢复未完全成功"));
    }
}
