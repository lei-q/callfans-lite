package cn.callfans.mobile.api.enums;

import lombok.Getter;

/**
 * 设备槽位抢占结果（acquireDeviceSlot 的返回状态）
 *
 * <ul>
 *     <li>{@link #READY}     目标设备已开启/已主动开机/已换机成功，可继续执行任务</li>
 *     <li>{@link #NEED_QUEUE} 盒子已达容量上限且无可换机空闲设备,任务应保留队列等待下次扫描</li>
 *     <li>{@link #FAILURE}   设备不存在、参数缺失或盒子调用异常，调用方应保留任务并放弃本次</li>
 * </ul>
 */
@Getter
public enum DeviceSlotAcquireResultEnum {

    /** 设备已就绪 */
    READY ("就绪"),
    /** 需排队 */
    NEED_QUEUE ("需排队"),
    /** 抢占失败 */
    FAILURE ("抢占失败");

    private String value;

    DeviceSlotAcquireResultEnum(String value) {
        this.value = value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
