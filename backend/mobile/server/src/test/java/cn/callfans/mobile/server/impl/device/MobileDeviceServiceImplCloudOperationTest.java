package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.mobile.api.service.device.param.UpdateMobileDeviceParam;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneOperationService;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机（CLOUD_PHONE）开关机/重启走云平台开放接口的单元测试。
 * <p>
 * 云机不跑在本地节点上，{@code ArmFactory} 没有 CLOUD_PHONE 分支，
 * 所以开关机/重启必须绕开本地 ARM 流程，直接调云平台的批量任务接口。
 *
 * @author everyBody
 */
class MobileDeviceServiceImplCloudOperationTest {

    private static final Long DEVICE_ID = 2117450746042548225L;

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private RedisUtil redisUtil;

    private CloudPhoneOperationService cloudPhoneOperationService;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        redisUtil = mock(RedisUtil.class);
        cloudPhoneOperationService = mock(CloudPhoneOperationService.class);

        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), MobileDevice.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("redisUtil", redisUtil);
        setField("cloudPhoneOperationService", cloudPhoneOperationService);

        // this.update(wrapper) 会落到 ServiceImpl.baseMapper
        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class.getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.update(any(), any())).thenReturn(1);

        // 加锁时 Redis 里没有锁
        when(redisUtil.hasKey(anyString())).thenReturn(false);
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private DeviceNodeArmInfoDTO cloudDevice(Long deviceId, String phoneCode) {
        DeviceNodeArmInfoDTO dto = new DeviceNodeArmInfoDTO();
        dto.setDeviceId(deviceId);
        dto.setDeviceCode(phoneCode);
        dto.setDeviceIp("10.128.58.14");
        dto.setNodeIp("11.67.15.28");
        dto.setChip(ArmChipEnum.CLOUD_PHONE);
        dto.setDeviceStatus(DeviceStateEnum.ONLINE);
        dto.setConIdx(3);
        return dto;
    }

    private MobilePantJobResult<List<String>, List<String>, String> run(String operation) {
        UpdateMobileDeviceParam param = UpdateMobileDeviceParam.builder()
                .deviceIds(List.of(DEVICE_ID.toString()))
                .operation(operation)
                .build();
        return service.updateMobileDeviceByIds(param);
    }

    @Test
    @DisplayName("云机关机：走云平台 stop 接口，受理的设备计入成功并置为离线")
    void shutdownCloudPhone() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList()))
                .thenReturn(List.of(cloudDevice(DEVICE_ID, "P6B2YQ5QSQLC")));
        when(cloudPhoneOperationService.execute(eq(MobileOperationEnum.SHUTDOWN), anyList()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                                .phoneCode("P6B2YQ5QSQLC").taskId("22887868137472").status(1).build()))
                        .build());

        MobilePantJobResult<List<String>, List<String>, String> result = run("SHUTDOWN");

        verify(cloudPhoneOperationService).execute(eq(MobileOperationEnum.SHUTDOWN), eq(List.of("P6B2YQ5QSQLC")));
        assertEquals(List.of(DEVICE_ID.toString()), result.getSuccessIds());
        assertTrue(result.getFailIds().isEmpty());
        // 落库状态：关机 → 离线
        verify(mobileDeviceMapper).update(any(), any());
    }

    @Test
    @DisplayName("云机开机：走云平台 start 接口")
    void powerOnCloudPhone() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList()))
                .thenReturn(List.of(cloudDevice(DEVICE_ID, "P6B2YQ5QSQLC")));
        when(cloudPhoneOperationService.execute(eq(MobileOperationEnum.POWER_ON), anyList()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                                .phoneCode("P6B2YQ5QSQLC").taskId("1").status(1).build()))
                        .build());

        MobilePantJobResult<List<String>, List<String>, String> result = run("POWER_ON");

        verify(cloudPhoneOperationService).execute(eq(MobileOperationEnum.POWER_ON), eq(List.of("P6B2YQ5QSQLC")));
        assertEquals(List.of(DEVICE_ID.toString()), result.getSuccessIds());
    }

    @Test
    @DisplayName("云机重启：走云平台 restart 接口")
    void restartCloudPhone() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList()))
                .thenReturn(List.of(cloudDevice(DEVICE_ID, "P6B2YQ5QSQLC")));
        when(cloudPhoneOperationService.execute(eq(MobileOperationEnum.RESTART), anyList()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                                .phoneCode("P6B2YQ5QSQLC").taskId("1").status(1).build()))
                        .build());

        MobilePantJobResult<List<String>, List<String>, String> result = run("RESTART");

        verify(cloudPhoneOperationService).execute(eq(MobileOperationEnum.RESTART), eq(List.of("P6B2YQ5QSQLC")));
        assertEquals(List.of(DEVICE_ID.toString()), result.getSuccessIds());
    }

    @Test
    @DisplayName("平台拒绝的云机计入失败，并带回平台的拒绝原因")
    void rejectedCloudPhone() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList()))
                .thenReturn(List.of(cloudDevice(DEVICE_ID, "P6B2YQ5QSQLC")));
        when(cloudPhoneOperationService.execute(eq(MobileOperationEnum.SHUTDOWN), anyList()))
                .thenReturn(CloudPhoneTaskData.builder()
                        .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                                .phoneCode("P6B2YQ5QSQLC").reasonCode(409604001).reasonMessage("云机未运行").build()))
                        .build());

        MobilePantJobResult<List<String>, List<String>, String> result = run("SHUTDOWN");

        assertTrue(result.getSuccessIds().isEmpty());
        assertEquals(List.of(DEVICE_ID.toString()), result.getFailIds());
        assertEquals("云机未运行", result.getEx());
    }

    @Test
    @DisplayName("缺少云机编号时不向平台下单，直接失败")
    void cloudPhoneWithoutCode() {
        when(mobileDeviceMapper.selectMobileDevicesJob(any(), anyList()))
                .thenReturn(List.of(cloudDevice(DEVICE_ID, null)));

        MobilePantJobResult<List<String>, List<String>, String> result = run("SHUTDOWN");

        verify(cloudPhoneOperationService, org.mockito.Mockito.never()).execute(any(), anyList());
        assertEquals(List.of(DEVICE_ID.toString()), result.getFailIds());
        assertTrue(result.getEx().contains("编号"));
    }
}
