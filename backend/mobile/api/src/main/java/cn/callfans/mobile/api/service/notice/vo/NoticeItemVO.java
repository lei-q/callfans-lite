package cn.callfans.mobile.api.service.notice.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 客户可见的通知项。internalDetail 不在此 VO 中，从源头避免泄漏。
 */
@Data
public class NoticeItemVO {

    /** 雪花 ID 超过 JavaScript 安全整数范围，按字符串返回。 */
    private String id;

    private String noticeType;

    private Integer stage;

    private String level;

    private String status;

    private String aggregationKey;

    private String title;

    private String impactText;

    private String actionText;

    private String bizType;

    private List<String> bizIds;

    private String bizLink;

    private Object filterPayload;

    private String reasonCode;

    private Integer occurrenceCount;

    private LocalDateTime firstAt;

    private LocalDateTime lastAt;

    private LocalDateTime resolvedAt;

    private Integer readFlag;

    /** PENDING / WATCH / AUTO */
    private String section;
}
