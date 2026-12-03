package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TemplateType;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.*;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 系统组件
 * </p>
 *
 * @author zhuyakang
 * @since 2025-05-23
 */
@Getter
@Setter
@TableName(value = "social_system_component",autoResultMap = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class SystemComponent extends BaseProfile {


    /**
     * 组件编号
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 组件名称
     */
    private String componentName;

    /**
     * 组件类型
     */
    private String componentType;

    /**
     * 组装类型（text:文本库、template:模板库）
     */
    private TemplateType templateType;

    /**
     * 组件JSON信息
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> componentJson;

    /**
     * 组件参数
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> componentParam;

    /**
     * 组件链接
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> assembles;

    /**
     * 组件颜色
     */
    private String componentColor;
    /**
     * 组件英文名
     */
    private String componentFileName;

    /**
     * 部门编号
     */
    private Long deptId;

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
     * 工作流响应
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> workflowResponse;

}
