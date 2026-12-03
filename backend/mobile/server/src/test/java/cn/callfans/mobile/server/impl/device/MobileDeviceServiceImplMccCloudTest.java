package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.mobile.api.service.device.dto.MobileAppInstallRecordDTO;
import cn.callfans.mobile.api.service.device.param.UnloadApkToDevicesParam;
import cn.callfans.mobile.api.service.device.param.UpdateMobileDeviceParam;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneAppUninstallService;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneEnvironmentService;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudUninstallOutcome;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.GpsClient;
import cn.callfans.mobile.server.impl.notify.NotifyFacade;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.rlt.GpsRlt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * MCC 链路的云机兼容测试：修改设备位置（GPS）与卸载应用。
 * <p>
 * 云机跑在云平台容器里，设备表里的 {@code device_ip} 是平台内网地址，
 * 本地 GPS 注入与 {@code adb uninstall} 都连不上，必须交给云 IaaS 开放平台。
 *
 * @author everyBody
 */
class MobileDeviceServiceImplMccCloudTest {

    private static final long CLOUD_DEVICE_ID = 2117450746042548225L;

    private static final long LOCAL_DEVICE_ID = 2117450746042548226L;

    private static final String PHONE_CODE = "P6B2YQ5QSQLC";

    private static final String PACKAGE_NAME = "com.example.demo";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private GpsClient gpsClient;

    private CloudPhoneEnvironmentService cloudPhoneEnvironmentService;

    private CloudPhoneAppUninstallService cloudPhoneAppUninstallService;

    private IAppInstallRecordService recordService;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        gpsClient = mock(GpsClient.class);
        cloudPhoneEnvironmentService = mock(CloudPhoneEnvironmentService.class);
        cloudPhoneAppUninstallService = mock(CloudPhoneAppUninstallService.class);
        recordService = mock(IAppInstallRecordService.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("baseMapper", mobileDeviceMapper);
        setField("gpsClient", gpsClient);
        setField("cloudPhoneEnvironmentService", cloudPhoneEnvironmentService);
        setField("cloudPhoneAppUninstallService", cloudPhoneAppUninstallService);
        setField("recordService", recordService);
        setField("notifyFacade", mock(NotifyFacade.class));
    }

