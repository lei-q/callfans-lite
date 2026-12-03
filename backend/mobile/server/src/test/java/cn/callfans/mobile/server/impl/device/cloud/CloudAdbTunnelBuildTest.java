package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.CloudAdbTunnelLog;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbGateway;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB 通道建立逻辑单元测试：最大时长申请、保活重建、以及每次建立都落记录。
 *
 * @author everyBody
 */
class CloudAdbTunnelBuildTest {

    /**
     * 平台按租户策略允许的最大首连时长（毫秒）
     */
    private static final int MAX_CONNECT_MS = 600_000;

    /**
     * 平台按租户策略允许的最大通道时长（毫秒）
     */
    private static final int MAX_CHANNEL_MS = 28_800_000;

    /**
     * 降级使用的配置时长（毫秒）
     */
    private static final int CONFIG_CONNECT_MS = 60_000;

    private static final int CONFIG_CHANNEL_MS = 1_800_000;

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    private CloudAdbTunnelLogService logService;

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        logService = mock(CloudAdbTunnelLogService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", logService);
        setField(manager, "localPort", 5555);
        setField(manager, "useMaxDuration", true);
        setField(manager, "maxConnectDurationMs", MAX_CONNECT_MS);
        setField(manager, "maxChannelDurationMs", MAX_CHANNEL_MS);
        setField(manager, "connectDurationMs", CONFIG_CONNECT_MS);
        setField(manager, "channelDurationMs", CONFIG_CHANNEL_MS);
        setField(manager, "slidingEnabled", true);
        // 平台返回的时间统一按 RFC 3339 解读
        when(sessionService.parseTime(any())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            if (value == null || value.isBlank()) {
                return null;
            }
            return OffsetDateTime.parse(value).toInstant();
        });
        when(sessionService.listSessions(anyString())).thenReturn(List.of());
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(logService.record(any())).thenReturn(1L);
    }

    @Test
    @DisplayName("建通道按租户允许的最大时长申请")
    void buildSessionUsesMaxDuration() throws Exception {
        when(sessionService.createSessionAsync(eq("P1"), eq(MAX_CONNECT_MS), eq(MAX_CHANNEL_MS), anyBoolean(), anyLong(), anyLong()))
                .thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = tunnel("P1");
        invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_INITIAL, false);

        verify(sessionService).createSessionAsync(eq("P1"), eq(MAX_CONNECT_MS), eq(MAX_CHANNEL_MS), anyBoolean(), anyLong(), anyLong());
        assertEquals(MAX_CONNECT_MS, tunnel.getRequestedConnectDurationMs());
        assertEquals(MAX_CHANNEL_MS, tunnel.getRequestedChannelDurationMs());
        assertFalse(tunnel.isDurationFallback());
    }

    @Test
    @DisplayName("平台按租户策略拒绝最大时长时，降级用配置时长再建立一次")
    void buildSessionFallsBackWhenMaxDurationRejected() throws Exception {
        when(sessionService.createSessionAsync(eq("P1"), eq(MAX_CONNECT_MS), eq(MAX_CHANNEL_MS), anyBoolean(), anyLong(), anyLong()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 422：{\"code\":422204801}"));
        when(sessionService.createSessionAsync(eq("P1"), eq(CONFIG_CONNECT_MS), eq(CONFIG_CHANNEL_MS), anyBoolean(), anyLong(), anyLong()))
                .thenReturn(credentials("9002"));

        CloudAdbTunnel tunnel = tunnel("P1");
        invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_INITIAL, false);

        verify(sessionService).createSessionAsync(eq("P1"), eq(CONFIG_CONNECT_MS), eq(CONFIG_CHANNEL_MS), anyBoolean(), anyLong(), anyLong());
        assertEquals(CONFIG_CONNECT_MS, tunnel.getRequestedConnectDurationMs());
        assertEquals(CONFIG_CHANNEL_MS, tunnel.getRequestedChannelDurationMs());
        assertTrue(tunnel.isDurationFallback());
    }

    @Test
    @DisplayName("平台拒绝的不是时长问题（409 额度用完）时不降级，直接抛出")
    void buildSessionDoesNotFallbackOnQuotaError() {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 409：ADB 并发额度已用完"));

        CloudAdbTunnel tunnel = tunnel("P1");
        Exception error = null;
        try {
            invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_INITIAL, false);
        } catch (Exception e) {
            error = e;
        }
        assertTrue(error != null);
        verify(sessionService, never()).createSessionAsync(eq("P1"), eq(CONFIG_CONNECT_MS), eq(CONFIG_CHANNEL_MS), anyBoolean(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("保活重建时真的新建会话，而不是只重签凭据")
    void keepAliveRebuildCreatesNewSession() throws Exception {
        when(sessionService.createSessionAsync(eq("P1"), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));
        when(sessionService.renewCredentials(anyString())).thenReturn(credentials("9003"));

        CloudAdbTunnel tunnel = tunnel("P1");
        // 已有会话、通道还有效，但保活要求重新建立通道
        tunnel.setSessionId("9000");
        tunnel.setConnectExpiresAt(Instant.now().plusSeconds(3600));
        tunnel.setChannelExpiresAt(Instant.now().plusSeconds(3600));
        tunnel.setHardExpiresAt(Instant.now().plusSeconds(8 * 3600));

        invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_KEEP_ALIVE, true);

        verify(sessionService).createSessionAsync(eq("P1"), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong());
        verify(sessionService, never()).renewCredentials(anyString());
        assertEquals("9003", tunnel.getSessionId());
    }

    @Test
    @DisplayName("会话还有效、且没要求重建时只重签凭据，不新建会话")
    void renewCredentialsWhenSessionStillValid() throws Exception {
        when(sessionService.renewCredentials("9000")).thenReturn(credentials("9000"));

        CloudAdbTunnel tunnel = tunnel("P1");
        tunnel.setSessionId("9000");
        tunnel.setConnectExpiresAt(Instant.now().plusSeconds(3600));
        tunnel.setChannelExpiresAt(Instant.now().plusSeconds(3600));
        tunnel.setHardExpiresAt(Instant.now().plusSeconds(8 * 3600));

        invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_KEEP_ALIVE, false);

        verify(sessionService).renewCredentials("9000");
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("每次建立通道都往表里落一行，带上申请的时长和平台实际下发的时长")
    void everyBuildIsRecorded() throws Exception {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenReturn(credentials("9004"));

        CloudAdbTunnel tunnel = tunnel("P1");
        invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_KEEP_ALIVE, true);

        ArgumentCaptor<CloudAdbTunnelLog> captor = ArgumentCaptor.forClass(CloudAdbTunnelLog.class);
        verify(logService).record(captor.capture());
        CloudAdbTunnelLog entity = captor.getValue();
        assertEquals("P1", entity.getPhoneCode());
        assertEquals(CloudAdbTunnelLog.REASON_KEEP_ALIVE, entity.getBuildReason());
        assertEquals(MAX_CONNECT_MS, entity.getConnectDurationMs().longValue());
        assertEquals(MAX_CHANNEL_MS, entity.getChannelDurationMs().longValue());
        // 平台给的通道窗口是 8 小时，实际时长要按截止时间倒推
        assertEquals(MAX_CHANNEL_MS, entity.getActualChannelDurationMs().longValue());
        assertEquals(MAX_CONNECT_MS, entity.getActualConnectDurationMs().longValue());
        assertEquals("9004", entity.getSessionId());
    }

    @Test
    @DisplayName("建立失败也要落一行，把失败原因记下来")
    void failedBuildIsRecorded() {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), anyBoolean(), anyLong(), anyLong()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 409：ADB 并发额度已用完"));

        CloudAdbTunnel tunnel = tunnel("P1");
        try {
            invokeBuildSession(tunnel, CloudAdbTunnelLog.REASON_INITIAL, false);
        } catch (Exception ignored) {
            // 预期抛出
        }

        ArgumentCaptor<CloudAdbTunnelLog> captor = ArgumentCaptor.forClass(CloudAdbTunnelLog.class);
        verify(logService).record(captor.capture());
        assertTrue(captor.getValue().getErrorMsg().contains("并发额度"));
    }

    @Test
    @DisplayName("只有 400/422 才算时长被拒，其它错误不降级")
    void durationRejectedDetection() throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("isDurationRejected", BusinessException.class);
        method.setAccessible(true);
        assertTrue((Boolean) method.invoke(manager, new BusinessException("HTTP 状态码 422：参数不合法")));
        assertTrue((Boolean) method.invoke(manager, new BusinessException("HTTP 状态码 400：参数不合法")));
        assertTrue((Boolean) method.invoke(manager, new BusinessException("422204001 字段校验失败")));
        assertFalse((Boolean) method.invoke(manager, new BusinessException("HTTP 状态码 409：ADB 并发额度已用完")));
        assertFalse((Boolean) method.invoke(manager, new BusinessException("HTTP 状态码 500：服务内部错误")));
        assertFalse((Boolean) method.invoke(manager, new BusinessException("")));
    }

    private static CloudAdbCredentials credentials(String id) {
        Instant createdAt = Instant.now();
        return CloudAdbCredentials.builder()
                .id(id)
                .status(0)
                .username("adb")
                .password("pwd")
                .connectExpiresAt(OffsetDateTime.ofInstant(createdAt.plusMillis(MAX_CONNECT_MS),
                        java.time.ZoneOffset.ofHours(8)).toString())
                .channelExpiresAt(OffsetDateTime.ofInstant(createdAt.plusMillis(MAX_CHANNEL_MS),
                        java.time.ZoneOffset.ofHours(8)).toString())
                .hardExpiresAt(OffsetDateTime.ofInstant(createdAt.plusMillis(MAX_CHANNEL_MS),
                        java.time.ZoneOffset.ofHours(8)).toString())
                .created(Boolean.TRUE)
                .gateway(CloudAdbGateway.builder()
                        .host("region-qin.izuanke.com")
                        .port(19089)
                        .hostKey("ssh-ed25519 AAAA")
                        .build())
                .build();
    }

    private static CloudAdbTunnel tunnel(String phoneCode) {
        return new CloudAdbTunnel(phoneCode, "10.128.58.14", 5555);
    }

    private void invokeBuildSession(CloudAdbTunnel tunnel, String reason, boolean forceNewSession)
            throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("buildSession",
                CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        try {
            method.invoke(manager, tunnel, reason, forceNewSession);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof Exception cause) {
                throw cause;
            }
            throw e;
        }
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
