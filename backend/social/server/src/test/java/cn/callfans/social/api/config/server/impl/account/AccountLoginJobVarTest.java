package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.api.dto.account.AccountDTO;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录作业下发给 RPA 的 2FA 变量：变量名必须是 RPA 侧约定的 {@code two_fa_secret}。
 * <p>
 * 历史变量名是 {@code twofa}，与 RPA 读取的 {@code two_fa_secret} 对不上，RPA 取到空值，
 * 需要二次验证的账号登录一律失败，且失败原因只显示通用「RPA登录脚本执行失败」。
 */
class AccountLoginJobVarTest {

    private static final String RPA_2FA_VAR = "two_fa_secret";

    private static List<RunJobBody.Variable> varsFor(String twiceCheck) {
        RunJobBody body = new RunJobBody();
        AccountDTO dto = new AccountDTO();
        dto.setTwiceCheck(twiceCheck);
        AccountAdminServiceImpl.addTwoFaVar(body, dto);
        return body.getVariables();
    }

    @Test
    @DisplayName("2FA 变量名使用 RPA 约定的 two_fa_secret，并带上二次验证密钥")
    void usesRpaAgreed2faVarName() {
        List<RunJobBody.Variable> vars = varsFor("JBSWY3DP");

        assertEquals(1, vars.size());
        RunJobBody.Variable v = vars.get(0);
        assertEquals(RPA_2FA_VAR, v.getName());
        assertEquals("JBSWY3DP", v.getValue());
        assertEquals("flow", v.getScope());
        assertEquals("string", v.getDateType());
        assertEquals("yes", v.getVisible());
        assertEquals(Boolean.TRUE, v.getJob_editable());
    }

    @Test
    @DisplayName("不再下发历史变量名 twofa")
    void doesNotEmitLegacyTwofaVar() {
        List<String> names = varsFor("JBSWY3DP").stream()
                .map(RunJobBody.Variable::getName)
                .collect(Collectors.toList());

        assertTrue(names.contains(RPA_2FA_VAR), "应包含 two_fa_secret");
        assertFalse(names.contains("twofa"), "不应再出现 twofa，实际：" + names);
    }

    @Test
    @DisplayName("二次验证为空时仍下发变量（空字符串），不抛异常")
    void emitsEmptySecretWithoutFailing() {
        List<RunJobBody.Variable> vars = varsFor(null);

        assertEquals(1, vars.size());
        assertEquals(RPA_2FA_VAR, vars.get(0).getName());
        assertEquals("", vars.get(0).getValue());
    }

    @Test
    @DisplayName("二次验证为空白串时同样下发空字符串")
    void emitsEmptyForBlankSecret() {
        assertEquals("", varsFor("   ").get(0).getValue());
    }
}
