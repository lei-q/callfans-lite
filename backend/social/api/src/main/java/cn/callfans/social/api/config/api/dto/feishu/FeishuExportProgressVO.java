package cn.callfans.social.api.config.api.dto.feishu;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 飞书多维表格导出进度。
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class FeishuExportProgressVO {

    /**
     * 导出任务 id
     */
    private String jobId;

    /**
     * 状态：RUNNING 导出中 / SUCCESS 成功 / FAILED 失败
     */
    private String status;

    /**
     * 进度百分比 0-100
     */
    private Integer percent;

    /**
     * 当前阶段说明
     */
    private String stage;

    /**
     * 本次导出的任务数
     */
    private Integer totalTasks;

    /**
     * 已写入的记录数
     */
    private Integer recordCount;

    /**
     * 已上传的附件数（按去重后的文件数统计）
     */
    private Integer attachmentCount;

    /**
     * 跳过的文件数（OSS 对象不存在等）
     */
    private Integer skippedFiles;

    /**
     * 上传失败的文件数
     */
    private Integer failedFiles;

    /**
     * 导出完成后的多维表格地址
     */
    private String url;

    /**
     * 失败原因（status=FAILED 时返回）
     */
    private String message;
}
