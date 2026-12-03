package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

import java.util.List;

@Data
public class PageUserMobileDeviceDTO {

    /**
     * 所有者
     */
    private List<UserInfoVO> userInfos;

    /**
     * 服务器
     */
    private String server;

    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 设备版本
     */
    private String deviceVersion;

    /**
     * 分组名称
     */
    private List<String> suiteName;

    /**
     * 备注
     */
    private String remark;

    /**
     * 是否锁定
     */
    private Boolean isLock;
}
