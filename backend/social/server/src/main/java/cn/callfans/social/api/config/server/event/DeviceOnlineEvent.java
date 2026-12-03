package cn.callfans.social.api.config.server.event;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 设备上线事件。
 * <p>
 * 在设备开机（POWER_ON）或重启（RESTART）成功后发布，
 * 触发代理待办记录补发等后续处理。
 *
 * @author callfans
 */
public class DeviceOnlineEvent {

    private final List<String> deviceIds;
    private final LocalDateTime timestamp;

    public DeviceOnlineEvent(List<String> deviceIds) {
        this.deviceIds = deviceIds;
        this.timestamp = LocalDateTime.now();
    }

    public List<String> getDeviceIds() {
        return deviceIds;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }
}
