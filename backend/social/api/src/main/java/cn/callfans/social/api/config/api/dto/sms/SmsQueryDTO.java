package cn.callfans.social.api.config.api.dto.sms;

import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.MessageTypeEnum;
import static cn.callfans.commons.utils.SecurityUtils.getUserId;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import lombok.Data;


/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 13:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class SmsQueryDTO extends Page<SystemNotify> {


    /**
     * 消息状态 READ:已读 UNREAD:未读
     */
    private MessageTypeEnum messageState = MessageTypeEnum.UNREAD;

    /**
     * 当前用户编号（非必填，默认当前用户）
     */
    private String notifyUser = SecurityUtils.getUserId().toString();


    @Override
    public SystemNotify toEntity() {
        return super.convert2entity(this, SystemNotify.class);
    }
}
