package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.typehandler.ListTypeHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@TableName(value = "social_template_library",autoResultMap = true)
public class TemplateLibrary extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 模板名称
     */
    private String templateName;

    /**
     * 触发时间
     */
    private String triggerTime;

    /**
     * 上次执行结束时间
     */
    private LocalDateTime lastEndTime;

    /**
     * 执行次数
     */
    private Integer executionTimes;

    /**
     * 模板状态
     */
    private Integer templateStatus;

    /**
     * 模板组件集合
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    List<Map<String, Object>> assembles;

    /**
     * 模板连接
     */
    @TableField(typeHandler = ListTypeHandler.class)
    private List<Object> connections;

    /**
     * job平台的任务id
     */
    private Integer jobId;

    /**
     * cron表达式
     */
    private String cronExpr;

    private String templateType;



    @Builder
    public TemplateLibrary(Long id, String templateName, String triggerTime, LocalDateTime lastEndTime, Integer executionTimes, Integer templateStatus, List<Map<String, Object>> assembles, List<Object> connections, Integer jobId, String cronExpr) {
        this.id = id;
        this.templateName = templateName;
        this.triggerTime = triggerTime;
        this.lastEndTime = lastEndTime;
        this.executionTimes = executionTimes;
        this.templateStatus = templateStatus;
        this.assembles = assembles;
        this.connections = connections;
        this.jobId = jobId;
        this.cronExpr = cronExpr;
        ;
    }
}
