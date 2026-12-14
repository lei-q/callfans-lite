package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelManager.RefreshAction;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB 隧道保活决策逻辑单元测试。
 *
 * @author everyBody
 */
class CloudAdbTunnelManagerTest {

    private static final Instant NOW = Instant.parse("2026-11-03T10:00:00Z");

    /**
     * 滑动续期窗口（毫秒）
     */
    private static final long RENEW_WINDOW_MS = 3 * 60 * 1000L;

    /**
     * 主动重建窗口（毫秒）
     */
    private static final long REBUILD_WINDOW_MS = 7 * 60 * 1000L;

    private static RefreshAction decide(Instant connectExpiresAt, Instant channelExpiresAt,
                                        Instant hardExpiresAt, boolean firstConnected, boolean slidingEnabled,
                                        boolean sshConnected) {
        return CloudAdbTunnelManager.decide(NOW, connectExpiresAt, channelExpiresAt, hardExpiresAt,
                firstConnected, slidingEnabled, sshConnected, RENEW_WINDOW_MS, REBUILD_WINDOW_MS, false);
    }

    @Test
    @DisplayName("三个截止时间都还远，且 SSH 在线时不做任何动作")
    void decideNothingWhenAllFresh() {
        assertEquals(RefreshAction.NONE, decide(
                NOW.plusSeconds(3600), NOW.plusSeconds(1800), NOW.plusSeconds(7 * 24 * 3600),
                true, true, true));
    }

