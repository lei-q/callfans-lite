package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * @描述：查询待分配设备资源
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月10日 16:39
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AllocationPageParam extends PageDomain {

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
