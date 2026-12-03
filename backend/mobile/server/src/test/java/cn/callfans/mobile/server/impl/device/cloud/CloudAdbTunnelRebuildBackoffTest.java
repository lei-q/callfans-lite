package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 重建失败之后必须走退避的单元测试。
 * <p>
 * 保活每分钟跑一轮。重建失败时如果隧道还留在 {@code ACTIVE}，下一轮又会去重建一次：
 * 每次重建都会关掉本地监听端口、打断正在跑的客户端连接，还白烧平台的接口调用。
 * 所以建会话失败必须把隧道置成 {@code FAILED}，退避判断才认得。
 *
 * @author everyBody
 */
class CloudAdbTunnelRebuildBackoffTest {

    /**
     * 云机业务编号
     */
    private static final String PHONE = "P1";

    /**
     * 退避时长（毫秒）
     */
    private static final long RETRY_INTERVAL_MS = 300_000L;

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        CloudAdbTunnelOwnership ownership = mock(CloudAdbTunnelOwnership.class);
        // 归属在本实例手上，refresh 才会走到退避判断
        when(ownership.tryOwn(anyString())).thenReturn(true);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", mock(CloudAdbTunnelLogService.class));
        setField(manager, "ownership", ownership);
        setField(manager, "connectDurationMs", 600_000);
        setField(manager, "maxConnectDurationMs", 600_000);
        setField(manager, "channelDurationMs", 7_200_000);
        setField(manager, "maxChannelDurationMs", 7_200_000);
        setField(manager, "retryIntervalMs", RETRY_INTERVAL_MS);
    }

    @Test
    @DisplayName("重建失败后隧道变成 FAILED，下一轮保活不再重建")
    void rebuildFailureTriggersBackoff() throws Exception {
        // 平台建不出会话（普通失败，不是额度用尽，也不是幂等冲突）
        when(sessionService.listSessions(PHONE)).thenReturn(List.of());
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 500：网关内部错误"));

        CloudAdbTunnel tunnel = new CloudAdbTunnel(PHONE, "127.0.0.1", 5555);
        tunnel.setState(CloudAdbTunnel.State.ACTIVE);

        assertThrows(Exception.class, () -> invokeRebuildChannel(tunnel, "KEEP_ALIVE"));

        // 关键：置成 FAILED，退避判断才认得
        assertEquals(CloudAdbTunnel.State.FAILED, tunnel.getState());
        tunnels().put(PHONE, tunnel);

        // 退避期内再刷一轮：不应该再去建会话
        invokeRefresh(tunnel, Instant.now());

        verify(sessionService, times(1)).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @SuppressWarnings("unchecked")
    private java.util.Map<String, CloudAdbTunnel> tunnels() throws Exception {
        return (java.util.Map<String, CloudAdbTunnel>) getField(manager, "tunnels");
    }

    private void invokeRebuildChannel(CloudAdbTunnel tunnel, String reason) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("rebuildChannel", CloudAdbTunnel.class, String.class);
        method.setAccessible(true);
        try {
            method.invoke(manager, tunnel, reason);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }

    private void invokeRefresh(CloudAdbTunnel tunnel, Instant now) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("refresh", CloudAdbTunnel.class, Instant.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel, now);
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Object getField(Object target, String field) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(target);
    }
}
