package cn.callfans.ingest.server.event;

import lombok.Getter;

/**
 * 采集端设备注册成功后发布（事务内发布，由监听方在提交后处理）。
 *
 * <p>用于把「采集端 App 已经起来并联网注册」这一事实同步到平台设备状态：
 * 平台设备（{@code mobile_device}）状态为离线时置为在线。该表不在 {@code rx} 数据源上，
 * 因此不在 {@code @DS("rx")} 的注册事务里直接写，而是发事件交给 admin 侧在提交后处理。</p>
 */
@Getter
public class DeviceRegisteredEvent {

    /** 采集端设备 ID（rx_device.device_id，32 位 hex） */
    private final String deviceId;

    /** 平台设备 ID（mobile_device.id）；App / 部署脚本上报，未绑定时为 null */
    private final Long platformDeviceId;

    /** 本次注册的源 IP */
    private final String sourceIp;

    public DeviceRegisteredEvent(String deviceId, Long platformDeviceId, String sourceIp) {
        this.deviceId = deviceId;
        this.platformDeviceId = platformDeviceId;
        this.sourceIp = sourceIp;
    }
}
