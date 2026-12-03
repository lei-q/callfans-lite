package cn.callfans.social.api.config.api.dto.template;

import cn.callfans.social.api.config.api.enums.TemplateType;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class TemplateLibrarySaveDTO {

    /**
     * 模板名称 限制 30个字符
     */
    @Size(max = 30, message = "模板名称长度不能超过30个字符")
    private String templateName;

    /**
     * 触发时间
     */
    private String triggerTime;

    /**
     * 模板组件集合
     */
    private List<Map<String, Object>> assembles;

    /**
     * 模板连接
     */
    private List<Object> connections;

    /**
     * 模板类型（text:文本库、template:模板库）
     */
    private TemplateType templateType;
}
