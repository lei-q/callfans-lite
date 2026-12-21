package cn.callfans.admin.social.controller.admin.account;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代理地区判断：国家级别「中国」及省市名称都应识别为中国大陆地区。
 */
class AccountAreaCheckTest {
    private final AccountController controller = new AccountController();

    private boolean isChina(String area) {
        return Boolean.TRUE.equals(
                ReflectionTestUtils.invokeMethod(controller, "checkAreaIsChina", area));
    }

    @Test
    void recognizesChinaCountryAliases() {
        assertTrue(isChina("中国"));
        assertTrue(isChina(" 中国大陆 "));
        assertTrue(isChina("中华人民共和国"));
        assertTrue(isChina("China"));
        assertTrue(isChina("CN"));
    }

    @Test
    void recognizesChinaProvinceAndCity() {
        assertTrue(isChina("上海"));
        assertTrue(isChina("上海市"));
        assertTrue(isChina("广东省"));
    }

    @Test
    void rejectsOverseasArea() {
        assertFalse(isChina("美国"));
        assertFalse(isChina("日本"));
        assertFalse(isChina(""));
        assertFalse(isChina(null));
    }
}
