package cn.callfans.ingest.server.infra;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 解析真实客户端 IP。
 *
 * <p>接收方一般部署在 nginx 之后，remoteAddr 是代理地址，因此优先取
 * X-Forwarded-For 的第一段，其次 X-Real-IP，最后回退 remoteAddr。</p>
 */
public final class ClientIpResolver {

    /** 与 rx_device.last_ingest_ip / rx_audit_log.source_ip 列宽保持一致 */
    private static final int MAX_LENGTH = 64;
    private static final String UNKNOWN = "unknown";

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        String ip = firstValid(request.getHeader("X-Forwarded-For"));
        if (ip == null) {
            ip = firstValid(request.getHeader("X-Real-IP"));
        }
        if (ip == null) {
            ip = firstValid(request.getRemoteAddr());
        }
        if (ip == null) {
            return UNKNOWN;
        }
        return ip.length() <= MAX_LENGTH ? ip : ip.substring(0, MAX_LENGTH);
    }

    private static String firstValid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (String part : raw.split(",")) {
            String candidate = part.trim();
            if (!candidate.isEmpty() && !UNKNOWN.equalsIgnoreCase(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
