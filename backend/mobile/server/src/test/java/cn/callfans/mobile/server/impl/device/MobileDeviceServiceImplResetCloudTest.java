package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机（CLOUD_PHONE）重置走云平台开放接口的单元测试。
 * <p>
 * 云机跑在云平台容器里，本地那套 SSH 登节点重置对云机不适用：
 * {@link MobileDeviceServiceImpl#resetMobileDeviceByIds} 必须把 CLOUD_PHONE 分派到
 * {@link CloudPhoneOperationService#reset}，并按平台受理结果判断成功失败。
 */
class MobileDeviceServiceImplResetCloudTest {

    private static final Long DEVICE_ID = 2117450746042548225L;
    private static final Long ARM_ID = 1L;
    private static final String PHONE_CODE = "P6B2YQ5QSQLC";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private ArmServerMapper armServerMapper;

    private CloudPhoneOperationService cloudPhoneOperationService;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        armServerMapper = mock(ArmServerMapper.class);
        cloudPhoneOperationService = mock(CloudPhoneOperationService.class);

        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), MobileDevice.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("armServerMapper", armServerMapper);
        setField("recordService", mock(IAppInstallRecordService.class));
        setField("cloudPhoneOperationService", cloudPhoneOperationService);

        // this.list(wrapper) 会落到 ServiceImpl.baseMapper
        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class.getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.selectList(any())).thenReturn(List.of(cloudDevice(PHONE_CODE)));

        ArmServer armServer = new ArmServer();
        armServer.setId(ARM_ID);
        armServer.setChipCode(ArmChipEnum.CLOUD_PHONE);
        when(armServerMapper.selectById(ARM_ID)).thenReturn(armServer);
    }

    @Test
    @DisplayName("云机重置：按 device_code 调平台 reset 接口，全部受理返回 true")
    void cloudPhoneResetAccepted() {
        when(cloudPhoneOperationService.reset(anyList())).thenReturn(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("22887868137472").status(1).build()))
                .build());

        Boolean result = service.resetMobileDeviceByIds(List.of(DEVICE_ID.toString()));

        verify(cloudPhoneOperationService).reset(List.of(PHONE_CODE));
        assertEquals(Boolean.TRUE, result);
    }

    @Test
    @DisplayName("云机重置：平台拒绝时抛业务异常，带上平台给的拒绝原因")
    void cloudPhoneResetRejected() {
        when(cloudPhoneOperationService.reset(anyList())).thenReturn(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行").build()))
                .build());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.resetMobileDeviceByIds(List.of(DEVICE_ID.toString())));

        assertTrue(ex.getMessage().contains(PHONE_CODE));
        assertTrue(ex.getMessage().contains("云机未运行"));
    }

    @Test
    @DisplayName("云机缺少 device_code：不向平台下单，直接抛异常说明原因")
    void cloudPhoneWithoutCode() {
        when(mobileDeviceMapper.selectList(any())).thenReturn(List.of(cloudDevice("  ")));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.resetMobileDeviceByIds(List.of(DEVICE_ID.toString())));

        verify(cloudPhoneOperationService, never()).reset(anyList());
        assertTrue(ex.getMessage().contains("云机编号"));
    }

    @Test
    @DisplayName("平台调用异常：异常原样透出，调用方可看到真实原因")
    void cloudPhonePlatformError() {
        when(cloudPhoneOperationService.reset(anyList()))
                .thenThrow(new BusinessException("云机未运行或已离线，请先启动云机"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.resetMobileDeviceByIds(List.of(DEVICE_ID.toString())));

        assertEquals("云机未运行或已离线，请先启动云机", ex.getMessage());
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private MobileDevice cloudDevice(String deviceCode) {
        MobileDevice device = new MobileDevice();
        device.setId(DEVICE_ID);
        device.setArmId(ARM_ID);
        device.setDeviceCode(deviceCode);
        return device;
    }
}
