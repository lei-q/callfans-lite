package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.page.PageDomain;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * @描述：待分配设备资源信息入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月10日 16:13
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Accessors(chain = true)
public class AllocationMobileReq extends PageDomain {

    /**
     *设备状态 （ONLINE: 在线/ OFFLINE :离线）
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
    
}
