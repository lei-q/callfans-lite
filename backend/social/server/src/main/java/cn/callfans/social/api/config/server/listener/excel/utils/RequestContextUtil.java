package cn.callfans.social.api.config.server.listener.excel.utils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/**
 * @描述：用于静态方法获取request/response
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 17:01
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class RequestContextUtil {

    private static final Logger log = LoggerFactory.getLogger(RequestContextUtil.class);

    /**
     * @return 获取当前请求
     */
    public static HttpServletRequest getRequest() {
        return getRequestAttributes().getRequest();
    }

    /**
     * @return 获取当前响应
     */
    public static HttpServletResponse getResponse() {
        return getRequestAttributes().getResponse();
    }

    private static ServletRequestAttributes getRequestAttributes() {
        RequestAttributes attributes = Optional.ofNullable(RequestContextHolder.getRequestAttributes()).orElseThrow(() -> {
            log.error("非web上下文无法获取请求属性, 异步操作请在同步操作内获取所需信息");
            return new RuntimeException("请求异常");
        });
        return ((ServletRequestAttributes) attributes);
    }
}
