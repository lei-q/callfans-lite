package cn.callfans.admin.lite.cluster;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 集群任务产物回传：脚本在归属节点执行时调用本机 /social/device/task/{upload|doc/upload|json/upload}/{jobId}，
 * 如果 jobId 是本节点代执行的集群子任务，则代理回发起节点，避免截图/文档/JSON 落错节点或报“任务日志不存在”。
 */
@Component
@Order(2)
public class ClusterOriginTaskFilter extends OncePerRequestFilter {
    private static final Pattern PATH = Pattern.compile("^/social/device/task/(upload|doc/upload|json/upload)/([^/]+)$");

    @Autowired(required = false)
    private LiteClusterRpaController rpa;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
        Matcher m = PATH.matcher(req.getRequestURI());
        if (m.matches() && rpa != null && rpa.proxyOriginUploadIfNeeded(m.group(1), m.group(2), req, resp)) return;
        chain.doFilter(req, resp);
    }
}
