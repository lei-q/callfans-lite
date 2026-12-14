package cn.callfans.commons.utils;

import cn.hutool.core.util.StrUtil;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 设备类提示文案的术语统一处理。
 * <p>
 * 设备操作异常、失败原因里会带出内部设备形态（百度盒子、云机、板卡、芯片等），
 * 对用户统一展示为“设备”。这里集中替换，避免每个 service 各自拼异常文案时漏改。
 * <p>
 * 调用点：全局异常处理器、设备批量操作结果出口等。
 */
public final class DeviceMessageUtils {

    private DeviceMessageUtils() {
    }

    /**
     * 替换时先写入占位符，最后再决定用“设备/device/設備”，
     * 这样短语（如“盒子实时设备列表”）可以替换成“{device}列表”而不是单一词。
     */
    private static final String DEVICE_TOKEN = "{device}";

    /**
     * 简体中文里的设备形态词。固定短语必须排在单字词前面，
     * 否则“盒子实时设备列表”会先被“盒子”拆开，变成“设备实时设备列表”。
     */
    private static final Map<String, String> SIMPLIFIED_TERMS = new LinkedHashMap<>();

    /**
     * 繁体中文里的设备形态词。
     */
    private static final Map<String, String> TRADITIONAL_TERMS = new LinkedHashMap<>();

    static {
        SIMPLIFIED_TERMS.put("盒子实时设备列表", DEVICE_TOKEN + "列表");
        SIMPLIFIED_TERMS.put("盒子设备列表", DEVICE_TOKEN + "列表");
        SIMPLIFIED_TERMS.put("百度盒子", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("AI盒子", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("AI 盒子", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("云手机", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("云机", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("盒子", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("板卡", DEVICE_TOKEN);
        SIMPLIFIED_TERMS.put("芯片", DEVICE_TOKEN);

        TRADITIONAL_TERMS.put("盒子即時設備列表", DEVICE_TOKEN + "列表");
        TRADITIONAL_TERMS.put("盒子即時設備清單", DEVICE_TOKEN + "清單");
        TRADITIONAL_TERMS.put("百度盒子", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("AI盒子", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("AI 盒子", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("雲手機", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("雲機", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("盒子", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("板卡", DEVICE_TOKEN);
        TRADITIONAL_TERMS.put("晶片", DEVICE_TOKEN);
    }

    private static final Pattern CHINESE = Pattern.compile("[\\u4e00-\\u9fa5]");

    /**
     * 繁体文案判断：命中任一繁体词即按繁体输出“設備”。
     */
    private static final Pattern TRADITIONAL_HINT = Pattern.compile("失敗|設備|雲|機|開關|視窗|資訊|個|為|與");

    /**
     * 英文形态词。先匹配组合（AIBOX device / AI BOX），避免替换成 “device device”。
     */
    private static final Pattern AIBOX_DEVICE_TERM = Pattern.compile("(?i)AI[\\s_-]*BOX[\\s_-]*(?:device|box)");
    private static final Pattern AIBOX_TERM = Pattern.compile("(?i)AI[\\s_-]*BOX");
    private static final Pattern CLOUD_PHONE_TERM = Pattern.compile("(?i)cloud[\\s_-]*phone");
    private static final Pattern BOX_POSSESSIVE = Pattern.compile("(?i)\\bbox's\\b");

    /**
     * 云平台（vmaos）地址/名称：对外提示里不暴露第三方平台域名。
     */
    private static final Pattern VMAOS_URL = Pattern.compile(
            "(?i)https?://[^\\s\"'<>，。；、）)]*vma?os\\.com[^\\s\"'<>，。；、）)]*");
    private static final Pattern VMAOS_DOMAIN = Pattern.compile("(?i)(?:[a-z0-9-]+\\.)*vma?os\\.com");
    private static final Pattern VMAOS_TERM = Pattern.compile("(?i)vma?os");

    /**
     * 把提示文案里的设备形态术语统一替换为“设备”。
     * <p>
     * null/空白原样返回；不含中文的文案用英文 {@code device} 替换拉丁形态词，
     * 避免中文“设备”串进英文/其它语言提示。
     *
     * @param message 原始提示文案
     * @return 替换后的文案；入参为空时原样返回
     */
    public static String sanitize(String message) {
        if (StrUtil.isBlank(message)) {
            return message;
        }

        boolean traditional = TRADITIONAL_HINT.matcher(message).find();
        boolean chinese = CHINESE.matcher(message).find();
        String deviceWord = chinese ? (traditional ? "設備" : "设备") : "device";

        String result = message;
        if (traditional) {
            result = replaceTerms(result, TRADITIONAL_TERMS);
            result = replaceTerms(result, SIMPLIFIED_TERMS);
        } else {
            result = replaceTerms(result, SIMPLIFIED_TERMS);
            result = replaceTerms(result, TRADITIONAL_TERMS);
        }
        result = result.replace(DEVICE_TOKEN, deviceWord);

        String deviceService = chinese
                ? (traditional ? "設備服務" : "设备服务")
                : "device service";
        result = VMAOS_URL.matcher(result).replaceAll(deviceService);
        result = VMAOS_DOMAIN.matcher(result).replaceAll(deviceService);
        result = VMAOS_TERM.matcher(result).replaceAll(deviceWord);

        result = AIBOX_DEVICE_TERM.matcher(result).replaceAll(deviceWord);
        result = AIBOX_TERM.matcher(result).replaceAll(deviceWord);
        result = CLOUD_PHONE_TERM.matcher(result).replaceAll(deviceWord);
        result = BOX_POSSESSIVE.matcher(result).replaceAll(deviceWord + "'s");
        return result;
    }

    private static String replaceTerms(String message, Map<String, String> terms) {
        String result = message;
        for (Map.Entry<String, String> entry : terms.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue());
        }
        return result;
    }
}