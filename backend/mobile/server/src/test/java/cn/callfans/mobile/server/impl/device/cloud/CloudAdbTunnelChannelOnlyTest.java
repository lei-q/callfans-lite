package cn.callfans.mobile.server.impl.device.cloud;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB「只建通道」模式的单元测试。
 * <p>
 * 只建通道模式下应用不对云机执行任何 adb 指令：校验只看通道自身的状态，
 * 不产生业务活动，也不 adb connect；通道建好之后只做一次 adb disconnect，
 * 把云机唯一那条 ADB 传输让给真正要用它的客户端（RPA）。
 *
 * @author everyBody
 */
class CloudAdbTunnelChannelOnlyTest {

    /**
     * 把执行过的本地命令记下来的管理器（不真的起进程）
     */
    private static class RecordingManager extends CloudAdbTunnelManager {

        private final List<List<String>> commands = new ArrayList<>();

        /**
         * {@code adb devices -l} 的假输出
         */
        private String deviceOutput = "";

        @Override
        protected String execCommandForOutput(List<String> command, int timeoutMs) {
            commands.add(List.copyOf(command));
            if (command.contains("devices")) {
                return deviceOutput;
            }
            return "";
        }
    }

    private RecordingManager manager;

    @BeforeEach
    void setUp() throws Exception {
        manager = new RecordingManager();
        setField(manager, "channelOnly", true);
        setField(manager, "adbCommandTimeoutMs", 1000);
        setField(manager, "localPort", 5555);
        setField(manager, "publishPortCount", 20);
        setField(manager, "publishHost", "172.25.0.30");
        setField(manager, "bindAddress", "0.0.0.0");
        setField(manager, "localAddressMode", "publish");
        setField(manager, "taskExecuteIp", "172.25.1.213");
        setField(manager, "clearLocalAdbTransport", true);
    }

    @Test
    @DisplayName("只建通道模式下校验通道不会执行任何 adb 指令")
    void verifyDoesNotRunAdbCommand() throws Exception {
        CloudAdbTunnel tunnel = tunnel();
        tunnel.setGateway(listeningGateway(true));

        assertTrue(manager.verifyAdbUsable(tunnel));
        assertTrue(manager.commands.isEmpty(), "只建通道模式不应该执行 adb 命令：" + manager.commands);
        assertTrue(tunnel.isAdbUsable());
    }

    @Test
    @DisplayName("只建通道模式下本地监听断了就判定通道不可用")
    void verifyFailsWhenNotListening() throws Exception {
        CloudAdbTunnel tunnel = tunnel();
        tunnel.setGateway(listeningGateway(false));

        assertFalse(manager.verifyAdbUsable(tunnel));
        assertTrue(manager.commands.isEmpty());
        assertFalse(tunnel.isAdbUsable());
    }

    @Test
    @DisplayName("只建通道模式下不产生 ADB 业务活动")
    void triggerActivityDoesNothing() throws Exception {
        CloudAdbTunnel tunnel = tunnel();

        invokePrivate("triggerActivity", new Class<?>[]{CloudAdbTunnel.class}, tunnel);

        assertTrue(manager.commands.isEmpty(), "只建通道模式不应该执行 adb 命令：" + manager.commands);
    }

    @Test
    @DisplayName("只建通道模式下不 adb connect 云机")
    void connectAdbDeviceIsSkipped() throws Exception {
        CloudAdbTunnel tunnel = tunnel();

        Object result = invokePrivate("connectAdbDevice",
                new Class<?>[]{CloudAdbTunnel.class, String.class, boolean.class},
                tunnel, "0.0.0.0:5555", false);

        assertNull(result);
        assertTrue(manager.commands.isEmpty(), "只建通道模式不应该执行 adb 命令：" + manager.commands);
    }

    @Test
    @DisplayName("通道建好之后把任务地址、对外地址和本地地址各 disconnect 一次")
    void releaseAdbAfterEstablishDisconnects() throws Exception {
        CloudAdbTunnel tunnel = tunnel();

        invokePrivate("releaseAdbAfterEstablish", new Class<?>[]{CloudAdbTunnel.class}, tunnel);

        assertEquals(3, manager.commands.size(), "应当断开任务地址、对外地址和本地地址：" + manager.commands);
        // 第一个必须是任务下发给 RPA 的那个地址：执行机 IP + 这台云机的隧道端口
        assertEquals(List.of("adb", "disconnect", "172.25.1.213:5555"), manager.commands.get(0));
        assertEquals(List.of("adb", "disconnect", "172.25.0.30:5555"), manager.commands.get(1));
        assertEquals(List.of("adb", "disconnect", "127.0.0.1:5555"), manager.commands.get(2));
    }

