package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.CloudAdbTunnelLog;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 并发额度耗尽时的自愈、以及隧道建立记录落库频率的单元测试。
 *
 * @author everyBody
 */
class CloudAdbTunnelQuotaRecoveryTest {

    /**
     * 平台返回的额度耗尽报错
     */
    private static final String QUOTA_ERROR =
            "云平台接口调用失败，HTTP 状态码 409：{\"code\":409604803,\"message\":\"ADB 并发额度已用完\"}";

    /**
     * 申请的首连时长（毫秒）
     */
    private static final int CONNECT_MS = 600_000;

    /**
     * 清理宽限期（毫秒）
     */
    private static final long GRACE_MS = 120_000L;

    private CloudAdbTunnelManager manager;

    private CloudAdbSessionService sessionService;

    private CloudAdbTunnelLogService tunnelLogService;

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        tunnelLogService = mock(CloudAdbTunnelLogService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "tunnelLogService", tunnelLogService);
        setField(manager, "connectDurationMs", CONNECT_MS);
        setField(manager, "maxConnectDurationMs", CONNECT_MS);
        setField(manager, "cleanupGraceMs", GRACE_MS);
        setField(manager, "failureLogDedupMs", 60_000L);
        setField(manager, "slidingEnabled", true);
        when(sessionService.parseTime(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            return value == null || value.isBlank() ? null : OffsetDateTime.parse(value).toInstant();
        });
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(tunnelLogService.record(any())).thenReturn(1L);
    }

    @Test
    @DisplayName("额度被占满时先回收残留会话再重试一次，能建出通道")
    void reclaimStaleSessionsAndRetryWhenQuotaExhausted() throws Exception {
        // 第一次申请：额度用尽；第二次：成功
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenThrow(new BusinessException(QUOTA_ERROR))
                .thenReturn(credentials());
        // 租户里有一条没人用的残留会话（离线、超过宽限期）
        when(sessionService.listSessions(null)).thenReturn(List.of(staleSession("9001")));

        CloudAdbCredentials result = invokeCreateSession();

        assertEquals("9001", result.getId());
        // 残留会话被作废，额度被释放
        verify(sessionService).interruptSession("9001");
        verify(sessionService).cancelSession("9001");
        // 申请了两次：第一次失败，回收之后重试
        verify(sessionService, times(2)).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("额度被占满但没有可回收的残留会话时，原始异常照常抛出")
    void failWhenNoStaleSessionToReclaim() throws Exception {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenThrow(new BusinessException(QUOTA_ERROR));
        when(sessionService.listSessions(null)).thenReturn(List.of());

        BusinessException e = assertThrows(BusinessException.class, this::invokeCreateSession);

        assertEquals(QUOTA_ERROR, e.getMessage());
        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("额度被占满但占额度的会话正被别的实例使用时不回收，直接失败")
    void doNotTouchOnlineSessionOfOtherInstance() throws Exception {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenThrow(new BusinessException(QUOTA_ERROR));
        // 传输在线：别的实例正在用，不能动
        CloudAdbSessionItem online = staleSession("9002");
        online.setTransportState(1);
        when(sessionService.listSessions(null)).thenReturn(List.of(online));

        assertThrows(BusinessException.class, this::invokeCreateSession);

        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("不是额度问题的失败不触发回收，也不重试")
    void otherErrorsAreNotRetried() throws Exception {
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 400：字段校验失败"));

        assertThrows(BusinessException.class, this::invokeCreateSession);

        verify(sessionService, never()).listSessions(anyString());
        verify(sessionService, times(1)).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("同一个失败原因在去重窗口内只落一行库")
    void identicalFailureIsLoggedOnce() throws Exception {
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "10.128.58.14", 5555);

        invokeRecordTunnelLog(tunnel, "ADB 并发额度已用完");
        invokeRecordTunnelLog(tunnel, "ADB 并发额度已用完");

        verify(tunnelLogService, times(1)).record(any(CloudAdbTunnelLog.class));
    }

    @Test
    @DisplayName("失败原因变了就照常落库")
    void differentFailureIsLoggedAgain() throws Exception {
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "10.128.58.14", 5555);

        invokeRecordTunnelLog(tunnel, "ADB 并发额度已用完");
        invokeRecordTunnelLog(tunnel, "SSH 网关认证失败");

        verify(tunnelLogService, times(2)).record(any(CloudAdbTunnelLog.class));
    }

    @Test
    @DisplayName("上一次已经因为平台策略降级过，就不再拿平台上限去试一次")
    void skipRejectedMaxDuration() throws Exception {
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "10.128.58.14", 5555);
        tunnel.setDurationFallback(true);
        setField(manager, "useMaxDuration", true);
        setField(manager, "maxConnectDurationMs", 3_600_000);
        setField(manager, "channelDurationMs", 7_200_000);
        setField(manager, "maxChannelDurationMs", 172_800_000);
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials());

        invokeBuildSession(tunnel);

        // 用的是配置时长，不是被平台拒过的上限
        verify(sessionService).createSessionAsync(eq("P1"), eq(CONNECT_MS), eq(7_200_000), eq(true), anyLong(), anyLong());
    }

    /**
     * 造一条没人用的残留会话：传输离线、创建至今超过宽限期。
     *
     * @param id 会话 ID
     * @return 会话
     */
    private static CloudAdbSessionItem staleSession(String id) {
        Instant createdAt = Instant.now().minusSeconds(600);
        return CloudAdbSessionItem.builder()
                .id(id)
                .phoneCode("P1")
                .status(1)
                .transportState(0)
                .connectExpiresAt(OffsetDateTime.ofInstant(createdAt.plusMillis(CONNECT_MS),
                        ZoneOffset.ofHours(8)).toString())
                .build();
    }

    /**
     * 造一份会话凭据。
     *
     * @return 凭据
     */
    private static CloudAdbCredentials credentials() {
        CloudAdbCredentials credentials = new CloudAdbCredentials();
        credentials.setId("9001");
        // 平台新建会话时一定会下发 SSH 用户名（形如 adb_<会话号>）和一次性密码
        credentials.setUsername("adb_9001");
        credentials.setPassword("pwd");
        return credentials;
    }

    private CloudAdbCredentials invokeCreateSession() throws Exception {
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "10.128.58.14", 5555);
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("createSessionWithQuotaRecovery", CloudAdbTunnel.class, int.class, int.class);
        method.setAccessible(true);
        try {
            return (CloudAdbCredentials) method.invoke(manager, tunnel, CONNECT_MS, 600_000);
        } catch (java.lang.reflect.InvocationTargetException e) {
            if (e.getCause() instanceof BusinessException) {
                throw (BusinessException) e.getCause();
            }
            throw e;
        }
    }

    private void invokeRecordTunnelLog(CloudAdbTunnel tunnel, String errorMsg) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("recordTunnelLog",
                CloudAdbTunnel.class, String.class, int.class, int.class, boolean.class, String.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel, "KEEP_ALIVE", CONNECT_MS, 600_000, false, errorMsg);
    }

    private void invokeBuildSession(CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("buildSession", CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel, "KEEP_ALIVE", true);
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
