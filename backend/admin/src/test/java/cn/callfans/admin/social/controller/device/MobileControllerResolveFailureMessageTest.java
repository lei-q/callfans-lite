package cn.callfans.admin.social.controller.device;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link MobileController#resolveOperationFailureMessage(MessageSource, String)} 单元测试
 * <p>
 * 验证 service 层通过 I18nUtils 写入的 ex（如"当前芯片已满载，没有可用的 vmSN"）
 * 能被正确透传给前端，而不是被旧实现的子串映射 fallback 成"未知错误"。
 */
class MobileControllerResolveFailureMessageTest {

    private MessageSource messageSource;

    @BeforeEach
    void setUp() {
        messageSource = mock(MessageSource.class);
        // mock messageSource 透传 key,模拟 i18n 解析
        when(messageSource.getMessage(any(), any(), any(), any(Locale.class)))
                .thenAnswer(invocation -> {
                    String code = invocation.getArgument(0);
                    // 测试场景下大部分回退到 code 自身
                    return code;
                });
    }

    private String resolve(String ex) {
        return MobileController.resolveOperationFailureMessage(messageSource, ex);
    }

    @Test
    @DisplayName("新 i18n 文案\"当前芯片已满载\"应透传,且芯片统一成设备")
    void newI18nMessageShouldPassThrough() {
        String ex = "当前芯片已满载，没有可用的 vmSN";
        assertEquals("当前设备已满载，没有可用的 vmSN", resolve(ex),
                "service 层已用 I18nUtils 解析过的文案应透传给前端,设备形态术语统一为设备");
    }

    @Test
    @DisplayName("新 i18n 文案\"百度盒子解析失败\"应透传,且盒子统一成设备")
    void aiboxResolveFailedShouldPassThrough() {
        String ex = "百度盒子解析失败：connection timeout";
        assertEquals("设备解析失败：connection timeout", resolve(ex));
    }

    @Test
    @DisplayName("云机相关失败原因应统一成设备")
    void cloudPhoneMessageShouldBeSanitized() {
        assertEquals("设备未运行", resolve("云机未运行"));
        assertEquals("设备 ADB 隧道建立失败：timeout", resolve("云机 ADB 隧道建立失败：timeout"));
    }

    @Test
    @DisplayName("新 i18n 文案\"重启容器失败\"应直接透传")
    void restartContainerFailedShouldPassThrough() {
        String ex = "重启容器失败";
        assertEquals(ex, resolve(ex));
    }

    @Test
    @DisplayName("老 service 返回的中文短语文案应走 legacy 映射(向后兼容)")
    void legacyChineseMessageShouldHitLegacyMapping() {
        String ex = "失败设备正在处理其他指令中,请稍后再试...";
        // legacy 映射命中,返回 device.operation.busy 这条 i18n key(在 mock 下等于 key 自身)
        String result = resolve(ex);
        assertEquals("device.operation.busy", result,
                "老 service 返回的中文短语应走 legacy 映射,而不是原样透传");
    }

    @Test
    @DisplayName("老 service 返回的\"设备信息为空\"应走 legacy 映射")
    void legacyDeviceInfoEmptyShouldHitLegacyMapping() {
        String ex = "设备信息为空";
        assertEquals("device.info.empty", resolve(ex));
    }

    @Test
    @DisplayName("ex 为 null 应 fallback 未知错误")
    void nullExShouldFallbackToUnknownError() {
        assertEquals("device.operation.unknown.error", resolve(null));
    }

    @Test
    @DisplayName("ex 为空字符串应 fallback 未知错误")
    void blankExShouldFallbackToUnknownError() {
        assertEquals("device.operation.unknown.error", resolve(""));
        assertEquals("device.operation.unknown.error", resolve("   "));
    }

    @Test
    @DisplayName("i18n key 不存在时(模拟部署问题)不应抛 NoSuchMessageException")
    void missingMessageKeyShouldNotThrow() {
        // 改写 mock 模拟 key 缺失
        when(messageSource.getMessage(eq("device.operation.unknown.error"), any(), any(), any(Locale.class)))
                .thenThrow(new NoSuchMessageException("device.operation.unknown.error", Locale.SIMPLIFIED_CHINESE));
        // safeGetMessage 兜底返回 key 本身,不抛
        String result = resolve(null);
        assertEquals("device.operation.unknown.error", result);
    }
}