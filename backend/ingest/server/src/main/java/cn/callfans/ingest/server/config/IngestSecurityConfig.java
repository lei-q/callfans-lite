package cn.callfans.ingest.server.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 接收方独立安全链 — /v1/** 全部免鉴权
 *
 * <p>技术设计 §1.2 v0.2 语义：
 * "设备上送的信息不要对其进行 token 校验，上送、心跳之类的接口无 token 放行。"
 *
 * <p>实现要点：
 * <ul>
 *     <li>{@code @Order(1)} — 优先级高于 framework 中 {@code SecurityConfig#securityFilterChain}（无显式 Order，默认 Integer.MAX_VALUE）</li>
 *     <li>{@code securityMatcher("/v1/**")} — 仅匹配接收方端点请求，不影响管理后台 / 登录等既有路径</li>
 *     <li>{@code permitAll()} — 允许所有请求，不做任何 JWT / Session 校验</li>
 *     <li>不注册 {@code JwtAuthenticationTokenFilter} — 这条链不需要鉴权过滤器</li>
 *     <li>{@code SessionCreationPolicy.STATELESS} — 无状态</li>
 *     <li>{@code csrf.disable()} — REST API 常规操作</li>
 * </ul>
 *
 * <p>二期恢复鉴权时，只需将 {@code rx.auth.token-verify-enabled} 设为 true，
 * 并在此链上追加 JWT Filter 或切换为 {@code authenticated()} 即可，客户端零改造。</p>
 */
@Configuration
public class IngestSecurityConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain ingestFilterChain(HttpSecurity http) throws Exception {
        http
                // 仅拦截 /v1/** — 其他请求继续走 framework 的 anyRequest().authenticated() 链
                .securityMatcher("/v1/**")
                // CSRF 禁用（REST API + 无状态）
                .csrf(csrf -> csrf.disable())
                // 禁用 session
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 禁用异常处理（这条链上没有需要认证/授权的路径，不应该触发 entryPoint）
                .exceptionHandling(exception -> exception.disable())
                // 不注册任何 AuthenticationFilter — 完全免鉴权
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());

        return http.build();
    }
}
