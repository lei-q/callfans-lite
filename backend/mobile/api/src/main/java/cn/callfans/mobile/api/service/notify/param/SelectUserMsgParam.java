package cn.callfans.mobile.api.service.notify.param;

import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class SelectUserMsgParam extends BaseEntity {

    private Boolean onlyUnread;

    private String state;

    private String operatorUserId;

    public void setOnlyUnread(Boolean onlyUnread) {
        this.onlyUnread = onlyUnread;
        if (this.onlyUnread) {
            this.state = MessageState.UNREAD.name();
        } else {
            this.state = "ALL";
        }
    }
}
