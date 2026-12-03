package cn.callfans.admin.mobile.controller.device.req;

import lombok.Data;

@Data
public class UpdateMobileDeviceBindReq {

    /**
     * 设备ID
     */
    private String deviceId;

    /**
     * 是否绑定
     */
    private String isBind;
}
