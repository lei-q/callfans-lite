package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelLogService;
import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelManager;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneBoardCodeResolver;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 实时查询已安装应用时 ADB 地址解析的单元测试。
 * <p>
 * 云机的 {@code device_ip} 是平台内网地址，后端连不上，必须换成隧道对外的
 * 「执行 IP:隧道端口」；其它设备仍然用 {@code deviceIp:5555}。
 *
 * @author everyBody
 */
class MobileDeviceServiceImplRealtimeAppTest {

    private static final long DEVICE_ID = 2117450746042548225L;

    private static final String PHONE_CODE = "P6B2YQ5QSQLC";

    private static final String TASK_EXECUTE_IP = "172.25.1.213";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private CloudAdbTunnelLogService cloudAdbTunnelLogService;

    private CloudAdbTunnelManager cloudAdbTunnelManager;

    private CloudPhoneBoardCodeResolver cloudPhoneBoardCodeResolver;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        cloudAdbTunnelLogService = mock(CloudAdbTunnelLogService.class);
        cloudAdbTunnelManager = mock(CloudAdbTunnelManager.class);
        cloudPhoneBoardCodeResolver = mock(CloudPhoneBoardCodeResolver.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("cloudAdbTunnelLogService", cloudAdbTunnelLogService);
        setField("cloudAdbTunnelManager", cloudAdbTunnelManager);
        setField("cloudPhoneBoardCodeResolver", cloudPhoneBoardCodeResolver);
        setField("cloudAdbTaskExecuteIp", TASK_EXECUTE_IP);
    }

    @Test
    @DisplayName("云机用隧道执行地址：172.25.1.213:5746，而不是平台内网 deviceIp:5555")
    void cloudPhoneUsesTunnelAddress() {
        MobileDevice device = cloudPhone("10.128.58.14");
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(cloudDeviceInfo()));
        when(cloudAdbTunnelLogService.latestLocalAddress(PHONE_CODE)).thenReturn("127.0.0.1:5746");

        MobileDeviceServiceImpl.AdbEndpoint endpoint = service.resolveRealtimeAdbEndpoint(device);

        assertEquals(TASK_EXECUTE_IP, endpoint.host());
        assertEquals(5746, endpoint.port());
        assertTrue(endpoint.cloud(), "云机查询完要断开传输，把云机唯一那条 ADB 连接让出去");
    }

    @Test
    @DisplayName("云机还没有隧道记录时按需建一条，不让只读查询卡住")
    void cloudPhoneWithoutTunnelBuildsOnDemand() {
        MobileDevice device = cloudPhone("10.128.58.14");
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(cloudDeviceInfo()));
        when(cloudAdbTunnelLogService.latestLocalAddress(PHONE_CODE)).thenReturn(null);
        when(cloudPhoneBoardCodeResolver.resolveBoardCode(PHONE_CODE)).thenReturn("BOARD-1");
        when(cloudAdbTunnelManager.ensureTunnel(PHONE_CODE, "10.128.58.14", "BOARD-1"))
                .thenReturn("127.0.0.1:5801");

        MobileDeviceServiceImpl.AdbEndpoint endpoint = service.resolveRealtimeAdbEndpoint(device);

        assertEquals(TASK_EXECUTE_IP, endpoint.host());
        assertEquals(5801, endpoint.port());
        assertTrue(endpoint.cloud());
    }

    @Test
    @DisplayName("云机按需建隧道失败时给出可读提示，不再去连内网地址")
    void cloudPhoneWithoutTunnelFails() {
        MobileDevice device = cloudPhone("10.128.58.14");
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(cloudDeviceInfo()));
        when(cloudAdbTunnelLogService.latestLocalAddress(PHONE_CODE)).thenReturn(null);
        when(cloudPhoneBoardCodeResolver.resolveBoardCode(PHONE_CODE)).thenReturn(null);
        when(cloudAdbTunnelManager.ensureTunnel(PHONE_CODE, "10.128.58.14", null))
                .thenThrow(new BusinessException("云机 ADB 并发额度已用尽"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.resolveRealtimeAdbEndpoint(device));
        assertTrue(error.getMessage().contains(PHONE_CODE), error.getMessage());
        assertTrue(error.getMessage().contains("额度已用尽"), error.getMessage());
    }

    @Test
    @DisplayName("普通设备保持 deviceIp:5555，不触发断开传输")
    void physicalDeviceKeepsDeviceIp() {
        MobileDevice device = physical("172.25.14.80");
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(Collections.emptyList());

        MobileDeviceServiceImpl.AdbEndpoint endpoint = service.resolveRealtimeAdbEndpoint(device);

        assertEquals("172.25.14.80", endpoint.host());
        assertEquals(5555, endpoint.port());
        assertFalse(endpoint.cloud());
    }

    @Test
    @DisplayName("普通设备 deviceIp 为空时报错")
    void physicalDeviceWithoutIpFails() {
        MobileDevice device = physical(" ");
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(Collections.emptyList());

        assertThrows(BusinessException.class, () -> service.resolveRealtimeAdbEndpoint(device));
    }

    private static CloudDeviceInfoDTO cloudDeviceInfo() {
        return CloudDeviceInfoDTO.builder()
                .deviceId(DEVICE_ID)
                .deviceCode(PHONE_CODE)
                .chip(ArmChipEnum.CLOUD_PHONE)
                .build();
    }

    private static MobileDevice cloudPhone(String deviceIp) {
        return MobileDevice.builder()
                .id(DEVICE_ID)
                .deviceCode(PHONE_CODE)
                .deviceIp(deviceIp)
                .build();
    }

    private static MobileDevice physical(String deviceIp) {
        return MobileDevice.builder()
                .id(DEVICE_ID)
                .deviceCode("PHYSICAL-001")
                .deviceIp(deviceIp)
                .build();
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }
}
