package cn.callfans.mobile.server.impl.device.cloud;

import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.Session;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link CloudAdbSshGateway} 本地监听与 SSH 会话解耦的单元测试。
 * <p>
 * 平台网关会在客户端断开 ADB 之后把 SSH 断掉（控制台显示「等待重连」）。
 * 本地监听端口是应用自己开的，不能跟着 SSH 一起消失，否则外部 adb（RPA）
 * 在这段时间连过来就是 {@code Connection refused}。
 *
 * @author everyBody
 */
class CloudAdbSshGatewayTest {

    /**
     * 平台钉住的主机公钥（只需要是合法 base64）
     */
    private static final String HOST_KEY =
            "ssh-ed25519 " + Base64.getEncoder().encodeToString("test-host-key".getBytes());

    @Test
    @DisplayName("SSH 连不上时本地端口仍然在监听，客户端连接会被接受后关闭")
    void listenerStaysWhenSessionFails() throws Exception {
        int port = freePort();
        CloudAdbSshGateway gateway = newGateway();

        invokeOpenListener(gateway, "127.0.0.1", port);
        assertTrue(gateway.isListening(), "本地端口应该在监听");
        assertFalse(gateway.isConnected(), "没有 SSH 服务端，会话不应该连上");

        // 网关侧没有 SSH 服务（端口是空的），转发会失败并关闭客户端连接；
        // 关键是这个连接是被「接受」的，而不是 Connection refused
        try (Socket client = new Socket()) {
            client.connect(new InetSocketAddress("127.0.0.1", port), 2000);
            client.setSoTimeout(5000);
            assertEquals(-1, client.getInputStream().read(), "转发失败后客户端连接应该被关闭");
        }
        assertTrue(gateway.isListening(), "一次失败的转发不能把监听端口带走");
        gateway.close();
    }

    @Test
    @DisplayName("作废 SSH 会话不影响本地监听端口")
    void invalidateSessionKeepsListener() throws Exception {
        int port = freePort();
        CloudAdbSshGateway gateway = newGateway();

        invokeOpenListener(gateway, "127.0.0.1", port);
        gateway.invalidateSession();
        assertTrue(gateway.isListening(), "作废 SSH 会话后本地端口还要在监听，等客户端连进来按需重连");
        assertFalse(gateway.isConnected(), "SSH 会话应该已经被作废");
        gateway.close();
    }

    @Test
    @DisplayName("关闭后端口释放，可以重新监听")
    void closeReleasesPort() throws Exception {
        int port = freePort();
        CloudAdbSshGateway gateway = newGateway();

        invokeOpenListener(gateway, "127.0.0.1", port);
        assertTrue(gateway.isListening());

        gateway.close();
        assertFalse(gateway.isListening());

        // 端口能让出来，重建隧道时才能重新监听在同一个端口上
        try (ServerSocket reused = new ServerSocket(port)) {
            assertTrue(reused.isBound());
        }
        assertThrows(Exception.class, () -> gateway.connect("127.0.0.1", port, 1000, 0),
                "关闭后的网关不再接受连接");
    }

    @Test
    @DisplayName("一条连接打开通道超时，不会作废其它客户端正在用的 SSH 会话")
    void channelOpenTimeoutKeepsSharedSessionAlive() throws Exception {
        CloudAdbSshGateway gateway = newGateway();
        Session shared = mock(Session.class);
        when(shared.isConnected()).thenReturn(true);
        setSession(gateway, shared);
        ChannelDirectTCPIP channel = mock(ChannelDirectTCPIP.class);
        when(channel.isClosed()).thenReturn(false);

        gateway.handleChannelOpenTimeout(channel, 2);

        // 只断了自己这一条通道
        verify(channel).disconnect();
        // 共享的会话没被动：别的客户端正在传输的数据不会被这一条连接的慢拖死
        assertSame(shared, sessionOf(gateway));
        verify(shared, never()).disconnect();
    }

    @Test
    @DisplayName("会话本身已经断了时才作废它，好让下一次重试重建")
    void channelOpenTimeoutInvalidatesDeadSession() throws Exception {
        CloudAdbSshGateway gateway = newGateway();
        Session dead = mock(Session.class);
        when(dead.isConnected()).thenReturn(false);
        setSession(gateway, dead);
        ChannelDirectTCPIP channel = mock(ChannelDirectTCPIP.class);
        when(channel.isClosed()).thenReturn(false);

        gateway.handleChannelOpenTimeout(channel, 1);

        assertNull(sessionOf(gateway));
        verify(dead).disconnect();
    }

    @Test
    @DisplayName("预热：会话还活着时不重建，避免多发一条 SSH 连接")
    void warmUpKeepsAliveSession() throws Exception {
        CloudAdbSshGateway gateway = newGateway();
        Session alive = mock(Session.class);
        when(alive.isConnected()).thenReturn(true);
        setSession(gateway, alive);

        assertTrue(gateway.warmUpSession());

        assertSame(alive, sessionOf(gateway));
        verify(alive, never()).disconnect();
    }

    @Test
    @DisplayName("预热：会话已经断了就去重建，连不上网关时自己兜住异常")
    void warmUpRebuildsDeadSession() throws Exception {
        CloudAdbSshGateway gateway = newGateway();
        Session dead = mock(Session.class);
        when(dead.isConnected()).thenReturn(false);
        setSession(gateway, dead);
        // 网关连不上（端口没人听），预热要自己兜住异常，不能往外抛
        setConnectTimeout(gateway, 500);

        assertFalse(gateway.warmUpSession(), "连不上网关时预热应该失败而不是抛异常");

        // 没有装上新的会话：死会话也不会被我们断开（它自己已经是死的）
        assertSame(dead, sessionOf(gateway));
        verify(dead, never()).disconnect();
    }

    private static void setConnectTimeout(CloudAdbSshGateway gateway, int timeoutMs) throws Exception {
        Field timeout = CloudAdbSshGateway.class.getDeclaredField("connectTimeoutMs");
        timeout.setAccessible(true);
        timeout.setInt(gateway, timeoutMs);
    }

    private static void setSession(CloudAdbSshGateway gateway, Session session) throws Exception {
        Field field = CloudAdbSshGateway.class.getDeclaredField("session");
        field.setAccessible(true);
        field.set(gateway, session);
    }

    private static Session sessionOf(CloudAdbSshGateway gateway) throws Exception {
        Field field = CloudAdbSshGateway.class.getDeclaredField("session");
        field.setAccessible(true);
        return (Session) field.get(gateway);
    }

    private static CloudAdbSshGateway newGateway() {
        return new CloudAdbSshGateway("adb_1", "pwd", "127.0.0.1", 19089, HOST_KEY);
    }    private static void invokeOpenListener(CloudAdbSshGateway gateway, String host, int port) throws Exception {
        Method method = CloudAdbSshGateway.class.getDeclaredMethod("openListener", String.class, int.class);
        method.setAccessible(true);
        method.invoke(gateway, host, port);
        // SSH 连不上时不要让测试线程等太久
        Field timeout = CloudAdbSshGateway.class.getDeclaredField("connectTimeoutMs");
        timeout.setAccessible(true);
        timeout.setInt(gateway, 1000);
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
