package cn.callfans.commons.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.hutool.extra.spring.SpringUtil;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

/**
 * 业务码
 *
 * @author lay
 */
public enum BusinessCode implements BaseEnum<Integer> {

    /**
     * 成功
     */
    OK(100000, "business.code.ok"),

    /**
     * 未授权
     */
    NO_AUTHENTICATION(400401, "business.code.no_authentication"),
    /**
     * 未认证
     */
    NO_FORBIDDEN(400403, "business.code.no_forbidden"),

    /**
     * 参数错误
     */
    PARAM_ERROR(400300, "business.code.param_error"),
    /**
     * 请求参数转换错误
     */
    PARAM_MESSAGE_ERROR(400305, "business.code.param_message_error"),
    /**
     * 请求方式错误
     */
    PARAM_METHOD_ERROR(400310, "business.code.param_method_error"),

    /**
     * 无效的数据
     */
    INVALIDAT_DATA(500500, "business.code.invalid_data"),
    /**
     * 内部服务调用异常
     */
    INTERIOR_SERVICE_ERROR(500505, "business.code.interior_service_error"),

    /**
     * 业务异常
     */
    BUSINESS_ERROR(500510, "business.code.business_error"),

    /**
     * 未知错误
     */
    UNKNOWN_ERROR(500050, "business.code.unknown_error"),

    /**
     * 提示
     */
    PROMPT(500511, "提示词"),

    OTHER_SERVER_ERROR(500501, "business.code.other_server_error");

    private final Integer value;
    private final String content;

    BusinessCode(Integer value, String content) {
        this.value = value;
        this.content = content;
    }

    @Override
    public String getContent() {
        return content;
    }

    @Override
    public String getName() {
        return name();
    }

    @Override
    public String group() {
        return "BUSINESS_CODE";
    }

    @Override
    public String getGroupContent() {
        return "business.code.group_content";
    }

    @Override
    public Integer getValue() {
        return value;
    }

    public <T> AjaxResult<T> build() {
        String msg = getLocalizedMessage();
        return (AjaxResult<T>) AjaxResult.builder()
                .code(this.value)
                .msg(msg)
                .build();
    }

    public <T> AjaxResult<T> build(T data) {
        String msg = getLocalizedMessage();
        return (AjaxResult<T>) AjaxResult.builder()
                .code(this.value)
                .msg(msg)
                .data(data)
                .build();
    }

    public <T> AjaxResult<T> build(String msg) {
        return (AjaxResult<T>)AjaxResult.builder()
                .code(this.value)
                .msg(msg)
                .build();
    }

    public <T> AjaxResult<T> build(String msg, T data) {
        return (AjaxResult<T>)AjaxResult.builder()
                .code(this.value)
                .msg(msg)
                .data(data)
                .build();
    }

    /**
     * 获取国际化消息
     */
    private String getLocalizedMessage() {
        try {
            MessageSource messageSource = SpringUtil.getBean(MessageSource.class);
            Locale locale = LocaleContextHolder.getLocale();
            // 使用原始内容作为默认值，避免找不到键时抛出异常
            return messageSource.getMessage(this.content, null, this.content, locale);
        } catch (Exception e) {
            // 记录异常日志
            System.err.println("国际化消息获取失败: " + this.content + ", 错误: " + e.getMessage());
            // 返回原始内容作为降级方案
            return this.content;
        }
    }

}
