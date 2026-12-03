package cn.callfans.admin.mobile.controller.device.resp;

import lombok.Data;

/**
 * 设备类别汇总响应
 */
@Data
public class DeviceCategorySummaryResp {


    /**
     * 设备类别
     */
    private String deviceCategory;

    /**
     * 设备总数
     */
    private Long totalCount;

    /**
     * 在线设备数
     */
    private Long onlineCount;

    /**
     * 离线设备数
     */
    private Long offlineCount;

    /**
     * 已绑定设备数
     */
    private Long boundCount;

    /**
     * 未绑定设备数
     */
    private Long unboundCount;
}