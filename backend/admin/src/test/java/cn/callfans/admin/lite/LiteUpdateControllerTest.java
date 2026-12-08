package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteUpdateControllerTest {
    @SuppressWarnings("unchecked")
    private LiteUpdateController ctl(int active) {
        LiteScriptRunner r = mock(LiteScriptRunner.class);
        when(r.activeCount()).thenReturn(active);
        ObjectProvider<LiteScriptRunner> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(r);
        return new LiteUpdateController(p);
    }

    private static MockHttpServletRequest local() {
        MockHttpServletRequest q = new MockHttpServletRequest();
        q.setRemoteAddr("127.0.0.1");
        return q;
    }

    @Test
    void idleOnlyWhenNoActiveTasks() {
        assertEquals(Map.of("idle", true, "active", 0), ctl(0).idle(local()).getBody());
        assertEquals(Map.of("idle", false, "active", 3), ctl(3).idle(local()).getBody());
    }

    @Test
    void rejectsRemoteAndBrowserOrigin() {
        MockHttpServletRequest remote = new MockHttpServletRequest();
        remote.setRemoteAddr("192.168.1.9");
        assertEquals(403, ctl(0).idle(remote).getStatusCode().value());
        MockHttpServletRequest page = local();
        page.addHeader("Origin", "http://evil.example");
        assertEquals(403, ctl(0).idle(page).getStatusCode().value());
    }
}
