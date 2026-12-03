package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 云开放平台签名器单元测试。
 * <p>
 * 期望签名由独立的 Python 实现（hashlib/hmac）对同一份规范化串计算得出，
 * 用于交叉验证 Java 侧的规范化串拼接与 HMAC 计算结果一致。
 *
 * @author everyBody
 */
class CloudApiSignerTest {

    private static final String ACCESS_KEY = "AKKM-TEST-ACCESS-KEY";

    /**
     * 测试用 SK：32 字节原始密钥的 Base64URL 无填充编码
     */
    private static final String SECRET_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY";

    private static final String TIMESTAMP = "1700000000000";

    private final CloudApiSigner signer = new CloudApiSigner();

    @Test
    @DisplayName("规范化串按 9 段用 LF 连接且结尾不带换行")
    void buildCanonicalRequestJoinsNineFieldsWithLineFeed() {
        String canonical = signer.buildCanonicalRequest(ACCESS_KEY, TIMESTAMP, "POST",
                "/open-api/board/query", "", "cloud.example.com", "application/json",
                "{}".getBytes(StandardCharsets.UTF_8));

        String[] lines = canonical.split("\n", -1);
        assertEquals(9, lines.length);
        assertEquals("HMAC-SHA-256", lines[0]);
        assertEquals(ACCESS_KEY, lines[1]);
        assertEquals(TIMESTAMP, lines[2]);
        assertEquals("POST", lines[3]);
        assertEquals("/open-api/board/query", lines[4]);
        assertEquals("", lines[5]);
        assertEquals("cloud.example.com", lines[6]);
        assertEquals("application/json", lines[7]);
        assertEquals("44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a", lines[8]);
        assertTrue(!canonical.endsWith("\n"), "规范化串结尾不应带换行");
    }

    @Test
    @DisplayName("签名结果与独立实现一致")
    void signMatchesIndependentImplementation() {
        String signature = signer.sign(ACCESS_KEY, SECRET_KEY, TIMESTAMP, "POST",
                "/open-api/board/query", "", "cloud.example.com", "application/json",
                "{}".getBytes(StandardCharsets.UTF_8));

        assertEquals("c7353e00bfaae84ced237d1a8d811c5ae2048831a97b0be93fc1505d5e298c6f", signature);
    }

    @Test
    @DisplayName("请求体不同则签名不同")
    void signChangesWithBody() {
        String first = signer.sign(ACCESS_KEY, SECRET_KEY, TIMESTAMP, "POST",
                "/open-api/board/query", "", "cloud.example.com", "application/json",
                "{}".getBytes(StandardCharsets.UTF_8));
        String second = signer.sign(ACCESS_KEY, SECRET_KEY, TIMESTAMP, "POST",
                "/open-api/board/query", "", "cloud.example.com", "application/json",
                "{\"size\":20}".getBytes(StandardCharsets.UTF_8));

        assertTrue(!first.equals(second));
    }

    @Test
    @DisplayName("规范化 URI：先解码再按 RFC3986 编码，斜杠保留")
    void canonicalUriDecodesThenEncodes() {
        assertEquals("/open-api/board/query", signer.canonicalUri("/open-api/board/query"));
        assertEquals("/open-api/a%20b/c%2Bd", signer.canonicalUri("/open-api/a b/c+d"));
        assertEquals("/open-api/x%20y", signer.canonicalUri("/open-api/x%20y"));
        assertEquals("/open-api/%E4%B8%AD%E6%96%87", signer.canonicalUri("/open-api/中文"));
    }

    @Test
    @DisplayName("规范化查询串：按名称再按值升序排列")
    void canonicalQuerySortsByNameThenValue() {
        assertEquals("", signer.canonicalQuery(null));
        assertEquals("", signer.canonicalQuery(""));
        assertEquals("a=0&a=1&b=2", signer.canonicalQuery("b=2&a=1&a=0"));
        assertEquals("name=a%20b", signer.canonicalQuery("name=a%20b"));
        assertEquals("k=%E4%B8%AD", signer.canonicalQuery("k=%E4%B8%AD"));
        // 每个参数统一按 name=value 形式输出，无值的参数取空值
        assertEquals("flag=", signer.canonicalQuery("flag"));
    }

    @Test
    @DisplayName("规范化 Host：小写并去掉默认端口")
    void canonicalHostLowercasesAndDropsDefaultPort() {
        assertEquals("cloud.example.com",
                signer.canonicalHost(URI.create("https://cloud.example.com/open-api/board/query")));
        assertEquals("cloud.example.com",
                signer.canonicalHost(URI.create("https://Cloud.Example.com:443/open-api/board/query")));
        assertEquals("cloud.example.com",
                signer.canonicalHost(URI.create("http://cloud.example.com:80/open-api/board/query")));
        assertEquals("cloud.example.com:8443",
                signer.canonicalHost(URI.create("https://cloud.example.com:8443/open-api/board/query")));
    }

    @Test
    @DisplayName("SK 按 Base64URL 无填充解码为 32 字节")
    void decodeSecretReturns32Bytes() {
        byte[] key = signer.decodeSecret(SECRET_KEY);

        assertEquals(32, key.length);
        assertEquals("0123456789abcdef0123456789abcdef", new String(key, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("SK 长度不合法时抛出业务异常")
    void decodeSecretRejectsWrongLength() {
        assertThrows(BusinessException.class, () -> signer.decodeSecret("c2hvcnQ="));
    }
}
