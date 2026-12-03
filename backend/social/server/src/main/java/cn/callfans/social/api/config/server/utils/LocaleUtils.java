package cn.callfans.social.api.config.server.utils;

import cn.hutool.core.util.StrUtil;

import java.util.Locale;

/**
 * 语言标识解析工具。
 * <p>
 * 统一处理前端显式语言与 Accept-Language 头，避免各控制器/服务重复实现。
 */
public final class LocaleUtils {

    private LocaleUtils() {
    }

    /**
     * 解析语言标识（如 zh-CN、en_US），默认简体中文
     */
    public static Locale fromTag(String locale) {
        if (StrUtil.isNotBlank(locale)) {
            return Locale.forLanguageTag(locale.replace('_', '-'));
        }
        return Locale.SIMPLIFIED_CHINESE;
    }

    /**
     * 解析 Accept-Language 请求头，默认简体中文
     */
    public static Locale fromAcceptLanguage(String header) {
        if (StrUtil.isNotBlank(header)) {
            String lang = header.split(",")[0].split(";")[0].trim();
            if (StrUtil.isNotBlank(lang)) {
                return fromTag(lang);
            }
        }
        return Locale.SIMPLIFIED_CHINESE;
    }

    /**
     * 优先使用显式语言，其次 Accept-Language
     */
    public static Locale resolve(String locale, String acceptLanguageHeader) {
        return StrUtil.isNotBlank(locale) ? fromTag(locale) : fromAcceptLanguage(acceptLanguageHeader);
    }
}