package cn.callfans.admin.social.controller.device;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 批量开机失败原因汇总（{@link MobileController#buildBatchPowerOnDetail}）与 5 语言 i18n 对齐测试。
 * <p>
 * 契约：service 层只回细粒度原因码，前端只需要"哪一类原因"；
 * 同一分支多台设备合并成一条并标注台数，不同分支用分号分隔，绝不把 {@code reason=xxx | boxMsg=xxx}
 * 原样返回。
 */
class MobileControllerBatchPowerOnMessageTest {

    private static final List<Path> I18N_DIRS = List.of(
            Path.of("src/main/resources/i18n"),
            Path.of("admin/src/main/resources/i18n"));

    private static final List<String> LOCALES = List.of(
            "messages_zh_CN.properties",
            "messages_zh_TW.properties",
            "messages_en_US.properties",
            "messages_th_TH.properties",
            "messages_vi_VN.properties");

    private MessageSource messageSource;

    @BeforeEach
    void setUp() {
        messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), anyString(), any()))
                .thenAnswer(invocation -> "T:" + invocation.getArgument(0));
    }

    private String buildDetail(List<String> failIds, Map<String, String> reasons, String fallback) {
        return MobileController.buildBatchPowerOnDetail(messageSource, failIds, reasons, fallback);
    }

    @Test
    @DisplayName("同分支多台合并计数，不同分支分号分隔，不出现原因码原文")
    void buildsMessageWithDedupedReasons() {
        Map<String, String> reasons = new LinkedHashMap<>();
        reasons.put("a", "boxTaskBlocking");
        reasons.put("b", "boxLockWaitTimeout");
        reasons.put("c", "phoneConfigMissing");

        String detail = buildDetail(List.of("a", "b", "c"), reasons, null);

        assertEquals("T:device.batch.power.reason.boxBusy(1); T:device.batch.power.reason.timeout(1); "
                + "T:device.batch.power.reason.configMissing(1)", detail);
    }

    @Test
    @DisplayName("未知原因码 → unknown 分支，不把原始报文透给前端")
    void unknownReasonFallsBackToUnknownBucket() {
        Map<String, String> reasons = Map.of("x", "someRawBoxError");

        String detail = buildDetail(List.of("x"), reasons, null);

        assertEquals("T:device.batch.power.reason.unknown(1)", detail);
    }

    @Test
    @DisplayName("无失败设备时用兜底文案")
    void emptyFailIdsUsesFallback() {
        assertEquals("fallback", buildDetail(List.of(), Map.of(), "fallback"));
        assertEquals("T:device.operation.unknown.error", buildDetail(List.of(), Map.of(), null));
    }

    @Test
    @DisplayName("5 语言 i18n：device.batch.power.reason.* 键集完全一致且覆盖全部分支")
    void i18nKeysAligned() throws IOException {
        Path dir = I18N_DIRS.stream().filter(Files::isDirectory).findFirst()
                .orElseThrow(() -> new IllegalStateException("i18n 目录不存在: " + I18N_DIRS));
        Map<String, Set<String>> keysByLocale = new LinkedHashMap<>();
        for (String locale : LOCALES) {
            keysByLocale.put(locale, batchPowerKeys(dir.resolve(locale)));
        }
        Set<String> baseline = keysByLocale.get(LOCALES.get(0));
        keysByLocale.forEach((locale, keys) ->
                assertEquals(baseline, keys, locale + " 的 device.batch.power.* 键集与 zh_CN 不一致"));
        assertTrue(baseline.containsAll(Set.of(
                        "device.batch.power.reason.timeout",
                        "device.batch.power.reason.boxBusy",
                        "device.batch.power.reason.noSlot",
                        "device.batch.power.reason.boxUnreachable",
                        "device.batch.power.reason.configMissing",
                        "device.batch.power.reason.unknown")),
                "缺失分支键: " + baseline);
    }

    private static Set<String> batchPowerKeys(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file);
             InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties.stringPropertyNames().stream()
                .filter(key -> key.startsWith("device.batch.power.reason."))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
