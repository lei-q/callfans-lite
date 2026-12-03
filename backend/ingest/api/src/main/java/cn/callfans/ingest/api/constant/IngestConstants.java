package cn.callfans.ingest.api.constant;

/**
 * APP 通知采集 - 接收方常量
 * 所有技术设计中提及的硬编码值集中管理，便于统一调整与对照。
 *
 * @see <a href="http://172.25.1.217:8081/scm/callfans/callfans-standard">技术设计 §2 硬约束 C-01 ~ C-12</a>
 */
public final class IngestConstants {

    private IngestConstants() {}

    // ========== Schema / 版本 ==========

    /** 当前接收方契约 schema 版本（契约 §2 硬约束） */
    public static final int SCHEMA_VERSION = 1;

    /** 心跳/注册/拉配置 端点使用的路由前缀 */
    public static final String API_PREFIX = "/v1";

    // ========== 限额 / 硬约束 ==========

    /** 单批事件条数上限（契约 C-03：MAX_BATCH_EVENTS） */
    public static final int MAX_BATCH_EVENTS = 50;

    /** 单批压缩后字节上限（C-04：MAX_BATCH_BYTES） */
    public static final int MAX_BATCH_BYTES = 256 * 1024; // 256 KB

    /** 解压后最大允许字节（C-05：MAX_DECOMPRESSED_BYTES）—— 需容纳 base64 图片 */
    public static final int MAX_DECOMPRESSED_BYTES = 2 * 1024 * 1024; // 2 MB

    /** 请求体总长上限（Content-Length 兜底）—— 需容纳 base64 图片 */
    public static final int MAX_CONTENT_LENGTH = 2 * 1024 * 1024; // 2 MB

    /** 压缩比上限（C-06：MAX_COMPRESSION_RATIO） */
    public static final int MAX_COMPRESSION_RATIO = 50;

    /** 单条诊断采样样本数上限 */
    public static final int MAX_DIAG_SAMPLES = 20;

    /** 事件过期判定（秒）：事件 timestamp 与服务器时间差 > 此值视为过期 */
    public static final long EVENT_EXPIRE_SECONDS = 7 * 24 * 3600L; // 7 天

    /** 事件/批次保留 TTL（天） */
    public static final int TTL_DAYS = 7;

    /** 心跳静默间隔（毫秒）：5 分钟内重复心跳静默返回 204 */
    public static final long HEARTBEAT_MIN_INTERVAL_MS = 5 * 60 * 1000L;

    // ========== DeviceId / EventId 正则 ==========

    /** 设备 ID：32 位小写 hex（契约 §3.1） */
    public static final String DEVICE_ID_REGEX = "^[0-9a-f]{32}$";

    /** 事件 ID：64 位小写 hex（SHA-256 hex） */
    public static final String EVENT_ID_REGEX = "^[0-9a-f]{64}$";

    /** Batch ID：32 位小写 hex（UUIDv4 去掉连字符） */
    public static final String BATCH_ID_REGEX = "^[0-9a-f]{32}$";

    // ========== 限流默认值 ==========

    /** 设备令牌桶：每秒 20 个，突发 60 */
    public static final int RATE_DEVICE_PER_SEC = 20;
    public static final int RATE_DEVICE_BURST = 60;

    /** IP 令牌桶：每秒 120 个，突发 240 */
    public static final int RATE_IP_PER_SEC = 120;
    public static final int RATE_IP_BURST = 240;

    /** 全局令牌桶：每秒 5000 个，突发 10000 */
    public static final int RATE_GLOBAL_PER_SEC = 5000;
    public static final int RATE_GLOBAL_BURST = 10000;

    // ========== Header 名称 ==========

    /** 设备 ID 上游头 */
    public static final String HEADER_DEVICE_ID = "X-Device-Id";

    /** 幂等批次 ID 头（契约 §5.2） */
    public static final String HEADER_BATCH_ID = "X-Batch-Id";

    /** 客户端事件总条数头（契约 §5.2：用于指纹校验） */
    public static final String HEADER_EVENT_COUNT = "X-Event-Count";

    /** 调试/诊断模式开关头 */
    public static final String HEADER_DIAG = "X-Diag-Mode";

    /** 响应 ETag 前缀："v{configVersion}" */
    public static final String ETAG_PREFIX = "v";

    /** 心跳 Redis 键前缀：rx:hb:{deviceId} */
    public static final String HB_KEY_PREFIX = "rx:hb:";

    /** 幂等 Redis 键前缀：rx:idem:{batchId} */
    public static final String IDEM_KEY_PREFIX = "rx:idem:";

    // ========== Jackson StreamReadConstraints ==========

    /** 解析深度上限 */
    public static final int JACKSON_MAX_DEPTH = 8;

    /** 单字符串长度上限（字节）—— 需容纳其他服务组件上报的 base64 图片 */
    public static final int JACKSON_MAX_STRING_LENGTH = 1024 * 1024; // 1 MB

    /** 单个数字位数上限 */
    public static final int JACKSON_MAX_NUMBER_LENGTH = 32;

    /** 属性名长度上限 */
    public static final int JACKSON_MAX_NAME_LENGTH = 256;
}
