package cn.callfans.social.api.config.server.event;

import java.time.LocalDateTime;

/**
 * 设备绑定账号事件
 * 在设备成功绑定账号后发布，触发设备重启任务的创建
 *
 * @author Sisyphus
 */
public class DeviceAccountBoundEvent {
    private final String deviceId;
    private final String accountId;
    private final String deviceIp;
    private final LocalDateTime timestamp;

    public DeviceAccountBoundEvent(String deviceId, String accountId, String deviceIp) {
        this.deviceId = deviceId;
        this.accountId = accountId;
        this.deviceIp = deviceIp;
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

    public String getDeviceIp() {
        return deviceIp;
    }
}
