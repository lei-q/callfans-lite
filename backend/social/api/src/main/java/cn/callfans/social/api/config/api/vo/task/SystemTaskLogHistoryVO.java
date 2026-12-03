package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务执行日志历史轮次（重跑覆盖前归档的结果）。
 * <p>当前 social_system_task_log 行保存最后一次执行结果，本 VO 展示更早的轮次。</p>
 */
@Data
public class SystemTaskLogHistoryVO {

    /**
     * 轮次（同一日志从 1 开始）
     */
    private Integer roundNo;

    /**
     * 任务状态（已本地化）
     */
    private String taskStatus;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 执行任务id
     */
    private String rpaJobId;

    /**
     * 任务id
     */
    private String rpaTaskId;

    /**
     * 帖子链接
     */
    private String postLink;

    /**
     * 任务相关截图
     */
    private List<UploadDevicePicBO.UploadTaskPic> taskPics;

    /**
     * 任务相关文档
     */
    private List<UploadDevicePicBO.UploadTaskDocument> taskDocuments;

    /**
     * ai任务相关截图
     */
    private List<UploadDevicePicBO.UploadTaskPic> aiPhotos;

    /**
     * ai日志
     */
    private String aiLog;

    /**
     * ai诊断记录明细
     */
    private List<SystemTaskAiLogVO> aiLogRecords;

    /**
     * 归档时间
     */
    private LocalDateTime createTime;
}
