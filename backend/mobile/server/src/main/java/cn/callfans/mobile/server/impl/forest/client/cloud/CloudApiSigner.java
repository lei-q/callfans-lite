package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * 云 IaaS 开放平台请求签名器（HMAC-SHA-256）。
 * <p>
 * 规范化串共 9 段，按顺序用单个 {@code LF} 连接，最后一行后不加换行：
 * <pre>
 * Algorithm \n
 * AccessKey \n
 * Timestamp \n
 * HTTP Method \n
 * Canonical URI \n
 * Canonical Query \n
 * Canonical Host \n
 * Content-Type \n
 * SHA256(原始请求 Body)
 * </pre>
 * <p>
 * 签名 {@code signature = lowerHex(HMAC-SHA256(signingKey, canonicalRequest))}，
 * 其中 {@code signingKey} 是 SK 按 Base64URL 无填充解码后的 32 字节原始密钥。
 * SK 只在本地参与计算，绝不随请求发送。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class CloudApiSigner {

    /**
     * 签名算法标识，固定值
     */
    public static final String ALGORITHM = "HMAC-SHA-256";

    /**
     * 固定的内容类型
     */
    public static final String CONTENT_TYPE = "application/json";

    /**
     * SK 解码后的字节长度（文档约定 32 字节）
     */
    private static final int SECRET_BYTES = 32;

    /**
     * 规范化串的字段数量
     */
    private static final int CANONICAL_FIELDS = 9;

    /**
     * 计算请求签名。
     *
     * @param accessKey      平台签发的 AK
     * @param secretKey      平台签发的 SK
     * @param timestamp      参与签名的十进制毫秒时间戳
     * @param httpMethod     HTTP 方法，大写
     * @param canonicalUri   规范化 URI
     * @param canonicalQuery 规范化查询串，无查询参数时为空串
     * @param canonicalHost  规范化 Host
     * @param contentType    请求内容类型
     * @param body           实际发送的请求体字节，无请求体时为空数组
     * @return 64 位小写十六进制签名
     */
    public String sign(String accessKey, String secretKey, String timestamp, String httpMethod,
                       String canonicalUri, String canonicalQuery, String canonicalHost,
                       String contentType, byte[] body) {
        String canonicalRequest = buildCanonicalRequest(accessKey, timestamp, httpMethod,
                canonicalUri, canonicalQuery, canonicalHost, contentType, body);
        byte[] signingKey = decodeSecret(secretKey);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            return toHex(mac.doFinal(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new BusinessException("计算云平台请求签名失败：" + e.getMessage());
        }
    }

    /**
     * 按文档顺序拼接待签名的规范化串。
     *
     * @param accessKey      平台签发的 AK
     * @param timestamp      参与签名的十进制毫秒时间戳
     * @param httpMethod     HTTP 方法，大写
     * @param canonicalUri   规范化 URI
     * @param canonicalQuery 规范化查询串
     * @param canonicalHost  规范化 Host
     * @param contentType    请求内容类型
     * @param body           实际发送的请求体字节
     * @return 规范化串
     */
    public String buildCanonicalRequest(String accessKey, String timestamp, String httpMethod,
                                        String canonicalUri, String canonicalQuery, String canonicalHost,
                                        String contentType, byte[] body) {
        String[] fields = new String[CANONICAL_FIELDS];
        fields[0] = ALGORITHM;
        fields[1] = accessKey;
        fields[2] = timestamp;
        fields[3] = httpMethod;
        fields[4] = canonicalUri;
        fields[5] = canonicalQuery;
        fields[6] = canonicalHost;
        fields[7] = contentType;
        fields[8] = sha256Hex(body);
        return String.join("\n", fields);
    }

    /**
     * 规范化 URI：每段先解码百分号转义，再按 UTF-8 字节做 RFC 3986 编码（十六进制大写），{@code /} 不编码。
     *
     * @param path 接口绝对路径
     * @return 规范化后的 URI
     */
    public String canonicalUri(String path) {
        if (StrUtil.isBlank(path)) {
            return "/";
        }
        String[] parts = path.split("/", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(rfc3986Encode(percentDecode(parts[i])));
        }
        return sb.toString();
    }

    /**
     * 规范化查询串：参数名和值先解码百分号转义，再按 UTF-8 字节做 RFC 3986 编码，
     * 先按编码后的名称、再按编码后的值升序排列，以 {@code name=value} 和 {@code &} 连接。
     *
     * @param queryString 原始查询串，无查询参数时为空串或 null
     * @return 规范化后的查询串
     */
    public String canonicalQuery(String queryString) {
        if (StrUtil.isBlank(queryString)) {
            return "";
        }
        List<String[]> pairs = new ArrayList<>();
        for (String part : queryString.split("&")) {
            if (part.isEmpty()) {
                continue;
            }
            int idx = part.indexOf('=');
            String name = idx < 0 ? part : part.substring(0, idx);
            String value = idx < 0 ? "" : part.substring(idx + 1);
            pairs.add(new String[]{rfc3986Encode(percentDecode(name)), rfc3986Encode(percentDecode(value))});
        }
        pairs.sort((a, b) -> {
            int cmp = a[0].compareTo(b[0]);
            return cmp != 0 ? cmp : a[1].compareTo(b[1]);
        });
        StringBuilder sb = new StringBuilder();
        for (String[] pair : pairs) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(pair[0]).append('=').append(pair[1]);
        }
        return sb.toString();
    }

    /**
     * 规范化 Host：小写、去掉默认端口、不含协议与路径。
     *
     * @param uri 请求地址
     * @return 规范化后的 Host
     */
    public String canonicalHost(URI uri) {
        String host = uri.getHost();
        if (StrUtil.isBlank(host)) {
            host = uri.getAuthority();
        }
        host = host.toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        if (port == (https ? 443 : 80)) {
            port = -1;
        }
        return port == -1 ? host : host + ":" + port;
    }

    /**
     * 计算 SHA-256 并输出小写十六进制。
     *
     * @param bytes 待计算字节
     * @return 64 位小写十六进制字符串
     */
    public String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return toHex(digest.digest(null == bytes ? new byte[0] : bytes));
        } catch (Exception e) {
            throw new BusinessException("计算 SHA-256 失败：" + e.getMessage());
        }
    }

    /**
     * SK 按 Base64URL 无填充解码为原始密钥字节。
     *
     * @param sk 平台签发的 SK
     * @return 解码后的密钥字节
     */
    public byte[] decodeSecret(String sk) {
        String normalized = StrUtil.trim(sk);
        int remainder = normalized.length() % 4;
        if (remainder == 2) {
            normalized = normalized + "==";
        } else if (remainder == 3) {
            normalized = normalized + "=";
        }
        byte[] key;
        try {
            key = Base64.getUrlDecoder().decode(normalized);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("云平台 SK 不是合法的 Base64URL 编码");
        }
        if (key.length != SECRET_BYTES) {
            throw new BusinessException("云平台 SK 解码后长度应为 " + SECRET_BYTES + " 字节，实际为 " + key.length + " 字节");
        }
        return key;
    }

    /**
     * 百分号转义解码。
     *
     * @param segment 待解码片段
     * @return 解码后的片段
     */
    private String percentDecode(String segment) {
        if (!segment.contains("%")) {
            return segment;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(segment.length());
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '%' && i + 2 < segment.length()) {
                int hi = Character.digit(segment.charAt(i + 1), 16);
                int lo = Character.digit(segment.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) + lo);
                    i += 2;
                    continue;
                }
            }
            byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
            out.write(bytes, 0, bytes.length);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * RFC 3986 编码：仅 {@code A-Z a-z 0-9 - . _ ~} 不编码，其余按 UTF-8 字节百分号编码（十六进制大写）。
     *
     * @param segment 待编码片段
     * @return 编码结果
     */
    private String rfc3986Encode(String segment) {
        byte[] bytes = segment.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }

    /**
     * 字节数组转小写十六进制。
     *
     * @param bytes 待转换字节
     * @return 小写十六进制字符串
     */
    private String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
