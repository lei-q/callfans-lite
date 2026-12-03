package cn.callfans.ingest.server.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import static cn.callfans.ingest.api.constant.IngestConstants.*;

/**
 * APP 通知采集 - 接收方自定义配置
 * 所有 /v1/** 相关开关、阈值、密钥集中管理，默认值与契约硬约束一致。
 *
 * <p>使用方法：在 *.yaml 中按 {@code rx.xxx} 前缀配置，例如：
 * <pre>
 * rx:
 *   auth:
 *     token-verify-enabled: true  # 校验 Authorization: Bearer &lt;tokenId&gt;
 *   security:
 *     aes-key-b64: ${RX_AES_KEY_B64:}  # 密钥从环境变量注入
 *     aes-enabled: true
 *   rate-limit:
 *     device-per-sec: 20
 *     device-burst: 60
 *     ip-per-sec: 120
 *     ip-burst: 240
 *     global-per-sec: 5000
 *     global-burst: 10000
 *   payload:
 *     max-batch-bytes: 262144
 *     max-decompressed-bytes: 2097152
 *     max-compression-ratio: 50
 *     max-batch-events: 50
 *     jackson-max-depth: 8
 *     jackson-max-string-length: 1048576
 *   heartbeat:
 *     min-interval-ms: 300000
 *     ttl-seconds: 300
 *   diag:
 *     allow-non-empty: false
 *   retention:
 *     event-ttl-days: 7
 *     batch-ttl-days: 7
 *   security-headers:
 *     allow-gzip: true
 *     max-content-length: 2097152
 * </pre>
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "rx")
public class IngestProperties {

    /** 鉴权开关：v0.2 默认 false，二期恢复鉴权时设为 true */
    private Auth auth = new Auth();

    /** 加密相关 */
    private Security security = new Security();

    /** 限流阈值 */
    private RateLimit rateLimit = new RateLimit();

    /** 载荷大小限制（覆盖契约 C-03~C-06） */
    private Payload payload = new Payload();

    /** 心跳参数 */
    private Heartbeat heartbeat = new Heartbeat();

    /** 诊断开关（默认禁正文） */
    private Diag diag = new Diag();

    /** 保留策略 */
    private Retention retention = new Retention();

    /** 请求安全（gzip/Content-Length 等） */
    private SecurityHeaders securityHeaders = new SecurityHeaders();

    /** Killswitch：true 时所有 /v1/** 返回 503 SERVICE_UNAVAILABLE */
    private boolean killswitch = false;

    /** 审计日志异步队列容量 */
    private int auditQueueCapacity = 1024;

    @Data
    public static class Auth {
        /** 是否强制校验 Authorization 头（默认开启，缺失/失效返回 401 TOKEN_INVALID） */
        private boolean tokenVerifyEnabled = true;
        /** 是否强制校验 deviceId 头必须存在（永远 true，除非调试） */
        private boolean deviceIdHeaderRequired = true;
    }

    @Data
    public static class Security {
        /** AES-256-GCM 密钥（Base64，环境变量注入 RX_AES_KEY_B64） */
        private String aesKeyB64 = "";
        /** 是否启用客户端加密提交（false 时允许明文） */
        private boolean aesEnabled = true;
    }

    @Data
    public static class RateLimit {
        private int devicePerSec = RATE_DEVICE_PER_SEC;
        private int deviceBurst = RATE_DEVICE_BURST;
        private int ipPerSec = RATE_IP_PER_SEC;
        private int ipBurst = RATE_IP_BURST;
        private int globalPerSec = RATE_GLOBAL_PER_SEC;
        private int globalBurst = RATE_GLOBAL_BURST;
    }

    @Data
    public static class Payload {
        /** 压缩后最大字节数（默认 256KB） */
        private int maxBatchBytes = MAX_BATCH_BYTES;
        /** 解压后最大字节数（默认 1MB） */
        private int maxDecompressedBytes = MAX_DECOMPRESSED_BYTES;
        /** 压缩比上限（默认 50） */
        private int maxCompressionRatio = MAX_COMPRESSION_RATIO;
        /** 单批事件条数上限 */
        private int maxBatchEvents = MAX_BATCH_EVENTS;

        // Jackson StreamReadConstraints
        private int jacksonMaxDepth = JACKSON_MAX_DEPTH;
        private int jacksonMaxStringLength = JACKSON_MAX_STRING_LENGTH;
        private int jacksonMaxNumberLength = JACKSON_MAX_NUMBER_LENGTH;
        private int jacksonMaxNameLength = JACKSON_MAX_NAME_LENGTH;
    }

    @Data
    public static class Heartbeat {
        /** 两次心跳最小间隔（毫秒，5 分钟内重复返回 204） */
        private long minIntervalMs = HEARTBEAT_MIN_INTERVAL_MS;
        /** Redis 心跳 key 过期时间（秒） */
        private long ttlSeconds = 300L;
    }

    @Data
    public static class Diag {
        /** 是否允许非空 samples 入库（默认禁正文） */
        private boolean allowNonEmpty = false;
    }

    @Data
    public static class Retention {
        /** 事件保留天数 */
        private int eventTtlDays = TTL_DAYS;
        /** 批次保留天数 */
        private int batchTtlDays = TTL_DAYS;
    }

    @Data
    public static class SecurityHeaders {
        /** 是否允许 gzip 压缩请求 */
        private boolean allowGzip = true;
        /** 请求 Content-Length 硬上限（字节）：需容纳 base64 图片 */
        private int maxContentLength = MAX_CONTENT_LENGTH;
    }
}
