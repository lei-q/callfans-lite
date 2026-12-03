package cn.callfans.admin.mobile.controller.device.req;

import lombok.Data;

import java.util.List;

@Data
public class SelectUserMobileDeviceReq {

    /**
     * 用户ID集合
     */
    private List<String> userIds;
}
