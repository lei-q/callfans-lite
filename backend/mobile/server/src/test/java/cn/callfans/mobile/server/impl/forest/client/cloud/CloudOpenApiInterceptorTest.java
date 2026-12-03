package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.exception.BusinessException;
import com.dtflys.forest.config.ForestConfiguration;
import com.dtflys.forest.http.ForestRequest;
import com.dtflys.forest.http.ForestRequestType;
import com.dtflys.forest.reflection.ForestMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 云开放平台 Forest 拦截器单元测试。
 * <p>
 * 期望签名由测试内用 JDK 原语（MessageDigest/Mac）独立拼装规范化串后计算得出，
 * 用于验证拦截器拼出的地址、认证头与签名内容是否与文档规则一致。
 *
 * @author everyBody
 */
class CloudOpenApiInterceptorTest {

    private static final String ACCESS_KEY = "AKKM-TEST-ACCESS-KEY";

    /**
     * 测试用 SK：32 字节原始密钥的 Base64URL 无填充编码
     */
    private static final String SECRET_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY";

    private static final String BASE_URL = "https://openapi.vmaos.com";

    private static final String BASE_URL_WITH_PATH = "https://cloud.vmaos.com/manage-api";

    private static final String INTERFACE_PATH = "/open-api/board/query";

    private CloudOpenApiInterceptor interceptor;

    @BeforeEach
    void setUp() throws Exception {
        interceptor = new CloudOpenApiInterceptor();
        setField("baseUrl", BASE_URL);
        setField("accessKey", ACCESS_KEY);
        setField("secretKey", SECRET_KEY);
        setField("canonicalUriWithBasePath", true);
        setField("signer", new CloudApiSigner());
    }

    @Test
    @DisplayName("请求前拼接完整地址并写入除签名外的认证头")
    void beforeExecuteBuildsUrlAndAuthHeaders() throws Exception {
        ForestRequest<Object> request = newRequest();

        assertTrue(interceptor.beforeExecute(request));

        assertEquals(BASE_URL + INTERFACE_PATH, request.getUrl());
        assertEquals("HMAC-SHA-256", request.getHeaderValue("X-API-Algorithm"));
        assertEquals(ACCESS_KEY, request.getHeaderValue("X-API-Access-Key"));
        assertNotNull(request.getHeaderValue("X-API-Timestamp"));
        assertEquals("application/json", request.getContentType());
    }

    @Test
    @DisplayName("签名按对外绝对路径计算且覆盖实际发送的请求体")
    void onBodyEncodeSignsOutboundAbsolutePath() throws Exception {
        ForestRequest<Object> request = newRequest();
        interceptor.beforeExecute(request);
        byte[] body = "{\"scroller\":{\"cursor\":null,\"size\":20}}".getBytes(StandardCharsets.UTF_8);

        interceptor.onBodyEncode(request, null, body);

        String timestamp = request.getHeaderValue("X-API-Timestamp");
        // 规范化 URI 取对外请求地址的绝对路径，开放接口 Base URL 不带路径前缀，即接口路径本身
        String expected = expectedSignature(timestamp, INTERFACE_PATH, body, "openapi.vmaos.com");
        assertEquals(expected, request.getHeaderValue("X-API-Signature"));
    }

    @Test
    @DisplayName("Base URL 带路径前缀时规范化 URI 含该前缀")
    void onBodyEncodeSignsPathWithBasePrefix() throws Exception {
        setField("baseUrl", BASE_URL_WITH_PATH);
        ForestRequest<Object> request = newRequest();
        interceptor.beforeExecute(request);
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);

        interceptor.onBodyEncode(request, null, body);

        String timestamp = request.getHeaderValue("X-API-Timestamp");
        String expected = expectedSignature(timestamp, "/manage-api" + INTERFACE_PATH, body, "cloud.vmaos.com");
        assertEquals(expected, request.getHeaderValue("X-API-Signature"));
    }

    @Test
    @DisplayName("关闭开关后签名按接口路径计算")
    void onBodyEncodeSignsInterfacePathWhenSwitchedOff() throws Exception {
        setField("canonicalUriWithBasePath", false);
        ForestRequest<Object> request = newRequest();
        interceptor.beforeExecute(request);
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);

        interceptor.onBodyEncode(request, null, body);

        String timestamp = request.getHeaderValue("X-API-Timestamp");
        String expected = expectedSignature(timestamp, INTERFACE_PATH, body, "openapi.vmaos.com");
        assertEquals(expected, request.getHeaderValue("X-API-Signature"));
    }

    @Test
    @DisplayName("AK/SK 未配置时抛出业务异常")
    void beforeExecuteRejectsMissingCredentials() throws Exception {
        setField("accessKey", "");
        ForestRequest<Object> request = newRequest();

        assertThrows(BusinessException.class, () -> interceptor.beforeExecute(request));
    }

    private ForestRequest<Object> newRequest() throws NoSuchMethodException {
        ForestConfiguration configuration = ForestConfiguration.getDefaultConfiguration();
        // Forest 的请求地址渲染依赖 ForestMethod，这里用一个空接口的方法构造一个最小可用的 ForestMethod
        ForestMethod<Object> method = new ForestMethod<>(null, configuration, DummyApi.class.getMethod("noop"));
        ForestRequest<Object> request = new ForestRequest<>(configuration, method, new Object[0]);
        request.setUrl(INTERFACE_PATH);
        request.setType(ForestRequestType.POST);
        return request;
    }

    /**
     * 仅用于构造测试用 {@link ForestMethod} 的空接口
     */
    private interface DummyApi {

        /**
         * 空方法
         */
        void noop();
    }

    /**
     * 用 JDK 原语独立计算期望签名。
     *
     * @param timestamp    参与签名的时间戳
     * @param canonicalUri 规范化 URI
     * @param body         实际发送的请求体字节
     * @param host         对外请求 Host
     * @return 64 位小写十六进制签名
     * @throws Exception 计算摘要或 HMAC 失败
     */
    private String expectedSignature(String timestamp, String canonicalUri, byte[] body, String host) throws Exception {
        String bodyHash = hex(MessageDigest.getInstance("SHA-256").digest(body));
        String canonical = String.join("\n",
                "HMAC-SHA-256", ACCESS_KEY, timestamp, "POST", canonicalUri, "",
                host, "application/json", bodyHash);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(SECRET_KEY), "HmacSHA256"));
        return hex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
    }

    private String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private void setField(String name, Object value) throws Exception {
        Field field = CloudOpenApiInterceptor.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(interceptor, value);
    }
}
