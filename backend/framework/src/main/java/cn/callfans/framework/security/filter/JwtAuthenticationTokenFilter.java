package cn.callfans.framework.security.filter;

import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.StringUtils;
import cn.callfans.framework.web.service.TokenService;

/**
 * token过滤器 验证token有效性
 *
 * @author leiqiang
 */
@Component
public class JwtAuthenticationTokenFilter extends OncePerRequestFilter
{
    @Autowired
    private TokenService tokenService;

    private final String[] paths = {
            "/favicon.ico", "/swagger-resources/**",
            "/webjars/**", "/v2/**", "/swagger-ui.html/**",
            "/doc.html", "/v3/**","/social/oss/view/**",
            "/social/aigc/ocr/**", "/social/oss/**","/social/lark/**",
            "/social/realPhone/**", "/social/device/task/upload/**", "/social/device/task/doc/upload/**",
            // 任务JSON内容上传：同样用固定路径段匹配
            "/social/device/task/json/upload",
            // 任务截图文件流上传：本类用 startsWith(contextPath + path + "/") 匹配，这里必须写到固定路径段
            "/social/device/task/upload/file",
            "/social/fingerprint/**",
            "/social/device/task/ai_log/push",
            "/social/device/task/callback",
            // RPA 登录作业终态回调：RPA 平台无 token，跳过 JWT 解析
            "/social/account/login/callback",
            // 飞书 OAuth 回调由手机浏览器直接打开，请求头没有平台 JWT，跳过解析
            "/social/feishu/oauth/callback",
            "/auth/cloud/",
            "/auth/system/menu/gather",
            "/system/app/list",
            // 设备侧接口（APK 注册/心跳/上送/通知采集）：使用 X-Device-Id + 设备 token 鉴权，
            // 其 Authorization 里的值是 rx_device_token 的不透明串而非平台 JWT，
            // 这里必须跳过，否则每次心跳都会被当成用户 token 解析并打 "Token格式错误: Found: 0"
            "/v1"
    };

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 检查当前请求路径是否在排除列表中
        String requestURI = request.getRequestURI();

        // 更精确的路径匹配
        for (String path : paths) {
            if (requestURI.equals(request.getContextPath() + path) ||
                    requestURI.startsWith(request.getContextPath() + path + "/")) {
                chain.doFilter(request, response);
                return;
            }
        }

        LoginUser loginUser = tokenService.getLoginUser(request);
        if (StringUtils.isNotNull(loginUser) && StringUtils.isNull(SecurityUtils.getAuthentication())) {
            tokenService.verifyToken(loginUser);
            UsernamePasswordAuthenticationToken authenticationToken = new UsernamePasswordAuthenticationToken(loginUser, null, loginUser.getAuthorities());
            authenticationToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authenticationToken);
        }
        chain.doFilter(request, response);
    }
}
