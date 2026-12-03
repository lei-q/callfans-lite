package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 账号详情信息实体类
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_account_info_sync")
public class AccountInfo extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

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
    private TaskStatusEnum taskStatus;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 执行时间
     */
    private String executionTimeRange;

    /**
     * jobId
     */
    private String jobId;

    /**
     * 任务id
     */
    private String taskId;

    /**
     * 任务类型
     */
    private String taskType;

    /**
     * 版本
     */
    private Integer version;
}
