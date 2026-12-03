package cn.callfans.admin.mobile.controller.device.req;

import lombok.Data;

@Data
public class AddMobileDeviceRemarkReq {
    /**
     * 设备ID
     */
    private String deviceId;

    /**
     * 设备备注
     */
    private String remark;
}
