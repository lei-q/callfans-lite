package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceReviewRequest;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IComplianceAiInvoker;
import cn.callfans.social.api.config.api.service.IPlatformAiModelProvider;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceHit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 复核提示词的类别映射与词库命中区块测试。
 */
class ComplianceReviewServiceTest {

    private ComplianceReviewService service;

    private IComplianceAiInvoker invoker;

    @BeforeEach
    void setUp() {
        service = new ComplianceReviewService();
        invoker = mock(IComplianceAiInvoker.class);
        ReflectionTestUtils.setField(service, "complianceAiInvoker", invoker);
        IPlatformAiModelProvider platformProvider = mock(IPlatformAiModelProvider.class);
        ComplianceModelConfig platformConfig = new ComplianceModelConfig();
        platformConfig.setModel("test-model");
        platformConfig.setEndpoint("http://localhost");
        platformConfig.setToken("test-token");
        when(platformProvider.getConfig(any(), any(), any())).thenReturn(platformConfig);
        ReflectionTestUtils.setField(service, "platformAiModelProvider", platformProvider);
        ReflectionTestUtils.setField(service, "applicationManagementService", mock(IApplicationManagementService.class));
        ReflectionTestUtils.setField(service, "apiToken", "test-token");
        ReflectionTestUtils.setField(service, "apiUrl", "http://localhost");
        when(invoker.invoke(any(ComplianceModelConfig.class), anyString(), anyString()))
                .thenReturn("{\"unableToJudge\":false,\"hits\":[]}");
    }

    @Test
    @DisplayName("国内提示词包含广告合规与内容安全两套类别")
    void domesticCategories() {
        String[] prompts = review("domestic", "加微信 18817558372", null);

        assertTrue(prompts[0].contains("绝对化用语"));
        assertTrue(prompts[0].contains("低俗不雅"));
        assertTrue(prompts[0].contains("歧视侮辱"));
        assertTrue(prompts[0].contains("虚假谣言"));
        assertTrue(prompts[0].contains("欺诈诱导"));
        assertTrue(prompts[0].contains("侵权风险"));
        assertFalse(prompts[0].contains("仇恨歧视"));
    }

    @Test
    @DisplayName("海外提示词使用海外广告类别与内容安全类别")
    void overseasCategories() {
        String[] prompts = review("overseas", "best product ever", null);

        assertTrue(prompts[0].contains("无法证实宣称"));
        assertTrue(prompts[0].contains("保证性效果"));
        assertTrue(prompts[0].contains("低俗不雅"));
        assertTrue(prompts[0].contains("仇恨歧视"));
        assertTrue(prompts[0].contains("虚假信息"));
        assertTrue(prompts[0].contains("侵权风险"));
        assertFalse(prompts[0].contains("绝对化用语"));
    }

    @Test
    @DisplayName("有词库命中时生成区块，越界与重复命中被过滤，片段以原文为准")
    void lexiconHitBlock() {
        ComplianceHit valid = hit(0, 3, "加微信", "站外导流", "critical");
        valid.setSnippet("伪造片段");
        ComplianceHit duplicate = hit(0, 3, "加微信", "站外导流", "critical");
        ComplianceHit outOfRange = hit(100, 103, "不存在", "其他违规", "critical");

        ComplianceReviewRequest request = request("domestic", "加微信 18817558372");
        request.setLexiconHits(List.of(valid, duplicate, outOfRange));
        request.setLexiconVersion("0.1.0");
        String[] prompts = review(request);

        assertTrue(prompts[1].contains("【词库已命中】（词库版本：0.1.0）"));
        assertTrue(prompts[1].contains("“加微信”；类别：站外导流；级别：critical"));
        assertFalse(prompts[1].contains("伪造片段"));
        assertFalse(prompts[1].contains("不存在"));
        assertEquals(2, countOccurrences(prompts[1], "加微信"));
    }

    @Test
    @DisplayName("无词库命中时不生成区块")
    void noLexiconHitBlock() {
        String[] prompts = review("domestic", "普通文案", null);

        assertFalse(prompts[1].contains("【词库已命中】"));
    }

    private String[] review(String domain, String text, List<ComplianceHit> hits) {
        ComplianceReviewRequest request = request(domain, text);
        request.setLexiconHits(hits);
        return review(request);
    }

    private String[] review(ComplianceReviewRequest request) {
        service.review(request);
        ArgumentCaptor<String> systemCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userCaptor = ArgumentCaptor.forClass(String.class);
        verify(invoker).invoke(any(ComplianceModelConfig.class), systemCaptor.capture(), userCaptor.capture());
        return new String[]{systemCaptor.getValue(), userCaptor.getValue()};
    }

    private ComplianceReviewRequest request(String domain, String text) {
        ComplianceReviewRequest request = new ComplianceReviewRequest();
        request.setDomain(domain);
        request.setText(text);
        return request;
    }

    private ComplianceHit hit(int start, int end, String snippet, String category, String level) {
        ComplianceHit hit = new ComplianceHit();
        hit.setStart(start);
        hit.setEnd(end);
        hit.setSnippet(snippet);
        hit.setCategory(category);
        hit.setLevel(level);
        return hit;
    }

    private int countOccurrences(String source, String target) {
        int count = 0;
        int index = 0;
        while ((index = source.indexOf(target, index)) >= 0) {
            count++;
            index += target.length();
        }
        return count;
    }
}