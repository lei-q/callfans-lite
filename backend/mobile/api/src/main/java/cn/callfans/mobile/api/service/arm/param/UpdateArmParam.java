package cn.callfans.mobile.api.service.arm.param;

import cn.hutool.core.net.NetUtil;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * @描述：更新服务器入参类
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月08日 16:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class UpdateArmParam extends BaseEntity {

    /**
     *服务器主键信息
     */
    private Long armId;

    /**
     *机器名称
     */
    private String armName;

    /**
     *配置信息
     */
    private String configInfo;

    /**
     *所属机房
     */
    private String machineRoom;
    /**
     *节点IP段
     */
    private String nodeIpSegment;
    /**
     *容器IP段
     */
    private String containerIpSegment;
    /**
     *厂商
     */
    private String manufacturer;
    /**
     *管理人员
     */
    private String manager;
    /**
     *描述
     */
    private String description;
    /**
     *地址
     */
    private String address;
    /**
     *芯片类型,ARM_3588/ARM_3399
     */
    private ArmChipEnum chipCode;

    /**
     * arm服务器端口（默认80）
     */
    private String armPort;
    /**
     * 服务器节点用户（空值取默认）
     */
    private String nodeUser;
    /**
     * 服务器节点密码（空值取默认）
     */
    private String nodePasswd;
    /**
     * 服务器运行状态
     */
    private DeviceStateEnum armState;

    /**
     * 区域
     */
    private String armArea;


    public void setAddress(String address) {
        this.address = address;
        setArmState(NetUtil.ping(this.address));
    }

    public void setArmState(boolean conn) {
        this.armState = DeviceStateEnum.OFFLINE;
        if (conn) this.armState = DeviceStateEnum.ONLINE;
    }

    public void setChipCode(String chipCode) {
        this.chipCode = ArmChipEnum.convert(chipCode);
    }
}
