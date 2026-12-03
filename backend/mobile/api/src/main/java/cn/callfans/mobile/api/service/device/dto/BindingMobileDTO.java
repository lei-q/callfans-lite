package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月29日 15:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class BindingMobileDTO extends BaseEntity {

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
     * 账号登录状态(loggedIn、unlogin）
     */
    private String loginStatus;
    /**
     * 设备端口
     */
    private String devicePort;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 设备所在ARM编号
     */
    private Long armId;
    /**
     *设备所在节点编号
     */
    private Long nodeId;
    /**
     * 设备序号-组合
     */
    private String deviceIdx;
    /**
     * 设备序号
     */
    private String deviceNo;

    /**
     * 设备别名
     */
    private String deviceAliases;
}
