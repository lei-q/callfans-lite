package cn.callfans.ingest.api.enums;

/**
 * APP 通知采集 - 接收方业务错误码
 * 契约 §5.8 定义的 HTTP 状态码 + 业务 code 二元组。
 * 设计为枚举而非常量，便于后续扩展 I18N 与 metrics 标签化。
 */
public enum ErrorCode {

    // ========== 400 类：请求结构 / 语义错误 ==========
    INVALID_PAYLOAD(400, "INVALID_PAYLOAD", "请求体结构不合法，缺少必要字段或类型错误"),
    SCHEMA_UNSUPPORTED(400, "SCHEMA_UNSUPPORTED", "schemaVersion 不被当前服务端支持"),
    DIAG_NO_SAMPLES(400, "DIAG_NO_SAMPLES", "诊断模式下必须携带 samples（当前禁正文诊断，400 直接拒绝）"),

    // ========== 401 类：token 缺失 / 失效 ==========
    TOKEN_INVALID(401, "TOKEN_INVALID", "设备 token 缺失、已撤销或已过期，需要重新注册"),

    // ========== 403 类：鉴权 / 权限错误（v0.2 免 token 后主要是设备注册状态） ==========
    DEVICE_NOT_REGISTERED(403, "DEVICE_NOT_REGISTERED", "设备未在注册表登记"),
    DEVICE_DISABLED(403, "DEVICE_DISABLED", "设备已被禁用"),
    DEVICE_ID_MISMATCH(403, "DEVICE_ID_MISMATCH", "body.deviceId 与 X-Device-Id 头不一致"),

    // ========== 404 ==========
    NOT_FOUND(404, "NOT_FOUND", "资源不存在"),

    // ========== 409 类：幂等冲突 ==========
    IDEMPOTENCY_CONFLICT(409, "IDEMPOTENCY_CONFLICT", "同 batchId 指纹不同，疑似重试时变更了 body"),
    EVENT_ID_CONFLICT(409, "EVENT_ID_CONFLICT", "批次内 eventId 与已入库记录冲突"),

    // ========== 413 ==========
    BATCH_TOO_LARGE(413, "BATCH_TOO_LARGE", "批次超过体积 / 条数上限"),

    // ========== 429 ==========
    RATE_LIMITED(429, "RATE_LIMITED", "触发令牌桶限流"),

    // ========== 500 / 503 ==========
    INTERNAL_ERROR(500, "INTERNAL_ERROR", "服务内部错误，请查看服务端日志"),
    SERVICE_UNAVAILABLE(503, "SERVICE_UNAVAILABLE", "接收方暂不可用（killswitch）");

    private final int httpStatus;
    private final String code;
    private final String message;

    ErrorCode(int httpStatus, String code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
