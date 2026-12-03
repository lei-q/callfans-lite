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
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ADB 连不上时「关闭旧通道、重新建立」的单元测试。
 * <p>
 * 会话还在「准备中」（controlState=0）时网关一定不认密码，连上去只会得到
 * {@code Auth fail for methods 'password'}，然后旧会话被作废、重建出来的新会话
 * 同样还在准备中 —— 通道永远建不起来。所以准备中一律不连，等平台就绪。
 * 已可连接（controlState=1）还认证失败，才是真的凭据不对，作废后重建。
 *
 * @author everyBody
 */
class CloudAdbTunnelSessionReadyTest {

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
        // 不等平台把目标端准备好（测试里直接按现状连一次），免得用例卡在轮询上
        setField(manager, "sessionReadyTimeoutMs", 0L);
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
    }

    @Test
    @DisplayName("会话还在准备中：这轮不连网关，也不作废会话，等平台就绪")
    void waitWhenSessionNotReadyYet() throws Exception {
        // 平台说这条会话还在「准备中」（controlState=0），网关不认它的密码
        when(sessionService.getSession(SESSION_ID)).thenReturn(session(0, 0));
        CloudAdbTunnel tunnel = tunnel();
        FailingManager failing = (FailingManager) manager;

        assertThrows(BusinessException.class, () -> invokeOpenTunnel(tunnel));

        // 一次认证都不该发：发了必然 Auth fail，然后把还在准备的会话作废、陷入重建死循环
        assertEquals(0, failing.connectAttempts);
        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
        assertEquals(SESSION_ID, tunnel.getSessionId());
        assertEquals("pwd", tunnel.getPassword());
    }

    @Test
    @DisplayName("会话已可连接还认证失败：才是密码错，作废会话")
    void cancelSessionWhenReadyButAuthFailed() throws Exception {
        // 平台说这条会话已经「可连接」（controlState=1）
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        when(sessionService.getSession(SESSION_ID)).thenAnswer(inv -> cancelled.get() ? session(3, 3) : session(1, 1));
        when(sessionService.cancelSession(anyString())).thenAnswer(inv -> {
            cancelled.set(true);
            return new CloudAdbSessionItem();
        });
        CloudAdbTunnel tunnel = tunnel();

        assertThrows(BusinessException.class, () -> invokeOpenTunnel(tunnel));

        verify(sessionService).interruptSession(SESSION_ID);
        verify(sessionService).cancelSession(SESSION_ID);
    }

    @Test
    @DisplayName("重签凭据被平台拒了，但手里还有密码：继续用这条会话，不新建")
    void reusePasswordWhenRenewRejected() throws Exception {
        when(sessionService.renewCredentials(anyString()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 409：ADB 状态或执行版本冲突"));
        when(sessionService.listSessions(PHONE)).thenReturn(Collections.emptyList());
        CloudAdbTunnel tunnel = tunnel();

        // 不抛异常：这轮保活不该因为重签失败就崩掉
        invokeBuildSession(tunnel);

        assertEquals(SESSION_ID, tunnel.getSessionId());
        assertEquals("pwd", tunnel.getPassword());
    }

    /**
     * 造一条平台会话视图。
     *
     * @param controlState 控制状态（0 准备中、1 可连接、3 已关闭确认）
     * @param status       会话状态
     * @return 会话视图
     */
    private CloudAdbSessionItem session(int controlState, int status) {
        CloudAdbSessionItem item = new CloudAdbSessionItem();
        item.setId(SESSION_ID);
        item.setPhoneCode(PHONE);
        item.setControlState(controlState);
        item.setStatus(status);
        item.setTransportState(1);
        return item;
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
        tunnel.setConnectExpiresAt(Instant.now().plusSeconds(3600));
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

    private void invokeBuildSession(CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("buildSession",
                CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        try {
            method.invoke(manager, tunnel, "KEEP_ALIVE", false);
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

        /**
         * 实际发起过多少次 SSH 认证
         */
        private int connectAttempts;

        @Override
        protected CloudAdbSshGateway createSshGateway(CloudAdbTunnel tunnel) {
            return new CloudAdbSshGateway("adb_1", "pwd", "127.0.0.1", 19089, "ssh-ed25519 AAAA") {
                @Override
                public void connect(String bindHost, int bindPort, int connectTimeoutMs, int keepAliveMs)
                        throws JSchException {
                    connectAttempts++;
                    throw new JSchException("Auth fail for methods 'password'");
                }
            };
        }
    }
}
