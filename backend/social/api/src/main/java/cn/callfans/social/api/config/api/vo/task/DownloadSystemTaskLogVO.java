package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：任务日志下载映射类
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月20日 11:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class DownloadSystemTaskLogVO extends BaseDO {
    /**
     * 创建者编号
     */
    private Long creatorId;
    /**
     * 任务名称
     */
    private String title;
    /**
     * 应用名称
     */
    private String appName;
    /**
     * 任务类型
     */
    private String taskType;
    /**
     * 分组
     */
    private String cellGroup;
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 设备别名
     */
    private String deviceAliases;
    /**
     * 账号
     */
    private String appAccount;
    /**
     * 昵称
     */
    private String nickName;
    /**
     * 开始时间
     */
    private LocalDateTime startTime;
    /**
     * 结束时间
     */
    private LocalDateTime endTime;
    /**
     * 任务状态
     */
    private String taskStatus;

    /**
     * 图片相关信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<UploadDevicePicBO.UploadTaskPic> taskPics;

    /**
     * 项目名称
     */
    private String projectName;
}
