package cn.callfans.admin.mobile.controller.device.req;

import lombok.Data;

import java.util.List;

@Data
public class LockMobileDeviceReq {
    /**
     * 设备ID集合
     */
    private List<String> deviceIds;

    /**
     * 是否锁
     */
    private Boolean isLock;
}
