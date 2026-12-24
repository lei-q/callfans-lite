package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.commons.enums.LoginStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * RPA 登录回调的状态归一与字段兜底。
 * <p>
 * 这三段是纯函数，决定了回调落库时的登录态、时间与失败原因。
 */
class AccountLoginCallbackStatusTest {

    private static LoginStatusEnum resolve(String state) {
        return AccountAdminServiceImpl.resolveCallbackStatus(state);
    }

    @Test
    @DisplayName("Successful 归一为 LOGINED，大小写不敏感")
    void resolvesSuccessful() {
        assertEquals(LoginStatusEnum.LOGINED, resolve("Successful"));
        assertEquals(LoginStatusEnum.LOGINED, resolve("successful"));
        assertEquals(LoginStatusEnum.LOGINED, resolve("  SUCCESSFUL  "));
    }

    @Test
    @DisplayName("Failed / Canceled / Timeout 归一为 LOGIN_FAILE")
    void resolvesFailureStates() {
        assertEquals(LoginStatusEnum.LOGIN_FAILE, resolve("Failed"));
        assertEquals(LoginStatusEnum.LOGIN_FAILE, resolve("Canceled"));
        assertEquals(LoginStatusEnum.LOGIN_FAILE, resolve("Timeout"));
        assertEquals(LoginStatusEnum.LOGIN_FAILE, resolve("timeout"));
    }

    @Test
    @DisplayName("中间态与未知状态返回 null，调用方保持原登录态")
    void resolvesUnknownAsNull() {
        assertNull(resolve(null));
        assertNull(resolve(""));
        assertNull(resolve("   "));
        assertNull(resolve("Running"));
        assertNull(resolve("Waiting"));
        assertNull(resolve("Bogus"));
    }

    @Test
    @DisplayName("毫秒 endTime 归一到秒，秒级原样返回，null 保持 null")
    void normalizesEndTime() {
        assertEquals(1700000000L, AccountAdminServiceImpl.normalizeEndTime(1700000000000L));
        assertEquals(1700000000L, AccountAdminServiceImpl.normalizeEndTime(1700000000L));
        assertNull(AccountAdminServiceImpl.normalizeEndTime(null));
    }

    @Test
    @DisplayName("失败原因为空时使用与轮询链路一致的默认文案")
    void failReasonFallsBackToDefault() {
        assertEquals("RPA登录脚本执行失败", AccountAdminServiceImpl.resolveFailReason(null));
        assertEquals("RPA登录脚本执行失败", AccountAdminServiceImpl.resolveFailReason("  "));
        assertEquals("账号被风控", AccountAdminServiceImpl.resolveFailReason("  账号被风控  "));
    }

    @Test
    @DisplayName("失败原因超过 100 字符时截断到 social_account.failed_reason 列宽")
    void truncatesFailReason() {
        String actual = AccountAdminServiceImpl.resolveFailReason("x".repeat(200));

        assertEquals(100, actual.length());
    }

    @Test
    @DisplayName("默认文案本身不超过列宽，不会被截断")
    void defaultReasonFitsColumn() {
        assertEquals("RPA登录脚本执行失败",
                AccountAdminServiceImpl.resolveFailReason(null));
    }
}
