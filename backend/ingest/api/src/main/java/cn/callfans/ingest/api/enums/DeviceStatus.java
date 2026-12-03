package cn.callfans.ingest.api.enums;

/**
 * 设备注册状态（rx_device.status）
 */
public enum DeviceStatus {
    /** 激活：允许上送 / 心跳 / 拉配置 */
    ACTIVE,
    /** 禁用：403 DEVICE_DISABLED 拒绝所有请求 */
    DISABLED,
    /** 待审核：注册后等待人工确认，暂不允许上送 */
    PENDING,
    /** 已注销 */
    DELETED
}
