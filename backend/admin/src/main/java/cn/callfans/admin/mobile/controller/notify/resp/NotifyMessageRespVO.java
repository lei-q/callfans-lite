package cn.callfans.admin.mobile.controller.notify.resp;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
public class NotifyMessageRespVO {

    private Long id;

    private Long userId;

    private Byte userType;

    private Long templateId;

    private String templateCode;

    private String templateNickname;

    private String templateContent;

    private Integer templateType;

    private Map<String, Object> templateParams;

    private Boolean readStatus;

    private LocalDateTime readTime;

    private LocalDateTime createTime;

}
