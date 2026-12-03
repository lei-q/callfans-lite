package cn.callfans.social.api.config.api.entities;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务执行日志历史快照。
 * <p>
 * 「立即执行」改为复用原日志记录重跑后，{@code social_system_task_log} 中的行只保留最后一次执行结果。
 * 每次重跑覆盖前，把当前结果整体归档到本表，保留多轮执行产物（截图 / 文档 / AI 诊断日志）。
 * </p>
 */
@Data
@TableName(value = "social_system_task_log_history", autoResultMap = true)
public class SystemTaskLogHistory {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 原执行日志id（social_system_task_log.id）
     */
    private String taskLogId;

    /**
     * 任务表id
     */
    private String systemTaskId;

    /**
     * 轮次（同一日志从 1 开始递增）
     */
    private Integer roundNo;

    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;

    /**
     * 设备编号
     */
    private String deviceNum;

    /**
     * 设备别名
     */
    private String deviceAliases;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 账号编号
     */
    private Long accId;

    /**
     * 分组编号
     */
    private Long suiteId;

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
     * 图片相关信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<UploadDevicePicBO.UploadTaskPic> taskPics;

    /**
     * 文档相关信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<UploadDevicePicBO.UploadTaskDocument> taskDocuments;

    /**
     * ai日志相关信息
     */
    private String aiLog;

    /**
     * ai截图相关信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<UploadDevicePicBO.UploadTaskDocument> aiPhotos;

    /**
     * 归档时间
     */
    private LocalDateTime createTime;
}
