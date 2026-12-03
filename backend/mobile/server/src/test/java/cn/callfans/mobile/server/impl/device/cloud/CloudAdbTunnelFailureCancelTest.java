package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import com.jcraft.jsch.JSchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「通道建立失败就作废平台会话」的单元测试。
 * <p>
 * 建不出来还把会话留着，只会白占租户的并发额度（平台一个云机只允许一条通道生效），
 * 额度被占满之后连正常设备都建不上通道。作废掉，下次重新建一条新的。
 *
 * @author everyBody
 */
class CloudAdbTunnelFailureCancelTest {

    /**
     * 会话编号
     */
    private static final String SESSION_ID = "9001";

    /**
     * 云机业务编号
     */
    private static final String PHONE = "P1";

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    @BeforeEach
    void setUp() throws Exception {
        manager = new FailingManager();
        sessionService = mock(CloudAdbSessionService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", mock(CloudAdbTunnelLogService.class));
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
    }

    @Test
    @DisplayName("SSH 连不上时作废平台会话，把并发额度还回去")
    void cancelPlatformSessionWhenConnectFailed() throws Exception {
        CloudAdbTunnel tunnel = tunnel();

        assertThrows(BusinessException.class, () -> invokeOpenTunnel(tunnel));

        // 会话被中断 + 取消，额度还回给租户
        verify(sessionService).interruptSession(SESSION_ID);
        verify(sessionService).cancelSession(SESSION_ID);
        // 本地不再记着这条会话，下次重新建一条
        assertNull(tunnel.getSessionId());
    }

    @Test
    @DisplayName("本地端口监听失败时保留会话（会话本身是好的，只是本机端口被占）")
    void keepSessionWhenLocalPortBusy() throws Exception {
        manager = new LocalListenFailManager();
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", mock(CloudAdbTunnelLogService.class));
        CloudAdbTunnel tunnel = tunnel();

        assertThrows(BusinessException.class, () -> invokeOpenTunnel(tunnel));

        verify(sessionService, never()).cancelSession(anyString());
        assertEquals(SESSION_ID, tunnel.getSessionId());
    }

    /**
     * 造一条已经有平台会话的隧道。
     *
     * @return 隧道
     */
    private CloudAdbTunnel tunnel() {
        CloudAdbTunnel tunnel = new CloudAdbTunnel(PHONE, "127.0.0.1", 5555);
        tunnel.setSessionId(SESSION_ID);
        tunnel.setUsername("adb_" + SESSION_ID);
        tunnel.setPassword("pwd");
        tunnel.setGatewayHost("127.0.0.1");
        tunnel.setGatewayPort(19089);
        tunnel.setChannelExpiresAt(Instant.now().plusSeconds(3600));
        tunnel.setHardExpiresAt(Instant.now().plusSeconds(8 * 3600));
        return tunnel;
    }

    private void invokeOpenTunnel(CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("openTunnel", CloudAdbTunnel.class);
        method.setAccessible(true);
        try {
            method.invoke(manager, tunnel);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(field);
    }

    /**
     * 连不上网关的管理器。
     */
    private static class FailingManager extends CloudAdbTunnelManager {

        @Override
        protected CloudAdbSshGateway createSshGateway(CloudAdbTunnel tunnel) {
            return new CloudAdbSshGateway("adb_1", "pwd", "127.0.0.1", 19089, "ssh-ed25519 AAAA") {
                @Override
                public void connect(String bindHost, int bindPort, int connectTimeoutMs, int keepAliveMs)
                        throws JSchException {
                    throw new JSchException("Auth fail for methods 'password'");
                }
            };
        }
    }

    /**
     * 网关连上了、但本地端口监听失败的管理器。
     */
    private static class LocalListenFailManager extends CloudAdbTunnelManager {

        @Override
        protected CloudAdbSshGateway createSshGateway(CloudAdbTunnel tunnel) {
            return new CloudAdbSshGateway("adb_1", "pwd", "127.0.0.1", 19089, "ssh-ed25519 AAAA") {
                @Override
                public void connect(String bindHost, int bindPort, int connectTimeoutMs, int keepAliveMs)
                        throws JSchException {
                    throw new JSchException("监听本地端口[" + bindHost + ":" + bindPort + "]失败：Address already in use");
                }
            };
        }
    }
}
