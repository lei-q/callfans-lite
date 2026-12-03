package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * @描述：检查设备心跳（端口）
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月02日 13:45
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class DeviceNodeArmInfoDTO extends BaseEntity {
    /**
     * 服务器编号
     */
    private Long armId;
    /**
     * 服务器地址
     */
    private String armIp;
    /**
     * 设备芯片类型
     */
    private ArmChipEnum chip;
    /**
     * 节点编号
     */
    private Long nodeId;
    /**
     * 节点用户名
     */
    private String nodeUser;
    /**
     * 节点密码
     */
    private String nodePasswd;
    /**
     * 节点地址
     */
    private String nodeIp;
    /**
     * 设备编号
     */
    private Long deviceId;
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 设备 MAC（AIBOX 以盒子 info 回包为准）
     */
    private String deviceMac;
    /**
     * 设备状态
     */
    private DeviceStateEnum deviceStatus;
    /**
     * 容器编号
     */
    private String deviceCode;
    /**
     * 连接IP
     */
    private String connIp;
    /**
     * 连接端口
     */
    private String connPort;
    /**
     * 投屏端口
     */
    private Integer wsPort;
    /**
     * 设备序号
     */
    private String deviceNo;
    /**
     * 设备序号-组合
     */
    private String deviceIdx;

    /**
     * 容器序号
     */
    private Integer conIdx;
    /**
     * 节点SN编号
     */
    private String nodeBoardSn;

    private String cacheTime;
}
