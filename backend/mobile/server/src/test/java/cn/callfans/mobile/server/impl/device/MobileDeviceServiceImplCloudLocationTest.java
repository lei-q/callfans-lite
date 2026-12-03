package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.api.service.device.dto.MobileRunStatusDTO;
import cn.callfans.mobile.api.service.device.enums.MobileFunctionEnum;
import cn.callfans.mobile.api.service.device.param.FunctionMobileParam;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneEnvironmentService;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.GpsClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.rlt.GpsRlt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * 云机设置位置走云平台环境设置接口的单元测试。
 * <p>
 * 云机跑在云平台容器里，设备表里的 {@code device_ip} 是平台内网地址，
 * 本地 GPS 注入接口（{@code http://deviceIp:8080/api}）连不上；
 * {@code LOCATION} 操作必须把云机筛出来交给平台，本地设备仍走 GPS 注入。
 *
 * @author everyBody
 */
class MobileDeviceServiceImplCloudLocationTest {

    private static final long DEVICE_ID = 2117450746042548225L;

    private static final String PHONE_CODE = "P6B2YQ5QSQLC";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private GpsClient gpsClient;

    private CloudPhoneEnvironmentService cloudPhoneEnvironmentService;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        gpsClient = mock(GpsClient.class);
        cloudPhoneEnvironmentService = mock(CloudPhoneEnvironmentService.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("gpsClient", gpsClient);
        setField("cloudPhoneEnvironmentService", cloudPhoneEnvironmentService);
    }

    @Test
    @DisplayName("云机设置位置：交给云平台，不再走本地 GPS 注入")
    void cloudPhoneUsesPlatformLocation() throws Exception {
        when(mobileDeviceMapper.selectMobileRunStatusByIds(anyList())).thenReturn(List.of());
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                cloudDevice(DEVICE_ID, PHONE_CODE, ArmChipEnum.CLOUD_PHONE)));
        when(cloudPhoneEnvironmentService.setLocation(anyList(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                                .phoneCode(PHONE_CODE).taskId("1").status(1).build()))
                        .build());

        service.mobileFunction(locationParam());

        verify(cloudPhoneEnvironmentService).setLocation(eq(List.of(PHONE_CODE)), eq(22.5), eq(114.0), eq(3.0));
        verifyNoInteractions(gpsClient);
    }

    @Test
    @DisplayName("本地设备设置位置：仍走 GPS 注入，不调云平台")
    void localDeviceUsesGpsClient() throws Exception {
        MobileRunStatusDTO localDevice = new MobileRunStatusDTO();
        localDevice.setId(100L);
        localDevice.setDeviceIp("192.168.1.10");
        when(mobileDeviceMapper.selectMobileRunStatusByIds(anyList())).thenReturn(List.of(localDevice));
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                cloudDevice(100L, "local", ArmChipEnum.ARM_3588)));
        GpsRlt gpsRlt = new GpsRlt();
        gpsRlt.setCode(0);
        gpsRlt.setResult("ok");
        when(gpsClient.setGps(any(), any())).thenReturn(gpsRlt);

        service.mobileFunction(locationParam());

        verify(gpsClient).setGps(eq("192.168.1.10"), any());
        verify(cloudPhoneEnvironmentService, never()).setLocation(anyList(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    @DisplayName("平台拒绝时把原因抛给前端，避免误以为设置成功")
    void cloudPhoneRejected() throws Exception {
        when(mobileDeviceMapper.selectMobileRunStatusByIds(anyList())).thenReturn(List.of());
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                cloudDevice(DEVICE_ID, PHONE_CODE, ArmChipEnum.CLOUD_PHONE)));
        when(cloudPhoneEnvironmentService.setLocation(anyList(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                                .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行").build()))
                        .build());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.mobileFunction(locationParam()));

        assertTrue(exception.getMessage().contains(PHONE_CODE));
        assertTrue(exception.getMessage().contains("云机未运行"));
    }

    @Test
    @DisplayName("云机缺少平台编号时直接报错，避免向平台提交空编号")
    void cloudPhoneWithoutDeviceCode() throws Exception {
        when(mobileDeviceMapper.selectMobileRunStatusByIds(anyList())).thenReturn(List.of());
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                cloudDevice(DEVICE_ID, " ", ArmChipEnum.CLOUD_PHONE)));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.mobileFunction(locationParam()));

        assertTrue(exception.getMessage().contains("平台编号"));
        verify(cloudPhoneEnvironmentService, never()).setLocation(anyList(), anyDouble(), anyDouble(), anyDouble());
    }

    private FunctionMobileParam locationParam() {
        return FunctionMobileParam.builder()
                .operation(MobileFunctionEnum.LOCATION)
                .deviceIds(List.of(String.valueOf(DEVICE_ID)))
                .locationReqVo(FunctionMobileParam.LocationReqVo.builder()
                        .emu_location_lat(22.5)
                        .emu_location_lon(114.0)
                        .emu_location_alt(3.0)
                        .build())
                .build();
    }

    private CloudDeviceInfoDTO cloudDevice(Long deviceId, String phoneCode, ArmChipEnum chip) {
        return CloudDeviceInfoDTO.builder()
                .deviceId(deviceId)
                .deviceCode(phoneCode)
                .chip(chip)
                .build();
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }
}
