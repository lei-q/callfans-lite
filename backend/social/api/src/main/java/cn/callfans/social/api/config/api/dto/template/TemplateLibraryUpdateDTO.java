package cn.callfans.social.api.config.api.dto.template;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class TemplateLibraryUpdateDTO {
    /**
     * 模板id
     */
    private String templateLibraryId;

    /**
     * 模板名称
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
}
