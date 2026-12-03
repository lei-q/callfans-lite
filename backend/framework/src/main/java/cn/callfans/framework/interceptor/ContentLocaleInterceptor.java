package cn.callfans.framework.interceptor;

import cn.hutool.core.util.StrUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Locale;

@Slf4j
public class ContentLocaleInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String acceptLanguage = request.getHeader("Accept-Language");
        Locale locale = Locale.SIMPLIFIED_CHINESE;

        log.info("Accept-Language: {}", acceptLanguage);
        if (StrUtil.isNotBlank(acceptLanguage)) {
            String[] langParts = acceptLanguage.split(",")[0].split("-");
            if (langParts.length >= 2) {
                locale = new Locale(langParts[0], langParts[1]);
            } else if (langParts.length == 1) {
                locale = new Locale(langParts[0]);
            }
        }

        LocaleContextHolder.setLocale(locale);
        response.setHeader("Content-Language", locale.toString());
        return true;
    }
}
