package cn.callfans.ingest.api.enums;

/**
 * 上送事件批次的整体体质量分级（服务端评估后返回客户端）
 * - CLEAN：全部字段正常，无敏感词，体质量优秀
 * - LOW_RISK：少量字段可疑 / 轻微异常，建议客户端自查但仍入库
 * - MEDIUM：存在明显可识别风险模式，服务端已做部分入库 + 审计日志
 * - HIGH：高风险批次，敏感命中或大量字段非法，服务端可能整批拒绝或逐条拒绝
 */
public enum BodyQuality {
    CLEAN,
    LOW_RISK,
    MEDIUM,
    HIGH
}
