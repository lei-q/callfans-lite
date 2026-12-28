package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 局域网地址枚举：容器/Docker 网桥地址不能被广告给其他设备（集群心跳/加入/扫码共享都依赖它）。 */
class LiteLanShareServiceTest {
    @Test
    void ignoresContainerBridgeAndVirtualInterfaceNames() {
        for (String name : List.of("docker0", "br-1a2b3c4d5e6f", "br_1234", "veth12ab", "virbr0", "cni0",
                "flannel.1", "cali123", "lxcbr0", "lxdbr0", "podman0", "utun3", "awdl0", "llw0", "bridge0",
                "vmnet1", "vboxnet0", "vEthernet (WSL)")) {
            assertTrue(LiteLanShareService.isIgnoredInterfaceName(name), "应跳过虚拟/容器网卡：" + name);
        }
        for (String name : List.of("eth0", "ens33", "en0", "wlan0", "br0", "bond0", "wg0")) {
            assertFalse(LiteLanShareService.isIgnoredInterfaceName(name), "真实网卡应保留：" + name);
        }
    }

    @Test
    void excludesDockerBridgeInterfaceButKeepsPhysicalInterface() throws Exception {
        NetworkInterface dockerBridge = iface("br-6f1e2d3c4b5a", "172.19.0.1");
        NetworkInterface dockerBridge2 = iface("br-9a8b7c6d5e4f", "172.20.0.1");
        NetworkInterface eth0 = iface("eth0", "172.25.1.214");
        // 回环/未启用网卡
        NetworkInterface down = iface("eth1", "192.168.1.9");
        when(down.isUp()).thenReturn(false);

        List<String> ips = LiteLanShareService.lanAddresses(List.of(dockerBridge, dockerBridge2, eth0, down));
        assertEquals(List.of("172.25.1.214"), ips, "只保留真实网卡地址，Docker 网桥 172.19/172.20 不广告");
    }

    @Test
    void sortsPreferredOutboundAddressFirstThenPrivateRanges() {
        List<String> ips = LiteLanShareService.sortLanAddresses(
                List.of("172.25.1.214", "10.0.0.5", "192.168.9.50", "172.19.0.1"), "172.25.1.214");
        assertEquals("172.25.1.214", ips.get(0), "主出口地址排第一");
        assertEquals("192.168.9.50", ips.get(1), "192.168 私网优先");
        // 没有主出口地址时保持 192.168 优先
        List<String> fallback = LiteLanShareService.sortLanAddresses(List.of("172.25.1.214", "192.168.9.50"), null);
        assertEquals("192.168.9.50", fallback.get(0));
    }

    private static NetworkInterface iface(String name, String ip) throws Exception {
        NetworkInterface ni = mock(NetworkInterface.class);
        when(ni.isUp()).thenReturn(true);
        when(ni.isLoopback()).thenReturn(false);
        when(ni.isVirtual()).thenReturn(false);
        when(ni.isPointToPoint()).thenReturn(false);
        when(ni.getName()).thenReturn(name);
        InetAddress addr = InetAddress.getByName(ip);
        when(ni.getInetAddresses()).thenReturn((Enumeration<InetAddress>) Collections.enumeration(List.of(addr)));
        return ni;
    }
}
