package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceCheckRequest;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceHit;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceMatchResponse;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 词库匹配的归一化、边界、排除语境与联系方式正则测试。
 */
class ComplianceLexiconServiceTest {

    private static ComplianceLexiconService service;

    @BeforeAll
    static void setUp() {
        service = new ComplianceLexiconService();
        service.init();
    }

    private ComplianceMatchResponse match(String text) {
        return match(text, "domestic");
    }

    private ComplianceMatchResponse match(String text, String domain) {
        ComplianceCheckRequest request = new ComplianceCheckRequest();
        request.setText(text);
        request.setDomain(domain);
        return service.match(request);
    }

    private boolean containsSnippet(ComplianceMatchResponse response, String snippet) {
        return response.getHits().stream().anyMatch(hit -> snippet.equals(hit.getSnippet()));
    }

    @Test
    @DisplayName("插入空格/零宽字符仍能命中，且定位回原文")
    void bypassSeparators() {
        ComplianceMatchResponse spaced = match("加 微 信");
        assertFalse(spaced.getHits().isEmpty());
        assertTrue(spaced.getHits().stream()
                .anyMatch(hit -> "加 微".equals(hit.getSnippet()) || "微 信".equals(hit.getSnippet())));

        ComplianceMatchResponse invisible = match("微\u200B信");
        assertTrue(containsSnippet(invisible, "微\u200B信"));
    }

    @Test
    @DisplayName("微信+数字账号能命中联系方式")
    void wechatAccountWithDigits() {
        ComplianceMatchResponse response = match("联系+微信2224857287");
        assertFalse(response.getHits().isEmpty());
        assertTrue(response.getHits().stream()
                .anyMatch(hit -> hit.getSnippet().contains("微信")));
    }

    @Test
    @DisplayName("句界符阻止跨句拼接")
    void sentenceBoundaryStopsMatch() {
        ComplianceMatchResponse response = match("微，信");
        assertFalse(containsSnippet(response, "微，信"));
        assertTrue(response.getHits().isEmpty());
    }

    @Test
    @DisplayName("纯拉丁词条要求整词命中")
    void latinWordBoundary() {
        assertTrue(match("awx").getHits().isEmpty());
        assertFalse(match("wx").getHits().isEmpty());
    }

    @Test
    @DisplayName("排除语境命中时丢弃候选")
    void excludesContext() {
        assertTrue(match("更加微妙").getHits().isEmpty());
        assertFalse(match("加微信").getHits().isEmpty());
    }

    @Test
    @DisplayName("微信号简写：+v / 加v + 数字能命中")
    void wechatShortId() {
        assertContact("+v2224857287", "微信号");
        assertContact("加v 2224857287", "微信号");
        assertContact("v2224857287", "微信号");
        assertTrue(match("v2.0").getHits().isEmpty());
    }

    @Test
    @DisplayName("联系方式格式检测：手机号、邮箱、网址、QQ")
    void contactPatterns() {
        assertContact("联系我 13800138000", "手机号");
        assertContact("邮箱 test@example.com", "邮箱");
        assertContact("官网 https://example.com/path", "网址");
        assertContact("QQ：123456789", "QQ号");
    }

    @Test
    @DisplayName("手机号被空格或特殊符号拆开后仍能命中，并高亮原文分隔符")
    void phoneWithSeparators() {
        assertContact("+v联系188 1755 8372", "手机号");
        assertContact("+v联系188**1755@#%8372", "手机号");
        assertContact("+v联系188#@$17！@#55%$%^8372", "手机号");
        ComplianceMatchResponse response = match("+v联系188**1755@#%8372");
        assertTrue(response.getHits().stream()
                .anyMatch(hit -> "188**1755@#%8372".equals(hit.getSnippet())));
        ComplianceMatchResponse withBoundary = match("+v联系188#@$17！@#55%$%^8372");
        assertTrue(withBoundary.getHits().stream()
                .anyMatch(hit -> "188#@$17！@#55%$%^8372".equals(hit.getSnippet())));
    }

    @Test
    @DisplayName("任意特殊符号、标点、emoji 填充仍能识别联系方式")
    void phoneWithArbitrarySymbols() {
        String text = "【需要+v 188%%%！@#1  7！@#55%  ￥@！8372。】";
        assertTrue(match(text).getHits().stream()
                        .anyMatch(hit -> "联系方式".equals(hit.getCategory())
                                && hit.getSnippet().contains("188")
                                && hit.getSnippet().contains("8372")),
                "未识别到特殊符号填充的手机号：" + text);
        assertContact("188😀1755😀8372", "手机号");
    }

