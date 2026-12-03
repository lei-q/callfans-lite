package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机本地 ADB 守卫的单元测试。
 * <p>
 * 云机的 adbd 只接一条传输，应用自己连一下就把 RPA 那条顶掉，
 * 所以只建通道模式下必须拦住这类调用。
 *
 * @author everyBody
 */
class CloudPhoneLocalAdbGuardTest {

    /**
     * 板卡 id
     */
    private static final Long ARM_ID = 9L;

    private CloudPhoneLocalAdbGuard guard;

    private CloudDeviceRpaAddressResolver resolver;

    private CloudAdbTunnelManager tunnelManager;

    @BeforeEach
    void setUp() {
        guard = new CloudPhoneLocalAdbGuard();
        resolver = mock(CloudDeviceRpaAddressResolver.class);
        tunnelManager = mock(CloudAdbTunnelManager.class);
        ReflectionTestUtils.setField(guard, "cloudDeviceRpaAddressResolver", resolver);
        ReflectionTestUtils.setField(guard, "cloudAdbTunnelManager", tunnelManager);
    }

    @Test
    @DisplayName("云机 + 只建通道：不允许应用自己连这台设备的 ADB")
    void shouldForbidCloudPhoneInChannelOnlyMode() {
        MobileDevice device = cloudDevice();
        when(resolver.isCloudArm(ARM_ID)).thenReturn(true);
        when(tunnelManager.isChannelOnly()).thenReturn(true);

        assertTrue(guard.localAdbForbidden(device));
        BusinessException exception = assertThrows(BusinessException.class,
                () -> guard.checkLocalAdbAllowed(device, "下发任务前建立 ADB 连接"));
        assertTrue(exception.getMessage().contains("开放平台"), exception.getMessage());
    }

    @Test
    @DisplayName("实体机：照旧可以走本地 adb")
    void shouldAllowRealDevice() {
        MobileDevice device = new MobileDevice();
        device.setId(1L);
        when(resolver.isCloudArm(ARM_ID)).thenReturn(false);
        when(tunnelManager.isChannelOnly()).thenReturn(true);

        assertFalse(guard.localAdbForbidden(device));
        assertDoesNotThrow(() -> guard.checkLocalAdbAllowed(device, "下发任务前建立 ADB 连接"));
    }

    @Test
    @DisplayName("关掉只建通道开关：老行为不变，应用照旧自己连")
    void shouldAllowWhenChannelOnlyDisabled() {
        MobileDevice device = cloudDevice();
        when(resolver.isCloudArm(ARM_ID)).thenReturn(true);
        when(tunnelManager.isChannelOnly()).thenReturn(false);

        assertFalse(guard.localAdbForbidden(device));
        assertDoesNotThrow(() -> guard.checkLocalAdbAllowed(device, "下发任务前建立 ADB 连接"));
    }

    @Test
    @DisplayName("真机：走物理设备的 ADB，不受只建通道限制")
    void shouldAllowRealDeviceOnCloudBoard() {
        MobileDevice device = cloudDevice();
        device.setIsRealPhone(Boolean.TRUE.toString());
        when(resolver.isCloudArm(ARM_ID)).thenReturn(true);
        when(tunnelManager.isChannelOnly()).thenReturn(true);

        assertFalse(guard.localAdbForbidden(device));
        assertDoesNotThrow(() -> guard.checkLocalAdbAllowed(device, "下发任务前建立 ADB 连接"));
    }

    @Test
    @DisplayName("设备为空或没有板卡时不做限制")
    void shouldAllowWhenDeviceUnknown() {
        assertFalse(guard.localAdbForbidden(null));
        assertFalse(guard.localAdbForbidden(new MobileDevice()));
        assertDoesNotThrow(() -> guard.checkLocalAdbAllowed(null, "下发任务前建立 ADB 连接"));
    }

    private static MobileDevice cloudDevice() {
        MobileDevice device = new MobileDevice();
        device.setId(1L);
        device.setArmId(ARM_ID);
        return device;
    }
}
