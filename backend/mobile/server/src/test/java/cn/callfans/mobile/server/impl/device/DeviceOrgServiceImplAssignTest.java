package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.UpdateDeviceOrgParam;
import cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * T-013：设备分配写侧收口。
 * <ul>
 *   <li>「用户分配容器」自分配校验覆盖 userIds 入参（原实现只比单个 userId，可绕过）；</li>
 *   <li>「容器分配给用户」userIds 为 null 不再 NPE。</li>
 * </ul>
 */
class DeviceOrgServiceImplAssignTest {

    private DeviceOrgServiceImpl service;
    private DeviceOrgMapper deviceOrgMapper;

    @BeforeEach
    void setUp() {
        service = new DeviceOrgServiceImpl();
        deviceOrgMapper = mock(DeviceOrgMapper.class);
        ReflectionTestUtils.setField(service, "deviceOrgMapper", deviceOrgMapper);
        ReflectionTestUtils.setField(service, "deviceService", mock(IMobileDeviceService.class));
    }

    @Test
    @DisplayName("用户分配容器：userIds 里含当前用户 → 抛「不能给自己分配」")
    void selfAssignViaUserIdsRejected() {
        UpdateDeviceOrgParam param = new UpdateDeviceOrgParam();
        param.setBindDirection(false);
        param.setUserIds(List.of("1", "2"));
        param.setDeviceIds(List.of("101"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getUserId).thenReturn(2L);
            assertThrows(BusinessException.class, () -> service.updateDeviceOrg(param),
                    "userIds 含当前用户 2 时必须拒绝，不能只比单值 userId");
        }
    }

    @Test
    @DisplayName("容器分配给用户：userIds 为 null 时按空集合处理，不 NPE")
    void nullUserIdsNoNpe() {
        UpdateDeviceOrgParam param = new UpdateDeviceOrgParam();
        param.setBindDirection(true);
        param.setUserIds(null);
        param.setDelIds(null);
        param.setDeviceIds(List.of("201"));
        when(deviceOrgMapper.selectList(any())).thenReturn(List.of(new DeviceOrg()));

        assertDoesNotThrow(() -> service.updateDeviceOrg(param));
    }
}
