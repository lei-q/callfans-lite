package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 审计日志表（rx_audit_log）
 * 记录敏感词命中、批量拒绝、限流触发、deviceId 黑名单等操作，用于风控事后回溯。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_audit_log")
public class RxAuditLogDO extends BaseDO {

    /** 审计 ID（UUIDv4，主键） */
    @TableId(value = "audit_id", type = IdType.INPUT)
    private String auditId;

    /** 审计类别：SENSITIVE_HIT / RATE_LIMIT / BATCH_REJECT / DEVICE_DISABLE / KILLSWITCH */
    private String auditType;

    /** 设备 ID（关联设备） */
    private String deviceId;

    /** 批次 ID（关联批次，可空） */
    private String batchId;

    /** 事件 ID（关联事件，可空） */
    private String eventId;

    /** 来源 IP */
    private String sourceIp;

    /** User-Agent */
    private String userAgent;

    /** 审计详情（JSON 字符串） */
    private String detail;

    /** 发生时间 */
    private LocalDateTime occurredAt;
}
