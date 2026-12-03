package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.SystemTask;
import lombok.Data;

@Data
public class SystemTaskPlanDTO extends Page<SystemTask> {
    /**
     * 任务名称
     */
    private String title;

    @Override
    public SystemTask toEntity() {
        return super.convert2entity(this, SystemTask.class);
    }
}
