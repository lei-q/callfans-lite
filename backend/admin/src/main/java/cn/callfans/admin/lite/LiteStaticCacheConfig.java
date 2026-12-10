package cn.callfans.admin.lite;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 前端入口文件的缓存策略。
 *
 * <p>{@code index.html} 和 {@code _app.config.js} 的地址永远不变、内容随版本变，却没有任何
 * Cache-Control，Chromium 会把它们按启发式缓存直接复用：桌面版升级后，渲染进程曾拿更新前的
 * index.html 去引用已经不存在的旧 chunk，界面还是上一个版本（重装后打开看到的仍是旧的登录页）。
 *
 * <p>这两个文件改成 no-store；带哈希的 js/css/图片仍走默认策略（文件名变了自然换地址）。
 * 桌面壳另外在地址上带应用版本号，双保险。
 */
@Configuration
public class LiteStaticCacheConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/index.html", "/_app.config.js")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noStore());
    }
}