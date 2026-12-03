package cn.callfans.social.api.config.api.dto.template;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TemplateExecutionRecordPageDTO extends Page<TemplateExecutionRecord> {
    /**
     * 模板库id
     */
    @NotNull(message = "模板编号不能为空")
    private String templateLibraryId;
    @Override
    public TemplateExecutionRecord toEntity() {
        return super.convert2entity(this, TemplateExecutionRecord.class);
    }
}
