package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import com.dtflys.forest.converter.ForestEncoder;
import com.dtflys.forest.http.ForestRequest;
import com.dtflys.forest.http.ForestResponse;
import com.dtflys.forest.interceptor.Interceptor;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * 云 IaaS 开放平台 Forest 拦截器，负责拼接 Base URL 并生成 HMAC-SHA-256 认证头。
 * <p>
 * 处理时机：
 * <ol>
 *     <li>{@link #beforeExecute(ForestRequest)}：把配置的 Base URL 与接口路径拼成最终地址，
 *     并写入 {@code X-API-Algorithm}、{@code X-API-Access-Key}、{@code X-API-Timestamp} 三个头；</li>
 *     <li>{@link #onBodyEncode(ForestRequest, ForestEncoder, byte[])}：请求体序列化完成、发送之前触发，
 *     此时拿到的就是真正要发出去的字节，用它计算 payloadHash 与签名，写入 {@code X-API-Signature}。</li>
 * </ol>
 * <p>
 * Forest 的 okhttp3 / httpclient 后端都是「先构造请求体、再写请求头」，因此在
 * {@code onBodyEncode} 里补充签名头是安全的，签名与实际发送的字节完全一致。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class CloudOpenApiInterceptor implements Interceptor<Object> {

    /**
     * 认证头：签名算法
     */
    private static final String HEADER_ALGORITHM = "X-API-Algorithm";

    /**
     * 认证头：访问密钥
     */
    private static final String HEADER_ACCESS_KEY = "X-API-Access-Key";

    /**
     * 认证头：时间戳
     */
    private static final String HEADER_TIMESTAMP = "X-API-Timestamp";

    /**
     * 认证头：签名
     */
    private static final String HEADER_SIGNATURE = "X-API-Signature";

    /**
     * 拦截器属性名：本次请求参与签名的时间戳
     */
    private static final String ATTR_TIMESTAMP = "cloud.timestamp";

    /**
     * 拦截器属性名：本次请求的接口路径（不含 Base URL）
     */
    private static final String ATTR_PATH = "cloud.path";

    /**
     * 错误响应体在异常信息中的最大保留长度
     */
    private static final int MAX_ERROR_BODY_LENGTH = 500;

    /**
     * 规范化 URI 是否包含 Base URL 里的路径前缀。
     * <p>
     * 文档对 Canonical URI 的定义是「对外绝对路径」，即客户端实际发出的 URL 的绝对路径，
     * 默认按此处理。平台开放接口的 Base URL（{@code https://openapi.vmaos.com}）不带路径前缀，
     * 因此规范化 URI 就是接口路径本身（形如 {@code /open-api/board/query}）；
     * 若 Base URL 配成带前缀的形式（如控制台的 {@code https://cloud.vmaos.com/manage-api}），
     * 而服务端按剥离前缀后的路径验签，则需改为 false。
     */
    @Value("${callfans.cloud.canonical-uri-with-base-path:true}")
    private boolean canonicalUriWithBasePath;

    /**
     * 平台开放接口 Base URL。
     * <p>
     * 注意：控制台页面自身走的是 {@code https://cloud.vmaos.com/manage-api/**}（需要控制台会话鉴权，
     * 用 AK/SK 签名调用会返回 401「未认证或认证已失效」）；开放平台开放接口（OpenAPI）走的是
     * {@code https://openapi.vmaos.com/open-api/**}，两者不要混用。
     */
    @Value("${callfans.cloud.base-url:https://openapi.vmaos.com}")
    private String baseUrl;

    /**
     * 平台签发的 AK，区分大小写
     */
    @Value("${callfans.cloud.access-key:}")
    private String accessKey;

    /**
     * 平台签发的 SK，仅用于本地计算签名，不随请求发送。
     * <p>生产环境通过环境变量注入，禁止硬编码。
     */
    @Value("${callfans.cloud.secret-key:}")
    private String secretKey;

    @Resource
    private CloudApiSigner signer;

    /**
     * 请求发送前：拼接最终地址并写入除签名外的认证头。
     *
     * @param request Forest 请求对象
     * @return true 表示继续执行
     */
    @Override
    public boolean beforeExecute(ForestRequest request) {
        if (StrUtil.isBlank(accessKey) || StrUtil.isBlank(secretKey)) {
            throw new BusinessException("云平台 AK/SK 未配置，无法调用云机接口。请到「运营后台 → 系统管理 → 高性能设置 → 云机平台」填写并保存后重启");
        }
        String path = request.getPath();
        addAttribute(request, ATTR_PATH, path);
        request.setUrl(fullUrl(path));
        request.setContentType(CloudApiSigner.CONTENT_TYPE);
        String timestamp = String.valueOf(System.currentTimeMillis());
        addAttribute(request, ATTR_TIMESTAMP, timestamp);
        request.addHeader(HEADER_ALGORITHM, CloudApiSigner.ALGORITHM);
        request.addHeader(HEADER_ACCESS_KEY, accessKey);
        request.addHeader(HEADER_TIMESTAMP, timestamp);
        return true;
    }

    /**
     * 请求体序列化后、发送前：按实际发送的字节计算签名并写入 {@code X-API-Signature}。
     *
     * @param request     Forest 请求对象
     * @param encoder     序列化器
     * @param encodedData 实际要发送的请求体字节
     * @return 原样返回请求体字节
     */
    @Override
    public byte[] onBodyEncode(ForestRequest request, ForestEncoder encoder, byte[] encodedData) {
        URI uri = request.getURI();
        String timestamp = getAttributeAsString(request, ATTR_TIMESTAMP);
        if (StrUtil.isBlank(timestamp)) {
            timestamp = String.valueOf(System.currentTimeMillis());
            addAttribute(request, ATTR_TIMESTAMP, timestamp);
        }
        String method = request.getType() == null ? "POST" : request.getType().getName();
        String canonicalUri = signer.canonicalUri(pathOf(request, uri));
        String canonicalQuery = signer.canonicalQuery(request.getQueryString());
        String canonicalHost = signer.canonicalHost(uri);
        String contentType = StrUtil.isBlank(request.getContentType()) ? "" : request.getContentType().trim();
        String signature = signer.sign(accessKey, secretKey, timestamp, method,
                canonicalUri, canonicalQuery, canonicalHost, contentType, encodedData);
        request.addHeader(HEADER_SIGNATURE, signature);
        return encodedData;
    }

    /**
     * 响应返回后：HTTP 状态码非 2xx 时按平台错误响应抛出业务异常。
     * <p>
     * 平台错误响应体与成功响应体结构一致（{@code code/message/data/traceId}），
     * 这里直接带上响应体，便于排查签名、权限与参数问题。
     *
     * @param request  Forest 请求对象
     * @param response 平台响应
     */
    @Override
    public void afterExecute(ForestRequest request, ForestResponse response) {
        int status = response.getStatusCode();
        if (status < 400) {
            return;
        }
        String content = response.getContent();
        if (StrUtil.isBlank(content)) {
            content = "无响应体";
        } else if (content.length() > MAX_ERROR_BODY_LENGTH) {
            content = content.substring(0, MAX_ERROR_BODY_LENGTH) + "...";
        }
        throw new BusinessException("云平台接口调用失败，HTTP 状态码 " + status + "：" + content);
    }

    /**
     * 取参与签名的规范化 URI 路径。
     * <p>
     * 默认取对外请求 URL 的绝对路径（含 Base URL 的路径前缀），
     * 配置关闭时退回接口路径本身（不含 Base URL 前缀）。
     *
     * @param request Forest 请求对象
     * @param uri     对外请求地址
     * @return 参与签名的路径
     */
    private String pathOf(ForestRequest request, URI uri) {
        if (canonicalUriWithBasePath) {
            return uri.getPath();
        }
        String path = getAttributeAsString(request, ATTR_PATH);
        return StrUtil.isBlank(path) ? uri.getPath() : path;
    }

    /**
     * 拼接最终请求地址：Base URL + 接口路径。
     *
     * @param path 接口路径，如 {@code /open-api/board/query}
     * @return 完整地址
     */
    private String fullUrl(String path) {
        String prefix = StrUtil.isBlank(baseUrl) ? "" : StrUtil.removeSuffix(baseUrl.trim(), "/");
        if (StrUtil.isBlank(path)) {
            return prefix;
        }
        return prefix + (path.startsWith("/") ? path : "/" + path);
    }
}
