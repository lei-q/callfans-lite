package cn.callfans.framework.config;

import cn.callfans.framework.config.properties.PermitAllUrlProperties;
import cn.callfans.framework.security.filter.JwtAuthenticationTokenFilter;
import cn.callfans.framework.security.handle.AuthenticationEntryPointImpl;
import cn.callfans.framework.security.handle.LogoutSuccessHandlerImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * spring security配置
 *
 * @author leiqiang
 */
@EnableWebSecurity
@EnableGlobalMethodSecurity(prePostEnabled = true, securedEnabled = true)
public class SecurityConfig {
    /**
     * 自定义用户认证逻辑
     */
    @Autowired
    private UserDetailsService userDetailsService;

    /**
     * 认证失败处理类
     */
    @Autowired
    private AuthenticationEntryPointImpl unauthorizedHandler;

    /**
     * 退出处理类
     */
    @Autowired
    private LogoutSuccessHandlerImpl logoutSuccessHandler;

    /**
     * token认证过滤器
     */
    @Autowired
    private JwtAuthenticationTokenFilter authenticationTokenFilter;

    /**
     * 跨域过滤器
     */
//    @Autowired
//    private CorsFilter corsFilter;

    /**
     * 允许匿名访问的地址
     */
    @Autowired
    private PermitAllUrlProperties permitAllUrl;

    /**
     * 解决 无法直接注入 AuthenticationManager
     *
     * @return
     * @throws Exception
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    /**
     * anyRequest          |   匹配所有请求路径
     * access              |   SpringEl表达式结果为true时可以访问
     * anonymous           |   匿名可以访问
     * denyAll             |   用户不能访问
     * fullyAuthenticated  |   用户完全认证可以访问（非remember-me下自动登录）
     * hasAnyAuthority     |   如果有参数，参数表示权限，则其中任何一个权限可以访问
     * hasAnyRole          |   如果有参数，参数表示角色，则其中任何一个角色可以访问
     * hasAuthority        |   如果有参数，参数表示权限，则其权限可以访问
     * hasIpAddress        |   如果有参数，参数表示IP地址，如果用户IP和参数匹配，则可以访问
     * hasRole             |   如果有参数，参数表示角色，则其角色可以访问
     * permitAll           |   用户可以任意访问
     * rememberMe          |   允许通过remember-me登录的用户访问
     * authenticated       |   用户登录后可访问
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception {
        httpSecurity
                // CSRF禁用，因为不使用session
                .csrf(csrf -> csrf.disable())
                // 禁用HTTP响应标头
                .headers(headers -> headers.cacheControl(cache -> cache.disable()).frameOptions(frame -> frame.disable()))
                // 认证失败处理类
                .exceptionHandling(exception -> exception.authenticationEntryPoint(unauthorizedHandler))
                // 基于token，所以不需要session
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 过滤请求
                .authorizeHttpRequests(authorize -> authorize
                        // 优先处理需要放行的路径
                        .requestMatchers(
                                "/auth/system/menu/gather", "/auth/system/app/list",
                                // Lite 首次初始化（控制器自己校验：仅回环地址、仅 sys_user 为空时可用）
                                "/lite/setup/**",
                                // Lite 本地存储签名下载（控制器自己校验 HMAC 签名与过期时间）
                                "/lite/storage/**",
                                // Lite 实时投屏 WebSocket（握手时校验一次性票据与 Origin）
                                "/lite-ws/**",
                                // 手机扫码观看（令牌校验；局域网端口上只放行这两类路径）
                                "/lan/**", "/lan-ws/**", "/lan-bgs/**",
                                // Lite 本地脚本执行器（控制器自己校验：仅回环地址、无 Origin 头）
                                "/rpa-local/**",
                                // Lite 桌面外壳查询「是否空闲」决定何时安装更新（控制器自己校验：仅回环地址、无 Origin 头，只返回数量）
                                "/lite/update/idle",
                                // Lite 的 VMess 协议服务（控制器自己校验：仅回环地址、无 Origin 头）
                                "/api/v1/outbounds/**", "/api/v1/proxies",
                                "/favicon.ico", "/swagger-resources/**", "/webjars/**", "/v2/**", "/swagger-ui.html/**", "/doc.html", "/v3/**",
                                "/oss/view/**", "/social/oss/view/**", "/aigc/ocr/**","/oss/upload/**","/lark/**","/realPhone/**" ,"/oss/download",
                                "/device/task/upload/**","/device/task/doc/upload/**","/device/task/json/upload/**","/fingerprint/**", "/mcc/api/device/page", "/social/device/task/upload/**","/social/device/task/doc/upload/**","/social/device/task/upload/file/**",
                                "/social/device/task/json/upload/**",
                                "/social/device/task/ai_log/push",
                                "/social/device/task/callback",
                                // 飞书 OAuth 授权回调由飞书/浏览器直接访问，无法携带登录 JWT（state 由服务端校验）
                                "/social/feishu/oauth/callback",
                                // 平台账号登录 / 注册 / 找回密码（Lite；接口内部只接受本机回环请求）
                                "/auth/cloud/**",
                                // 集群节点间对外接口（只在集群 HTTPS 端口放行 /team/**；控制器自己校验节点令牌）
                                "/team/**",
                                // RPA 登录作业终态回调：RPA 平台无 token，只能匿名回调
                                "/social/account/login/callback",
                                // AIBOX 容器 adbd(5555) 重启：供任务执行侧/运维不带 token 直接调用
                                "/social/device/adbd/restart",
                                // 飞书 OAuth 授权回调由飞书服务端/手机浏览器直接访问，无法携带登录 JWT，需匿名放行
                                "/social/feishu/oauth/callback",
                                "/ws/**",
                                // APP 通知采集接收方（v0.2 免 token）：/v1/** 全部放行
                                "/v1/**"
                        ).permitAll()
                        // 对于登录login 注册register 验证码captchaImage 允许匿名访问
                        .requestMatchers("/auth/login", "/auth/register","/oss/view/**", "/auth/captchaImage", "/auth/system/app/auth").permitAll()
                        // 静态资源，可匿名访问
                        .requestMatchers(HttpMethod.GET, "/", "/*.html", "/**/*.html", "/**/*.css", "/**/*.js", "/**/*.png", "/**/*.jpg", "/**/*.mp4", "/**/*.svg", "/**/*.ico", "/**/*.woff", "/**/*.woff2", "/**/*.ttf", "/profile/**", "/favicon.ico").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-resources/**", "/webjars/**", "/*/api-docs", "/druid/**", "/doc").permitAll()
                        // 注解标记允许匿名访问的url
                        .anyRequest().authenticated()
                );
        // 添加Logout filter
        httpSecurity.logout(logout -> logout.logoutUrl("/logout").logoutSuccessHandler(logoutSuccessHandler));
        // 添加JWT filter
        httpSecurity.addFilterBefore(authenticationTokenFilter, UsernamePasswordAuthenticationFilter.class);
        // 添加CORS filter
//        httpSecurity.addFilterBefore(corsFilter, JwtAuthenticationTokenFilter.class);
//        httpSecurity.addFilterBefore(corsFilter, LogoutFilter.class);
        return httpSecurity.build();
    }

    /**
     * 强散列哈希加密实现
     */
    @Bean
    public BCryptPasswordEncoder bCryptPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 身份认证接口
     */
    @Bean
    public DaoAuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider();
        authProvider.setUserDetailsService(userDetailsService);
        authProvider.setPasswordEncoder(bCryptPasswordEncoder());
        return authProvider;
    }
}
