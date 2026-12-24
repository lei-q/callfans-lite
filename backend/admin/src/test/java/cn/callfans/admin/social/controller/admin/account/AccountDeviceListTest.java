package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.social.api.config.api.dto.account.AccountDeviceQueryDTO;
import cn.callfans.social.api.config.api.service.account.AccountAdminService;
import cn.callfans.social.api.config.api.vo.account.AccountDeviceAccountVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code POST /social/account/device/list} 控制器层入参校验与转交。
 */
class AccountDeviceListTest {

    private AccountController controller;
    private AccountAdminService accountAdminService;

    @BeforeEach
    void setUp() throws Exception {
        controller = new AccountController();
        accountAdminService = mock(AccountAdminService.class);
        Field field = AccountController.class.getDeclaredField("accountAdminService");
        field.setAccessible(true);
        field.set(controller, accountAdminService);
    }

    private static AccountDeviceQueryDTO dto(List<String> deviceIds, String appId) {
        AccountDeviceQueryDTO d = new AccountDeviceQueryDTO();
        d.setDeviceIds(deviceIds);
        d.setAppId(appId);
        return d;
    }

    @Test
    @DisplayName("body 为 null 报参数错误，不调服务")
    void rejectsNullBody() {
        AjaxResult<List<AccountDeviceAccountVO>> result = controller.accountListByDevice(null);

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).accountListByDevice(any());
    }

    @Test
    @DisplayName("deviceIds 为空报参数错误")
    void rejectsEmptyDeviceIds() {
        AjaxResult<List<AccountDeviceAccountVO>> result =
                controller.accountListByDevice(dto(Collections.emptyList(), "12"));

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).accountListByDevice(any());
    }

    @Test
    @DisplayName("deviceIds 超过 200 个报参数错误")
    void rejectsTooManyDeviceIds() {
        List<String> deviceIds = new ArrayList<>();
        for (int i = 0; i < 201; i++) {
            deviceIds.add("d" + i);
        }

        AjaxResult<List<AccountDeviceAccountVO>> result =
                controller.accountListByDevice(dto(deviceIds, "12"));

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).accountListByDevice(any());
    }

    @Test
    @DisplayName("appId 为空报参数错误")
    void rejectsBlankAppId() {
        AjaxResult<List<AccountDeviceAccountVO>> result =
                controller.accountListByDevice(dto(List.of("1001"), "  "));

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).accountListByDevice(any());
    }

    @Test
    @DisplayName("appId 非数字报参数错误")
    void rejectsNonNumericAppId() {
        AjaxResult<List<AccountDeviceAccountVO>> result =
                controller.accountListByDevice(dto(List.of("1001"), "abc"));

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).accountListByDevice(any());
    }

    @Test
    @DisplayName("合法请求转交服务层并返回结果")
    void delegatesToService() {
        List<AccountDeviceAccountVO> expected = List.of(new AccountDeviceAccountVO());
        when(accountAdminService.accountListByDevice(any())).thenReturn(expected);

        AccountDeviceQueryDTO req = dto(List.of("1001"), "12");
        AjaxResult<List<AccountDeviceAccountVO>> result = controller.accountListByDevice(req);

        assertNotEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        assertSame(expected, result.getData());
        verify(accountAdminService).accountListByDevice(req);
    }
}
