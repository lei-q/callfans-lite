package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

@Data
public class DeviceStatusNumVO {
//    /**
//     * 待命池设备数量
//     */
//    private Integer waitNum = 0;

    /**
     * 活动中数量
     */
    private Integer activeNum = 0;

    /**
     * 空闲中数量
     */
    private Integer idleNum = 0;

    /**
     * 异常数量
     */
    private Integer exceptionNum = 0;

    /**
     * 队列数量
     */
    private Integer queueNum = 0;

    /**
     * 禁用数量
     */
    private Integer disabledNum = 0;
}
