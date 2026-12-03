package cn.callfans.social.api.config.api.vo.suite;

import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import lombok.Data;

/**
 * @描述：获取设备信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年06月17日 10:41
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class MobileStatusSuiteVo extends MobileSuiteVO{

    /**
     * 设备状态
     */
    private DeviceStateEnum deviceState;

    /**
     * 连接IP
     */
    private String connIp;
    /**
     * 连接端口
     */
    private String connPort;
    /**
     * 设备序号
     */
    private String deviceNo;
    /**
     * 设备序号1
     */
    private String deviceIdx;

    /**
     * 设备别名
     */
    private String deviceAliases;
}
