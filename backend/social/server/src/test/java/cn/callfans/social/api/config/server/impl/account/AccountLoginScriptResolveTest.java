package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.AppTypeEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * T-012：批量登录只认应用「登录」业务场景的脚本，不回退 AppTypeEnum。
 */
class AccountLoginScriptResolveTest {

    private static DynamicForm loginForm(String scriptId) {
        DynamicForm form = new DynamicForm();
        form.setProgramName("登录");
        form.setScriptId(scriptId);
        return form;
    }

    @Test
    @DisplayName("有「登录」业务场景功能 → 返回它的 script_id")
    void resolvesFromLoginForm() {
        assertEquals("login-form-script", AccountAdminServiceImpl.resolveLoginScriptId(loginForm("login-form-script")));
    }

    @Test
    @DisplayName("未配置「登录」功能 → 返回 null，不再回退 AppTypeEnum 旧枚举脚本")
    void noFallbackToAppType() {
        // 方法已不接收 AppTypeEnum；未配置登录功能时恒返回 null（调用方落到「未配置登录脚本」失败分支）
        assertNull(AccountAdminServiceImpl.resolveLoginScriptId(null));
    }

    @Test
    @DisplayName("登录功能 script_id 空白 → 返回 null")
    void blankScriptReturnsNull() {
        assertNull(AccountAdminServiceImpl.resolveLoginScriptId(loginForm("   ")));
        assertNull(AccountAdminServiceImpl.resolveLoginScriptId(loginForm(null)));
    }

    @Test
    @DisplayName("应用名大小写不一致（Twitter / YouTube）仍能匹配枚举，用于凭据字段选择")
    void appTypeConversionIsCaseInsensitive() {
        assertEquals(AppTypeEnum.TWITTER, AccountAdminServiceImpl.convertAppType("Twitter"));
        assertEquals(AppTypeEnum.YOUTUBE, AccountAdminServiceImpl.convertAppType(" YouTube "));
        assertEquals(AppTypeEnum.FACEBOOK, AccountAdminServiceImpl.convertAppType("facebook"));
        assertEquals(AppTypeEnum.NOT_SUPPORTED, AccountAdminServiceImpl.convertAppType("Threads"));
        assertEquals(AppTypeEnum.NOT_SUPPORTED, AccountAdminServiceImpl.convertAppType(null));
    }
}
