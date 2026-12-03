package cn.callfans.social.api.config.server.forest.vo;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @描述：获取未使用的设备信息
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 11:00
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class MobileUnusedVo extends BaseDO {

    /**
     * 关联主键
     */
    private Long orgId;
    /**
     * 设备编号
     */
    private Long deviceId;
    /**
     * 账号
     */
    private String appAccount;
    /**
     *应用类型（Facebook、Twitter、Youtube）
     */
    private String appType;

    /**
     * 设备IP
     */
    private String deviceIp;

    private String armId;

    private String nodeIp;

    private String devicePort;

    private String proxyIp;
    /**
     * 设备序号
     */
    private String deviceIdx;
}
