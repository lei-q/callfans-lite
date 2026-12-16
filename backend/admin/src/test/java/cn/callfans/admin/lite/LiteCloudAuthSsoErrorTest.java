package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 平台（Keycloak）授权页返回错误页时的识别：企业账号登录不了，最常见的原因是平台把 Lite 的企业客户端禁用了，
 * 这时要把「客户端已禁用」翻成人话，而不是笼统的「平台登录页暂时无法使用」。
 */
class LiteCloudAuthSsoErrorTest {
    private static final LiteCloudAuthController.R BIZ =
            new LiteCloudAuthController.R("business", "https://sso.example/realms/business", "callfans-lite-business", "https://console.example/api/v1");
    private static final String REDIRECT = "http://127.0.0.1:13200/auth/cloud/callback";

    @Test
    void disabledClientSaysWhoToAsk() {
        String page = "<html><body><div id=\"kc-page-title\">很抱歉...</div><div id=\"kc-error-message\">客户端已禁用。</div></body></html>";
        String msg = LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, page);
        assertNotNull(msg);
        assertTrue(msg.contains("callfans-lite-business"), msg);
        assertTrue(msg.contains("已被禁用"), msg);
        assertTrue(msg.contains("平台管理员"), msg);
    }

    @Test
    void englishErrorPagesAreRecognized() {
        assertTrue(LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, "<p>Client is disabled</p>").contains("已被禁用"));
        assertTrue(LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, "<p>Client not found</p>").contains("没有配置客户端"));
    }

    @Test
    void unknownClient() {
        String msg = LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, "<div>很抱歉... 客户端未找到。</div>");
        assertNotNull(msg);
        assertTrue(msg.contains("没有配置客户端"), msg);
        assertTrue(msg.contains("callfans-lite-business"), msg);
    }

    @Test
    void redirectUriNotRegistered() {
        String msg = LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, "<div>无效的参数：redirect_uri</div>");
        assertNotNull(msg);
        assertTrue(msg.contains(REDIRECT), msg);
    }

    @Test
    void normalLoginFormIsNotAnError() {
        String form = "<html><body><form id=\"kc-form-login\" action=\"https://sso.example/login-actions/authenticate\">"
                + "<input name=\"username\"><input name=\"password\" type=\"password\"></form></body></html>";
        assertNull(LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, form));
        assertNull(LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, ""));
        assertNull(LiteCloudAuthController.ssoErrorText(BIZ, REDIRECT, null));
    }
}
