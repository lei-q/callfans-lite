package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.social.api.config.api.dto.account.LoginStatusCallbackDTO;
import cn.callfans.social.api.config.api.service.account.AccountAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@code POST /social/account/login/callback} 控制器层：入参校验与转交服务层。
 * <p>
 * RPA 平台无 token，匿名回调；落库的幂等语义由服务层条件更新保证，
 * 纯状态归一逻辑见 {@code social/server} 模块的 {@code AccountLoginCallbackStatusTest}。
 */
class AccountLoginCallbackTest {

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

    private static LoginStatusCallbackDTO dto(String jobId, String state) {
        LoginStatusCallbackDTO d = new LoginStatusCallbackDTO();
        d.setRpaJobId(jobId);
        d.setState(state);
        return d;
    }

    @Test
    @DisplayName("请求体为 null 时返回参数错误，不调用服务层")
    void rejectsNullBody() {
        AjaxResult<Void> result = controller.loginStatusCallback(null);

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).loginStatusCallback(any());
    }

    @Test
    @DisplayName("rpaJobId 为空白时返回参数错误，不调用服务层")
    void rejectsBlankJobId() {
        AjaxResult<Void> result = controller.loginStatusCallback(dto("   ", "Successful"));

        assertEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService, never()).loginStatusCallback(any());
    }

    @Test
    @DisplayName("合法回调转交服务层并返回成功")
    void delegatesToService() {
        LoginStatusCallbackDTO req = dto("job-1", "Successful");

        AjaxResult<Void> result = controller.loginStatusCallback(req);

        assertNotEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
        verify(accountAdminService).loginStatusCallback(req);
    }

    @Test
    @DisplayName("jobId 不存在（服务层静默跳过）时仍返回成功，不向无 token 调用方泄露内部状态")
    void returnsSuccessWhenJobUnknown() {
        LoginStatusCallbackDTO req = dto("no-such-job", "Failed");

        AjaxResult<Void> result = controller.loginStatusCallback(req);

        assertNotEquals(BusinessCode.PARAM_MESSAGE_ERROR.getValue(), result.getCode());
    }
}
