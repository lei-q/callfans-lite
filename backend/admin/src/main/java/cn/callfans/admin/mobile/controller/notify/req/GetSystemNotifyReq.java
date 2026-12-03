package cn.callfans.admin.mobile.controller.notify.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 * 获取某个用户可读消息-入参
 */
@Data
public class GetSystemNotifyReq extends BaseEntity {

    /**
     * 是否获取全部，true：仅获取未读，false：获取全部
     */
    private Boolean onlyUnread;
}
