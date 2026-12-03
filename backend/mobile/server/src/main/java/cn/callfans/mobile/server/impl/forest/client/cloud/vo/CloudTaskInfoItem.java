package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;


/**
 * 单个任务信息（OpenAPI schema: TaskInfoItem）。
 * <p>
 * 沿用任务查询公开字段并返回脱敏后的 result 对象；无结果时 result 为 null，不返回 content。
 * 所有键固定存在，缺失关联或无采集值时为 null。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudTaskInfoItem {

    /**
     * 任务 ID，以十进制字符串返回；1～9223372036854775807 的正整数，不接受前导零
     */
    private String id;

    /**
     * 任务所属租户 ID，以十进制字符串返回；无关联时为 null
     */
    private String tenantId;

    /**
     * 任务所属租户编号；无关联时为 null
     */
    private String tenantCode;

    /**
     * 任务所属租户名称；无关联时为 null
     */
    private String tenantName;

    /**
     * 服务器编号；非服务器任务为 null
     */
    private String serverCode;

    /**
     * 板卡编号；非板卡任务为 null
     */
    private String boardCode;

    /**
     * 云机编号；非云机任务为 null
     */
    private String phoneCode;

    /**
     * 任务类型编码
     */
    private Integer taskType;

    /**
     * 任务类型名称
     */
    private String taskTypeLabel;

    /**
     * 任务对象编码。1 服务器，2 板卡，3 云手机
     */
    private Integer taskTarget;

    /**
     * 任务对象名称
     */
    private String taskTargetLabel;

    /**
     * 任务执行者编码
     */
    private Integer taskExecutor;

    /**
     * 任务执行者名称
     */
    private String taskExecutorLabel;

    /**
     * 任务触发来源编码
     */
    private Integer triggerSource;

    /**
     * 任务触发来源名称
     */
    private String triggerSourceLabel;

    /**
     * 任务状态：0 = 排队中；1 = 待执行；2 = 执行中；6 = 执行成功；-1 = 执行失败；-2 = 执行前取消；-3 = 执行超时
     */
    private Integer status;

    /**
     * 任务状态名称
     */
    private String statusLabel;

    /**
     * 容器镜像快照；无采集值时为 null
     */
    private String containerImage;

    /**
     * Docker API 版本快照；无采集值时为 null
     */
    private String dockerApiVersion;

    /**
     * 操作系统版本快照；无采集值时为 null
     */
    private String osVersion;

    /**
     * 内核版本快照；无采集值时为 null
     */
    private String kernelVersion;

    /**
     * Docker 版本快照；无采集值时为 null
     */
    private String dockerVersion;

    /**
     * 任务执行消息；无消息时为 null
     */
    private String message;

    /**
     * 任务创建人；无创建人时为 null
     */
    private String createdBy;

    /**
     * 任务创建时间，RFC 3339 格式；无采集值时为 null
     */
    private String createdAt;

    /**
     * 开始执行时间，RFC 3339 格式；尚未开始时为 null
     */
    private String startedAt;

    /**
     * 执行结束时间，RFC 3339 格式；未结束时为 null
     */
    private String finishedAt;

    /**
     * 任务回调时间，RFC 3339 格式；未回调时为 null
     */
    private String callbackAt;

    /**
     * 脱敏后的任务执行结果 JSON 对象，不是 JSON 字符串；无结果时为 null，字段固定存在。
     * 各类任务的 result 字段说明参见「订阅通知 → 任务 result 说明」。
     * PHONE_EGRESS_IP（32018）成功时包含 egressIp 和 egressIpRegion
     */
    private Map<String, Object> result;
}
