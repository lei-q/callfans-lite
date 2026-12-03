package cn.callfans.social.api.config.server.event;

import java.time.LocalDateTime;

/**
 * 设备解绑账号事件
 * 在设备成功解绑账号后发布，触发设备重启任务的销毁检查
 *
 * @author Sisyphus
 */
public class DeviceAccountUnboundEvent {
    private final String deviceId;
    private final String accountId;
    private final LocalDateTime timestamp;

    public DeviceAccountUnboundEvent(String deviceId, String accountId) {
        this.deviceId = deviceId;
        this.accountId = accountId;
        this.timestamp = LocalDateTime.now();
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getAccountId() {
        return accountId;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }
}
