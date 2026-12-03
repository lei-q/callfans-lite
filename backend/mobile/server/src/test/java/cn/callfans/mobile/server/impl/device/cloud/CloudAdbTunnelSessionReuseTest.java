package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「一台云机只建一次连接」的单元测试。
 * <p>
 * 平台上同一台云机同时只允许一条通道生效，多出来的会话只会占着租户的并发额度，
 * 3 台云机各建两条就超过租户上限 5 条，平台直接返回「ADB 并发额度已用完」。
 *
 * @author everyBody
 */
class CloudAdbTunnelSessionReuseTest {

    /**
     * 申请的首连时长（毫秒）
     */
    private static final int CONNECT_MS = 600_000;

    /**
     * 申请的通道时长（毫秒）
     */
    private static final int CHANNEL_MS = 7_200_000;

    /**
     * 云机业务编号
     */
    private static final String PHONE = "P1";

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
        setField(manager, "channelDurationMs", CHANNEL_MS);
        setField(manager, "maxChannelDurationMs", CHANNEL_MS);
        setField(manager, "revokedSessionGraceMs", 120_000L);
        setField(manager, "dedupCheckIntervalMs", 300_000L);
        when(sessionService.parseTime(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            return value == null || value.isBlank() ? null : OffsetDateTime.parse(value).toInstant();
        });
        when(sessionService.interruptSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.cancelSession(anyString())).thenReturn(new CloudAdbSessionItem());
        when(sessionService.renewCredentials(anyString()))
                .thenAnswer(invocation -> credentials(invocation.getArgument(0)));
        when(tunnelLogService.record(any())).thenReturn(1L);
    }

    @Test
    @DisplayName("平台上已有可用会话时直接复用，不再新建会话")
    void reuseExistingSessionInsteadOfCreating() throws Exception {
        CloudAdbSessionItem existing = liveSession("9001");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(existing));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9001", tunnel.getSessionId());
        // 没有再向平台申请新会话
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("同云机的多余会话会被作废，保证只占一条并发额度")
    void cancelOtherSessionsOfSamePhone() throws Exception {
        CloudAdbSessionItem kept = liveSession("9001");
        CloudAdbSessionItem extra = liveSession("9002");
        // 保留的那条通道截止更晚，复用时优先选它
        extra.setChannelExpiresAt(OffsetDateTime.now(ZoneOffset.ofHours(8)).plusHours(1).toString());
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(kept, extra));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9001", tunnel.getSessionId());
        verify(sessionService).interruptSession("9002");
        verify(sessionService).cancelSession("9002");
        // 保留的那条不能动
        verify(sessionService, never()).interruptSession("9001");
        verify(sessionService, never()).cancelSession("9001");
    }

    @Test
    @DisplayName("刚被作废的会话不会被复用，会重新申请一条")
    void doNotReuseRecentlyRevokedSession() throws Exception {
        CloudAdbSessionItem revoked = liveSession("9001");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(revoked));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));
        @SuppressWarnings("unchecked")
        Map<String, Instant> revokedSessions = (Map<String, Instant>) getField(manager, "revokedSessions");
        revokedSessions.put("9001", Instant.now());

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        verify(sessionService).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
        // 刚作废的那条顺手清掉
        verify(sessionService).cancelSession("9001");
    }

    @Test
    @DisplayName("没有可用会话时才新建一条")
    void createSessionWhenNoReusableOne() throws Exception {
        CloudAdbSessionItem terminated = liveSession("9000");
        terminated.setStatus(3);
        terminated.setTerminatedAt(OffsetDateTime.now(ZoneOffset.ofHours(8)).toString());
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(terminated));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        verify(sessionService).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("自己的会话已过期时，先查平台上有没有别的可用会话，有就复用不新建")
    void reuseOtherSessionWhenOwnSessionExpired() throws Exception {
        CloudAdbSessionItem other = liveSession("9001");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(other));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = new CloudAdbTunnel(PHONE, "127.0.0.1", 5555);
        // 自己那条已经过期，必须重建
        tunnel.setSessionId("9000");
        tunnel.setChannelExpiresAt(Instant.now().minusSeconds(3600));
        tunnel.setHardExpiresAt(Instant.now().plusSeconds(24 * 3600));
        tunnel.setConnectExpiresAt(Instant.now().plusSeconds(300));
        tunnel.setState(CloudAdbTunnel.State.FAILED);

        invokeBuildSession(tunnel);

        assertEquals("9001", tunnel.getSessionId());
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("复用时平台拒绝重签（拿不到密码），退回新建一条会话")
    void fallbackToCreateWhenRenewCredentialsRejected() throws Exception {
        CloudAdbSessionItem existing = liveSession("9001");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(existing));
        // 平台对还没连上过的会话拒绝重签：409
        when(sessionService.renewCredentials("9001"))
                .thenThrow(new BusinessException("云平台接口调用失败，HTTP 状态码 409：ADB 状态或执行版本冲突"));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        verify(sessionService).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("已过期的会话不复用")
    void doNotReuseExpiredSession() throws Exception {
        CloudAdbSessionItem expired = liveSession("9001");
        expired.setChannelExpiresAt(OffsetDateTime.now(ZoneOffset.ofHours(8)).minusHours(1).toString());
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(expired));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        verify(sessionService).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("别的实例正在用的会话不接管，也不新建（平台拒了重签凭据）")
    void doNotStealSessionInUseByOtherInstance() {
        CloudAdbSessionItem inUse = liveSession("9001");
        inUse.setTransportState(1);
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(inUse));
        // 平台只把密码给会话的创建方：签不出来就说明这条会话确实是别的实例的
        when(sessionService.renewCredentials("9001")).thenThrow(new BusinessException("重签凭据被平台拒绝"));

        BusinessException e = assertThrows(BusinessException.class, this::invokeBuildSessionUnchecked);

        assertTrue(e.getMessage().contains("正被其它实例使用"));
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("归属租约在本实例手上时，接管本实例上一次的遗留会话")
    void takeOverOwnLeftoverSession() throws Exception {
        CloudAdbSessionItem leftover = liveSession("9001");
        // 传输在线、已经握过手：光看平台视图跟「别的实例在用」一模一样
        leftover.setTransportState(1);
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(leftover));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        // 直接接管这条会话，不新建：本地记录的 sessionId 丢了也不该把自己锁死
        assertEquals("9001", tunnel.getSessionId());
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("传输在线但从没连上 ADB 的死会话会被回收后重建")
    void recycleDeadOnlineSession() throws Exception {
        CloudAdbSessionItem dead = liveSession("9001");
        dead.setTransportState(1);
        dead.setFirstConnectedAt(null);
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(dead));
        when(sessionService.createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong()))
                .thenReturn(credentials("9003"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9003", tunnel.getSessionId());
        // 死会话至少被回收了一次（重建完成后同云机去重时还会再清一次）
        verify(sessionService, atLeastOnce()).cancelSession("9001");
        verify(sessionService).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
    }

    @Test
    @DisplayName("自己的会话握手一直没成功、别的会话已经连上时，把云机让给对方")
    void yieldPhoneWhenOtherSessionConnected() throws Exception {
        CloudAdbTunnel tunnel = ownTunnel("9001");
        CloudAdbSessionItem mine = liveSession("9001");
        mine.setFirstConnectedAt(null);
        mine.setTransportState(1);
        CloudAdbSessionItem other = liveSession("9002");
        other.setTransportState(1);
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(mine, other));

        assertEquals(Boolean.TRUE, invokeYield(tunnel));

        // 自己的废会话被作废，并发额度还回去
        verify(sessionService, atLeastOnce()).cancelSession("9001");
        // 隧道也关掉了，不再占着本地端口
        assertTrue(tunnels().isEmpty());
    }

    @Test
    @DisplayName("别的会话也没连上时，不放弃自己的会话，继续等握手")
    void keepOwnSessionWhenNobodyConnected() throws Exception {
        CloudAdbTunnel tunnel = ownTunnel("9001");
        CloudAdbSessionItem mine = liveSession("9001");
        mine.setFirstConnectedAt(null);
        CloudAdbSessionItem other = liveSession("9002");
        other.setFirstConnectedAt(null);
        other.setTransportState(0);
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(mine, other));

        assertEquals(Boolean.FALSE, invokeYield(tunnel));

        verify(sessionService, never()).cancelSession("9001");
        assertEquals(1, tunnels().size());
    }

    @Test
    @DisplayName("传输在线的同云机会话不拆台，别的实例还在用")
    void doNotCancelOnlineSessionOfOtherInstance() throws Exception {
        CloudAdbSessionItem kept = liveSession("9001");
        CloudAdbSessionItem online = liveSession("9002");
        // 另一个实例正连着这条会话（传输在线）
        online.setTransportState(1);
        // 通道截止更早，复用时优先选自己那条
        online.setChannelExpiresAt(OffsetDateTime.now(ZoneOffset.ofHours(8)).plusMinutes(30).toString());
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(kept, online));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9001", tunnel.getSessionId());
        // 正在使用的会话不能动：动了就是拆别人的台，双方会互相打断
        verify(sessionService, never()).interruptSession("9002");
        verify(sessionService, never()).cancelSession("9002");
    }

    @Test
    @DisplayName("刚建好、还在宽限期的同云机会话不拆台")
    void doNotCancelYoungSession() throws Exception {
        CloudAdbSessionItem kept = liveSession("9001");
        CloudAdbSessionItem young = youngSession("9002");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(kept, young));
        when(sessionService.renewCredentials("9001")).thenReturn(credentials("9001"));

        CloudAdbTunnel tunnel = invokeBuildSession();

        assertEquals("9001", tunnel.getSessionId());
        verify(sessionService, never()).cancelSession("9002");
    }

    @Test
    @DisplayName("别的实例刚建好会话、还在等握手时，本实例这一轮不新建会话")
    void doNotCreateSessionWhileOtherInstanceIsConnecting() {
        CloudAdbSessionItem connecting = youngSession("9001");
        when(sessionService.listSessions(PHONE)).thenReturn(List.of(connecting));

        BusinessException e = assertThrows(BusinessException.class, this::invokeBuildSessionUnchecked);

        assertTrue(e.getMessage().contains("还在等 ADB 握手"));
        verify(sessionService, never()).createSessionAsync(anyString(), anyInt(), anyInt(), any(Boolean.class), anyLong(), anyLong());
        verify(sessionService, never()).cancelSession("9001");
    }

    /**
     * 造一条属于本实例、但一直没完成 ADB 握手的隧道。
     *
     * @param sessionId 会话编号
     * @return 隧道
     */
    private CloudAdbTunnel ownTunnel(String sessionId) throws Exception {
        CloudAdbTunnel tunnel = new CloudAdbTunnel(PHONE, "127.0.0.1", 5555);
        tunnel.setSessionId(sessionId);
        tunnel.setState(CloudAdbTunnel.State.ACTIVE);
        // 很久以前就开始建了，一直没握手成功
        tunnel.setLastAttemptAt(Instant.now().minusSeconds(300));
        tunnels().put(PHONE, tunnel);
        return tunnel;
    }

    @SuppressWarnings("unchecked")
    private Map<String, CloudAdbTunnel> tunnels() throws Exception {
        return (Map<String, CloudAdbTunnel>) getField(manager, "tunnels");
    }

    private Object invokeYield(CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("yieldToOnlineSession", CloudAdbTunnel.class);
        method.setAccessible(true);
        return method.invoke(manager, tunnel);
    }

    /**
     * 造一条还能用的会话：已完成首次连接，通道截止在未来。
     * <p>
     * 首连截止时间按「申请的首连时长（10 分钟）倒推」来给：
     * 现在是 10:05，就表示这条会话是 09:55 建好的，已经过了宽限期。
     *
     * @param id 会话编号
     * @return 会话
     */
    private static CloudAdbSessionItem liveSession(String id) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.ofHours(8));
        return CloudAdbSessionItem.builder()
                .id(id)
                .phoneCode(PHONE)
                .status(1)
                .transportState(0)
                .slidingEnabled(true)
                .firstConnectedAt(now.minusMinutes(10).toString())
                .connectExpiresAt(now.plusMinutes(5).toString())
                .channelExpiresAt(now.plusHours(6).toString())
                .hardExpiresAt(now.plusDays(2).toString())
                .build();
    }

    /**
     * 造一条刚建好、还在宽限期内的会话（多半是另一个实例正在建立）。
     *
     * @param id 会话编号
     * @return 会话
     */
    private static CloudAdbSessionItem youngSession(String id) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.ofHours(8));
        return CloudAdbSessionItem.builder()
                .id(id)
                .phoneCode(PHONE)
                .status(0)
                .transportState(1)
                .slidingEnabled(true)
                .firstConnectedAt(null)
                // 首连时长 10 分钟，倒推出来这条会话是「刚刚」建好的
                .connectExpiresAt(now.plusMinutes(20).toString())
                .channelExpiresAt(null)
                .hardExpiresAt(now.plusDays(2).toString())
                .build();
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
        return credentials;
    }

    private CloudAdbTunnel invokeBuildSession() throws Exception {
        return invokeBuildSession(new CloudAdbTunnel(PHONE, "127.0.0.1", 5555));
    }

    private CloudAdbTunnel invokeBuildSession(CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class
                .getDeclaredMethod("buildSession", CloudAdbTunnel.class, String.class, boolean.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel, "INITIAL", false);
        return tunnel;
    }

    /**
     * 调用建会话流程，把被包装的异常原样抛出来。
     *
     * @return 隧道
     */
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
