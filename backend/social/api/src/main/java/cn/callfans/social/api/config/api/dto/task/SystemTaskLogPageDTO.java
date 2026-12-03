package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import lombok.Data;

@Data
public class SystemTaskLogPageDTO extends Page<SystemTaskLog> {
    /**
     * 任务执行id
     */
    private String systemTaskId;
    @Override
    public SystemTaskLog toEntity() {
        return super.convert2entity(this, SystemTaskLog.class);
    }
}
