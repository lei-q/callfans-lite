package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * @描述：待分配设备资源信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月10日 16:13
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Accessors(chain = true)
public class AllocationMobileResp extends BaseEntity {

    /**
     *设备主键ID
     */
    private String id;

    /**
     *设备编号
     */
    private String deviceCode;


    /**
     *设备名称
     */
    private String deviceName;

    /**
     *设备类别
     */
    private String deviceCategory;


    /**
     *设备状态 （ONLINE:在线/ OFFLINE :离线）
     */
    private String deviceStatus;

    /**
     *节点编号
     */
    private String nodeId;

    /**
     *设备IP
     */
    private String deviceIp;

    /**
     *端口号
     */
    private String devicePort;

    /**
     *系统版本
     */
    private String systemVersion;
}
