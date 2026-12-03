package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import lombok.Data;

@Data
public class ProjectPageDTO extends Page<DispatchProject> {
    @Override
    public DispatchProject toEntity() {
        return super.convert2entity(this, DispatchProject.class);
    }
}
