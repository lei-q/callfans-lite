package cn.callfans.commons.core.domain;

import cn.callfans.commons.constants.HttpStatus;
import cn.callfans.commons.constants.ServiceStatus;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.commons.utils.StringUtils;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Builder;
import lombok.Data;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;

import java.io.Serializable;
import java.util.Objects;

/**
 * 操作消息提醒
 *
 * @author leiqiang
 */
@Builder
@Data
public class AjaxResult<T> implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 状态码
     */
    public int code;

    /**
     * 返回内容
     */
    public String msg;

    /**
     * 数据对象
     */
    public T data;

    private static MessageSource messageSource;

    public static void setMessageSource(MessageSource messageSource) {
        AjaxResult.messageSource = messageSource;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    /**
     * 初始化一个新创建的 AjaxResult 对象，使其表示一个空消息。
     */
    public AjaxResult() {
    }

    /**
     * 初始化一个新创建的 AjaxResult 对象
     *
     * @param code 状态码
     * @param msg  返回内容
     */
    public AjaxResult(int code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    /**
     * 初始化一个新创建的 AjaxResult 对象
     *
     * @param code 状态码
     * @param msg  返回内容
     * @param data 数据对象
     */
    public AjaxResult(int code, String msg, T data) {
        this(code, msg);
        if (StringUtils.isNotNull(data)) {
            this.data = data;
        }
    }

    /**
     * 返回成功消息
     *
     * @return 成功消息
     */
    public static <T> AjaxResult<T> success() {
        return AjaxResult.success(ServiceStatus.SUCCESS);
    }

    /**
     * 返回成功消息
     *
     * @return 成功消息
     */
    public static <R> R success(Class<R> tClass) {

        try {
            R o = tClass.newInstance();
            if(o instanceof AjaxResult){
                ((AjaxResult<?>) o).setCode(HttpStatus.SUCCESS);
                ((AjaxResult<?>) o).setMsg(getMessage(ServiceStatus.SUCCESS, new Object[0]));
            }
            return o;
        } catch (InstantiationException | IllegalAccessException e) {
            throw new RuntimeException(e);
        }

    }

    /**
     * 返回成功数据
     *
     * @return 成功消息
     */
    public static <T> AjaxResult<T> success(T data) {
        return AjaxResult.success(ServiceStatus.SUCCESS, data);
    }

    /**
     * 返回成功消息
     *
     * @param msg 返回内容
     * @return 成功消息
     */
    public static <T> AjaxResult<T> success(String msg) {
        return AjaxResult.success(msg, null);
    }

    /**
     * 返回成功消息
     *
     * @param msg  返回内容
     * @param data 数据对象
     * @return 成功消息
     */
    public static <T> AjaxResult<T> success(String msg, T data) {
        String localizedMsg = getMessage(msg, new Object[0]);
        return new AjaxResult<>(HttpStatus.SUCCESS, localizedMsg, data);
    }

    /**
     * 返回警告消息
     *
     * @param msg 返回内容
     * @return 警告消息
     */
    public static <T> AjaxResult<T> warn(String msg) {
        return AjaxResult.warn(msg, null);
    }

    /**
     * 返回警告消息
     *
     * @param msg  返回内容
     * @param data 数据对象
     * @return 警告消息
     */
    public static <T> AjaxResult<T> warn(String msg, T data) {
        String localizedMsg = getMessage(msg, new Object[0]);
        return new AjaxResult<>(HttpStatus.WARN, localizedMsg, data);
    }

    /**
     * 返回错误消息
     *
     * @return 错误消息
     */
    public static <T> AjaxResult<T> error() {
        return AjaxResult.error(ServiceStatus.ERROR);
    }

    /**
     * 返回错误消息
     *
     * @param msg 返回内容
     * @return 错误消息
     */
    public static <T> AjaxResult<T> error(String msg) {
        return AjaxResult.error(msg, null);
    }

    public static <T> AjaxResult<T> error(BusinessCode businessCode) {
        return businessCode.build();
    }

    public static <T> AjaxResult<T> error(BusinessCode businessCode, String msg) {
        AjaxResult<T> build = businessCode.build();
        build.setMsg(msg);
        return build;
    }

    /**
     * 返回错误消息
     *
     * @param msg  返回内容
     * @param data 数据对象
     * @return 错误消息
     */
    public static <T> AjaxResult<T> error(String msg, T data) {
        String localizedMsg = getMessage(msg, new Object[0]);
        return new AjaxResult<>(HttpStatus.ERROR, localizedMsg, data);
    }

    /**
     * 返回错误消息
     *
     * @param msg  返回内容
     * @param data 数据对象
     * @return 错误消息
     */
    public static <T> AjaxResult<T> error_unauthorized(String msg, T data) {
        String localizedMsg = getMessage(msg, new Object[0]);
        return new AjaxResult<>(HttpStatus.UNAUTHORIZED, localizedMsg, data);
    }



    /**
     * 返回错误消息
     *
     * @return 错误消息
     */
    public static <R> R error(Class<R> tClass) {
        try {
            R r = tClass.newInstance();
            if(r instanceof AjaxResult){
                ((AjaxResult<?>) r).setCode(HttpStatus.ERROR);
                ((AjaxResult<?>) r).setMsg(getMessage(ServiceStatus.ERROR, new Object[0]));
            }
            return r;
        } catch (InstantiationException e) {
            throw new RuntimeException(e);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }

    }

    /**
     * 返回错误消息
     *
     * @param code 状态码
     * @param msg  返回内容
     * @return 错误消息
     */
    public static <T> AjaxResult<T> error(int code, String msg) {
        String localizedMsg = getMessage(msg, new Object[0]);
        return new AjaxResult<>(code, localizedMsg, null);
    }

    /**
     * 是否为成功消息
     *
     * @return 结果
     */
    @JsonIgnore
    public boolean isSuccess() {
        return Objects.equals(HttpStatus.SUCCESS, this.code);
    }

    /**
     * 是否为警告消息
     *
     * @return 结果
     */
    @JsonIgnore
    public boolean isWarn() {
        return Objects.equals(HttpStatus.WARN, this.code);
    }

    /**
     * 是否为错误消息
     *
     * @return 结果
     */
    public boolean isError() {
        return Objects.equals(HttpStatus.ERROR, this.code);
    }

    private static String getMessage(String msgKey, Object... args) {
        if (messageSource == null) {
            return msgKey;
        }
        try {
            return messageSource.getMessage(msgKey, args, LocaleContextHolder.getLocale());
        } catch (Exception e) {
            return msgKey;
        }
    }
}
