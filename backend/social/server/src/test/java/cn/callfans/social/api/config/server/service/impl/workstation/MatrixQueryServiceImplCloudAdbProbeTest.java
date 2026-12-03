package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link MatrixQueryServiceImpl} 的云机 ADB 探测目标解析测试。
 *
 * <p>云机的 ADB 走本机隧道(云 IaaS 平台 SSH 网关转发到云机容器里的 adbd),
 * 它的 {@code device_ip} 是平台内网地址(10.128.x.x),从业务服务器根本路由不到 ——
 * 按 {@code device_ip:5555} 探测必然失败,云机在矩阵里会被误判成「ADB 未连通」。
 * 所以探测前要先按芯片类型认出云机,改用隧道地址 {@code conn_ip:conn_port}。
 *
 * @author lja
 * @since 2026-11-04
 */
class MatrixQueryServiceImplCloudAdbProbeTest {

    private MatrixQueryServiceImpl service;
    private IArmServerService armServerService;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
        armServerService = mock(IArmServerService.class);
        ReflectionTestUtils.setField(service, "armServerService", armServerService);
    }

    /**
     * 云机服务器(chipCode = CLOUD_PHONE)与实体服务器各一个。
     */
    private void mockServers() {
        ArmServer cloud = new ArmServer();
        cloud.setId(1L);
        cloud.setChipCode(ArmChipEnum.CLOUD_PHONE);
        ArmServer local = new ArmServer();
        local.setId(2L);
        local.setChipCode(ArmChipEnum.ARM_3588);
        when(armServerService.listByIds(any())).thenReturn(List.of(cloud, local));
    }

    /**
     * 云机设备:平台内网 device_ip + 隧道地址 conn_ip/conn_port。
     */
    private MobileDevice cloudDevice() {
        MobileDevice d = new MobileDevice();
        d.setId(100L);
        d.setArmId(1L);
        d.setDeviceIp("10.128.58.14");
        d.setConnIp("172.18.0.5");
        d.setConnPort("5555");
        return d;
    }

    /**
     * 实体设备:只有 device_ip,conn_ip/conn_port 不参与 ADB 探测。
     */
    private MobileDevice localDevice() {
        MobileDevice d = new MobileDevice();
        d.setId(200L);
        d.setArmId(2L);
        d.setDeviceIp("192.168.1.10");
        d.setConnIp("192.168.1.10");
        d.setConnPort("5555");
        return d;
    }

    @Test
    @DisplayName("云机服务器能被认出来,实体服务器不算")
    void loadCloudArmIdsOnlyPicksCloudPhone() {
        mockServers();
        Set<Long> cloudArmIds = ReflectionTestUtils.invokeMethod(service, "loadCloudArmIds",
                List.of(cloudDevice(), localDevice()));
        assertAll("云机服务器集合",
                () -> assertEquals(Set.of(1L), cloudArmIds, "只应包含云机服务器 id"));
    }

    @Test
    @DisplayName("云机的探测目标是隧道地址 conn_ip:conn_port,不是平台内网 device_ip")
    void cloudDeviceUsesTunnelAddress() {
        mockServers();
        Set<Long> cloudArmIds = ReflectionTestUtils.invokeMethod(service, "loadCloudArmIds",
                List.of(cloudDevice(), localDevice()));
        String target = ReflectionTestUtils.invokeMethod(service, "probeTarget", cloudDevice(), cloudArmIds);
        assertAll("云机探测目标",
                () -> assertEquals("172.18.0.5:5555", target, "应指向本机隧道地址"));
    }

    @Test
    @DisplayName("云机隧道还没建好时没有可探测的地址")
    void cloudDeviceWithoutTunnelHasNoTarget() {
        mockServers();
        MobileDevice device = cloudDevice();
        device.setConnIp("");
        device.setConnPort(null);
        Set<Long> cloudArmIds = ReflectionTestUtils.invokeMethod(service, "loadCloudArmIds", List.of(device));
        String target = ReflectionTestUtils.invokeMethod(service, "probeTarget", device, cloudArmIds);
        assertAll("云机无隧道",
                () -> assertNull(target, "没有隧道地址时不应探测,判定走 conn_ip 降级"));
    }

    @Test
    @DisplayName("实体设备的探测目标仍是 device_ip:5555")
    void localDeviceUsesDeviceIp() {
        mockServers();
        Set<Long> cloudArmIds = ReflectionTestUtils.invokeMethod(service, "loadCloudArmIds",
                List.of(cloudDevice(), localDevice()));
        String target = ReflectionTestUtils.invokeMethod(service, "probeTarget", localDevice(), cloudArmIds);
        assertAll("实体设备探测目标",
                () -> assertEquals("192.168.1.10:5555", target, "应指向设备自身 5555 端口"));
    }

    @Test
    @DisplayName("设备没有 device_ip 也没有 conn 地址时不探测")
    void deviceWithoutAnyAddressHasNoTarget() {
        mockServers();
        MobileDevice device = new MobileDevice();
        device.setId(300L);
        device.setArmId(2L);
        Set<Long> cloudArmIds = ReflectionTestUtils.invokeMethod(service, "loadCloudArmIds", List.of(device));
        String target = ReflectionTestUtils.invokeMethod(service, "probeTarget", device, cloudArmIds);
        assertAll("无地址设备",
                () -> assertNull(target, "没有地址时不应探测"));
    }
}
