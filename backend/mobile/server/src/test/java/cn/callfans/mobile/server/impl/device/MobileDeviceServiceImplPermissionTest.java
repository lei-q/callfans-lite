package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.mobile.api.service.device.param.SelectMobileListPageParam;
import cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T-013：{@code selectMobilePage} 设备可见性收口。
 * <ul>
 *   <li>普通用户不再因 condition="admin"/"a"/"管" 被当作管理员放开全量；</li>
 *   <li>admin（userId=1）仍 isShowAll=true 看全量；</li>
 *   <li>无登录上下文返回空页，不再 setIsShowAll(true)。</li>
 * </ul>
 */
class MobileDeviceServiceImplPermissionTest {

    private MobileDeviceServiceImpl service;
    private MobileDeviceMapper mobileDeviceMapper;
    private DeviceOrgMapper deviceOrgMapper;

    @BeforeEach
    void setUp() {
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        deviceOrgMapper = mock(DeviceOrgMapper.class);
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "deviceOrgMapper", deviceOrgMapper);
        when(mobileDeviceMapper.page(any(), any(SelectMobileListPageParam.class)))
                .thenAnswer(inv -> new Page<>(1, 10, 0));
    }

    private static LoginUser user(long userId) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        return u;
    }

    @Test
    @DisplayName("普通用户传 condition=admin / a / 管：不再被当管理员，isShowAll=false 且按 userId 过滤，搜索词保留")
    void conditionPrefixNoLongerEscalates() {
        for (String keyword : new String[]{"admin", "a", "管", "管理员"}) {
            SelectMobileListPageParam req = new SelectMobileListPageParam();
            req.setCondition(keyword);

            try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
                mocked.when(SecurityUtils::getLoginUser).thenReturn(user(2L));
                service.selectMobilePage(new Page<>(1, 10), req);
            }

            assertFalse(req.getIsShowAll(), "普通用户 isShowAll 应为 false, condition=" + keyword);
            assertEquals("2", req.getUserId(), "普通用户必须带 userId 过滤");
            assertEquals(keyword, req.getCondition(), "搜索词不该被旁路清空");
        }
    }

    @Test
    @DisplayName("admin（userId=1）：isShowAll=true，不设 userId")
    void adminSeesAll() {
        SelectMobileListPageParam req = new SelectMobileListPageParam();
        req.setCondition("a");

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getLoginUser).thenReturn(user(1L));
            service.selectMobilePage(new Page<>(1, 10), req);
        }

        assertTrue(req.getIsShowAll(), "admin 应为全量");
        assertNull(req.getUserId(), "admin 不按 userId 过滤");
        assertEquals("a", req.getCondition());
    }

    @Test
    @DisplayName("无登录上下文：返回空页（total=0），不再放开全量")
    void nullLoginGetsEmptyPage() {
        SelectMobileListPageParam req = new SelectMobileListPageParam();
        req.setCondition("admin");

        Page<PageMobileDeviceDTO> result;
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getLoginUser).thenReturn(null);
            result = service.selectMobilePage(new Page<>(1, 10), req);
        }

        assertEquals(0L, result.getTotal());
        assertTrue(result.getRecords().isEmpty());
        verify(mobileDeviceMapper, never()).page(any(), any());
        assertFalse(req.getIsShowAll(), "不得回退成 isShowAll=true");
    }
}
