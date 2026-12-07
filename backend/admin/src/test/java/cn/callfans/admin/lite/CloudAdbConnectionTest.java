package cn.callfans.admin.lite;

import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbConnection;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 平台文档里的会话信息：gateway 是嵌套对象、用户名叫 sshUsername；旧的平铺写法也要继续能解析。 */
class CloudAdbConnectionTest {
    @Test
    void parsesNestedGatewayAndSshUsername() {
        Map<String, Object> info = Map.of(
                "sshUsername", "adb_100", "password", "p-1",
                "gateway", Map.of("host", "gw.example.com", "port", 2222, "hostKey", "ssh-ed25519 AAAA"),
                "macos", "ssh -L ...");
        CloudAdbConnection c = CloudAdbConnection.from(info);
        assertTrue(c.usable());
        assertEquals("gw.example.com", c.getHost());
        assertEquals(2222, c.getPort());
        assertEquals("adb_100", c.getUsername());
        assertEquals("ssh-ed25519 AAAA", c.getHostKey());
        assertFalse(c.toString().contains("p-1"), "密码不能出现在 toString 里");
    }

    @Test
    void stillParsesFlatShape() {
        CloudAdbConnection c = CloudAdbConnection.from(Map.of("host", "h", "port", "22", "username", "u", "password", "x"));
        assertTrue(c.usable());
        assertEquals(22, c.getPort());
    }

    @Test
    void gatewayNullMeansNotUsable() {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("sshUsername", "u"); m.put("password", "p"); m.put("gateway", null);
        assertFalse(CloudAdbConnection.from(m).usable());
    }
}
