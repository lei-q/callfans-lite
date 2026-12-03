package cn.callfans.social.api.config.api.vo;


import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 信息同步vo
 */
@Data
public class AccountInfoVO extends BaseDO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 批次号
     */
    private String batches;

    /**
     * 标题
     */
    private String title;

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
     * 账号名称
     */
    private String accountName;

    /**
     * 应用类型
     */
    private String applicationType;

    /**
     * 信息状态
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
     * jobId
     */
    private String jobId;

    /**
     * 任务id
     */
    private String taskId;

    /**
     * 版本
     */
    private Integer version;

    /**
     * 任务类型
     */
    private String taskType;

    /**
     * 执行时间
     */
    private String executionTimeRange;
}


