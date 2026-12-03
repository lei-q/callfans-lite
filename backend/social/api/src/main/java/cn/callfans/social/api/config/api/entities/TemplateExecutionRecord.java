package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TemplateStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_template_execution_record",autoResultMap = true )
public class TemplateExecutionRecord extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 模板id
     */
    private String templateLibraryId;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 执行状态
     */
    private TemplateStatusEnum executionStatus;

    /**
     * 失败原因
     */
    private String failureReason;
    /**
     * 触发来源
     */
    private String execSource;

    /**
     * 触发编号（主键）
     */
    private String execId;

    /**
     * 引擎类型
     */
    private String engineType;
    /**
     * Workflow_ID
     */
    private String workflowId;
    /**
     * 工作流入参
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> workflowRequest;

    /**
     * 请求入参
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> workflowParam;

    /**
     * 实际执行时间
     */
    private LocalDateTime actualTime;

    /**
     * 执行结果
     */

    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Object> execDetail;

    /**
     * 批次号
     */
    private String bp;

    /**
     * 组件链接
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> assembles;
}
