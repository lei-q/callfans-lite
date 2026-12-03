package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.MessageTypeEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 云手机消息通知表
 * </p>
 *
 * @author 哈曼卡顿
 * @since 2024-05-17
 */
@Getter
@Setter
@TableName("social_system_notify")
public class SystemNotify extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 消息主键
     */
    @TableId(value = "notify_id", type = IdType.AUTO)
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
     * 登录失败账号信息文件
     */
    private String failedFile;
}
