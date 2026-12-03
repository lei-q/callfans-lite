package cn.callfans.ingest.api.enums;

/**
 * 单条事件被拒绝的原因（契约 §5.3 rejected 数组 reason 字段）
 * 判定优先级（技术设计 §5.2）：
 *   结构非法(400 整批) > 批内重复 > 字段非法 > 过期 > 敏感 > 已存在(duplicates) > 入库
 */
public enum RejectReason {
    /** 字段缺失 / 类型不符 / deviceId 与头不一致等 */
    INVALID_FIELD,
    /** schemaVersion 不支持 */
    SCHEMA_UNSUPPORTED,
    /** 事件 timestamp 距当前服务器时间 > 7 天 */
    EVENT_EXPIRED,
    /** WordTree DFA 命中敏感词（验证码/银行卡/密码/password/otp 等） */
    SENSITIVE_REJECTED,
    /** 同批内 eventId 重复 */
    DUPLICATE_IN_BATCH,
    /** 事件入库唯一键冲突（历史 batch 已上送过） */
    EVENT_ID_CONFLICT
}
