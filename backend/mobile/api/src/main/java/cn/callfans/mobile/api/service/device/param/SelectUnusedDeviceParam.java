package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：获取未使用设备信息入参
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 14:05
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class SelectUnusedDeviceParam extends PageDomain {

    /**
     * 芯片类型
     */
    private String chipType;
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 节点序号
     */
    private String nodeCode;
    /**
     * 节点地址
     */
    private String nodeIp;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 账号
     */
    private String appAccount;
    /**
     * 所属应用
     */
    private String appType;
    /**
     * 所属应用编号
     */
    private String appId;
    /**
     * 是否为管理员
     */
    private Boolean isAdmin;
    /**
     * 关联用户ID
     */
    private String userId;
}
