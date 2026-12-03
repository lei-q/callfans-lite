package cn.callfans.mobile.api.service.device.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 批量一键新机单个设备执行结果
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchOneClickResult {

    /**
     * 状态：成功
     */
    public static final String STATUS_SUCCESS = "SUCCESS";

    /**
     * 状态：失败（已明确失败，message 为失败原因）
     */
    public static final String STATUS_FAILED = "FAILED";

    /**
     * 状态：处理中（本次请求等待超时，后台仍在执行）
     */
    public static final String STATUS_PROCESSING = "PROCESSING";

    /**
     * 设备ID
     */
    private String deviceId;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 所属节点IP
     */
    private String nodeIp;

    /**
     * 执行状态：SUCCESS / FAILED / PROCESSING
     */
    private String status;

    /**
     * 是否成功（仅 SUCCESS 为 true，PROCESSING 为 false）
     */
    private boolean success;

    /**
     * 所处阶段：PRECHECK、ADB_CONNECT、DG_NEW_DEVICE、FINGERPRINT、COMPLETED 等，
     * 失败时表示失败发生的阶段
     */
    private String stage;

    /**
     * 可读的失败原因；成功时为执行成功说明
     */
    private String message;

    /**
     * 耗时(ms)
     */
    private long duration;

    /**
     * 各阶段耗时摘要，形如 {@code PRECHECK=2ms,DG_PROXY=830ms}
     */
    private String stageCosts;
}
