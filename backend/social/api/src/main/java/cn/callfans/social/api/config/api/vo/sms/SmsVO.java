package cn.callfans.social.api.config.api.vo.sms;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.MessageTypeEnum;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @描述：获取未读消息
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 14:15
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SmsVO extends BaseDTO<SystemNotify> {
    /**
     * 消息主键
     */
    private Long notifyId;

    /**
     * 消息发布者
     */
    private String author;

    /**
     * 消息标题
     */
    private String messageTitle;

    /**
     * 消息简介
     */
    private String messageDesc;

    /**
     * 消息正文
     */
    private String messageContent;

    /**
     * 消息状态 READ:已读 UNREAD:未读
     */
    private MessageTypeEnum messageState;

    /**
     * 消息类型 system:系统 user: 用户
     */
    private String messageType;

    /**
     * 通知方式，local:本地通知 email：邮件通知 sms：短信通知
     */
    private String notifyType;

    /**
     * 被通知人
     */
    private String notifyUser;

    /**
     * 发布时间
     */
    private LocalDateTime pushTime;

    /**
     * 错误失败文件
     */
    private String failedFile;

    @Override
    public SystemNotify toEntity() {
        return super.convert2entity(this, SystemNotify.class);
    }
}
