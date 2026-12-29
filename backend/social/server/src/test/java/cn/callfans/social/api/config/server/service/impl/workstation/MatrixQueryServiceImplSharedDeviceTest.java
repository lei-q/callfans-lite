package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.enums.workstation.AvailabilityFilterEnum;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 集群共享设备在矩阵中的权限与可用性口径：所有登录用户可见，可用性只看同步在线状态，不受本机代理/ADB 影响。 */
class MatrixQueryServiceImplSharedDeviceTest {

    @Test
    void sharedDevicesAreVisibleRegardlessOfLocalDevicePermission() {
        MobileDevice shared = MobileDevice.builder().id(100L).nodeId(9L).assetSource("CLUSTER_SHARED").build();
        MobileDevice local = MobileDevice.builder().id(2L).nodeId(1L).assetSource("LOCAL_USB").build();
        Map<Long, List<MobileDevice>> filtered = MatrixQueryServiceImpl.restrictDevicesByAllowed(
                Map.of(1L, List.of(local), 9L, List.of(shared)), java.util.Set.of());
        assertTrue(filtered.getOrDefault(1L, List.of()).isEmpty());
        assertEquals(List.of(shared), filtered.get(9L), "共享设备不绑定本机 mobile_device_org，所有登录用户可见");
    }

    @Test
    void sharedDeviceAvailabilityFollowsOnlineStatus() {
        MatrixQueryServiceImpl service = new MatrixQueryServiceImpl();
        MobileDevice online = MobileDevice.builder().id(100L).assetSource("CLUSTER_SHARED").deviceStatus("ONLINE").build();
        MobileDevice offline = MobileDevice.builder().id(101L).assetSource("CLUSTER_SHARED").deviceStatus("OFFLINE").build();
        Object cls = ReflectionTestUtils.invokeMethod(service, "classifyAvailability",
                online, java.util.Set.of(), Map.of(), Map.of());
        assertEquals(AvailabilityFilterEnum.AVAILABLE, cls);
        Object cls2 = ReflectionTestUtils.invokeMethod(service, "classifyAvailability",
                offline, java.util.Set.of(), Map.of(), Map.of());
        assertEquals(AvailabilityFilterEnum.UNAVAILABLE, cls2);
    }
}
