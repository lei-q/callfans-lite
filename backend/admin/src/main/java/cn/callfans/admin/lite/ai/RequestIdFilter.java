package cn.callfans.admin.lite.ai;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/** 给每次请求生成/透传 X-Request-Id，写入 MDC 与请求属性，响应头带回前端用于关联后端异常上下文。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestIdFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Request-Id";
    public static final String ATTR = "callfans.requestId";

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
        String id = req.getHeader(HEADER);
        if (id == null || !id.matches("[A-Za-z0-9_-]{8,64}")) id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        req.setAttribute(ATTR, id);
        MDC.put("requestId", id);
        resp.setHeader(HEADER, id);
        try {
            chain.doFilter(req, resp);
        } finally {
            MDC.remove("requestId");
        }
    }
}
