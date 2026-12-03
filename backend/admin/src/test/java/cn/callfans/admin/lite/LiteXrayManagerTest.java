package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class LiteXrayManagerTest {
    private static String b64(String json) { return "vmess://" + Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8)); }
    private static final String UUID = "11111111-2222-3333-4444-555555555555";
    private final LiteXrayManager m = new LiteXrayManager("/tmp/lite-xray-test", "192.168.9.44", "172.25.0.0/16,127.0.0.1/32");

    @Test void parsesBase64JsonWsTls() {
        var v = LiteXrayManager.parse(b64("{\"v\":\"2\",\"ps\":\"t\",\"add\":\"example.com\",\"port\":\"443\",\"id\":\"" + UUID + "\",\"aid\":\"0\",\"scy\":\"auto\",\"net\":\"ws\",\"host\":\"h.example.com\",\"path\":\"/ray\",\"tls\":\"tls\",\"sni\":\"s.example.com\"}"));
        assertEquals("example.com", v.address()); assertEquals(443, v.port()); assertEquals("ws", v.net()); assertEquals("/ray", v.path());
        JsonNode c = m.buildConfig(v, "abc123abc123", "192.168.9.44", 35001);
        // 入口：只监听局域网地址，不开 0.0.0.0
        assertEquals("192.168.9.44", c.at("/inbounds/0/listen").asText());
        assertEquals(35001, c.at("/inbounds/0/port").asInt());
        // 默认出口是 blackhole，vmess 出口只被「白名单来源」的路由规则使用
        assertEquals("blackhole", c.at("/outbounds/0/protocol").asText());
        assertEquals("vmess", c.at("/outbounds/1/protocol").asText());
        assertEquals("out-abc123abc123", c.at("/routing/rules/0/outboundTag").asText());
        assertEquals("172.25.0.0/16", c.at("/routing/rules/0/source/0").asText());
        assertEquals("tls", c.at("/outbounds/1/streamSettings/security").asText());
        assertEquals("s.example.com", c.at("/outbounds/1/streamSettings/tlsSettings/serverName").asText());
        assertFalse(c.at("/outbounds/1/streamSettings/tlsSettings/allowInsecure").asBoolean());
        assertEquals("/ray", c.at("/outbounds/1/streamSettings/wsSettings/path").asText());
        assertEquals("h.example.com", c.at("/outbounds/1/streamSettings/wsSettings/headers/Host").asText());
    }

    @Test void parsesUriForm() {
        var v = LiteXrayManager.parse("vmess://" + UUID + "@example.com:8443?type=grpc&security=tls&serviceName=svc&sni=x.com#name");
        assertEquals("grpc", v.net()); assertEquals("svc", v.path()); assertEquals("tls", v.tls());
        assertEquals("svc", m.buildConfig(v, "t", "192.168.9.44", 35002).at("/outbounds/1/streamSettings/grpcSettings/serviceName").asText());
    }

    @Test void parsesShadowrocketForm() {
        // vmess://base64(auto:uuid@host:port)?remarks=…&udp=1&alterId=0 （UUID 是测试用的假值）
        String inner = Base64.getEncoder().withoutPadding().encodeToString(("auto:" + UUID + "@vm.example.com:20169").getBytes(StandardCharsets.UTF_8));
        var v = LiteXrayManager.parse("vmess://" + inner + "?remarks=%5BUS%5D-1.2.3.4&udp=1&alterId=0");
        assertEquals("vm.example.com", v.address()); assertEquals(20169, v.port()); assertEquals(UUID, v.uuid());
        assertEquals("auto", v.security()); assertEquals("tcp", v.net()); assertEquals(0, v.alterId()); assertEquals("", v.tls());
        // 带 ws + tls 参数
        var w = LiteXrayManager.parse("vmess://" + inner + "?obfs=websocket&path=%2Fray&obfsParam=h.example.com&tls=1&peer=s.example.com&alterId=2");
        assertEquals("ws", w.net()); assertEquals("/ray", w.path()); assertEquals("h.example.com", w.host()); assertEquals("tls", w.tls()); assertEquals("s.example.com", w.sni()); assertEquals(2, w.alterId());
        var c = m.buildConfig(v, "t", "192.168.9.44", 35005);
        assertEquals("none", c.at("/outbounds/1/streamSettings/security").asText());
        assertEquals("tcp", c.at("/outbounds/1/streamSettings/network").asText());
        // 解码后既不是 JSON 也不是 method:uuid@host:port
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse("vmess://" + Base64.getEncoder().encodeToString("hello".getBytes()) + "?remarks=x"));
    }

    @Test void tcpHttpHeader() {
        var v = LiteXrayManager.parse(b64("{\"add\":\"1.2.3.4\",\"port\":80,\"id\":\"" + UUID + "\",\"net\":\"tcp\",\"type\":\"http\",\"host\":\"a.com\",\"path\":\"/p\"}"));
        var c = m.buildConfig(v, "t", "192.168.9.44", 35003);
        assertEquals("http", c.at("/outbounds/1/streamSettings/tcpSettings/header/type").asText());
        assertEquals("/p", c.at("/outbounds/1/streamSettings/tcpSettings/header/request/path/0").asText());
    }

    @Test void rejectsBadLinks() {
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse("ss://abc"));
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(null));
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse("vmess://!!!notbase64"));
        // 地址里夹带非法字符
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com;rm -rf\",\"port\":1,\"id\":\"" + UUID + "\"}")));
        // 端口越界 / UUID 不合法 / 不支持的传输 / 不支持的加密
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":70000,\"id\":\"" + UUID + "\"}")));
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":1,\"id\":\"zzzz\"}")));
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":1,\"id\":\"" + UUID + "\",\"net\":\"quic\"}")));
        assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":1,\"id\":\"" + UUID + "\",\"scy\":\"weird\"}")));
    }

    @Test void tunnelInterfacesAreNeverChosen() {
        for (String n : new String[]{"utun8", "utun0", "tun0", "tap1", "ppp0", "ipsec0", "vmnet8", "docker0", "br-1a2b", "veth12", "awdl0", "llw0", "bridge100", "wg0", "tailscale0", "lo0"})
            assertTrue(LiteXrayManager.isTunnelName(n), n);
        for (String n : new String[]{"en0", "en1", "eth0", "wlan0", "enp3s0"})
            assertFalse(LiteXrayManager.isTunnelName(n), n);
    }

    @Test void friendlyErrors() {
        assertTrue(assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":\"abc\",\"id\":\"" + UUID + "\"}"))).getMessage().contains("不是数字"));
        assertTrue(assertThrows(LiteXrayManager.BadLink.class, () -> LiteXrayManager.parse("vmess://" + Base64.getEncoder().encodeToString("not json".getBytes()))).getMessage().contains("JSON"));
    }

    @Test void configNeverEchoesInjectionIntoStructure() {
        // 路径里带引号/换行：由 Jackson 转义，不会破坏 JSON 结构
        var v = LiteXrayManager.parse(b64("{\"add\":\"a.com\",\"port\":1,\"id\":\"" + UUID + "\",\"net\":\"ws\",\"path\":\"/x\\\"},{\\\"evil\\\":1\"}"));
        var c = m.buildConfig(v, "t", "192.168.9.44", 35004);
        assertEquals(2, c.get("outbounds").size());
        assertEquals("/x\"},{\"evil\":1", c.at("/outbounds/1/streamSettings/wsSettings/path").asText());
    }
}
