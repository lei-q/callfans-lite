package cn.callfans.social.api.config.api.dto.template;

import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import lombok.Data;

@Data
public class TemplateLibraryExecuteDTO {

    /**
     * 模板id
     */
    private String templateId;

    /**
     * 触发来源
     */
    private String execSource;

    /**
     * 触发编号（主键）
     */
    private String execId;

    /**
     * 运行指定模板
     */
    private TemplateLibrary templateLibrary;
}