    @Test
    @DisplayName("补充平面生僻字保留，emoji 仍作为填充符丢弃")
    void supplementaryLettersPreserved() throws Exception {
        Method normalize = ComplianceLexiconService.class
                .getDeclaredMethod("normalize", String.class, boolean.class);
        normalize.setAccessible(true);
        Object normalized = normalize.invoke(service, "𠮷188😀1755𠮷8372", false);
        Field text = normalized.getClass().getDeclaredField("text");
        text.setAccessible(true);
        assertEquals("𠮷1881755𠮷8372", text.get(normalized));
    }

    @Test
    @DisplayName("中文数字与常见谐音数字也能识别联系方式")
    void chineseNumeralContacts() {
        assertContact("电话幺八八零零一三八零零零", "手机号");
        assertContact("联系：壹叁捌零零一三八零零零", "手机号");
        assertTrue(match("一九九八年八月三十一日").getHits().stream()
                        .noneMatch(hit -> "联系方式".equals(hit.getCategory())),
                "普通中文数字不应被识别为联系方式");
    }

    @Test
    @DisplayName("合法号码紧邻中文数字时不会被并入号码")
    void asciiPhoneNextToChineseNumeral() {
        ComplianceMatchResponse response = match("电话13800138000一位");
        assertTrue(response.getHits().stream()
                        .anyMatch(hit -> "联系方式".equals(hit.getCategory())
                                && "13800138000".equals(hit.getSnippet())),
                "紧邻中文数字导致手机号被并入更长数字");
    }

    private void assertContact(String text, String label) {
        ComplianceMatchResponse response = match(text);
        assertTrue(
                response.getHits().stream()
                        .anyMatch(hit -> "联系方式".equals(hit.getCategory()) && hit.getReason().contains(label)),
                "未命中 " + label + "：" + text);
    }

    @Test
    @DisplayName("词库命中为最高风险且不给替换词")
    void lexiconHitLevelAndReplacement() {
        ComplianceMatchResponse response = match("扫码领福利");
        List<ComplianceHit> hits = response.getHits();
        assertFalse(hits.isEmpty());
        ComplianceHit hit = hits.get(0);
        assertEquals("critical", hit.getLevel());
        assertEquals(null, hit.getReplacement());
        assertTrue(hit.getBasis().contains("国内平台社区规范"));
    }

    @Test
    @DisplayName("毒品词单列为 drugs 类别，界面名为毒品")
    void drugsCategory() {
        ComplianceMatchResponse response = match("出售冰毒");
        assertTrue(response.getHits().stream()
                .anyMatch(hit -> "冰毒".equals(hit.getSnippet()) && "毒品".equals(hit.getCategory())));
    }

    @Test
    @DisplayName("日常短词在上游 konsheng 词库里是正式条目，会命中（旧版 Lite 词库手工删过）")
    void everydayShortWordsHitWithUpstreamLexicon() {
        // 现在的 domestic.json 整体来自 konsheng/Sensitive-lexicon（白嫩/刺激/乳房/体位/气枪 都在里面），
        // 旧版 Lite 是手工精简过的列表。要恢复「这些短词不误报」，得在条目上加 excludes 或删条目——那属于产品侧取舍。
        assertTrue(containsSnippet(match("皮肤白嫩，自拍很刺激，兼职限量款"), "白嫩"));
        assertTrue(containsSnippet(match("乳房健康与体位引流"), "乳房"));
        assertTrue(containsSnippet(match("用气枪吹尘"), "气枪"));
    }

    @Test
    @DisplayName("六四条目没有商业语境排除：六四折也会命中，六四事件同样命中")
    void liusiHitsInBusinessContextToo() {
        assertFalse(match("本品六四折出售").getHits().isEmpty());
        assertFalse(match("六四事件").getHits().isEmpty());
    }

    @Test
    @DisplayName("词库版本号按规则域从文件读取，互不覆盖")
    void versionFromFile() {
        assertEquals("0.1.0", service.getVersion("domestic"));
        assertEquals("0.1.0", service.getVersion("overseas"));
        assertEquals("0.1.0", match("出售冰毒").getLexiconVersion());
        assertEquals("0.1.0", match("link in bio", "overseas").getLexiconVersion());
    }

    @Test
    @DisplayName("海外词库可用并命中海外导流话术")
    void overseasLexicon() {
        ComplianceMatchResponse response = match("link in bio", "overseas");
        assertFalse(response.isUnavailable());
        assertTrue(containsSnippet(response, "link in bio"));
    }
}
