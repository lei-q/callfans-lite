package cn.callfans.mobile.api.service.device.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量一键新机结果汇总
 */
@Data
public class BatchResultSummaryDTO {
    /**
     * 总设备数
     */
    private int totalCount;

    /**
     * 成功数
     */
    private int successCount;

    /**
     * 失败数（已明确失败，不含处理中）
     */
    private int failedCount;

    /**
     * 处理中数量：本次请求等待超时、后台仍在执行的设备数
     */
    private int processingCount;

    /**
     * 总耗时(ms)
     */
    private long totalDuration;

    /**
     * 单个设备执行结果列表
     */
    private List<BatchOneClickResult> results = new ArrayList<>();
}
