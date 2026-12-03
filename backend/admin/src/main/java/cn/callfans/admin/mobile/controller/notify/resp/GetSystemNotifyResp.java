package cn.callfans.admin.mobile.controller.notify.resp;

import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.enums.MessageType;
import cn.callfans.mobile.api.enums.NotifyType;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;

/**
 * 获取某个用户可读消息-响应
 */
@Data
public class GetSystemNotifyResp extends BaseEntity {

    /**
     *消息主键
     */
    private Long notifyId;

    /**
     *消息发布者
     */
    private String author;

    /**
     *消息标题
     */
    private String messageTitle;

    /**
     *消息简介
     */
    private String messageDesc;

    /**
     *消息正文
     */
    private String messageContent;

    /**
     *消息状态 READ:已读 UNREAD:未读
     */
    private MessageState messageState;

    /**
     *发布时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date pushTime;

    /**
     *消息类型 system:系统 user: 用户
     */
    private MessageType messageType;

    /**
     *通知方式，local:本地通知 email：邮件通知 sms：短信通知
     */
    private NotifyType notifyType;

    /**
     *被通知人
     */
    private String notifyUser;

}
