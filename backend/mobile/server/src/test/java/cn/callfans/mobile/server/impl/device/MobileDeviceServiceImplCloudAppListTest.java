package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.app.IApkUploadRecordService;
import cn.callfans.mobile.api.service.app.IOftenAppService;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import cn.callfans.mobile.server.impl.device.cloud.CloudAdbTunnelManager;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneScriptService;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 「只建通道」模式下云机已安装应用查询的单元测试。
 * <p>
 * 只建通道模式下应用不对云机执行任何 adb 指令，查已安装应用改走云平台的脚本接口
 * （{@code pm list packages -e -3}），不占用云机唯一的 ADB 传输。
 *
 * @author everyBody
 */
class MobileDeviceServiceImplCloudAppListTest {

    private static final Long DEVICE_ID = 2117450746042548225L;

    private static final String PHONE_CODE = "P6B2YQ5QSQLC";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private CloudAdbTunnelManager cloudAdbTunnelManager;

    private CloudPhoneScriptService cloudPhoneScriptService;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        cloudAdbTunnelManager = mock(CloudAdbTunnelManager.class);
        cloudPhoneScriptService = mock(CloudPhoneScriptService.class);

        setField("baseMapper", mobileDeviceMapper);
        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("cloudAdbTunnelManager", cloudAdbTunnelManager);
        setField("cloudPhoneScriptService", cloudPhoneScriptService);
        setField("oftenAppService", mock(IOftenAppService.class));
        setField("apkUploadRecordService", mock(IApkUploadRecordService.class));

        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        ValueOperations<String, Object> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.multiGet(anyList())).thenReturn(null);
        setField("redisTemplate", redisTemplate);
    }

    @Test
    @DisplayName("只建通道模式下查云机已安装应用走平台脚本，不连云机的 adb")
    void cloudPhoneUsesPlatformScript() {
        prepareCloudPhone();
        when(cloudAdbTunnelManager.isChannelOnly()).thenReturn(true);
        when(cloudPhoneScriptService.execute(eq(List.of(String.valueOf(DEVICE_ID))), any(), any()))
                .thenReturn(List.of(CloudScriptResultVO.builder()
                        .deviceId(String.valueOf(DEVICE_ID))
                        .phoneCode(PHONE_CODE)
                        .success(Boolean.TRUE)
                        .exitCode(0)
                        .output("package:com.example.demo\npackage:com.example.other\n")
                        .build()));

        Page<PageInstallRecordDTO> page = new Page<>(1, 10);
        Page<PageInstallRecordDTO> result = service.pageRealtimeInstalledApps(page, request());

        assertEquals(2L, result.getTotal());
        assertEquals(2, result.getRecords().size());
        assertEquals("com.example.demo", result.getRecords().get(0).getPackageName());
        assertEquals("com.example.other", result.getRecords().get(1).getPackageName());
    }

    @Test
    @DisplayName("只建通道模式下云机脚本执行失败时给出可读提示")
    void cloudPhoneScriptFailureIsReported() {
        prepareCloudPhone();
        when(cloudAdbTunnelManager.isChannelOnly()).thenReturn(true);
        when(cloudPhoneScriptService.execute(eq(List.of(String.valueOf(DEVICE_ID))), any(), any()))
                .thenReturn(List.of(CloudScriptResultVO.builder()
                        .deviceId(String.valueOf(DEVICE_ID))
                        .phoneCode(PHONE_CODE)
                        .success(Boolean.FALSE)
                        .remark("脚本执行失败，退出码 127")
                        .build()));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.pageRealtimeInstalledApps(new Page<>(1, 10), request()));
        assertTrue(error.getMessage().contains(PHONE_CODE), error.getMessage());
        assertTrue(error.getMessage().contains("退出码 127"), error.getMessage());
    }

    private void prepareCloudPhone() {
        MobileDevice device = MobileDevice.builder()
                .id(DEVICE_ID)
                .deviceCode(PHONE_CODE)
                .deviceIp("10.128.58.14")
                .build();
        when(mobileDeviceMapper.selectById(any())).thenReturn(device);
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(DEVICE_ID)
                        .deviceCode(PHONE_CODE)
                        .chip(ArmChipEnum.CLOUD_PHONE)
                        .build()));
    }

    private static PageInstallRecordParam request() {
        PageInstallRecordParam param = new PageInstallRecordParam();
        param.setDeviceIds(List.of(String.valueOf(DEVICE_ID)));
        return param;
    }

    private void setField(String name, Object value) throws Exception {
        Class<?> type = MobileDeviceServiceImpl.class;
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(service, value);
                return;
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
