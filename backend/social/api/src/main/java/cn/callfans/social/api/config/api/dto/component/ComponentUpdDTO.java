package cn.callfans.social.api.config.api.dto.component;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.EngineType;
import cn.callfans.social.api.config.api.enums.TemplateType;
import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;
import java.util.Map;

/**
 * @描述：新增或编辑组件
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月23日 13:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper=false)
public class ComponentUpdDTO extends BaseDO {

    /**
     * 组件编号
     */
    private String componentId;

    /**
     * 组件名称
     */
    @Size(max = 20, message = "组件名称最大字符20")
    @NotEmpty(message = "组件名称不可为空")
    private String componentName;

    /**
     * 组件类型
     */
    @NotEmpty(message = "组件类型不可为空")
    private String componentType;

    /**
     * 组装类型（text:文本库、template:模板库）
     */
    private TemplateType templateType;
    /**
     * 引擎类型
     */
    @NotNull(message = "引擎类型不可为空")
    private EngineType engineType;
    /**
     * comfyuiJson文件信息
     */
    private Map<String, Object> componentJson;
    /**
     * Workflow_ID
     */
    @Size(max = 100, message = "Workflow_ID最大字符100")
    private String workflowId;

    /**
     * 组件参数
     */
    private Map<String, Object> componentParam;

    /**
     * 组件链接
     */
   private List<Map<String, Object>> assembles;

    /**
     * 组件相关颜色
     */
    private String componentColor;
    /**
     * 组件英文名
     */
    private String componentFileName;

    /**
     * 工作流入参
     */
    private List<Map<String, Object>> workflowRequest;

    /**
     * 工作流响应
     */
    private List<Map<String, Object>> workflowResponse;

    public void setComponentName(@NotEmpty(message = "组件名称不可为空") String componentName) {
        if (StrUtil.isNotBlank(componentName) && componentName.contains(".")) {
            throw new BusinessException("不允许出现英文小数点");
        }
        this.componentName = componentName;
    }
}
