package cn.callfans.social.api.config.api.dto.appllication;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import lombok.Data;

@Data
public class DynamicFormPageDTO extends Page<DynamicForm> {
    /**
     * 应用id
     */
    private String appId;
    /**
     * 任务类型
     */
    private String taskType;
    @Override
    public DynamicForm toEntity() {
        return super.convert2entity(this, DynamicForm.class);
    }
}
