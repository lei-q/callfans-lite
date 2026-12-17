package cn.callfans.admin.lite.platform;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 注册企业模式到平台的转发拦截器 */
@Configuration
public class PlatformProxyConfig implements WebMvcConfigurer {
    private final PlatformProxyInterceptor interceptor;

    public PlatformProxyConfig(PlatformProxyInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/platform/**");
    }
}
