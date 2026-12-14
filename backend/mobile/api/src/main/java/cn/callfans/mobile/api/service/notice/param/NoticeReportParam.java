package cn.callfans.mobile.api.service.notice.param;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

import java.util.List;

/**
 * 业务模块上报通知的入参。
 * 模块只上报业务对象和收件人，聚合/状态/角标由通知服务处理。
 */
@Data
public class NoticeReportParam {

    /** 幂等键，必填 */
    @JsonAlias("event_id")
    private String eventId;

    /** N1..N9，兼容文档的 N1_ACCOUNT_LOGGED_OUT 形式 */
    @JsonAlias("type")
    private String noticeType;

    /** open / resolve */
    private String phase = "open";

    /** 1 / 2 / 3，默认 3 */
    private Integer stage = 3;

    /** RED / AMBER / NEUTRAL */
    private String level = "AMBER";

    private String title;

    @JsonAlias("reason_text")
    private String impactText;

    @JsonAlias("action_text")
    private String actionText;

    @JsonAlias("biz_type")
    private String bizType;

    @JsonAlias("biz_id")
    private String bizId;

    /** 批次卡成员 ID 列表；用于一次上报多个业务对象 */
    @JsonAlias("biz_ids")
    private List<String> bizIds;

    @JsonAlias("aggregation_key")
    private String aggregationKey;

    @JsonAlias("reason_code")
    private String reasonCode;

    /** 深链路径，例如 /Task */
    @JsonAlias("biz_link")
    private String bizLink;

    /** 深链筛选参数，可为 JSON 对象 */
    @JsonAlias({"filter", "filter_payload"})
    private Object filterPayload;

    /** 仅内部通道可见 */
    @JsonAlias("internal_detail")
    private String internalDetail;

    /** 收件人；S1 由模块显式传，后续由权限服务解析 */
    private List<String> targetUserIds;

    /** 是否计入角标；不传时按类型默认 */
    private Boolean badge;

    /** 事件发生时间戳，毫秒 */
    @JsonAlias("occurred_at")
    private Long occurredAt;
}