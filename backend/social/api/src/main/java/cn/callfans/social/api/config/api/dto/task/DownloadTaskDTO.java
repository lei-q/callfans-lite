package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：下载任务日志
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月20日 9:58
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class DownloadTaskDTO extends BaseDO {

    /**
     * 选中的任务id
     */
    private List<String> taskIds;
    /**
     * 主键id
     */
    private String id;
    /**
     * 应用ID
     */
    private String appId;

    /**
     * 任务标题
     */
    private String title;

    /**
     * 任务类型
     */
    private String taskType;

    /**
     * 分组id
     */
    private String groupId;

    /**
     * 账号分组ID
     */
    private String accGroupId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 任务状态
     */
    private String taskStatus;

    /**
     * 时间范围
     */
    private List<LocalDateTime> executionTimeRange;

    /**
     * 应用功能id
     */
    private String programId;
    /**
     * 账号
     */
    private String accName;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}
