package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.ibatis.type.JapaneseDateTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.util.HashMap;
import java.util.Map;

/**
 * 任务实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_system_task",autoResultMap = true)
public class SystemTask extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private String id;

    /**
     * 任务标签
     */
    private String taskTag;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 任务标题
     */
    private String title;

    /**
     * 任务数据
     */
    @TableField(typeHandler = MapJsonTypeHandler.class, jdbcType = JdbcType.JAVA_OBJECT)
    private Map<String,Object> taskData = new HashMap<>();

    /**
     * 应用id
     */
    private String appId;

    /**
     * 计划id
     */
    private String rpaJobId;

    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;

    /**
     * 设备编号
     */
    private String deviceNum;

    /**
     * 执行时间范围
     */
    private String executionTimeRange;

    /**
     * 分组id
     */
    private String groupId;

    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 文件地址
     */
    private String fileUrl;

    /**
     * 设备分组
     */
    private String cellGroup;

    /**
     * 上传话术id
     */
    private String postingId;

    /**
     * 任务类型
     */
    private String taskType;
    /**
     * 任务类型ID（对应 social_app_form.id）
     */
    private Long taskTypeId;
    /**
     * 功能类别
     */
    private MobileTaskCategory programCategory;

    /**
     * 应用功能id
     */
    private String programId;

    /**
     * 养号时间长
     */
    private Integer raisingTime;

    /**
     * 日程主键
     */
    private Long scheduleId;

    /**
     * 计划编号
     */
    private Long planId;

    /**
     * 项目编号
     */
    private Long projectId;

    /**
     * 项目名称（调度中心发起的任务统一标记为"调度中心"，便于在任务管理页筛选）
     */
    private String projectName;

    /**
     * 事件id
     */
    private Long eventId;

    /**
     * 执行优先级（1 最高 ~ 7 最低，默认 4）；派单时从脚本优先级快照，队列按此排序
     */
    private Integer priority;
}
