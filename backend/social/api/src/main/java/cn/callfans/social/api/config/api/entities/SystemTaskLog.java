package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 任务日志实体
 */
@Data
@TableName(value = "social_system_task_log", autoResultMap = true)
public class SystemTaskLog extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private String id;

    /**
     * 任务表id
     */
    private String systemTaskId;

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
     *  任务id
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
//    @TableField(typeHandler = JacksonTypeHandler.class)
    private String aiLog;
    /**
     * 失败原因（RPA 子任务 remark / 错误描述）
     */
    private String failReason;
    /**
     * ai截图相关信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<UploadDevicePicBO.UploadTaskDocument> aiPhotos;

    /**
     * 任务相关JSON内容（JSON 字符串，重复上送覆盖为最新值）
     */
    private String taskJsonContents;
}
