package cn.callfans.commons.utils;

import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.Locale;
@Component("commonsI18nUtils")
public class I18nUtils {

    private static MessageSource messageSource;

    @Resource
    public void setMessageSource(MessageSource messageSource) {
        I18nUtils.messageSource = messageSource;
    }

    /**
     * 获取国际化消息
     * <p>
     * key 缺失时（bundle 同步问题、stale cache、locale 不匹配）回退到 key 自身，
     * 与 {@code AjaxResult.getMessage} / {@code MobileController.safeGetMessage} 的约定保持一致。
     *
     * @param code 消息码
     * @return 国际化后的消息文本；缺失则返回 key
     */
    public static String getMessage(String code) {
        return getMessage(code, (Object[]) null);
    }

    /**
     * 获取国际化消息（带参数）
     * <p>
     * key 缺失时回退到 key 自身而非抛 {@link NoSuchMessageException}，
     * 避免 raw 异常通过 Feign 流到上层 admin 端被当作用户提示渲染。
     *
     * @param code 消息码
     * @param args 参数数组
     * @return 国际化后的消息文本；缺失则返回 key
     */
    public static String getMessage(String code, Object... args) {
        if (messageSource == null) {
            return code;
        }
        try {
            return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
        } catch (NoSuchMessageException e) {
            return code;
        }
    }

    /**
     * 获取指定语言的国际化消息
     *
     * @param code   消息码
     * @param locale 语言环境
     * @return 国际化后的消息文本；缺失则返回 key
     */
    public static String getMessage(String code, Locale locale) {
        if (messageSource == null) {
            return code;
        }
        try {
            return messageSource.getMessage(code, null, locale);
        } catch (NoSuchMessageException e) {
            return code;
        }
    }
}
