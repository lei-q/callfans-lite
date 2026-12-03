package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 场外遥控器指令结果
 *
 * @author callfans
 * @since 2026-09-04
 */
@Data
public class RemoteIssueResult {

    /** 总设备数 */
    private int totalDevices;

    /** 成功投递数 */
    private int sentCount;

    /** 失败数 */
    private int failCount;

    /** 创建的 JobTask ID 列表 */
    private List<Long> jobTaskIds = new ArrayList<>();

    /** 逐设备结果 */
    private List<DeviceResult> deviceResults = new ArrayList<>();

    @Data
    public static class DeviceResult {
        private String deviceId;
        private String status;  // SENT | FAIL
        private Long jobTaskId;
        private String reason;

        public static DeviceResult sent(String deviceId, Long jobTaskId) {
            DeviceResult r = new DeviceResult();
            r.deviceId = deviceId;
            r.status = "SENT";
            r.jobTaskId = jobTaskId;
            return r;
        }

        public static DeviceResult fail(String deviceId, String reason) {
            DeviceResult r = new DeviceResult();
            r.deviceId = deviceId;
            r.status = "FAIL";
            r.reason = reason;
            return r;
        }
    }

    public void addSent(String deviceId, Long jobTaskId) {
        sentCount++;
        jobTaskIds.add(jobTaskId);
        deviceResults.add(DeviceResult.sent(deviceId, jobTaskId));
    }

    public void addFailed(String deviceId, String reason) {
        failCount++;
        deviceResults.add(DeviceResult.fail(deviceId, reason));
    }

    public static RemoteIssueResult fail(String message) {
        RemoteIssueResult r = new RemoteIssueResult();
        r.failCount = 1;
        return r;
    }
}
