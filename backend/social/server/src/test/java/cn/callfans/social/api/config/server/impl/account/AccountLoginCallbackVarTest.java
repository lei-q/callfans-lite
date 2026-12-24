package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.api.dto.account.AccountDTO;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录作业下发给 RPA 的回调地址变量。
 * <p>
 * RPA 平台无 token，登录结束后通过该地址匿名回调平台回传终态。
 * 配置为空时不下发变量，保持与引入回调之前完全一致的行为。
 */
class AccountLoginCallbackVarTest {

    private static final String CALLBACK_VAR = "callback_url";

    private static List<RunJobBody.Variable> varsFor(String baseUrl) {
        RunJobBody body = new RunJobBody();
        AccountAdminServiceImpl.addCallbackVar(body, baseUrl);
        return body.getVariables();
    }

    @Test
    @DisplayName("配置了回调基地址时下发 callback_url 变量")
    void emitsCallbackVar() {
        List<RunJobBody.Variable> vars = varsFor("https://nginx-web");

        assertEquals(1, vars.size());
        RunJobBody.Variable v = vars.get(0);
        assertEquals(CALLBACK_VAR, v.getName());
        assertEquals("https://nginx-web/social/account/login/callback", v.getValue());
        assertEquals("flow", v.getScope());
        assertEquals("string", v.getDateType());
    }

    @Test
    @DisplayName("基地址末尾带斜杠时不产生双斜杠")
    void trimsTrailingSlash() {
        assertEquals("https://nginx-web/social/account/login/callback",
                varsFor("https://nginx-web/").get(0).getValue());
    }

    @Test
    @DisplayName("基地址为空或空白时不下发变量（保持旧行为）")
    void omitsCallbackVarWhenBlank() {
        assertTrue(varsFor(null).isEmpty(), "null 不应下发变量");
        assertTrue(varsFor("").isEmpty(), "空串不应下发变量");
        assertTrue(varsFor("   ").isEmpty(), "空白串不应下发变量");
    }

    @Test
    @DisplayName("回调变量与 2FA 变量共存，互不影响")
    void coexistsWithTwoFaVar() {
        RunJobBody body = new RunJobBody();
        AccountDTO dto = new AccountDTO();
        dto.setTwiceCheck("JBSWY3DP");

        AccountAdminServiceImpl.addTwoFaVar(body, dto);
        AccountAdminServiceImpl.addCallbackVar(body, "http://admin:13200");

        List<String> names = body.getVariables().stream().map(RunJobBody.Variable::getName).toList();
        assertEquals(2, names.size());
        assertTrue(names.contains("two_fa_secret"));
        assertTrue(names.contains(CALLBACK_VAR));
    }

    @Test
    @DisplayName("callback_url 拼接结果可被解析为绝对地址")
    void buildsAbsoluteUrl() {
        String url = varsFor("http://172.25.1.213:13200").get(0).getValue();

        assertTrue(url.startsWith("http://172.25.1.213:13200/"), "实际：" + url);
        assertTrue(url.endsWith("/social/account/login/callback"), "实际：" + url);
    }
}