    @Test
    @DisplayName("没配执行机 IP 时，断开的就是对外公布的地址")
    void releaseAdbAfterEstablishUsesPublishedAddress() throws Exception {
        setField(manager, "taskExecuteIp", "");
        CloudAdbTunnel tunnel = tunnel();

        invokePrivate("releaseAdbAfterEstablish", new Class<?>[]{CloudAdbTunnel.class}, tunnel);

        assertEquals(2, manager.commands.size(), "对外地址与任务地址相同时只断一次：" + manager.commands);
        assertEquals(List.of("adb", "disconnect", "172.25.0.30:5555"), manager.commands.get(0));
        assertEquals(List.of("adb", "disconnect", "127.0.0.1:5555"), manager.commands.get(1));
    }

    @Test
    @DisplayName("对外公布的是通配地址时，实际公布的是能拨号的本机 IP")
    void advertisedAddressIsDialable() throws Exception {
        setField(manager, "publishHost", "0.0.0.0");
        CloudAdbTunnel tunnel = tunnel();

        String address = manager.advertisedAddress(tunnel);

        assertNotEquals("0.0.0.0:5555", address, "0.0.0.0 自己拨不通，不能直接下发给 RPA");
        assertTrue(address.endsWith(":5555"), address);
    }

    @Test
    @DisplayName("每轮保活把本机 adb 上挂在云机隧道端口上的残留传输断掉")
    void clearLocalAdbTransportsDisconnectsSquatter() throws Exception {
        manager.deviceOutput = "List of devices attached\n"
                + "172.25.0.30:5555 device product:X model:Y device:Z transport_id:1807\n"
                + "192.168.1.9:5555 device product:A model:B device:C transport_id:9\n";
        tunnels().put("P1", tunnel());

        invokePrivate("clearLocalAdbTransports", new Class<?>[]{});

        assertEquals(List.of("adb", "devices", "-l"), manager.commands.get(0));
        // 172.25.0.30 是本机地址、端口也是自家隧道的端口 → 占着云机名额，断掉
        assertEquals(List.of("adb", "disconnect", "172.25.0.30:5555"), manager.commands.get(1));
        // 192.168.1.9 是别的机器上的设备 → 不能动
        assertEquals(2, manager.commands.size(), "别的机器上的设备不该被断开：" + manager.commands);
    }

    @Test
    @DisplayName("不是只建通道模式时不清理本机 adb 上的传输")
    void clearLocalAdbTransportsSkippedWhenNotChannelOnly() throws Exception {
        setField(manager, "channelOnly", false);
        manager.deviceOutput = "List of devices attached\n"
                + "172.25.0.30:5555 device product:X model:Y device:Z transport_id:1807\n";
        tunnels().put("P1", tunnel());

        invokePrivate("clearLocalAdbTransports", new Class<?>[]{});

        assertTrue(manager.commands.isEmpty(), "不是只建通道模式就不该动 adb：" + manager.commands);
    }

    @Test
    @DisplayName("只建通道模式下：还没人连过（没有通道截止时间）时，只要首连期限没到就算通道可用")
    void isUsableWhenNobodyConnectedYet() throws Exception {
        CloudAdbTunnel tunnel = tunnel();
        tunnel.setState(CloudAdbTunnel.State.ACTIVE);
        tunnel.setGateway(listeningGateway(true));
        tunnel.setConnectExpiresAt(Instant.now().plusSeconds(600));
        tunnel.setChannelExpiresAt(null);

        assertTrue((Boolean) invokePrivate("isUsable", new Class<?>[]{CloudAdbTunnel.class}, tunnel));

        // 首连期限过了，这条会话已经废了
        tunnel.setConnectExpiresAt(Instant.now().minusSeconds(1));
        assertFalse((Boolean) invokePrivate("isUsable", new Class<?>[]{CloudAdbTunnel.class}, tunnel));
    }

    /**
     * 造一条隧道：对外地址 {@code 0.0.0.0:5555}，本地地址 {@code 127.0.0.1:5555}
     */
    private CloudAdbTunnel tunnel() {
        CloudAdbTunnel tunnel = new CloudAdbTunnel("P1", "127.0.0.1", 5555);
        tunnel.setBindHost("0.0.0.0");
        return tunnel;
    }

    /**
     * 造一个假的 SSH 网关
     */
    private CloudAdbSshGateway listeningGateway(boolean listening) {
        CloudAdbSshGateway gateway = mock(CloudAdbSshGateway.class);
        when(gateway.isListening()).thenReturn(listening);
        when(gateway.isConnected()).thenReturn(listening);
        return gateway;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = CloudAdbTunnelManager.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /**
     * 取管理器里托管的隧道表
     */
    @SuppressWarnings("unchecked")
    private Map<String, CloudAdbTunnel> tunnels() throws Exception {
        Field field = CloudAdbTunnelManager.class.getDeclaredField("tunnels");
        field.setAccessible(true);
        return (Map<String, CloudAdbTunnel>) field.get(manager);
    }

    private Object invokePrivate(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CloudAdbTunnelManager.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(manager, args);
    }
}