    @Test
    @DisplayName("绝对授权到期后只能作废重建")
    void decideRebuildWhenHardExpired() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.plusSeconds(3600), NOW.plusSeconds(1800), NOW.minusSeconds(1),
                true, true, true));
    }

    @Test
    @DisplayName("首连期限已过但 SSH 还连着：平台会话仍可用，不重建，避免端口反复关停")
    void decideKeepSessionWhenFirstConnectExpiredButSshAlive() {
        assertEquals(RefreshAction.NONE, decide(
                NOW.minusSeconds(1), NOW.plusSeconds(1800), NOW.plusSeconds(7 * 24 * 3600),
                false, true, true));
    }

    @Test
    @DisplayName("首连期限已过且 SSH 已断：拿不回凭据，只能重建")
    void decideRebuildWhenFirstConnectExpiredAndSshDown() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.minusSeconds(1), NOW.plusSeconds(1800), NOW.plusSeconds(7 * 24 * 3600),
                false, true, false));
    }

    @Test
    @DisplayName("通道仍在有效期内但 SSH 断了，走重签凭据后重连")
    void decideRenewWhenSshDown() {
        assertEquals(RefreshAction.RENEW_CREDENTIALS, decide(
                NOW.plusSeconds(3600), NOW.plusSeconds(1800), NOW.plusSeconds(7 * 24 * 3600),
                true, true, false));
    }

    @Test
    @DisplayName("已连上但通道截止时间还没同步出来时，只补同步不重建")
    void decideNothingWhenChannelUnknownButConnected() {
        assertEquals(RefreshAction.NONE, decide(
                NOW.plusSeconds(3600), null, NOW.plusSeconds(7 * 24 * 3600),
                true, true, true));
    }

    @Test
    @DisplayName("已连上但通道截止时间缺失且 SSH 断了，走重签凭据")
    void decideRenewWhenChannelUnknownAndSshDown() {
        assertEquals(RefreshAction.RENEW_CREDENTIALS, decide(
                NOW.plusSeconds(3600), null, NOW.plusSeconds(7 * 24 * 3600),
                true, true, false));
    }

    @Test
    @DisplayName("首次连接期限内通道截止时间必然缺失，此时不能重建会话")
    void decideNothingWhenFirstConnectPending() {
        // 通道截止时间是 ADB 第一次连上之后平台才下发的，没连上时它必然是 null。
        // 早先把它当成重建理由，结果是云机还没连上 ADB 时每轮保活都重建一次：
        // 本地端口每隔一分钟被关一次，adb connect 一直报 Connection refused
        assertEquals(RefreshAction.NONE, decide(
                NOW.plusSeconds(3600), null, NOW.plusSeconds(7 * 24 * 3600),
                false, true, true));
    }

    @Test
    @DisplayName("首次连接期限内 SSH 断了，走重签凭据重连而不是重建")
    void decideRenewWhenFirstConnectPendingAndSshDown() {
        assertEquals(RefreshAction.RENEW_CREDENTIALS, decide(
                NOW.plusSeconds(3600), null, NOW.plusSeconds(7 * 24 * 3600),
                false, true, false));
    }

    @Test
    @DisplayName("拿不到首连截止时间时判断不了会话还能活多久，只能重建")
    void decideRebuildWhenFirstConnectExpiryUnknown() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                null, null, NOW.plusSeconds(7 * 24 * 3600),
                false, true, true));
    }

    @Test
    @DisplayName("通道已经过期时只能重建会话，因为平台会把会话置为终态")
    void decideRebuildWhenChannelExpired() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.plusSeconds(3600), NOW.minusSeconds(1), NOW.plusSeconds(7 * 24 * 3600),
                true, true, true));
    }

    @Test
    @DisplayName("通道过期且 SSH 已断时，仍然走重建而不是重签凭据")
    void decideRebuildWhenChannelExpiredAndSshDown() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.plusSeconds(3600), NOW.minusSeconds(1), NOW.plusSeconds(7 * 24 * 3600),
                true, true, false));
    }

    @Test
    @DisplayName("进入重建窗口时主动重建，不依赖平台滑动")
    void decideRebuildInsideRebuildWindow() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.plusSeconds(3600), NOW.plusMillis(REBUILD_WINDOW_MS - 1000), NOW.plusSeconds(7 * 24 * 3600),
                true, true, true));
    }

    @Test
    @DisplayName("重建窗口为 0 时，通道没过期就不重建会话")
    void decideKeepSessionWhenRebuildWindowDisabled() {
        // 通道只剩 1 分钟（正常配置下这已经是重建窗口内了），
        // 但重建窗口关掉时不能新建会话：设备存在通道且通道没过期，就继续用着
        RefreshAction action = CloudAdbTunnelManager.decide(NOW,
                NOW.plusSeconds(3600),
                NOW.plusSeconds(60),
                NOW.plusSeconds(7 * 24 * 3600),
                true, true, true, RENEW_WINDOW_MS, 0, false);
        assertEquals(RefreshAction.NONE, action);
    }

    @Test
    @DisplayName("滑动策略下，窗口内优先尝试用业务活动续期")
    void decideActivityInsideSlidingWindow() {
        RefreshAction action = CloudAdbTunnelManager.decide(NOW,
                NOW.plusSeconds(3600),
                NOW.plusMillis(RENEW_WINDOW_MS - 1000),
                NOW.plusSeconds(7 * 24 * 3600),
                true, true, true, RENEW_WINDOW_MS, REBUILD_WINDOW_MS, true);
        assertEquals(RefreshAction.ACTIVITY, action);
    }

    @Test
    @DisplayName("滑动策略下但平台不允许活动续期时，直接重建")
    void decideRebuildWhenSlidingNotAllowed() {
        RefreshAction action = CloudAdbTunnelManager.decide(NOW,
                NOW.plusSeconds(3600),
                NOW.plusMillis(RENEW_WINDOW_MS - 1000),
                NOW.plusSeconds(7 * 24 * 3600),
                true, false, true, RENEW_WINDOW_MS, REBUILD_WINDOW_MS, true);
        assertEquals(RefreshAction.REBUILD_SESSION, action);
    }

    @Test
    @DisplayName("刚好在窗口边界上按窗口内处理")
    void decideOnWindowEdge() {
        RefreshAction action = CloudAdbTunnelManager.decide(NOW,
                NOW.plusSeconds(3600),
                NOW.plusMillis(REBUILD_WINDOW_MS),
                NOW.plusSeconds(7 * 24 * 3600),
                true, true, true, RENEW_WINDOW_MS, REBUILD_WINDOW_MS, false);
        assertEquals(RefreshAction.REBUILD_SESSION, action);
    }

    @Test
    @DisplayName("绝对授权到期优先于其它判断")
    void decideHardExpiryWinsOverEverything() {
        assertEquals(RefreshAction.REBUILD_SESSION, decide(
                NOW.minusSeconds(10), NOW.minusSeconds(10), NOW.minusSeconds(10),
                false, false, false));
    }

    @Test
    @DisplayName("续期窗口按平台实际给的通道窗口换算，而不是配置时长")
    void renewWindowFollowsActualChannelWindow() {
        // 平台实际给了 5 小时通道窗口，10% 应该是 30 分钟
        long window = CloudAdbTunnelManager.renewWindowMs(NOW, NOW.plusSeconds(5 * 3600),
                1800_000L, 0.1, 60_000L);
        assertEquals(30 * 60 * 1000L, window);
    }

    @Test
    @DisplayName("实际窗口比配置短时按实际窗口算，不被配置时长带偏")
    void renewWindowUsesActualShorterWindow() {
        // 实际窗口只有 2 分钟（配置是 30 分钟），10% 是 12 秒，但保底 60 秒
        long window = CloudAdbTunnelManager.renewWindowMs(NOW, NOW.plusSeconds(120),
                1800_000L, 0.1, 60_000L);
        assertEquals(60_000L, window);
    }

    @Test
    @DisplayName("通道起点未知时退回配置的通道时长")
    void renewWindowFallsBackToConfiguredDuration() {
        long window = CloudAdbTunnelManager.renewWindowMs(null, NOW.plusSeconds(1800),
                1800_000L, 0.1, 60_000L);
        assertEquals(180_000L, window);
    }

    @Test
    @DisplayName("本机能绑定平台地址时，隧道直接监听平台 IP，设备名就是「平台IP:5555」")
    void createTunnelUsesDeviceIpWhenBindable() throws Exception {
        CloudAdbTunnelManager manager = new CloudAdbTunnelManager();
        setField(manager, "localPort", 5555);
        setField(manager, "localAddressMode", "auto");
        setField(manager, "aliasTimeoutMs", 5000);

        // 127.0.0.1 在任何系统上都能绑定，等价于「平台 IP 已经挂到回环网卡上」的场景
        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "127.0.0.1");

        assertEquals("127.0.0.1:5555", tunnel.getLocalAddress());
        assertEquals(5555, tunnel.getLocalPort());
    }

    @Test
    @DisplayName("loopback 模式一律用回环地址，不用平台 IP")
    void createTunnelUsesLoopbackInLoopbackMode() throws Exception {
        CloudAdbTunnelManager manager = new CloudAdbTunnelManager();
        setField(manager, "localPort", 5555);
        setField(manager, "localAddressMode", "loopback");
        setField(manager, "aliasTimeoutMs", 5000);

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "127.0.0.1");

        assertEquals("127.0.0.1:5555", tunnel.getLocalAddress());
        assertEquals(5555, tunnel.getLocalPort());
    }

    @Test
    @DisplayName("publish 模式：建隧道时不占端口，真正建通道时才分端口")
    void createTunnelDoesNotTakePortBeforeBuild() throws Exception {
        CloudAdbTunnelManager manager = publishManager();

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");

        // 云机有多少台都不该把端口区间占光：端口是建通道时才分的
        assertEquals(0, tunnel.getLocalPort());
        // 本机 adb 连的是 127.0.0.1，隧道监听的却是 0.0.0.0，
        // 这样容器发布出来的端口、宿主机直连的端口都能落到这条隧道上
        assertEquals("127.0.0.1", tunnel.getLocalHost());
        assertEquals("0.0.0.0", tunnel.getBindHost());
    }

    @Test
    @DisplayName("publish 模式：分到的端口在发布区间内，不同云机不冲突，同一台稳定")
    void publishPortsAreDistinctAndStable() throws Exception {
        CloudAdbTunnelManager manager = publishManager();

        CloudAdbTunnel first = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");
        CloudAdbTunnel second = invokeCreateTunnel(manager, "P6B28QYQ8Q9H", "10.128.58.9");
        CloudAdbTunnel third = invokeCreateTunnel(manager, "P6B2MQGQWQGA", "10.128.58.6");
        invokeAssignPort(manager, first);
        invokeAssignPort(manager, second);
        invokeAssignPort(manager, third);

        assertTrue(first.getLocalPort() >= 5555 && first.getLocalPort() <= 5574);
        assertNotEquals(first.getLocalPort(), second.getLocalPort());
        assertNotEquals(first.getLocalPort(), third.getLocalPort());
        assertNotEquals(second.getLocalPort(), third.getLocalPort());
        assertEquals("127.0.0.1:" + first.getLocalPort(), first.getLocalAddress());

        // 同一台云机反复建隧道，端口不变，运维记下来的地址一直有效
        CloudAdbTunnel again = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");
        invokeAssignPort(manager, again);
        assertEquals(first.getLocalPort(), again.getLocalPort());
    }

    @Test
    @DisplayName("publish 模式：云机再多也占不满端口区间（没建通道的不占端口）")
    void manyPhonesDoNotExhaustPortRange() throws Exception {
        CloudAdbTunnelManager manager = publishManager();

        // 一千台云机都建了隧道对象，但只有建出通道的才分端口
        for (int i = 0; i < 1000; i++) {
            CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQL" + i, "10.128.58.14");
            assertEquals(0, tunnel.getLocalPort());
        }
        for (int i = 0; i < 20; i++) {
            CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQL" + i, "10.128.58.14");
            invokeAssignPort(manager, tunnel);
            assertTrue(tunnel.getLocalPort() >= 5555 && tunnel.getLocalPort() <= 5574);
        }
    }

    @Test
    @DisplayName("publish 模式：对外公布的地址是「服务器地址:端口」")
    void advertisedAddressUsesPublishHost() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        setField(manager, "publishHost", "172.25.1.213");

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");
        invokeAssignPort(manager, tunnel);

        assertEquals("172.25.1.213:" + tunnel.getLocalPort(), manager.advertisedAddress(tunnel));
    }

    @Test
    @DisplayName("publish 模式：应用自己也用对外地址连 ADB，同一台云机只留一条传输")
    void adbAddressFollowsAdvertisedAddressInPublishMode() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        setField(manager, "publishHost", "172.19.0.2");

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");
        invokeAssignPort(manager, tunnel);

        // 应用侧和运维用同一个地址：adb 服务里不会出现「127.0.0.1:端口 在线、服务器地址:端口 offline」
        assertEquals("172.19.0.2:" + tunnel.getLocalPort(), invokeAdbAddress(manager, tunnel));
    }

    @Test
    @DisplayName("其它方案：应用用的就是隧道本地地址")
    void adbAddressUsesLocalAddressOutsidePublishMode() throws Exception {
        CloudAdbTunnelManager manager = new CloudAdbTunnelManager();
        setField(manager, "localPort", 5555);
        setField(manager, "localAddressMode", "loopback");
        setField(manager, "aliasTimeoutMs", 5000);

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "127.0.0.1");

        assertEquals(tunnel.getLocalAddress(), invokeAdbAddress(manager, tunnel));
    }

    /**
     * 造一个对外发布方案的管理器。
     *
     * @return 管理器
     */
    private static CloudAdbTunnelManager publishManager() throws Exception {
        CloudAdbTunnelManager manager = new CloudAdbTunnelManager();
        setField(manager, "localPort", 5555);
        setField(manager, "localAddressMode", "publish");
        setField(manager, "publishHost", "127.0.0.1");
        setField(manager, "publishPortCount", 20);
        setField(manager, "bindAddress", "0.0.0.0");
        setField(manager, "aliasTimeoutMs", 5000);
        return manager;
    }

    @Test
    @DisplayName("publish 模式：重启后沿用历史记录里的端口，地址不变")
    void publishPortRestoredFromHistory() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        CloudAdbTunnelLogService logService = mock(CloudAdbTunnelLogService.class);
        setField(manager, "tunnelLogService", logService);
        when(logService.listLatestAddresses(anyInt())).thenReturn(Map.of("P6B2YQ5QSQLC", "127.0.0.1:5571"));

        invokeRestore(manager);

        CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "P6B2YQ5QSQLC", "10.128.58.14");
        invokeAssignPort(manager, tunnel);
        assertEquals(5571, tunnel.getLocalPort());
    }

    @Test
    @DisplayName("并发额度按板卡算：一张板卡满了，不影响别的板卡")
    void concurrencyQuotaIsPerBoard() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        setField(manager, "maxConcurrentPerBoard", 4);

        // 板卡 A 上已经占满 4 条通道
        for (int i = 0; i < 4; i++) {
            CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "A" + i, "10.128.58.14");
            tunnel.setBoardCode("BOARD-A");
            tunnel.setSessionId("sess-a-" + i);
            putTunnel(manager, tunnel);
        }
        // 板卡 A 上的第 5 台建不了
        CloudAdbTunnel fifth = invokeCreateTunnel(manager, "A4", "10.128.58.14");
        fifth.setBoardCode("BOARD-A");
        assertThrows(BusinessException.class, () -> invokeCheckQuota(manager, fifth));

        // 板卡 B 是另一份额度，照建不误
        CloudAdbTunnel other = invokeCreateTunnel(manager, "B0", "10.128.58.9");
        other.setBoardCode("BOARD-B");
        assertDoesNotThrow(() -> invokeCheckQuota(manager, other));
    }

    @Test
    @DisplayName("板卡开数已知时，额度按开数算")
    void boardQuotaFollowsPhoneCount() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        setField(manager, "maxConcurrentPerBoard", 4);
        // 这块板卡的开数是 2，额度就是 2
        manager.updateBoardQuotas(Map.of("BOARD-A", 2));

        for (int i = 0; i < 2; i++) {
            CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "A" + i, "10.128.58.14");
            tunnel.setBoardCode("BOARD-A");
            tunnel.setSessionId("sess-a-" + i);
            putTunnel(manager, tunnel);
        }
        CloudAdbTunnel third = invokeCreateTunnel(manager, "A2", "10.128.58.14");
        third.setBoardCode("BOARD-A");
        assertThrows(BusinessException.class, () -> invokeCheckQuota(manager, third));
    }

    @Test
    @DisplayName("拿不到板卡编号的云机归到同一组，按一块板卡的额度算")
    void unknownBoardSharesOneQuotaGroup() throws Exception {
        CloudAdbTunnelManager manager = publishManager();
        setField(manager, "maxConcurrentPerBoard", 2);

        for (int i = 0; i < 2; i++) {
            CloudAdbTunnel tunnel = invokeCreateTunnel(manager, "U" + i, "10.128.58.14");
            tunnel.setSessionId("sess-u-" + i);
            putTunnel(manager, tunnel);
        }
        CloudAdbTunnel third = invokeCreateTunnel(manager, "U2", "10.128.58.14");
        assertThrows(BusinessException.class, () -> invokeCheckQuota(manager, third));
    }

    private static void invokeCheckQuota(CloudAdbTunnelManager manager, CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("checkSessionQuota", CloudAdbTunnel.class);
        method.setAccessible(true);
        try {
            method.invoke(manager, tunnel);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException) {
                throw (RuntimeException) e.getCause();
            }
            throw e;
        }
    }

    private static void putTunnel(CloudAdbTunnelManager manager, CloudAdbTunnel tunnel) throws Exception {
        Field field = CloudAdbTunnelManager.class.getDeclaredField("tunnels");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, CloudAdbTunnel> tunnels = (Map<String, CloudAdbTunnel>) field.get(manager);
        tunnels.put(tunnel.getPhoneCode(), tunnel);
    }

    private static void invokeAssignPort(CloudAdbTunnelManager manager, CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("assignPublishPort", CloudAdbTunnel.class);
        method.setAccessible(true);
        method.invoke(manager, tunnel);
    }

    private static String invokeAdbAddress(CloudAdbTunnelManager manager, CloudAdbTunnel tunnel) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("adbAddress", CloudAdbTunnel.class);
        method.setAccessible(true);
        return (String) method.invoke(manager, tunnel);
    }

    private static void invokeRestore(CloudAdbTunnelManager manager) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("restorePublishPorts");
        method.setAccessible(true);
        method.invoke(manager);
    }

    private static CloudAdbTunnel invokeCreateTunnel(CloudAdbTunnelManager manager, String phoneCode, String deviceIp)
            throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod("createTunnel", String.class, String.class);
        method.setAccessible(true);
        try {
            return (CloudAdbTunnel) method.invoke(manager, phoneCode, deviceIp);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException) {
                throw (RuntimeException) e.getCause();
            }
            throw e;
        }
    }

    private static void setField(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Test
    @DisplayName("会话可连接、未终止且有密码时，SSH 断开直接重连原会话，不新建")
    void reconnectSameSessionWhenReady() {
        CloudAdbSessionItem view = new CloudAdbSessionItem();
        view.setId("25458661916672");
        view.setStatus(1);
        view.setControlState(1);
        view.setTransportState(2);

        assertTrue(CloudAdbTunnelManager.canReconnectSameSession(view, false, "pwd"));
    }

    @Test
    @DisplayName("会话还在准备中 / 已关闭 / 本地已终止 / 没有密码时不重连，走重建")
    void cannotReconnectSameSession() {
        CloudAdbSessionItem preparing = new CloudAdbSessionItem();
        preparing.setStatus(0);
        preparing.setControlState(0);
        assertTrue(!CloudAdbTunnelManager.canReconnectSameSession(preparing, false, "pwd"));

        CloudAdbSessionItem closed = new CloudAdbSessionItem();
        closed.setStatus(1);
        closed.setControlState(3);
        assertTrue(!CloudAdbTunnelManager.canReconnectSameSession(closed, false, "pwd"));

        CloudAdbSessionItem live = new CloudAdbSessionItem();
        live.setStatus(1);
        live.setControlState(1);
        assertTrue(!CloudAdbTunnelManager.canReconnectSameSession(live, true, "pwd"));
        assertTrue(!CloudAdbTunnelManager.canReconnectSameSession(live, false, " "));
        assertTrue(!CloudAdbTunnelManager.canReconnectSameSession(null, false, "pwd"));
    }
}
