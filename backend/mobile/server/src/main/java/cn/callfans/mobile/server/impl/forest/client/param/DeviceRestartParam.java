package cn.callfans.mobile.server.impl.forest.client.param;

import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.callfans.mobile.server.impl.forest.client.req.CARMRestartReq;
import cn.callfans.mobile.server.impl.forest.client.req.CARMStartOrStopReq;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：设备开关机或重启入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月30日 12:24
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class DeviceRestartParam extends BaseEntity {
    /**
     * 操作类型
     */
    private MobileOperationEnum operation;
    /**
     * 3588 3399 重启或开关机
     */
    private NodeJobParam dockerReq;
    /**
     *  CARM 设备开关机入参
     */
    private CARMStartOrStopReq carmStartOrStopReq;
    /**
     * CARM 重启或重置入参
     */
    private CARMRestartReq carmRestartReq;
    /**
     * 百度盒子开关机重启
     */
    private AIBOXOperation aiboxOperation;
}
