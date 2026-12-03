package cn.callfans.social.api.config.api.dto.sms;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 13:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SmsDTO extends BaseDTO<SystemNotify> {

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
    private String messageState;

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
     * 登录失败账号信息文件
     */
    private String failedFile;

    public SmsDTO initImportFailSmsContent() {
        this.messageTitle = "文件";
        this.messageDesc = "文件上传";
        this.messageContent = "账号导入失败";
        return this;
    }

    public SmsDTO setSmsContent(String messageContent) {
        this.messageContent = messageContent;
        return this;
    }

    public SmsDTO messageDesc(String messageDesc) {
        this.messageDesc = messageDesc;
        return this;
    }
    public SmsDTO messageTitle(String messageTitle) {
        this.messageTitle = messageTitle;
        return this;
    }

    @Override
    public SystemNotify toEntity() {
        return super.convert2entity(this, SystemNotify.class);
    }
}
