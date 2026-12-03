package cn.callfans.social.api.config.api.dto.template;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class TemplateLibraryPageDTO extends Page<TemplateLibrary> {
    /**
     * 模板名称
     */
    private String templateName;

    /**
     * 模板状态
     */
    private Integer templateStatus;

    /**
     * 上次执行结束时间
     */
    private List<LocalDateTime> lastEndTime;

    @Override
    public TemplateLibrary toEntity() {
        return super.convert2entity(this, TemplateLibrary.class);
    }
}