    @Test
    @DisplayName("MCC 修改设备位置：云机走云平台，本地设备仍走 GPS 注入")
    void mccGpsSplitsCloudAndLocal() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList())).thenReturn(List.of(
                jobDevice(CLOUD_DEVICE_ID, PHONE_CODE, ArmChipEnum.CLOUD_PHONE, "10.128.58.14"),
                jobDevice(LOCAL_DEVICE_ID, "local", ArmChipEnum.ARM_3588, "192.168.1.10")));
        when(cloudPhoneEnvironmentService.setLocation(anyList(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                                .phoneCode(PHONE_CODE).taskId("1").status(1).build()))
                        .build());
        GpsRlt gpsRlt = new GpsRlt();
        gpsRlt.setCode(0);
        when(gpsClient.setGps(any(), any())).thenReturn(gpsRlt);

        MobilePantJobResult<List<String>, List<String>, String> result = service.updateMobileDeviceByIds(gpsParam());

        verify(cloudPhoneEnvironmentService).setLocation(eq(List.of(PHONE_CODE)), eq(22.5), eq(114.0), eq(3.0));
        verify(gpsClient).setGps(eq("192.168.1.10"), any());
        assertEquals(List.of(String.valueOf(CLOUD_DEVICE_ID), String.valueOf(LOCAL_DEVICE_ID)),
                result.getSuccessIds());
        assertTrue(result.getFailIds().isEmpty());
    }

    @Test
    @DisplayName("MCC 修改设备位置：平台拒绝时该云机计入失败并带上原因")
    void mccGpsCloudRejected() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList())).thenReturn(List.of(
                jobDevice(CLOUD_DEVICE_ID, PHONE_CODE, ArmChipEnum.CLOUD_PHONE, "10.128.58.14")));
        when(cloudPhoneEnvironmentService.setLocation(anyList(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                                .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行").build()))
                        .build());

        MobilePantJobResult<List<String>, List<String>, String> result = service.updateMobileDeviceByIds(gpsParam());

        assertEquals(List.of(String.valueOf(CLOUD_DEVICE_ID)), result.getFailIds());
        assertTrue(result.getSuccessIds().isEmpty());
        assertTrue(result.getEx().contains("云机未运行"));
    }

    @Test
    @DisplayName("MCC 修改设备位置：云机缺少平台编号时计入失败，不向平台提交")
    void mccGpsCloudWithoutDeviceCode() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList())).thenReturn(List.of(
                jobDevice(CLOUD_DEVICE_ID, " ", ArmChipEnum.CLOUD_PHONE, "10.128.58.14")));

        MobilePantJobResult<List<String>, List<String>, String> result = service.updateMobileDeviceByIds(gpsParam());

        assertEquals(List.of(String.valueOf(CLOUD_DEVICE_ID)), result.getFailIds());
        verify(cloudPhoneEnvironmentService, never())
                .setLocation(anyList(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    @DisplayName("MCC 修改设备位置：平台调用异常时云机计入失败，本地设备不受影响")
    void mccGpsCloudPlatformError() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList())).thenReturn(List.of(
                jobDevice(CLOUD_DEVICE_ID, PHONE_CODE, ArmChipEnum.CLOUD_PHONE, "10.128.58.14"),
                jobDevice(LOCAL_DEVICE_ID, "local", ArmChipEnum.ARM_3588, "192.168.1.10")));
        when(cloudPhoneEnvironmentService.setLocation(anyList(), anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new RuntimeException("平台服务不可用"));
        GpsRlt gpsRlt = new GpsRlt();
        gpsRlt.setCode(0);
        when(gpsClient.setGps(any(), any())).thenReturn(gpsRlt);

        MobilePantJobResult<List<String>, List<String>, String> result = service.updateMobileDeviceByIds(gpsParam());

        assertEquals(List.of(String.valueOf(CLOUD_DEVICE_ID)), result.getFailIds());
        assertEquals(List.of(String.valueOf(LOCAL_DEVICE_ID)), result.getSuccessIds());
    }

    @Test
    @DisplayName("MCC 卸载应用：云机走云平台卸载接口，不走本地 adb")
    void mccUnloadCloudUsesPlatform() {
        when(mobileDeviceMapper.selectBatchIds(anyList())).thenReturn(List.of(mobileDevice(CLOUD_DEVICE_ID)));
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(CLOUD_DEVICE_ID)
                        .deviceCode(PHONE_CODE)
                        .chip(ArmChipEnum.CLOUD_PHONE)
                        .build()));
        when(mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(anyList(), any(), any()))
                .thenReturn(List.of(installRecordDto(CLOUD_DEVICE_ID, PHONE_CODE)));
        when(cloudPhoneAppUninstallService.uninstall(anyList(), eq(PACKAGE_NAME)))
                .thenReturn(Map.of(PHONE_CODE, CloudUninstallOutcome.success()));
        when(recordService.updateBatchById(any())).thenReturn(true);

        KeyValue<Integer, Integer> result = service.unloadApkToDevices(unloadParam());

        verify(cloudPhoneAppUninstallService).uninstall(eq(List.of(PHONE_CODE)), eq(PACKAGE_NAME));
        assertEquals(0, result.getKey());
        assertEquals(1, result.getValue());
    }

    @Test
    @DisplayName("MCC 卸载应用：平台拒绝时该云机计入失败")
    void mccUnloadCloudRejected() {
        when(mobileDeviceMapper.selectBatchIds(anyList())).thenReturn(List.of(mobileDevice(CLOUD_DEVICE_ID)));
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(CLOUD_DEVICE_ID)
                        .deviceCode(PHONE_CODE)
                        .chip(ArmChipEnum.CLOUD_PHONE)
                        .build()));
        when(mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(anyList(), any(), any()))
                .thenReturn(List.of(installRecordDto(CLOUD_DEVICE_ID, PHONE_CODE)));
        when(cloudPhoneAppUninstallService.uninstall(anyList(), eq(PACKAGE_NAME)))
                .thenReturn(Map.of(PHONE_CODE, CloudUninstallOutcome.fail("云机未运行或已离线")));
        when(recordService.updateBatchById(any())).thenReturn(true);

        KeyValue<Integer, Integer> result = service.unloadApkToDevices(unloadParam());

        assertEquals(1, result.getKey());
        assertEquals(0, result.getValue());
    }

    @Test
    @DisplayName("MCC 卸载应用：云机缺少平台编号时计入失败，不向平台提交")
    void mccUnloadCloudWithoutDeviceCode() {
        when(mobileDeviceMapper.selectBatchIds(anyList())).thenReturn(List.of(mobileDevice(CLOUD_DEVICE_ID)));
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(CLOUD_DEVICE_ID)
                        .deviceCode(" ")
                        .chip(ArmChipEnum.CLOUD_PHONE)
                        .build()));
        when(mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(anyList(), any(), any()))
                .thenReturn(List.of(installRecordDto(CLOUD_DEVICE_ID, PHONE_CODE)));

        KeyValue<Integer, Integer> result = service.unloadApkToDevices(unloadParam());

        verifyNoInteractions(cloudPhoneAppUninstallService);
        assertEquals(1, result.getKey());
        assertEquals(0, result.getValue());
    }

    private UpdateMobileDeviceParam gpsParam() {
        return UpdateMobileDeviceParam.builder()
                .operation("GPS")
                .deviceIds(List.of(String.valueOf(CLOUD_DEVICE_ID), String.valueOf(LOCAL_DEVICE_ID)))
                .modifyDeviceInfoReq(new UpdateMobileDeviceParam.ModifyDeviceInfoReq(null, null, null,
                        114.0, 22.5, 3.0, null, null, null, null, null, null, null))
                .build();
    }

    private UnloadApkToDevicesParam unloadParam() {
        UnloadApkToDevicesParam param = new UnloadApkToDevicesParam();
        param.setDeviceIds(List.of(String.valueOf(CLOUD_DEVICE_ID)));
        param.setPackageName(PACKAGE_NAME);
        param.setAppName("示例应用");
        param.setUserId("1");
        return param;
    }

    private DeviceNodeArmInfoDTO jobDevice(Long deviceId, String deviceCode, ArmChipEnum chip, String deviceIp) {
        return DeviceNodeArmInfoDTO.builder()
                .deviceId(deviceId)
                .deviceCode(deviceCode)
                .chip(chip)
                .deviceIp(deviceIp)
                .build();
    }

    private MobileAppInstallRecordDTO installRecordDto(Long deviceId, String phoneCode) {
        MobileAppInstallRecordDTO dto = new MobileAppInstallRecordDTO();
        dto.setDeviceId(deviceId);
        dto.setDeviceIp("10.128.58.14");
        dto.setPackageName(PACKAGE_NAME);
        dto.setRecordId(100L);
        dto.setDeviceStatus("ONLINE");
        return dto;
    }

    private MobileDevice mobileDevice(Long deviceId) {
        MobileDevice device = new MobileDevice();
        device.setId(deviceId);
        device.setDeviceIp("10.128.58.14");
        device.setDeviceStatus("ONLINE");
        device.setDevicePort("5555");
        device.setNodeIp("172.25.1.213");
        return device;
    }

    private void setField(String name, Object value) throws Exception {
        Class<?> clazz = MobileDeviceServiceImpl.class;
        while (clazz != null) {
            try {
                Field field = clazz.getDeclaredField(name);
                field.setAccessible(true);
                field.set(service, value);
                return;
            } catch (NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
