package cn.callfans.ingest.server.filter;

import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.config.IngestProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.zip.GZIPInputStream;

/**
 * 请求体 gzip 解压 Filter（契约 §1 公共约定：请求体 &gt; 4KB 时必须支持 Content-Encoding: gzip）
 *
 * <p>职责：</p>
 * <ul>
 *     <li>仅处理 /v1/** 的写请求；未声明 gzip 的请求只做 Content-Length 上限校验</li>
 *     <li>gzip 请求解压后重新包装为可读请求，下游按明文 JSON 处理</li>
 *     <li>解压后超过 rx.payload.max-decompressed-bytes（默认 1MB）</li>
 *     <li>压缩比超过 rx.payload.max-compression-ratio（默认 50）</li>
 *     <li>压缩后 Content-Length 超过 rx.security-headers.max-content-length（默认 256KB）</li>
 *     <li>以上任一超限返回 413 BATCH_TOO_LARGE</li>
 * </ul>
 *
 * <p>order：在 XssFilter(HIGHEST_PRECEDENCE，已排除 /v1/**) 之后、
 * DeviceIdHeaderFilter(+40) 之前，保证校验头时请求体已完成解压。</p>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
@RequiredArgsConstructor
public class GzipRequestFilter extends OncePerRequestFilter {

    private static final String ENCODING_HEADER = HttpHeaders.CONTENT_ENCODING;
    private static final String GZIP = "gzip";
    private static final String IDENTITY = "identity";

    private final IngestProperties properties;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String declared = request.getHeader(ENCODING_HEADER);
        boolean gzip = declared != null
                && !declared.isBlank()
                && !IDENTITY.equalsIgnoreCase(declared.trim());

        if (gzip && !properties.getSecurityHeaders().isAllowGzip()) {
            writeError(response, HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE,
                    ErrorCode.INVALID_PAYLOAD.getCode(), "Content-Encoding gzip is disabled");
            return;
        }
        if (gzip && !GZIP.equalsIgnoreCase(declared.trim())) {
            writeError(response, HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE,
                    ErrorCode.INVALID_PAYLOAD.getCode(), "unsupported Content-Encoding: " + declared);
            return;
        }

        long contentLength = request.getContentLengthLong();
        int maxContentLength = properties.getSecurityHeaders().getMaxContentLength();
        if (contentLength > maxContentLength) {
            log.warn("[GzipRequestFilter] 请求体超限 uri={} contentLength={} max={}",
                    request.getRequestURI(), contentLength, maxContentLength);
            writeError(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE,
                    ErrorCode.BATCH_TOO_LARGE.getCode(), "request body exceeds " + maxContentLength + " bytes");
            return;
        }

        if (!gzip) {
            filterChain.doFilter(request, response);
            return;
        }

        byte[] body;
        try {
            body = decompress(request, contentLength);
        } catch (PayloadTooLargeException e) {
            log.warn("[GzipRequestFilter] 解压超限 uri={} reason={}", request.getRequestURI(), e.getMessage());
            writeError(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE,
                    ErrorCode.BATCH_TOO_LARGE.getCode(), e.getMessage());
            return;
        } catch (IOException e) {
            log.warn("[GzipRequestFilter] gzip 解压失败 uri={} reason={}", request.getRequestURI(), e.getMessage());
            writeError(response, HttpServletResponse.SC_BAD_REQUEST,
                    ErrorCode.INVALID_PAYLOAD.getCode(), "gzip body decode failed");
            return;
        }

        filterChain.doFilter(new GzipRequestWrapper(request, body), response);
    }

    private byte[] decompress(HttpServletRequest request, long compressedLength) throws IOException {
        int maxDecompressed = properties.getPayload().getMaxDecompressedBytes();
        long maxRatio = properties.getPayload().getMaxCompressionRatio();

        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxDecompressed, 64 * 1024));
        byte[] buffer = new byte[8192];
        long total = 0L;
        try (GZIPInputStream gzip = new GZIPInputStream(request.getInputStream())) {
            int read;
            while ((read = gzip.read(buffer)) > 0) {
                total += read;
                if (total > maxDecompressed) {
                    throw new PayloadTooLargeException(
                            "decompressed body exceeds " + maxDecompressed + " bytes");
                }
                if (compressedLength > 0 && total > compressedLength * maxRatio) {
                    throw new PayloadTooLargeException(
                            "compression ratio exceeds " + maxRatio);
                }
                out.write(buffer, 0, read);
            }
        }
        return out.toByteArray();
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

    private String escape(String value) {
        if (value == null) return "";
        return value.replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }

    /** 解压后请求体超限，由调用方转换为 413。 */
    private static final class PayloadTooLargeException extends IOException {
        PayloadTooLargeException(String message) {
            super(message);
        }
    }

    /** 把解压后的字节重新包装为可读请求，同时隐藏 Content-Encoding。 */
    private static final class GzipRequestWrapper extends HttpServletRequestWrapper {

        private final byte[] body;

        GzipRequestWrapper(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // 同步 MVC 不使用异步读取
                }

                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] bytes, int offset, int length) {
                    return in.read(bytes, offset, length);
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(new ByteArrayInputStream(body), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        @Override
        public String getHeader(String name) {
            if (ENCODING_HEADER.equalsIgnoreCase(name)) return null;
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if (ENCODING_HEADER.equalsIgnoreCase(name)) return Collections.emptyEnumeration();
            return super.getHeaders(name);
        }
    }
}
