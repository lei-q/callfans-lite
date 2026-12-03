package cn.callfans.social.api.config.api.dto.template;

import lombok.Data;

import java.util.List;

@Data
public class TemplateLibraryUpdateBatchStatusDTO {
    /**
     * 模板id集合
     */
    private List<String> templateLibraryIds;
}
