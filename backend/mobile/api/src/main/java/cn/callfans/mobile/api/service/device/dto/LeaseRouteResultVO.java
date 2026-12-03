package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 网络专线配置/取消 批量执行结果
 * <p>
 * 用于批量操作时收集成功/失败明细，前端按 successCount/failedCount 展示，
 * failedDevices 列表用于展示具体失败设备及失败原因。
 */
@Data
public class LeaseRouteResultVO {

    /**
     * 总设备数
     */
    private int totalCount;

    /**
     * 成功数
     */
    private int successCount;

    /**
     * 失败数
     */
    private int failedCount;

    /**
     * 失败设备明细列表
     */
    private List<FailedDevice> failedDevices = new ArrayList<>();

    /**
     * 全部成功时的便捷构造
     */
    public static LeaseRouteResultVO success(int successCount) {
        LeaseRouteResultVO vo = new LeaseRouteResultVO();
        vo.totalCount = successCount;
        vo.successCount = successCount;
        vo.failedCount = 0;
        return vo;
    }

    /**
     * 添加一个失败设备
     */
    public void addFailed(Object deviceId, String deviceIp, String reason) {
        FailedDevice fd = new FailedDevice();
        fd.setDeviceId(deviceId == null ? null : deviceId.toString());
        fd.setDeviceIp(deviceIp);
        fd.setReason(reason);
        failedDevices.add(fd);
        failedCount++;
    }

    /**
     * 是否全部成功
     */
    public boolean isAllSuccess() {
        return failedCount == 0;
    }

    /**
     * 失败设备明细
     */
    @Data
    public static class FailedDevice {
        /**
         * 设备ID
         */
        private String deviceId;

        /**
         * 设备IP
         */
        private String deviceIp;

        /**
         * 失败原因
         */
        private String reason;
    }
}
