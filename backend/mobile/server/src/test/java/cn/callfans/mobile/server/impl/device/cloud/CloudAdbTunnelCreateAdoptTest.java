package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbGateway;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 「创建 ADB 会话时响应丢了」的单元测试。
 * <p>
 * 创建是异步的：平台把会话和授权落库、再让机房打通目标端。
 * 我们的创建请求超时 / 断线时，平台那边其实已经建出会话了 ——
 * 这条会话在我们手上没有编号，既用不了也作废不了，
 * 就在平台上一直占着租户的并发额度（额度按活着的会话算），别的云机建不出通道。
 * 所以要去平台把这台云机刚建出来的那条会话捞回来接管。
 *
 * @author everyBody
 */
class CloudAdbTunnelCreateAdoptTest {

    /**
     * 云机业务编号
     */
    private static final String PHONE = "P1";

    /**
     * 申请的首连时长（毫秒）
     */
    private static final int CONNECT = 600000;

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", mock(CloudAdbTunnelLogService.class));
        setField(manager, "connectDurationMs", CONNECT);
        setField(manager, "maxConnectDurationMs", CONNECT);
        setField(manager, "channelDurationMs", 28800000);
        setField(manager, "maxChannelDurationMs", 28800000);
        setField(manager, "cleanupGraceMs", 120000L);
        setField(manager, "slidingEnabled", true);
        when(sessionService.parseTime(anyString())).thenReturn(Instant.now().plusMillis(CONNECT));
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
    }

    @Test
    @DisplayName("创建请求超时（平台其实已经建出会话）时，找回那条会话接管，不新建也不留孤儿")
    void adoptSessionCreatedWhenCreateResponseLost() throws Exception {
        CloudAdbSessionItem orphan = freshSession("9002");
        // 第一次查（复用检查）时平台还没有这条会话；创建超时之后它才出现
        when(sessionService.listSessions(anyString()))
                .thenReturn(Collections.emptyList())
                .thenReturn(List.of(orphan));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenThrow(new RuntimeException("connect timed out"));
        when(sessionService.renewCredentials("9002")).thenReturn(credentials("9002"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9002", tunnel.getSessionId(), "应该接管平台上刚建出来的那条会话");
        assertEquals("pwd", tunnel.getPassword());
    }

    @Test
    @DisplayName("创建失败且平台上没有对应的会话时，原始异常照常抛出")
    void propagateWhenNothingToAdopt() {
        when(sessionService.listSessions(anyString())).thenReturn(Collections.emptyList());
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenThrow(new RuntimeException("connect timed out"));

        RuntimeException e = assertThrows(RuntimeException.class, () -> invokeBuildSessionUnchecked());

        assertEquals("connect timed out", e.getMessage());
    }

    /**
     * 造一条「刚刚创建出来」的会话。
     *
     * @param id 会话编号
     * @return 会话
     */
    private static CloudAdbSessionItem freshSession(String id) {
        CloudAdbSessionItem item = new CloudAdbSessionItem();
        item.setId(id);
        item.setPhoneCode(PHONE);
        item.setStatus(0);
        item.setTransportState(0);
        item.setControlState(0);
        item.setConnectExpiresAt(Instant.now().plusMillis(CONNECT).toString());
        return item;
    }

    /**
     * 造一份会话凭据。
     *
     * @param id 会话编号
     * @return 凭据
     */
    private static CloudAdbCredentials credentials(String id) {
        CloudAdbCredentials credentials = new CloudAdbCredentials();
        credentials.setId(id);
        credentials.setUsername("adb_" + id);
        credentials.setPassword("pwd");
        credentials.setGateway(CloudAdbGateway.builder()
                .host("gw.test").port(19089).hostKey("host-key").build());
        return credentials;
    }

    private CloudAdbTunnel invokeBuildSession() throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("buildSession", CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        CloudAdbTunnel tunnel = new CloudAdbTunnel(PHONE, "127.0.0.1", 5555);
        method.invoke(manager, tunnel, "INITIAL", false);
        return tunnel;
    }

    private CloudAdbTunnel invokeBuildSessionUnchecked() {
        try {
            return invokeBuildSession();
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException(e.getCause());
        } catch (Exception e) {
            throw new IllegalStateException(e);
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
}
