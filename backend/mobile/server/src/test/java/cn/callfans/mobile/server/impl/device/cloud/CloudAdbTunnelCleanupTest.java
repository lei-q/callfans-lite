package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 残留 ADB 会话清理规则单元测试。
 * <p>
 * 核心是「不能乱清」：同一台云机被两个应用实例同时保活时，
 * 另一个实例正在使用的会话（传输在线）不能作废，
 * 否则双方每隔一分钟互相打断一次，ADB 永远连不上。
 *
 * @author everyBody
 */
class CloudAdbTunnelCleanupTest {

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

    @BeforeEach
    void setUp() throws Exception {
        manager = new CloudAdbTunnelManager();
        sessionService = mock(CloudAdbSessionService.class);
        setField(manager, "sessionService", sessionService);
        setField(manager, "connectDurationMs", CONNECT_MS);
        setField(manager, "maxConnectDurationMs", CONNECT_MS);
        setField(manager, "cleanupGraceMs", GRACE_MS);
        when(sessionService.parseTime(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            return value == null || value.isBlank() ? null : OffsetDateTime.parse(value).toInstant();
        });
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
    }

    @Test
    @DisplayName("别的实例正在使用的会话（传输在线）不会被作废")
    void onlineSessionIsNotCancelled() throws Exception {
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9001", 1, 1, 0)));

        invokeCleanup("P1");

        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("刚创建、还在宽限期内的会话不会被作废")
    void youngSessionIsNotCancelled() throws Exception {
        // 10 秒前创建的
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9002", 1, 0, 10)));

        invokeCleanup("P1");

        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("离线且超过宽限期的会话按残留清理，释放并发额度")
    void staleSessionIsCancelled() throws Exception {
        // 10 分钟前创建的，传输离线
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9003", 1, 0, 600)));

        invokeCleanup("P1");

        verify(sessionService).interruptSession("9003");
        verify(sessionService).cancelSession("9003");
    }

    @Test
    @DisplayName("作废残留会话后要等它进入终态再继续，否则新会话会撞上还在关闭的旧会话")
    void staleSessionWaitsForTerminalState() throws Exception {
        // 10 分钟前创建的，传输离线
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9007", 1, 0, 600)));
        // 第一次查还在停止处理中（控制状态 2），第二次查拿到目标关闭确认（控制状态 3）
        when(sessionService.getSession("9007"))
                .thenReturn(CloudAdbSessionItem.builder().id("9007").status(2).controlState(2).build())
                .thenReturn(CloudAdbSessionItem.builder().id("9007").status(3).controlState(3).build());

        invokeCleanup("P1");

        verify(sessionService, times(2)).getSession("9007");
    }

    @Test
    @DisplayName("本实例自己维护的会话（SSH 重连中暂时离线）不会被当成残留作废")
    void ownedSessionIsNotReclaimed() throws Exception {
        // 6 分钟前创建、传输离线——单看状态就是「残留」，但它是本实例的隧道正在用的会话
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9008", 1, 0, 600)));
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "127.0.0.1", 0);
        tunnel.setSessionId("9008");
        tunnels().put("P1", tunnel);

        invokeCleanup("P1");

        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("已经处于终态的会话不用再清理")
    void terminatedSessionIsIgnored() throws Exception {
        when(sessionService.listSessions("P1")).thenReturn(List.of(session("9004", 3, 0, 600)));

        invokeCleanup("P1");

        verify(sessionService, never()).interruptSession(anyString());
        verify(sessionService, never()).cancelSession(anyString());
    }

    @Test
    @DisplayName("在线的旧会话和离线的旧会话混在一起时，只清离线的那条")
    void onlyStaleOfflineSessionIsCancelled() throws Exception {
        when(sessionService.listSessions("P1")).thenReturn(List.of(
                session("9005", 1, 1, 600),
                session("9006", 1, 0, 600)));

        invokeCleanup("P1");

        verify(sessionService, never()).interruptSession("9005");
        verify(sessionService, never()).cancelSession("9005");
        verify(sessionService).interruptSession("9006");
        verify(sessionService).cancelSession("9006");
    }

    /**
     * 造一条会话。
     *
     * @param id           会话 ID
     * @param status       会话状态
     * @param transport    传输状态
     * @param ageSeconds   创建至今过了多少秒
     * @return 会话
     */
    private static CloudAdbSessionItem session(String id, int status, int transport, long ageSeconds) {
        Instant createdAt = Instant.now().minusSeconds(ageSeconds);
        return CloudAdbSessionItem.builder()
                .id(id)
                .phoneCode("P1")
                .status(status)
                .transportState(transport)
                .connectExpiresAt(OffsetDateTime.ofInstant(createdAt.plusMillis(CONNECT_MS), ZoneOffset.ofHours(8)).toString())
                .build();
    }

    private void invokeCleanup(String phoneCode) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("cleanupStaleSessions", String.class);
        method.setAccessible(true);
        method.invoke(manager, phoneCode);
    }

    @SuppressWarnings("unchecked")
    private Map<String, CloudAdbTunnel> tunnels() throws Exception {
        java.lang.reflect.Field field = CloudAdbTunnelManager.class.getDeclaredField("tunnels");
        field.setAccessible(true);
        return (Map<String, CloudAdbTunnel>) field.get(manager);
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
