package cn.callfans.ingest.server.filter;

import cn.callfans.ingest.api.constant.IngestConstants;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.security.DeviceContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.regex.Pattern;

/**
 * 设备 ID 头校验 Filter（v0.2 免 token 核心第一道）
 *
 * <p>职责：</p>
 * <ul>
 *     <li>对所有 /v1/** 请求，校验 X-Device-Id 头存在 + 格式正确（32 位小写 hex）</li>
 *     <li>将 deviceId 写入 {@link DeviceContext}（ThreadLocal）与 MDC（日志关联）</li>
 *     <li>deviceId 非法时直接返回 403 DEVICE_NOT_REGISTERED</li>
 * </ul>
 *
 * <p>order：在 XssFilter(HIGHEST_PRECEDENCE) + RequestIdMdcFilter(HIGHEST+10) +
 * ContentLengthGuardFilter(+20) + GzipLimitFilter(+30) 之后（大约 -100），
 * 在 DispatcherServlet 之前生效。</p>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public class DeviceIdHeaderFilter extends OncePerRequestFilter {

    private static final Pattern DEVICE_PATTERN = Pattern.compile(IngestConstants.DEVICE_ID_REGEX);

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String requestUri = request.getRequestURI();

        // 只拦截 /v1/**，其他请求放行（走 framework 的 SecurityFilterChain）
        if (!requestUri.startsWith("/v1/")) {
            filterChain.doFilter(request, response);
            return;
        }

        String deviceId = request.getHeader(IngestConstants.HEADER_DEVICE_ID);

        // /v1/config GET 可以不带 deviceId（客户端首次拉取）
        boolean isConfigPull = "GET".equalsIgnoreCase(request.getMethod())
                && (requestUri.equals("/v1/config") || requestUri.startsWith("/v1/config?"));

        if (deviceId == null || deviceId.isBlank()) {
            if (isConfigPull) {
                // 配置拉取允许匿名
                MDC.put("deviceId", "anonymous");
                filterChain.doFilter(request, response);
                return;
            }
            writeError(response, HttpServletResponse.SC_FORBIDDEN,
                    ErrorCode.DEVICE_NOT_REGISTERED.getCode(),
                    "X-Device-Id header is required");
            return;
        }

        if (!DEVICE_PATTERN.matcher(deviceId).matches()) {
            writeError(response, HttpServletResponse.SC_FORBIDDEN,
                    ErrorCode.DEVICE_NOT_REGISTERED.getCode(),
                    "X-Device-Id must be 32 lowercase hex chars");
            return;
        }

        // 上下文 + MDC
        DeviceContext.setDeviceId(deviceId);
        MDC.put("deviceId", deviceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            DeviceContext.clear();
        }
    }

    private void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        try (PrintWriter out = response.getWriter()) {
            out.print("{\"httpStatus\":" + status
                    + ",\"code\":\"" + code + "\""
                    + ",\"message\":\"" + escape(message) + "\"}");
        }
    }

    private String escape(String s) {
        if (s == null) return "";
        return s.replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }
}
