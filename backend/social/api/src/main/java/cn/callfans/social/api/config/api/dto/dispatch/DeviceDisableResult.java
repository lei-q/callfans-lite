package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;

/**
 * 设备调度禁用/启用结果 VO。
 *
 * @author lay
 * @since 2026-09-09
 */
@Data
public class DeviceDisableResult {

    /**
     * 成功操作的设备数量
     */
    private Integer successCount;

    /**
     * 操作失败的设备 ID 列表（如设备不在项目池中）
     */
    private List<String> failedDeviceIds;

    public DeviceDisableResult(Integer successCount, List<String> failedDeviceIds) {
        this.successCount = successCount;
        this.failedDeviceIds = failedDeviceIds;
    }
}
